#!/usr/bin/env bash
# Modo PRODUCCION (sin simulacion). Arranca con la JVM acotada. Uso: ./iniciar.sh  ->  http://localhost:8080
# Clave del administrador (/admin.html): export TRAFITRACK_ADMIN_TOKEN=tu-clave-larga  (si falta, se imprime una temporal)
cd "$(dirname "$0")"
exec java -Xms64m -Xmx256m -Xss512k -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 \
  -jar target/trafitrack-0.1.0.jar "$@"
