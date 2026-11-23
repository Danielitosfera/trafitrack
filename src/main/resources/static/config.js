// Configuracion del despliegue. Vacio = el WebSocket va al mismo servidor que sirve la pagina (Java solo, o ./iniciar.sh).
// Con la web en Netlify (hosting estatico, SIN WebSocket), pon aqui el servidor Java, por ejemplo:
//   window.TT_WS_BASE = 'wss://trafitrack.midominio.com';
// Y en el servidor Java permite ese origen:  TRAFITRACK_WS_ORIGENES=https://mi-sitio.netlify.app
window.TT_WS_BASE = '';
