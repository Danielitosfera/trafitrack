# Manual de instalación — TrafiTrack (Linux)

TrafiTrack es una aplicación web (también instalable como app móvil PWA) que rastrea micros en tiempo real en Juliaca. Está construida con Spring Boot (Broadcom Inc., 2024) y Leaflet (Agafonkin, 2023), y su mapa usa datos de OpenStreetMap contributors (s. f.).

## 1. Requisitos
| Componente | Versión | Comprobar |
|---|---|---|
| Linux (Ubuntu/Debian recomendado) o Windows 10/11 | cualquiera reciente | `uname -a` |
| Java JDK | 17 o superior (probado con 21) | `java -version` |
| Maven | 3.8+ | `mvn -v` |
| Git | cualquiera | `git --version` |
| RAM | 512 MB para demo; ≥ 1,5 GB para la beta de 2000 micros | `free -h` |

Instalación de requisitos en Ubuntu/Debian:
```bash
sudo apt update
sudo apt install -y openjdk-21-jdk maven git
```

## 2. Obtener el código
```bash
git clone https://github.com/Danielitosfera/trafitrack.git
cd trafitrack
```

## 3. Compilar
```bash
mvn package          # compila y ejecuta las pruebas; genera target/trafitrack-0.1.0.jar
chmod +x *.sh
```

## 4. Ejecutar
| Comando | Modo | Dirección |
|---|---|---|
| `./iniciar-dev.sh` | **Demostración**: micros simulados, modelo pre-entrenado | http://localhost:8080 |
| `./iniciar.sh` | **Producción**: solo GPS reales de choferes | http://localhost:8080 |
| `./iniciar-beta.sh` | Beta cerrada (solo choferes con código), hasta ~2000 micros | http://localhost:8080 |
| `./iniciar-https.sh` | HTTPS con certificado propio (para probar el GPS desde el celular) | https://localhost:8443 |

Para la exposición use `./iniciar-dev.sh`: se ve todo funcionando sin necesidad de choferes.

## 5. Instalación en Windows (sin compilar)

No hace falta Maven ni compilar: el repositorio incluye el programa ya empaquetado en `descargas/TrafiTrack-windows.zip`.

1. Instalar **Java 21** (Temurin, Windows x64, instalador `.msi`): https://adoptium.net
2. Descargar `descargas/TrafiTrack-windows.zip` desde GitHub y descomprimirlo.
3. Doble clic en `iniciar-demo.bat` (micros simulados) o en `iniciar.bat` (producción).
4. Abrir http://localhost:8080 en el navegador. Para detener, cerrar la ventana negra.

Si Windows muestra «No se encontró Java», reinstalar Java 21 y volver a abrir el archivo. Para compilar desde el código en Windows: instalar JDK 21 y Maven, y ejecutar `mvn package`.

## 6. Instalación con Docker (alternativa)
```bash
docker build -t trafitrack .
docker run -p 8080:8080 -e TRAFITRACK_ADMIN_TOKEN=mi-clave-larga trafitrack
```

## 7. Verificar la instalación

1. Abrir http://localhost:8080 → se ve el mapa de Juliaca y la etiqueta «En vivo».
2. Abrir http://localhost:8080/admin.html → pide la clave del administrador.
3. `curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8080/` → debe imprimir `200`.

## 8. Instalar la app en el celular (PWA)
Requiere que el servidor se abra por **HTTPS** (ver *Manual de configuración*, sección HTTPS).

- **Android (Chrome):** abrir la dirección → menú de tres puntos → *Instalar aplicación* / *Agregar a la pantalla principal*.
- **iPhone (Safari):** botón Compartir → *Agregar a pantalla de inicio*.

Queda un ícono «TrafiTrack» que abre la app a pantalla completa, como una app nativa.

## 9. Problemas frecuentes
| Síntoma | Causa / solución |
|---|---|
| `java: command not found` | Instalar el JDK (paso 1). |
| `release version 21 not supported` | JDK demasiado antiguo: instalar JDK 21. |
| Puerto 8080 ocupado | `PORT=9090 ./iniciar-dev.sh` |
| `target/trafitrack-0.1.0.jar` no existe | Falta ejecutar `mvn package`. |
| El GPS del celular no funciona | Hace falta HTTPS (`./iniciar-https.sh` o un túnel); el navegador bloquea el GPS en `http://` fuera de localhost. |

## Referencias

::: {custom-style="Referencia"}
Agafonkin, V. (2023). *Leaflet* (Versión 1.9.4) [Software]. https://leafletjs.com

Broadcom Inc. (2024). *Spring Boot* (Versión 3.3) [Software]. https://spring.io/projects/spring-boot

OpenStreetMap contributors. (s. f.). *OpenStreetMap*. https://www.openstreetmap.org
:::
