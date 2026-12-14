# TrafiTrack

Rastreo de micros en tiempo real para Juliaca. Spring Boot 3.3 + Leaflet. Un solo programa Java sirve la web del pasajero, la del chofer, la del administrador y el canal en vivo (WebSocket).

## Documentación (entregables, formato APA 7)
Hay un juego por curso (portada, autores y docente distintos), con manuales de instalación, configuración y uso (PDF, DOCX y fuente LaTeX) y 14 diapositivas (PPTX y PDF):
- `docs/formulacion/` — Formulación y Evaluación de Proyectos
- `docs/dinamica/` — Dinámica de Sistemas
- Fuente de los textos: `docs/fuente/*.md`. Regenerar: `python3 herramientas/construir_manuales.py` y `node herramientas/diapositivas.js` (requieren pandoc, LaTeX, python-docx y, para las diapositivas, pptxgenjs, react-icons y sharp).
- **App móvil:** TrafiTrack es una PWA instalable (Android/iPhone) desde el navegador.

| Pantalla | URL | Quién |
|---|---|---|
| Pasajero | `/` | público |
| Chofer | `/chofer.html` | choferes (transmiten su GPS) |
| Administración | `/admin.html` | solo el administrador (clave) |

**Windows sin compilar:** instala Java 21, descomprime `descargas/TrafiTrack-windows.zip` y abre `iniciar-demo.bat`.

```bash
mvn package            # compila y corre las pruebas
./iniciar.sh           # PRODUCCIÓN: sin simulación.            http://localhost:8080
./iniciar-dev.sh       # DESARROLLO: micros simulados + modelo pre-entrenado.
./iniciar-https.sh     # con HTTPS (para probar el GPS del celular en tu red)
```

## Modos: desarrollo y producción
- **Producción** (`./iniciar.sh`, Docker): **no existe simulación**. El chofer solo puede transmitir su GPS real; el pasajero solo ve micros reales.
- **Desarrollo** (`./iniciar-dev.sh`, perfil `dev`): 2 micros simulados por línea (aceleran, frenan y paran en cada parada, hora punta, incidentes aleatorios), el panel del chofer ofrece *Simulación* y *Manual*, el panel de administración tiene el botón «Provocar incidente», y el pasajero ve la etiqueta **DEV · SIMULACIÓN**. Es lo que se usa para demostrar la app sin choferes.
- Los endpoints de simulación (`/api/admin/dev/*`) **no existen** en producción (404).

## Entregable de la beta: 2000 micros (la mitad de lo planeado: 50 empresas × 80)
Para que escale, el servidor **ya no manda todos los micros a todos**. El pasajero se **suscribe** (`{"tipo":"suscribir","lineas":["4"],"bbox":[sur,oeste,norte,este]}`) y recibe solo los micros de su línea abierta/seleccionada **más** los de la zona visible (si el zoom es ≥ 14; máx. 300 por cliente). La web lo hace sola; con zoom lejano y sin línea elegida avisa «Acerca el mapa o elige una línea». Un chofer que transmite no recibe lotes. Con ≤ 200 micros activos, un cliente sin suscripción sigue recibiendo todo (compatible con lo anterior).

**Prueba medida** (`prueba_estres.py --pasajeros 1000 --choferes 2000 --suscribir`, 40 s, producción, una sola máquina de 12 núcleos que **comparte** CPU con el generador de carga):

| Heap (`-Xmx`) | Conexiones | Latencia chofer→pasajero | CPU servidor | RAM (RSS) | Resultado |
|---|---|---|---:|---:|---|
| 200 MB (el del `Dockerfile` anterior) | 3000 | – | – | – | **se quedó sin memoria** (OutOfMemoryError) |
| 512 MB | 1000 pas. + 2000 choferes, 0 fallos | p50 0,84 s · p95 2,5 s | 116 % de un núcleo | 981 MB | estable |
| 1 GB | 1000 pas. + 2000 choferes, 0 fallos | p50 0,65 s · p95 2,4 s | 120 % de un núcleo | 1047 MB | estable |

