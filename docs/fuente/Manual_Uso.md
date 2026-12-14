# Manual de uso — TrafiTrack

TrafiTrack tiene tres pantallas. Para la demostración arranque con `./iniciar-dev.sh` y abra http://localhost:8080.

## 1. Pasajero (`/`)

La Figura 1 muestra la pantalla principal con los micros simulados de Juliaca.

![Pantalla del pasajero: mapa con micros en vivo, velocidad y micro más cercano](../img/pasajero.png){width=95%}


1. Al abrir se ve el mapa oscuro de Juliaca con los micros como puntos en movimiento. El indicador **En vivo** confirma la conexión.
2. **Elegir una línea:** abrir la lista de líneas y tocar una; se resalta su recorrido, sus paraderos y solo sus micros.
3. **Ver tiempos:** al tocar un micro o paradero se muestra el tiempo estimado de llegada (ETA), calculado con la velocidad real aprendida de esa línea y franja horaria.
4. **Mi ubicación:** permitir el GPS cuando el navegador lo pida. Se muestra el **micro más cercano**, con distancia y minutos. Si no hay GPS: *Fijar en el mapa* (arrastrable) o *Ubicación aproximada por internet*.
5. **Avisos de tráfico:** cuando el modelo detecta congestión aparece un aviso («Tráfico muy lento entre A y B»).
6. Si el mapa está lejos y no hay línea elegida: «Acerca el mapa o elige una línea».

## 2. Chofer (`/chofer.html`)

![Pantalla del chofer en el celular](../img/chofer.png){width=32%}

Se usa desde el celular (con HTTPS para el GPS).

1. Ingresar el **código** entregado por la administración (en beta cerrada).
2. Elegir **empresa**, **micro** y **ruta** (se puede buscar por calle o lugar) y el **sentido**.
3. Pulsar **Probar mi ubicación** para comprobar el GPS antes de salir.
4. Pulsar **INICIAR TRANSMISIÓN**. Mientras esté activo, los pasajeros ven el micro en vivo. Un minimapa muestra la posición propia.
5. En modo desarrollo hay además *Simulación* y *Manual* para demostrar sin salir a la calle.
6. Para terminar, detener la transmisión.

## 3. Administrador (`/admin.html`)

![Panel de administración: estado del servicio, avisos, códigos y rutas](../img/admin.png){width=90%}


1. Ingresar la clave (`TRAFITRACK_ADMIN_TOKEN`).
2. **Estado del servicio:** clientes conectados, micros activos, memoria.
3. **Avisos activos:** congestiones detectadas por el modelo. En desarrollo, *Provocar incidente en esa línea* sirve para demostrarlo.
4. **Códigos de chofer:** escribir la empresa → *Emitir código*; se pueden revocar.
5. **Crear una ruta:** escribir origen y destino (autocompletado) → *Generar ruta*. El sistema la traza por las calles (300 m – 15 km, máx. 20 rutas).
6. **Rutas propias:** listar y borrar las creadas.
7. **Modelo de aprendizaje:** velocidad comercial por línea y franja horaria.

## Qué ve cada persona

El pasajero solo conoce la dirección principal (`/`): esa pantalla no tiene enlaces al chofer ni al administrador. La pantalla del chofer pide un código en beta cerrada y la del administrador pide la clave, por lo que no se abren por accidente. En producción tampoco aparece ningún elemento de simulación. En la **demostración** (`iniciar-dev.sh` o `iniciar-demo.bat`) sí se ve la etiqueta «DEV · SIMULACIÓN» y los micros simulados. Para exponer, abra el pasajero, el chofer y el administrador en ventanas separadas y muestre primero la vista del pasajero.

## 4. Instalar como app en el celular
Abrir la dirección HTTPS en Chrome (Android) → menú de tres puntos → *Instalar aplicación*; en iPhone, Safari → Compartir → *Agregar a pantalla de inicio*. Se abre a pantalla completa con el ícono de TrafiTrack.

## 5. Guion sugerido para la exposición (5 min)

1. `./iniciar-dev.sh` y mostrar `/` en la PC (micros moviéndose, ETA, aviso de tráfico).
2. Mostrar `/admin.html`: estado, crear una ruta nueva, provocar un incidente y ver el aviso en el pasajero.
3. Abrir la dirección HTTPS en el celular, instalarla como app y mostrar `/chofer.html` transmitiendo el GPS real.

## Referencias

::: {custom-style="Referencia"}
Agafonkin, V. (2023). *Leaflet* (Versión 1.9.4) [Software]. https://leafletjs.com

Broadcom Inc. (2024). *Spring Boot* (Versión 3.3) [Software]. https://spring.io/projects/spring-boot

OpenStreetMap contributors. (s. f.). *OpenStreetMap*. https://www.openstreetmap.org
:::
