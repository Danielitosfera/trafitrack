#!/usr/bin/env python3
"""
Prueba de estres de TrafiTrack: simula PASAJEROS conectados (reciben todas las posiciones) y CHOFERES (envian su
posicion cada 3 s por las rutas reales), y mide lo que le cuesta al servidor.

  pip install websockets
  ulimit -n 20000                      # muchos sockets abiertos
  python3 herramientas/prueba_estres.py --pasajeros 500 --choferes 100 --segundos 40 --pid <PID del servidor>

Mide: conexiones logradas, mensajes/s que recibe cada pasajero, latencia chofer->pasajero (p50/p95/max),
CPU (% de UN nucleo) y memoria del servidor. Usar el servidor en modo produccion (./iniciar.sh), sin simulacion.
OJO: si el generador de carga corre en la MISMA maquina que el servidor, parte del CPU es del generador.
"""
import argparse, asyncio, json, multiprocessing as mp, os, statistics, time, urllib.request
import websockets

def lineas(base):
    return json.loads(urllib.request.urlopen(base + '/api/lineas').read())

async def pasajero(url, origin, dur, stats, probe_ids, lat_ms, ls=None, i=0):
    try:
        async with websockets.connect(url, origin=origin, max_size=None, open_timeout=30, ping_interval=None) as ws:
            stats['ok'] += 1
            if ls:                                                   # suscripcion: su linea + la zona visible (~1,2 km)
                a = ls[i % len(ls)]; b = ls[(i * 3 + 1) % len(ls)]['trazado']; lat, lon = b[(i * 11) % len(b)]
                await ws.send(json.dumps({'tipo': 'suscribir', 'lineas': [a['id']], 'bbox': [lat - .006, lon - .006, lat + .006, lon + .006]}))
            fin = time.time() + dur
            while time.time() < fin:
                try: m = await asyncio.wait_for(ws.recv(), timeout=max(0.1, fin - time.time()))
                except asyncio.TimeoutError: break
                stats['msgs'] += 1; stats['bytes'] += len(m)
                if probe_ids and '"PROBE' in m:
                    try:
                        d = json.loads(m)
                        for e in (d['micros'] if d.get('tipo') == 'lote' else [d]):
                            if e.get('id') == 'PROBE':
                                t = probe_ids.get(round(e['lat'], 6))
                                if t is not None: lat_ms.append((time.time() - t) * 1000)
                    except Exception: pass
    except Exception as e:
        stats['fallo'] += 1

def proceso_pasajeros(n, url, origin, dur, probe, q, ls=None):
    stats = {'ok': 0, 'fallo': 0, 'msgs': 0, 'bytes': 0}; lat = []
    async def main():
        await asyncio.gather(*[pasajero(url, origin, dur, stats, probe, lat, ls, i) for i in range(n)])
    asyncio.run(main()); q.put((stats, lat))

async def chofer(i, ls, url, origin, dur, probe_ids):
    l = ls[i % len(ls)]; tr = l['trazado']
    mid = 'PROBE' if i == 0 else f'ST{i}'
    try:
        async with websockets.connect(url, origin=origin, ping_interval=None, open_timeout=30) as ws:
            fin = time.time() + dur; k = (i * 7) % len(tr)
            await asyncio.sleep((i % 30) / 10)                      # desfasa los envios (se reparten en 3 s)
            while time.time() < fin:
                lat, lon = tr[k % len(tr)]
                if i == 0:
                    lat += (time.time() % 1000) * 1e-6; lat = round(lat, 6); probe_ids[lat] = time.time()
                await ws.send(json.dumps({'ruta': l['id'], 'micro': mid, 'empresa': f'E{i % 50}', 'sentido': 'ida', 'lat': lat, 'lon': lon}))
                k += 1; await asyncio.sleep(3)
    except Exception:
        pass

def cpu_ticks(pid):
    f = open(f'/proc/{pid}/stat').read().split(')')[1].split()
    return int(f[11]) + int(f[12])

def rss_mb(pid):
    for ln in open(f'/proc/{pid}/status'):
        if ln.startswith('VmRSS'): return int(ln.split()[1]) / 1024

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--base', default='http://localhost:8080'); ap.add_argument('--pasajeros', type=int, default=100)
    ap.add_argument('--choferes', type=int, default=20); ap.add_argument('--segundos', type=int, default=40)
    ap.add_argument('--suscribir', action='store_true', help='pasajeros con suscripcion por linea y zona (como la web real)')
    ap.add_argument('--pid', type=int, help='PID del servidor para medir CPU/RAM'); ap.add_argument('--procesos', type=int, default=4)
    a = ap.parse_args()
    url = a.base.replace('http', 'ws', 1) + '/ws/gps'; ls = lineas(a.base)
    mgr = mp.Manager(); probe = mgr.dict(); q = mp.Queue()
    por = max(1, a.pasajeros // a.procesos); procs = []
    for p in range(a.procesos):
        n = por if p < a.procesos - 1 else a.pasajeros - por * (a.procesos - 1)
        if n <= 0: continue
        pr = mp.Process(target=proceso_pasajeros, args=(n, url, a.base, a.segundos + 8, probe if p == 0 else None, q, ls if a.suscribir else None)); pr.start(); procs.append(pr)
    time.sleep(min(15, 2 + a.pasajeros / 200))                       # deja que se conecten
    async def choferes():
        await asyncio.gather(*[chofer(i, ls, url, a.base, a.segundos, probe) for i in range(a.choferes)])
    c0 = cpu_ticks(a.pid) if a.pid else 0; t0 = time.time()
    asyncio.run(choferes())
    t = time.time() - t0; c1 = cpu_ticks(a.pid) if a.pid else 0
    ram = rss_mb(a.pid) if a.pid else 0
    res = [q.get() for _ in procs]; [p.join() for p in procs]
    ok = sum(r[0]['ok'] for r in res); fallo = sum(r[0]['fallo'] for r in res); msgs = sum(r[0]['msgs'] for r in res)
    lat = sorted(sum((r[1] for r in res), []))
    print(f'pasajeros conectados: {ok}/{a.pasajeros} (fallos {fallo}) | choferes transmitiendo: {a.choferes}')
    kb = sum(r[0]['bytes'] for r in res) / 1024
    print(f'mensajes recibidos: {msgs} = {msgs / (a.segundos + 8) / max(ok, 1):.2f} msg/s por pasajero | {kb / (a.segundos + 8) / max(ok, 1):.1f} KB/s por pasajero (sin lotes se esperaban ~{a.choferes / 3:.1f} msg/s)')
    if lat: print(f'latencia chofer->pasajero: p50 {statistics.median(lat):.0f} ms | p95 {lat[int(len(lat) * .95) - 1]:.0f} ms | max {lat[-1]:.0f} ms ({len(lat)} muestras)')
    if a.pid: print(f'servidor: CPU {(c1 - c0) / 100 / t * 100:.0f}% de un nucleo | RAM {ram:.0f} MB')

if __name__ == '__main__':
    main()