- Cada pasajero recibe ~16 KB/s (antes, sin filtrar, habrían sido ~240 KB/s: 2000 micros). Los 2000 micros siguieron activos al terminar.
- **Se necesita un servidor con ≥ 1,5 GB de RAM libres** (no sirve el plan gratuito de 512 MB) y `ulimit -n` alto. Usa `./iniciar-beta.sh`; si despliegas con Docker, sube `-Xmx` en `JAVA_OPTS` a 512m o más.
- Límites honestos: el generador de carga (Python) corre en la misma máquina, así que la latencia real puede ser mejor; **no** se probó con redes móviles, ni en un hosting real, ni con 4000 micros, ni con más de 1000 pasajeros. Las rutas y empresas siguen siendo de ejemplo.

## Límites medidos con miles de pasajeros (2000 micros activos)
Misma máquina de 12 núcleos y 15 GB que **comparte** CPU y RAM con 24 procesos generadores de carga (pesimista). `-Xmx5g`, pasajeros con suscripción. Antes de esto el servidor tenía dos cuellos que se corrigieron: armaba y enviaba **todos** los lotes en un solo hilo (con 4000 pasajeros llegaba 0,15 msg/s en vez de 1), y Tomcat cortaba en **8192 conexiones** en total (ahora `server.tomcat.max-connections=40000`). Ahora el lote se serializa **una vez por filtro** (zonas ajustadas a celdas de ~550 m) y se envía en paralelo.

| Pasajeros | Conexiones logradas | Latencia chofer→pasajero | Actualizaciones por pasajero | CPU servidor | RAM (RSS) | Veredicto |
|---:|---|---|---:|---:|---:|---|
| 1000 | 1000/1000 | p50 0,7 s · p95 2,4 s | 0,87/s | 120 % | 1,0 GB | holgado |
| 4000 | 4000/4000 | p50 0,5 s · p95 0,8 s | 0,74/s | 312 % | 2,4 GB | holgado |
| 8000 | 8000/8000 | p50 1,1 s · p95 2,4 s | 0,72/s | 614 % | 4,0 GB | **estable** |
| 16000 | 16000/16000, 2000 micros activos | p50 3,6 s · p95 6,1 s | 0,21/s (≈1 cada 5 s) | 558 % | 6,7 GB | **conecta, pero degradado** |

- **Límite cómodo medido: ~8000 pasajeros + 2000 micros.** Con 16000 todos se conectan y el servicio no cae (sin errores de memoria), pero cada pasajero recibe una actualización cada ~5 s. En esta prueba el generador de carga compite por los mismos núcleos, así que el servidor real, solo, podría rendir más: **repite la prueba desde otra máquina** antes de afirmar 16000.
- La **RAM** es el costo dominante (~0,35 MB por conexión): 16000 pasajeros necesitan un servidor de **≥ 8 GB**; 8000, ≥ 5 GB.
- **No medido:** el sondeo REST de los pasajeros (`/api/eventos`, `/api/ml/resumen`, cada 15 s ≈ 2100 peticiones/s con 16000; ahora con caché de 10 s), redes móviles, ni Netlify (no se desplegó; no se hacen pruebas de carga a servicios de terceros sin desplegar).

## Despliegue (pendiente de elegir: lo haré más adelante)
Arquitectura: la **web estática** (pasajero, chofer, admin) va en **Netlify**; el **servidor Java** (WebSocket, modelo, admin, códigos de chofer) va aparte, porque Netlify no corre Java ni admite WebSocket. Para la escala medida (ver «Límites medidos») el servidor necesita **≥ 8 GB de RAM** (≥ 5 GB para 8000 pasajeros).

### Paso 0 · Elegir dónde corre el servidor Java
| Opción | Costo | Sirve para | Contras |
|---|---|---|---|
| **Laptop + Cloudflare Tunnel** | gratis | pruebas y demo de la tesis | la dirección cambia cada vez; depende de tu internet y de que la laptop esté encendida |
| **Oracle Cloud Always Free** (ARM, hasta 24 GB) | gratis | piloto real y la escala medida | exige tarjeta para registrarse; la disponibilidad varía por región |
| **VPS de pago** (4 vCPU, 8 GB) | unas decenas de USD/mes (verifica el precio actual) | piloto real, sin sorpresas | cuesta dinero |
| Render gratis | gratis | solo pruebas muy pequeñas | 512 MB: **no alcanza** para esta escala; se duerme por inactividad |

