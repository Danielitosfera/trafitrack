#!/usr/bin/env bash
# Beta cerrada con capacidad para ~2000 micros (la mitad de 50 empresas x 80 micros). Solo transmiten choferes con codigo.
#   export TRAFITRACK_ADMIN_TOKEN=$(openssl rand -hex 24)   # clave de /admin.html
#   ./iniciar-beta.sh
# Necesita ~1,5 GB de RAM libres y muchos sockets abiertos (ulimit -n 20000).
cd "$(dirname "$0")"
ulimit -n 20000 2>/dev/null
export TRAFITRACK_BETA_CERRADA=true
exec java -Xms128m -Xmx512m -Xss512k -XX:+UseSerialGC ${JAVA_OPTS_EXTRA} -jar target/trafitrack-0.1.0.jar
