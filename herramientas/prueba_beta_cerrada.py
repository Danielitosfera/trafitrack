#!/usr/bin/env python3
"""
Prueba de la BETA CERRADA de TrafiTrack con el flujo real de uso:
  1. el administrador emite codigos de chofer (API /api/admin/codigos),
  2. N choferes se conectan al WebSocket con su codigo y transmiten su posicion cada 3 s por rutas reales,
  3. M pasajeros se conectan y se suscriben a una linea y a una zona (igual que la web),
  4. un intruso (sin codigo) intenta transmitir y debe ser rechazado.
Mide: conexiones logradas, mensajes/s y KB/s por pasajero, latencia chofer->pasajero (p50/p95/max) y micros activos.

  pip install websockets
  python3 herramientas/prueba_beta_cerrada.py --token LA_CLAVE_DE_ADMIN                     # 50 choferes, 100 pasajeros, local
  python3 herramientas/prueba_beta_cerrada.py --base https://mi-servidor.example --token ... --choferes 50 --pasajeros 100

El servidor debe estar con TRAFITRACK_BETA_CERRADA=true (si no, el chequeo del intruso fallara a proposito).
Ojo: los codigos emitidos quedan en el servidor; revocalos despues desde /admin.html si es un servidor real.
"""
import argparse, asyncio, json, statistics, sys, time, urllib.error, urllib.request
import websockets


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--base', default='http://localhost:8080', help='direccion del servidor (http:// o https://)')
    ap.add_argument('--token', required=True, help='clave de administrador (TRAFITRACK_ADMIN_TOKEN)')
    ap.add_argument('--choferes', type=int, default=50)
    ap.add_argument('--pasajeros', type=int, default=100)
    ap.add_argument('--empresas', type=int, default=10, help='cuantos codigos (uno por empresa) se emiten')
    ap.add_argument('--segundos', type=int, default=45)
    a = ap.parse_args()

    base = a.base.rstrip('/')
    ws_url = ('wss://' if base.startswith('https') else 'ws://') + base.split('://', 1)[1] + '/ws/gps'

    def api(path, method='GET', body=None, token=True):
        h = {'Content-Type': 'application/json'}
        if token:
            h['X-Admin-Token'] = a.token
        r = urllib.request.Request(base + path, method=method, headers=h,
                                   data=json.dumps(body).encode() if body is not None else None)
        try:
            with urllib.request.urlopen(r, timeout=30) as f:
                return f.status, json.loads(f.read() or b'null')
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode()[:200]

    ok = True
    def check(msg, cond):
        nonlocal ok
        ok = ok and bool(cond)
        print(('  OK     ' if cond else '  FALLO  ') + msg)

    print(f'Servidor: {base}   |   {a.choferes} choferes, {a.pasajeros} pasajeros, {a.segundos} s')
    st_sin = api('/api/admin/estado', token=False)[0]
    st_con = api('/api/admin/estado')[0]
    check(f'el panel de admin rechaza sin clave ({st_sin}) y acepta con clave ({st_con})', st_sin in (401, 403) and st_con == 200)
    if st_con != 200:
        sys.exit('La clave de administrador no es valida: no se puede continuar.')
    _, cfg = api('/api/config', token=False)
    print('  config:', cfg)
    lineas = api('/api/lineas', token=False)[1]
    check(f'hay {len(lineas)} lineas publicadas', len(lineas) > 0)

    codigos = []
    for e in range(a.empresas):
        s, r = api('/api/admin/codigos', 'POST', {'empresa': f'Prueba{e}'})
        if s == 200:
            codigos.append((r['codigo'], r['empresa']))
    check(f'se emitieron {len(codigos)} codigos de chofer', len(codigos) == a.empresas)

    st = {'pas_ok': 0, 'pas_fallo': 0, 'msgs': 0, 'bytes': 0, 'cho_ok': 0, 'cho_fallo': 0, 'env': 0}
    lat, probe = [], {}

    async def pasajero(i):
        try:
            async with websockets.connect(ws_url, origin=base, max_size=None, open_timeout=30, ping_interval=None) as ws:
                st['pas_ok'] += 1
                l = lineas[i % len(lineas)]
                tr = lineas[(i * 3 + 1) % len(lineas)]['trazado']
                la, lo = tr[(i * 11) % len(tr)]
                await ws.send(json.dumps({'tipo': 'suscribir', 'lineas': [l['id']],
                                          'bbox': [la - .006, lo - .006, la + .006, lo + .006]}))
                fin = time.time() + a.segundos
                while time.time() < fin:
                    try:
                        m = await asyncio.wait_for(ws.recv(), timeout=max(.1, fin - time.time()))
                    except asyncio.TimeoutError:
                        break
                    st['msgs'] += 1; st['bytes'] += len(m)
                    if '"PROBE' in m:
                        d = json.loads(m)
                        for e in (d['micros'] if d.get('tipo') == 'lote' else [d]):
                            if e.get('id') == 'PROBE':
                                t = probe.get(round(e['lat'], 6))
                                if t:
                                    lat.append((time.time() - t) * 1000)
        except Exception as e:
            st['pas_fallo'] += 1; print('  pasajero fallo:', repr(e)[:90])

    async def chofer(i):
        l = lineas[i % len(lineas)]; tr = l['trazado']
        cod, emp = codigos[i % len(codigos)]
        mid = 'PROBE' if i == 0 else f'ST{i}'
        try:
            async with websockets.connect(f'{ws_url}?codigo={cod}', origin=base, ping_interval=None, open_timeout=30) as ws:
                st['cho_ok'] += 1
                fin = time.time() + a.segundos; k = (i * 7) % len(tr)
                await asyncio.sleep((i % 30) / 10)
                while time.time() < fin:
                    la, lo = tr[k % len(tr)]
                    if i == 0:
                        la = round(la + (time.time() % 1000) * 1e-6, 6); probe[la] = time.time()
                    await ws.send(json.dumps({'ruta': l['id'], 'micro': mid, 'empresa': emp, 'sentido': 'ida', 'lat': la, 'lon': lo}))
                    st['env'] += 1; k += 2
                    await asyncio.sleep(3)
        except Exception as e:
            st['cho_fallo'] += 1; print('  chofer fallo:', repr(e)[:90])

    async def intruso():
        async with websockets.connect(ws_url, origin=base) as ws:
            tr = lineas[0]['trazado']
            await ws.send(json.dumps({'ruta': lineas[0]['id'], 'micro': 'INTRUSO', 'empresa': 'X', 'sentido': 'ida',
                                      'lat': tr[0][0], 'lon': tr[0][1]}))
            await asyncio.sleep(3)

    async def todo():
        await asyncio.gather(*[pasajero(i) for i in range(a.pasajeros)], *[chofer(i) for i in range(a.choferes)], intruso())

    t0 = time.time(); asyncio.run(todo()); dur = time.time() - t0
    print(f'\nResultados ({dur:.0f} s):')
    check(f'pasajeros conectados {st["pas_ok"]}/{a.pasajeros} (fallos: {st["pas_fallo"]})', st['pas_ok'] == a.pasajeros)
    check(f'choferes conectados {st["cho_ok"]}/{a.choferes} (fallos: {st["cho_fallo"]})', st['cho_ok'] == a.choferes)
    activos = api('/api/micros/activos', token=False)[1]
    check(f'micros activos al terminar: {len(activos)} de {a.choferes}', len(activos) >= a.choferes * 0.9)
    check('el intruso sin codigo NO aparece como micro', 'INTRUSO' not in activos)
    if lat:
        lat.sort()
        print('  latencia chofer->pasajero: p50 %.0f ms · p95 %.0f ms · max %.0f ms (n=%d)' %
              (statistics.median(lat), lat[max(0, int(len(lat) * .95) - 1)], lat[-1], len(lat)))
    if a.pasajeros:
        print('  por pasajero: %.2f mensajes/s · %.1f KB/s' % (st['msgs'] / a.pasajeros / a.segundos, st['bytes'] / a.pasajeros / a.segundos / 1024))
    print('  posiciones enviadas por los choferes:', st['env'])
    s, est = api('/api/admin/estado')
    if s == 200:
        print(f'  servidor: {est["microsActivos"]} micros activos, memoria {est["memoriaMB"]} de {est["memoriaMaxMB"]} MB')
    print('\nRESULTADO:', 'APROBADO' if ok else 'CON FALLOS')
    sys.exit(0 if ok else 1)


if __name__ == '__main__':
    main()