### Paso 1 · Arrancar el servidor Java
```bash
export TRAFITRACK_ADMIN_TOKEN=$(openssl rand -hex 24)   # clave de /admin.html (guárdala)
export TRAFITRACK_WS_ORIGENES=https://TU-SITIO.netlify.app   # origen de la web; sin esto el WebSocket se rechaza
./iniciar-beta.sh          # beta cerrada, puerto 8080 (JAVA_OPTS_EXTRA="-Xmx4g" para más escala)
```
- Disco persistente para `datos/` (rutas del admin y códigos de chofer): variable `TRAFITRACK_DATOS_DIR`.
- El servidor debe ser accesible por **HTTPS** (la web en Netlify es https y el navegador bloquea `ws://`): con Cloudflare Tunnel ya lo da; en un VPS usa Caddy o Nginx.
- **Cloudflare Tunnel (laptop):** instala `cloudflared` y en otra terminal `cloudflared tunnel --url http://localhost:8080`; imprime una dirección `https://….trycloudflare.com`.

### Paso 2 · Poner la dirección del servidor en el repo
- `netlify.toml`: reemplaza `TU-SERVIDOR` por el dominio del servidor (sin `https://`) en la redirección de `/api/*`.
- `src/main/resources/static/config.js`: `window.TT_WS_BASE = 'wss://TU-SERVIDOR';`
- `git commit` y `git push`.

### Paso 3 · Conectar Netlify
1. app.netlify.com → **Add new site → Import an existing project → GitHub**, autoriza el repo `trafitrack` (privado).
2. Netlify lee `netlify.toml`; verifica que el *publish directory* sea `src/main/resources/static`. **Deploy**.
3. Copia la URL `https://….netlify.app` y úsala en `TRAFITRACK_WS_ORIGENES` (paso 1); reinicia el servidor.
- `netlify.toml` sirve las calles (0,4 MB) desde la CDN de Netlify y reenvía el resto de `/api/*` al servidor.

### Paso 4 · Probar
- `/` → pasajero, debe decir «En vivo».
- `/admin.html` → clave de admin → **Códigos de chofer** → emite uno por empresa y entrégalo en persona.
- `/chofer.html` en el celular con ese código (el GPS funciona por HTTPS).
- Piloto sugerido: 2 o 3 empresas con choferes reales, y guardar sus trazas para armar las rutas reales.

### Sin comprobar todavía
El build de Netlify y el reenvío de `/api/*` (la lógica está en `netlify.toml`, pero no se desplegó); que el panel de admin funcione a través del reenvío; el sondeo REST con miles de pasajeros; redes móviles; y la prueba de 16 000 pasajeros desde una máquina distinta del servidor.

### Pendiente antes de abrirlo a más gente
Código **por chofer** (hoy es por empresa), rutas y empresas **reales** (las actuales son de ejemplo), aviso de privacidad y consentimiento de los choferes (datos de ubicación), y repetir `herramientas/prueba_estres.py` en el servidor donde se publique.

## Administrador (`/admin.html`)
Las rutas **solo las crea y borra el administrador**; los choferes únicamente eligen entre las existentes.
- **Clave:** variable de entorno `TRAFITRACK_ADMIN_TOKEN` (usa una larga: `openssl rand -hex 24`). Si no se define, el servidor genera una **temporal** al arrancar y la imprime una vez en su log; nunca hay clave por defecto.
- Protección: comparación en tiempo constante y bloqueo de 5 min tras 5 intentos fallidos por IP.
- Hace: **crear rutas** (origen y destino por nombre, autocompletado con `/api/paraderos`; el generador las traza por las calles, 300 m–15 km, máx. 20), **borrar rutas propias**, ver **clientes conectados, micros activos, memoria**, **avisos de congestión** y lo que ha aprendido el modelo por línea.
- Las rutas propias se **guardan en disco** (`datos/rutas-admin.json`, carpeta configurable con `TRAFITRACK_DATOS_DIR`) y sobreviven a reinicios. En la nube hay que montar un **disco persistente** ahí (si no, se pierden al redeplegar).
- API: `POST /api/admin/lineas {origen,destino}` · `DELETE /api/admin/lineas/{id}` · `GET /api/admin/estado`, todas con la cabecera `X-Admin-Token`.

