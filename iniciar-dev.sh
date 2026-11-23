#!/usr/bin/env bash
# Modo DESARROLLO: micros simulados, modelo pre-entrenado con historia simulada y herramientas de prueba en el panel del chofer.
# NO usar en produccion. Uso: ./iniciar-dev.sh  ->  http://localhost:8080
cd "$(dirname "$0")"
exec java -Xms64m -Xmx256m -Xss512k -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 \
  -jar target/trafitrack-0.1.0.jar --spring.profiles.active=dev "$@"
