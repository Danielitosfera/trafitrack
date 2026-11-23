#!/usr/bin/env bash
# TrafiTrack por HTTPS (certificado propio). El GPS del celular SOLO funciona con HTTPS.
# Uso: ./iniciar-https.sh  ->  desde el celular (misma Wi-Fi) abre https://IP-DE-ESTA-PC:8443 y acepta el aviso del certificado.
cd "$(dirname "$0")"
KS=trafitrack.p12
if [ ! -f "$KS" ]; then
  SAN="dns:localhost,ip:127.0.0.1"
  for ip in $(hostname -I 2>/dev/null); do SAN="$SAN,ip:$ip"; done
  keytool -genkeypair -alias trafitrack -keyalg RSA -keysize 2048 -storetype PKCS12 -keystore "$KS" \
    -storepass trafitrack -validity 825 -dname "CN=TrafiTrack" -ext "SAN=$SAN" >/dev/null 2>&1 || { echo "No se pudo crear el certificado (¿hay keytool/JDK?)"; exit 1; }
fi
echo "Direcciones:  https://localhost:8443   $(for ip in $(hostname -I 2>/dev/null); do printf 'https://%s:8443   ' "$ip"; done)"
exec java -Xms64m -Xmx256m -Xss512k -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 \
  -jar target/trafitrack-0.1.0.jar --server.port=8443 --server.ssl.key-store="$KS" \
  --server.ssl.key-store-password=trafitrack --server.ssl.key-store-type=PKCS12 "$@"