## Aprendizaje automático (modelo de servicio)
Es **aprendizaje estadístico en línea**, sin datos externos ni librerías pesadas (`ml/ModeloServicio.java`). Aprende de **cada posición** que reporta un micro (real o simulado):
1. **Velocidad comercial por línea y franja horaria** (madrugada, mañana punta, día, tarde punta, noche; hora de Lima). Es lo que usa el **ETA** del pasajero, en vez de una velocidad fija: mejora sola con más datos.
2. **Detección de congestión (anomalías):** por línea, sentido, *tramo entre dos paradas* y franja mantiene una **línea base** lenta y una lectura rápida. Si la rápida cae por debajo del **45 %** de la base se declara una congestión (`GET /api/eventos`) y el pasajero ve el aviso («Tráfico muy lento entre «A» y «B» (~10 km/h en vez de ~26)»). Se retira al recuperarse o a los 10 min sin datos, y **no aprende durante la congestión** (no contamina la base).
- En desarrollo el modelo arranca **pre-entrenado con 90 min de historia simulada** (≈28 000 lecturas en <1 s). En producción aprende de los choferes reales desde el primer día; hasta tener 40 lecturas de una línea usa 25 km/h.
- Límites honestos: no es deep learning ni predice el futuro; con pocos choferes la precisión es baja, y no se guarda el modelo al apagar (se reaprende). El siguiente paso con datos reales es guardar el histórico y predecir por hora/día de la semana.

## Ubicación (GPS)
El navegador **solo da la ubicación en `http://localhost` o por HTTPS**. Desde el celular usa HTTPS: `./iniciar-https.sh` en tu red, o un hosting (da HTTPS).
- **Pasajero:** el panel muestra el estado (activa / bloqueada / sin señal / fuera de Juliaca) y el motivo. Si no hay GPS (PC, permiso denegado, Brave sin servicios de Google) hay **Fijar en el mapa** (arrastrable) y **Ubicación aproximada por internet** (opcional: envía la IP a ipwho.is). Aparece el **micro más cercano** con distancia y minutos.
- **Chofer:** GPS real; *Probar mi ubicación* comprueba el GPS antes de salir y explica cualquier error.

## Mapa propio (sin terceros)
El mapa **no usa teselas de nadie** (ni OpenStreetMap, ni CARTO, ni claves de API): se dibuja con el GeoJSON de calles de Juliaca (`/api/rutas`) sobre fondo oscuro, en `rutas.js` → `cargarCalles()`, compartido por pasajero y chofer.
- **Estilo por tipo de vía:** trunk/primary/secondary dorado grosor 4 con resplandor; residential/tertiary gris claro grosor 2; ríos (`waterway`) azul; el resto, fino y tenue.
- **Rendimiento:** un solo renderizador canvas, `smoothFactor: 1.5`, capas sin interacción, y por zoom solo se pintan las vías que se distinguen (principales siempre, de barrio desde el zoom 12, el resto desde el 15). El GeoJSON se descarga comprimido (~0,4 MB de 5,6 MB) y con caché de 1 h. Redibujar (al soltar el arrastre o terminar un zoom) cuesta ~70 ms medidos sin GPU; durante el arrastre el canvas solo se desplaza.
- **Encuadre automático:** al cargar se ajusta a la zona densa de la ciudad (percentiles 2–98 de las calles de barrio), porque el GeoJSON incluye carreteras largas hacia otras ciudades que alejarían el mapa.
- Los datos son de OpenStreetMap: se mantiene «Calles © OpenStreetMap contributors» (obligatorio por su licencia, también al venderlo).
- Limitaciones: solo calles (sin edificios, parques ni nombres dibujados). Siguiente paso: teselas vectoriales propias (PMTiles) con edificios, parques y nombres.

## Pantalla del pasajero
Panel lateral desplegable con buscador; **líneas desplegables** con sus rutas de **ida y vuelta** (paradas en orden, recorrido con flechas en el mapa) y **solo los micros de esa línea** (velocidad, placa, empresa, sentido, distancia y ETA); color por línea; **micro más cercano**; **avisos de congestión**.

## Pantalla del chofer
Elige empresa, micro, ruta (buscador por nombre de línea o de parada) y sentido (ida/vuelta); **puede cambiar de ruta con la transmisión en marcha**. Empresas y micros de ejemplo en `src/main/resources/static/rutas.js`: cámbialos por los reales.

