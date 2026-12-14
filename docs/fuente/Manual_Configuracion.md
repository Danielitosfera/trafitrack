# Manual de configuración — TrafiTrack

## 1. Variables de entorno
| Variable | Para qué sirve | Por defecto |
|---|---|---|
| `TRAFITRACK_ADMIN_TOKEN` | Clave del panel `/admin.html`. Use una larga: `openssl rand -hex 24` | Si falta, se genera una **temporal** y se imprime una vez en el log |
| `TRAFITRACK_WS_ORIGENES` | Orígenes web autorizados a abrir el WebSocket (separados por coma), p. ej. `https://mi-sitio.netlify.app` | vacío = solo el mismo origen |
| `TRAFITRACK_DATOS_DIR` | Carpeta donde se guardan rutas del admin y códigos de chofer | `datos/` |
| `TRAFITRACK_BETA_CERRADA` | `true` = solo transmiten choferes con código | `false` (`iniciar-beta.sh` la activa) |
| `TRAFITRACK_MAX_CONEXIONES` | Conexiones simultáneas máximas | 40000 |
| `PORT` | Puerto HTTP | 8080 |

Ejemplo:
```bash
export TRAFITRACK_ADMIN_TOKEN=$(openssl rand -hex 24)
echo $TRAFITRACK_ADMIN_TOKEN        # guárdela: es la clave del administrador
./iniciar-beta.sh
```

## 2. Modos de ejecución

- **Desarrollo (`perfil dev`)**: 2 micros simulados por línea, panel del chofer con *Simulación* y *Manual*, botón «Provocar incidente» en admin, etiqueta **DEV · SIMULACIÓN**. Archivo: `src/main/resources/application-dev.properties`.
- **Producción**: no existe simulación; los endpoints `/api/admin/dev/*` responden 404.

## 3. Memoria de la JVM
Se ajusta en los scripts `iniciar*.sh` (`-Xmx`) o con `JAVA_OPTS_EXTRA="-Xmx4g" ./iniciar-beta.sh`. Referencia medida: ~0,35 MB por pasajero conectado; 8000 pasajeros + 2000 micros ≈ 5 GB.
En Docker: variable `JAVA_OPTS`.

## 4. HTTPS (necesario para el GPS del celular y para instalar la PWA)

- **En red local:** `./iniciar-https.sh` crea un certificado autofirmado (`trafitrack.p12`) y sirve en `https://IP-DE-LA-PC:8443`. El navegador avisará del certificado: aceptar la excepción.
- **Con dirección pública temporal (recomendado para la demo):**
  ```bash
  ./iniciar-dev.sh                                   # terminal 1
  cloudflared tunnel --url http://localhost:8080     # terminal 2: imprime https://xxxx.trycloudflare.com
  ```
- **En un servidor propio:** poner Caddy o Nginx delante con certificado (Let's Encrypt). El servidor ya respeta `X-Forwarded-*`.

## 4.1 Web estática en Netlify (opcional)

1. En `netlify.toml` reemplazar `TU-SERVIDOR` por el dominio del servidor Java.
2. En `src/main/resources/static/config.js`: `window.TT_WS_BASE = 'wss://TU-SERVIDOR';`
3. Arrancar el servidor con `TRAFITRACK_WS_ORIGENES=https://TU-SITIO.netlify.app`.

## 5. Beta cerrada: códigos de chofer

1. Arrancar con `./iniciar-beta.sh`.
2. En `/admin.html` → *Códigos de chofer* → escribir la empresa (ej. `E1`) → *Emitir código*.
3. Entregar el código al chofer. Se puede revocar desde el mismo panel.

## 6. Archivos de datos
| Ruta | Contenido |
|---|---|
| `src/main/resources/mapas/calles.geojson` | Calles de Juliaca (base del mapa y de las rutas) |
| `src/main/resources/mapas/puntos.json` | Paraderos / lugares para el autocompletado |
| `datos/` | Rutas creadas por el admin y códigos (persisten entre reinicios; no se sube a Git) |

## 7. Seguridad

- No existe clave por defecto. 5 intentos fallidos de clave bloquean la IP 5 minutos.
- Las rutas solo las crea/borra el administrador.
- Los datos de ubicación de choferes requieren su consentimiento (aviso de privacidad pendiente antes de abrirlo al público).

## Referencias

::: {custom-style="Referencia"}
Agafonkin, V. (2023). *Leaflet* (Versión 1.9.4) [Software]. https://leafletjs.com

Broadcom Inc. (2024). *Spring Boot* (Versión 3.3) [Software]. https://spring.io/projects/spring-boot

OpenStreetMap contributors. (s. f.). *OpenStreetMap*. https://www.openstreetmap.org
:::
