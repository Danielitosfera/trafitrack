@echo off
rem Arranca TrafiTrack con la JVM acotada. Luego abre http://localhost:8080
cd /d "%~dp0"
java -Xms48m -Xmx160m -Xss512k -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -jar target\trafitrack-0.1.0.jar %*