## API
- Públicas: `GET /api/lineas` · `/api/paraderos` · `/api/micros/activos` · `/api/eventos` · `/api/ml/resumen` · `/api/config` · `/api/salud` · `/api/rutas` (calles)
- `WS /ws/gps` canal en vivo. Entrada del chofer: `{ruta, sentido, empresa, micro, lat, lon}`. Salida: **un lote por segundo** `{tipo:"lote", completo, micros:[{id, ruta, sentido, lat, lon, velocidad, estado[, simulado]}], inactivos:[id]}` con solo lo que cambió (cada 15 s viaja el estado completo, que corrige cualquier lote perdido). La **velocidad la calcula el servidor** (ignora saltos de GPS de más de 120 km/h). Límite por conexión: 1 mensaje cada 0,5 s; mensajes de máx. 2 KB; un micro activo no puede ser suplantado por otra sesión.
- Otros orígenes del WebSocket: `TRAFITRACK_WS_ORIGENES=https://mi-dominio.com`

## Prueba de estrés
```bash
pip install websockets
ulimit -n 20000
./iniciar.sh &                       # producción, sin simulación
python3 herramientas/prueba_estres.py --pasajeros 500 --choferes 100 --segundos 30 --pid <PID del servidor>
```
Simula pasajeros conectados y choferes transmitiendo cada 3 s por rutas reales y mide conexiones logradas, mensajes/s, **latencia chofer→pasajero**, CPU y RAM del servidor. Resultados abajo.

## Rendimiento
Mapa sin calles vectoriales ni filtros CSS; animación solo mientras algo se mueve; lista refrescada como mucho 1 vez/s; servidor con pocos hilos, sin JMX, caché HTTP; la simulación solo trabaja si hay alguien conectado.

## Capacidad (medida)
Pruebas en una sola máquina (12 núcleos) que **comparte** CPU y red con el generador de carga (`prueba_estres.py`), servidor en producción; los pasajeros reciben todas las posiciones; cada chofer envía cada 3 s.

**Antes: un mensaje por posición y por pasajero** (coste = pasajeros × micros ÷ 3 s)

| Pasajeros | Choferes | Latencia chofer→pasajero | CPU servidor | Resultado |
|---:|---:|---|---:|---|
| 100 | 20 | p50 13 ms | 8 % de un núcleo | holgado |
| 500 | 100 | p50 82 ms · p95 154 ms | 158 % | estable |
| 1000 | 200 | p50 2,1 s · p95 3,2 s (entregaba el 18 %) | 277 % | **saturado** |

**Ahora: un lote por segundo con solo lo que cambió** (`GpsWebSocketHandler.enviarLote`)

| Pasajeros | Choferes | Latencia chofer→pasajero* | CPU servidor | RAM (RSS) | Resultado |
|---:|---:|---|---:|---:|---|
| 500 | 100 | p50 1,1 s · p95 2,2 s | **20 %** (antes 158 %) | 372 MB | estable |
| 1000 | 200 | p50 0,5 s · p95 2,2 s | **50 %** (antes 277 %) | 499 MB | **estable** (antes saturado) |
| 2000 | 300 | p50 3,2 s · p95 6,6 s; recibe ~27 % de los lotes | 78 % | 526 MB | degradado |

\* La latencia incluye hasta 1 s de espera del lote (es el precio del agrupamiento); las posiciones de un micro cambian cada 3 s, así que el pasajero no lo nota. Las latencias de 2000 pasajeros no son atribuibles solo al servidor (usa 78 % de un núcleo): el generador de carga y la red de la misma máquina también se saturan.

- **Mejora del agrupamiento:** con 1000 pasajeros y 200 choferes el CPU del servidor bajó ~5 veces (277 % → 50 %) y pasó de saturado a estable. **Límite práctico probado: ~1000 pasajeros viendo ~200 micros.** Más allá no se pudo medir con fiabilidad en una sola máquina.
- **Ancho de banda:** cada pasajero recibe ~10–17 KB/s con 200–300 micros; 1000 pasajeros ≈ 100 Mbit/s de salida. En un hosting real el límite lo pondrá la red. Siguiente paso: mensajes más compactos (arreglos en vez de objetos) y enviar solo los micros cercanos a lo que ve el pasajero.
- **Memoria:** ≈ 0,3–0,5 MB por pasajero conectado; para 1000 usuarios usa ≥ 1 GB de RAM (`-Xmx256m` en los scripts).
- No se midió con redes móviles reales ni en un hosting real; repite `prueba_estres.py` en el servidor donde publiques.
