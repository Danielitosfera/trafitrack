// Genera las 14 diapositivas de TrafiTrack (una version por curso) con pptxgenjs.
// Uso:  NODE_PATH=<carpeta con node_modules> node herramientas/diapositivas.js
// Requiere: pptxgenjs, react, react-dom, react-icons, sharp.
const path = require("path");
const React = require("react");
const { renderToStaticMarkup } = require("react-dom/server");
const sharp = require("sharp");
const pptxgen = require("pptxgenjs");
const fa = require("react-icons/fa");

const RAIZ = path.resolve(__dirname, "..");
const IMG = (f) => path.join(RAIZ, "docs", "img", f);
const NAVY = "0E0F55", ORANGE = "F5A000", INK = "1B1B3A", MUT = "5B6075", SOFT = "F3F4F8", WHITE = "FFFFFF", GREEN = "1E8E5A", RED = "C0392B";
const HEAD = "Cambria", BODY = "Calibri";

const BASE = ["Hanco Pomari, Beto Cuquin", "Taza Condori, Josue Daniel", "Yujra Ramirez, Luis Fernando", "Mamani Flores, Eberth Paulo"];
const CURSOS = {
  formulacion: { curso: "Formulación y Evaluación de Proyectos", docente: "Roel Dante Gomes Apaza", autores: BASE },
  dinamica: { curso: "Dinámica de Sistemas", docente: "Tipo Mamani Noé Wilber", autores: [...BASE, "Gonzales Yerba, Jean Piere"] },
};
const FECHA = "13 de diciembre de 2026";

async function icono(Comp, color, px = 256) {
  const svg = renderToStaticMarkup(React.createElement(Comp, { color: "#" + color, size: String(px) }));
  const buf = await sharp(Buffer.from(svg)).png().toBuffer();
  return "image/png;base64," + buf.toString("base64");
}
const circulo = async (s, Comp, x, y, d, fondo, color = WHITE) => {
  s.addShape("ellipse", { x, y, w: d, h: d, fill: { color: fondo }, line: { color: fondo }, objectName: "circulo-icono" });
  const k = d * 0.5;
  s.addImage({ data: await icono(Comp, color), x: x + (d - k) / 2, y: y + (d - k) / 2, w: k, h: k, altText: "icono" });
};
const T = (s, txt, o) => s.addText(txt, { isTextBox: true, margin: 0, fontFace: BODY, color: INK, ...o });

async function construir(clave) {
  const { curso, docente, autores } = CURSOS[clave];
  const pres = new pptxgen();
  pres.layout = "LAYOUT_16x9";           // 10 x 5.625 in
  pres.title = "TrafiTrack · Rastreo de micros en tiempo real para Juliaca";
  pres.author = autores.join("; ");
  pres.theme = { headFontFace: HEAD, bodyFontFace: BODY };

  pres.defineSlideMaster({ title: "CONTENIDO", background: { color: WHITE },
    objects: [{ placeholder: { options: { name: "title", type: "title", x: 0.6, y: 0.35, w: 8.8, h: 0.8, fontFace: HEAD, fontSize: 32, bold: true, color: NAVY, margin: 0, align: "left", valign: "middle" }, text: "" } }],
    slideNumber: { x: 9.1, y: 5.2, w: 0.5, h: 0.25, fontFace: BODY, fontSize: 10, color: MUT, align: "right" } });
  pres.defineSlideMaster({ title: "PORTADA", background: { color: WHITE } });
  pres.defineSlideMaster({ title: "CIERRE", background: { color: NAVY } });

  const nota = (s, t) => s.addNotes(t);
  const contenido = (titulo, notas) => { const s = pres.addSlide({ masterName: "CONTENIDO" }); s.addText(titulo, { placeholder: "title" }); nota(s, notas); return s; };

  // 1 · Portada (fondo claro: los logos de la UNAJ llevan fondo blanco)
  {
    const s = pres.addSlide({ masterName: "PORTADA" });
    s.addImage({ path: IMG("logo-universidad.png"), x: 0.6, y: 0.45, w: 2.9, h: 1.0, altText: "Logo Universidad Nacional de Juliaca" });
    s.addImage({ path: IMG("logo-carrera.png"), x: 8.35, y: 0.3, w: 1.05, h: 1.0, altText: "Logo Ingeniería de Software y Sistemas" });
    T(s, "TrafiTrack", { x: 0.6, y: 1.75, w: 8.8, h: 1.0, fontFace: HEAD, fontSize: 60, bold: true, color: NAVY });
    T(s, "Rastreo de micros en tiempo real para Juliaca", { x: 0.6, y: 2.75, w: 8.8, h: 0.5, fontSize: 24, color: ORANGE, bold: true });
    T(s, autores.map((a) => ({ text: a, options: { breakLine: true } })), { x: 0.6, y: 3.65, w: 4.6, h: 1.6, fontSize: 14, color: INK, valign: "top", paraSpaceAfter: 2 });
    T(s, [
      { text: "Carrera de Ingeniería de Software y Sistemas", options: { breakLine: true, bold: true } },
      { text: curso, options: { breakLine: true } },
      { text: "Docente: " + docente, options: { breakLine: true } },
      { text: FECHA },
    ], { x: 5.4, y: 3.65, w: 4.0, h: 1.6, fontSize: 14, color: MUT, valign: "top", paraSpaceAfter: 2 });
    nota(s, "Presentación del equipo y del proyecto. TrafiTrack es una aplicación web y móvil (PWA) que muestra en un mapa dónde están los micros de Juliaca.");
  }

  // 2 · Problema
  {
    const s = contenido("La pregunta de todo pasajero", "En Juliaca no hay un lugar donde ver dónde está el micro ni cuánto tardará. Nuestro objetivo es mostrarlo en un mapa, en vivo, desde el navegador o el celular.");
    T(s, "¿Dónde está mi micro?", { x: 0.6, y: 1.5, w: 5.2, h: 1.6, fontFace: HEAD, fontSize: 44, bold: true, color: NAVY, valign: "top" });
    T(s, "Hoy no hay forma de saberlo ni de calcular cuánto tardará en llegar.", { x: 0.6, y: 3.3, w: 4.8, h: 1.0, fontSize: 18, color: MUT, valign: "top" });
    s.addShape("roundRect", { x: 6.1, y: 1.5, w: 3.3, h: 3.2, fill: { color: SOFT }, line: { color: SOFT }, rectRadius: 0.12, objectName: "panel-objetivo" });
    T(s, "Objetivo", { x: 6.4, y: 1.7, w: 2.7, h: 0.4, fontSize: 14, bold: true, color: ORANGE });
    T(s, "Ver los micros en vivo, con tiempo estimado de llegada y avisos de tráfico.", { x: 6.4, y: 2.15, w: 2.7, h: 1.6, fontSize: 18, bold: true, color: NAVY, valign: "top" });
    T(s, "Web + móvil · GitHub · Linux", { x: 6.4, y: 4.1, w: 2.7, h: 0.4, fontSize: 12, color: MUT });
  }

  // 3 · Tres pantallas
  {
    const s = contenido("Tres pantallas, un solo sistema", "Un solo programa Java sirve las tres pantallas y el canal en vivo por WebSocket.");
    const cols = [[fa.FaUser, "Pasajero", "Ve los micros en vivo y el tiempo de llegada", NAVY], [fa.FaBus, "Chofer", "Transmite su GPS desde el celular", GREEN], [fa.FaUserShield, "Administrador", "Crea rutas y controla el servicio", ORANGE]];
    for (let i = 0; i < 3; i++) {
      const [ic, t, d, col] = cols[i], x = 0.6 + i * 3.0;
      await circulo(s, ic, x, 1.7, 0.95, col);
      T(s, t, { x, y: 2.9, w: 2.6, h: 0.45, fontFace: HEAD, fontSize: 22, bold: true, color: NAVY });
      T(s, d, { x, y: 3.4, w: 2.6, h: 0.9, fontSize: 15, color: MUT, valign: "top" });
    }
  }

  // 4 · Arquitectura
  {
    const s = contenido("Arquitectura", "La posición del chofer viaja por WebSocket al servidor. El servidor reparte a cada pasajero solo los micros de su línea o de la zona que está mirando.");
    const nodos = [[fa.FaMobileAlt, "Celular del chofer", "GPS + navegador", GREEN, 0.6], [fa.FaServer, "Servidor TrafiTrack", "Spring Boot · WebSocket · modelo", NAVY, 3.65], [fa.FaUsers, "Pasajeros", "Web y app instalada", ORANGE, 6.7]];
    for (const [ic, t, d, col, x] of nodos) {
      s.addShape("roundRect", { x, y: 1.8, w: 2.7, h: 2.4, fill: { color: SOFT }, line: { color: SOFT }, rectRadius: 0.12, objectName: "nodo" });
      await circulo(s, ic, x + 0.9, 2.0, 0.9, col);
      T(s, t, { x: x + 0.1, y: 3.1, w: 2.5, h: 0.4, fontSize: 16, bold: true, color: NAVY, align: "center" });
      T(s, d, { x: x + 0.1, y: 3.5, w: 2.5, h: 0.5, fontSize: 12, color: MUT, align: "center", valign: "top" });
    }
    for (const x of [3.35, 6.4]) s.addImage({ data: await icono(fa.FaArrowRight, MUT), x, y: 2.85, w: 0.3, h: 0.3, altText: "flecha" });
    T(s, "Cada pasajero recibe solo los micros de su línea o de su zona", { x: 0.6, y: 4.6, w: 8.8, h: 0.4, fontSize: 15, color: MUT, align: "center" });
  }

  // 5 · Tecnologías
  {
    const s = contenido("Tecnologías", "Todo es software libre. El mapa no usa teselas de terceros: se dibuja con las calles de OpenStreetMap en un canvas de Leaflet.");
    const it = [[fa.FaCoffee, "Java 21 · Spring Boot 3.3"], [fa.FaMapMarkedAlt, "Leaflet 1.9.4"], [fa.FaGlobeAmericas, "OpenStreetMap"], [fa.FaMobileAlt, "PWA instalable"], [fa.FaBrain, "Aprendizaje en línea"], [fa.FaLinux, "Linux · Docker · Maven"]];
    for (let i = 0; i < 6; i++) {
      const x = 0.6 + (i % 3) * 3.0, y = 1.6 + Math.floor(i / 3) * 1.7;
      await circulo(s, it[i][0], x, y, 0.8, i % 2 ? ORANGE : NAVY);
      T(s, it[i][1], { x: x + 0.95, y, w: 1.9, h: 0.8, fontSize: 16, bold: true, color: NAVY, valign: "middle" });
    }
  }

  // 6 · Instalación
  {
    const s = contenido("Instalación", "Linux: cuatro pasos. En Windows no hace falta compilar: se instala Java 21 y se abre el zip precompilado. El detalle está en el manual de instalación.");
    const pasos = [["Instalar requisitos", "sudo apt install openjdk-21-jdk maven git"], ["Clonar el código", "git clone https://github.com/Danielitosfera/trafitrack"], ["Compilar y probar", "mvn package"], ["Ejecutar la demo", "./iniciar-dev.sh   →   http://localhost:8080"]];
    pasos.forEach(([t, c], i) => {
      const y = 1.3 + i * 0.8;
      s.addShape("ellipse", { x: 0.6, y, w: 0.6, h: 0.6, fill: { color: NAVY }, line: { color: NAVY }, objectName: "numero" });
      T(s, String(i + 1), { x: 0.6, y, w: 0.6, h: 0.6, fontSize: 20, bold: true, color: WHITE, align: "center", valign: "middle" });
      T(s, t, { x: 1.45, y, w: 2.6, h: 0.6, fontSize: 17, bold: true, color: NAVY, valign: "middle" });
      s.addShape("roundRect", { x: 4.1, y, w: 5.3, h: 0.6, fill: { color: INK }, line: { color: INK }, rectRadius: 0.08, objectName: "comando" });
      T(s, c, { x: 4.25, y, w: 5.0, h: 0.6, fontFace: "Courier New", fontSize: 11, color: "FFD27A", valign: "middle" });
    });
  }

  { const s = pres.slides[pres.slides.length - 1];
    s.addShape("roundRect", { x: 0.6, y: 4.75, w: 8.8, h: 0.5, fill: { color: SOFT }, line: { color: SOFT }, rectRadius: 0.08, objectName: "nota-windows" });
    T(s, "Windows (sin compilar): instalar Java 21 + descomprimir TrafiTrack-windows.zip + doble clic en iniciar-demo.bat", { x: 0.8, y: 4.75, w: 8.4, h: 0.5, fontSize: 13, bold: true, color: NAVY, valign: "middle" }); }

  // 7 · Configuración
  {
    const s = contenido("Configuración", "Las variables de entorno controlan la clave del administrador, los orígenes permitidos y la carpeta de datos. Hay tres modos de ejecución.");
    const h = (t) => ({ text: t, options: { bold: true, color: WHITE, fill: { color: NAVY }, fontFace: BODY, fontSize: 13 } });
    const c = (t, f) => ({ text: t, options: { fontFace: f || BODY, fontSize: 12, color: INK } });
    s.addTable([[h("Variable"), h("Para qué sirve")],
      [c("TRAFITRACK_ADMIN_TOKEN", "Courier New"), c("Clave del panel de administración")],
      [c("TRAFITRACK_WS_ORIGENES", "Courier New"), c("Orígenes web permitidos")],
      [c("TRAFITRACK_DATOS_DIR", "Courier New"), c("Carpeta de rutas y códigos")],
      [c("TRAFITRACK_BETA_CERRADA", "Courier New"), c("Solo choferes con código")]],
      { x: 0.6, y: 1.5, w: 5.4, colW: [2.5, 2.9], rowH: 0.42, border: { type: "solid", pt: 0.5, color: "D5D8E3" }, valign: "middle", objectName: "tabla-variables" });
    const modos = [["Desarrollo", "micros simulados", GREEN], ["Producción", "solo GPS real", NAVY], ["Beta cerrada", "hasta ~2000 micros", ORANGE]];
    modos.forEach(([t, d, col], i) => {
      const y = 1.5 + i * 0.85;
      s.addShape("roundRect", { x: 6.4, y, w: 3.0, h: 0.7, fill: { color: col }, line: { color: col }, rectRadius: 0.1, objectName: "modo" });
      T(s, [{ text: t, options: { bold: true, fontSize: 15, breakLine: true } }, { text: d, options: { fontSize: 12 } }], { x: 6.6, y, w: 2.7, h: 0.7, color: WHITE, valign: "middle" });
    });
    T(s, "El GPS del celular y la instalación como app exigen HTTPS.", { x: 0.6, y: 4.3, w: 8.8, h: 0.4, fontSize: 15, color: MUT });
  }

  // 8 · Pasajero (captura grande)
  {
    const s = contenido("Uso · Pasajero", "El pasajero abre la web, elige una línea y ve los micros con su velocidad. Si da su ubicación, aparece el micro más cercano con distancia y minutos.");
    s.addImage({ path: IMG("pasajero.png"), x: 3.3, y: 1.3, w: 6.1, h: 3.62, altText: "Pantalla del pasajero con micros en el mapa de Juliaca", shadow: { type: "outer", color: "000000", opacity: 0.25, blur: 8, offset: 3, angle: 90 } });
    const l = ["Micros en vivo con su velocidad", "Micro más cercano a ti", "Tiempo de llegada y avisos de tráfico"];
    T(s, l.map((t, i) => ({ text: t, options: { breakLine: i < l.length - 1, bullet: true } })), { x: 0.6, y: 1.5, w: 2.5, h: 3, fontSize: 15, color: INK, valign: "top", paraSpaceAfter: 12 });
  }

  // 9 · Chofer
  {
    const s = contenido("Uso · Chofer", "El chofer ingresa su código, elige empresa, micro y ruta, prueba su ubicación y pulsa iniciar transmisión.");
    s.addImage({ path: IMG("chofer.png"), x: 0.9, y: 1.25, w: 1.75, h: 3.65, altText: "Pantalla del chofer en el celular", shadow: { type: "outer", color: "000000", opacity: 0.25, blur: 8, offset: 3, angle: 90 } });
    const pasos = ["Ingresa el código de la administración", "Elige empresa, micro y ruta", "Prueba tu ubicación (GPS)", "Pulsa INICIAR TRANSMISIÓN"];
    pasos.forEach((t, i) => {
      const y = 1.5 + i * 0.85;
      s.addShape("ellipse", { x: 3.6, y, w: 0.55, h: 0.55, fill: { color: GREEN }, line: { color: GREEN }, objectName: "numero" });
      T(s, String(i + 1), { x: 3.6, y, w: 0.55, h: 0.55, fontSize: 16, bold: true, color: WHITE, align: "center", valign: "middle" });
      T(s, t, { x: 4.4, y, w: 5.0, h: 0.55, fontSize: 18, color: INK, valign: "middle" });
    });
  }

  // 10 · Administrador
  {
    const s = contenido("Uso · Administrador", "El panel se protege con clave. Desde aquí se ve el estado del servicio, se emiten códigos de chofer y se crean rutas.");
    s.addImage({ path: IMG("admin.png"), x: 0.6, y: 1.3, w: 5.7, h: 3.63, altText: "Panel de administración", shadow: { type: "outer", color: "000000", opacity: 0.25, blur: 8, offset: 3, angle: 90 } });
    const l = ["Estado: clientes, micros, memoria", "Avisos de congestión", "Códigos de chofer", "Crear rutas origen → destino"];
    T(s, l.map((t, i) => ({ text: t, options: { breakLine: i < l.length - 1, bullet: true } })), { x: 6.7, y: 1.5, w: 2.7, h: 3.2, fontSize: 15, color: INK, valign: "top", paraSpaceAfter: 12 });
  }

  // 11 · Modelo
  {
    const s = contenido("El sistema aprende", "El modelo es estadístico y en línea: aprende de cada posición reportada. Con pocas lecturas usa 25 km/h; la congestión se declara cuando la velocidad cae por debajo del 45 por ciento de lo normal.");
    const st = [["45 %", "de la velocidad normal: umbral para avisar de congestión", RED], ["5", "franjas horarias con su propia velocidad comercial", NAVY], ["25 km/h", "velocidad inicial hasta tener 40 lecturas", ORANGE]];
    st.forEach(([n, d, col], i) => {
      const x = 0.6 + i * 3.0;
      T(s, n, { x, y: 1.7, w: 2.7, h: 1.1, fontFace: HEAD, fontSize: 44, bold: true, color: col });
      T(s, d, { x, y: 2.9, w: 2.6, h: 1.2, fontSize: 15, color: MUT, valign: "top" });
    });
    T(s, "Aprendizaje estadístico en línea: sin datos externos ni librerías pesadas.", { x: 0.6, y: 4.5, w: 8.8, h: 0.4, fontSize: 14, color: MUT });
  }

  // 12 · PWA y carga
  {
    const s = contenido("Móvil y capacidad medida", "La PWA se instala desde el navegador. En la prueba de carga, 2000 micros y 8000 pasajeros fueron estables en una sola máquina; con 16000 se conecta pero se degrada. No se probó en redes móviles.");
    const st = [["2000", "micros activos"], ["8000", "pasajeros estables"], ["2,4 s", "latencia p95"], ["4 GB", "de RAM"]];
    st.forEach(([n, d], i) => {
      const x = 0.6 + i * 2.25;
      T(s, n, { x, y: 1.5, w: 2.1, h: 1.0, fontFace: HEAD, fontSize: 44, bold: true, color: NAVY });
      T(s, d, { x, y: 2.5, w: 2.1, h: 0.4, fontSize: 14, color: MUT });
    });
    s.addShape("roundRect", { x: 0.6, y: 3.4, w: 8.8, h: 1.2, fill: { color: SOFT }, line: { color: SOFT }, rectRadius: 0.12, objectName: "panel-pwa" });
    await circulo(s, fa.FaMobileAlt, 0.85, 3.65, 0.7, ORANGE);
    T(s, "App instalable: Android → «Instalar aplicación» · iPhone → «Agregar a pantalla de inicio»", { x: 1.8, y: 3.4, w: 7.4, h: 1.2, fontSize: 16, bold: true, color: NAVY, valign: "middle" });
  }

  // 13 · Limitaciones
  {
    const s = contenido("Lo que falta", "Somos honestos con los límites: las rutas son de ejemplo, falta privacidad y consentimiento, y no se probó en redes móviles ni en un hosting real.");
    const it = [[fa.FaRoute, "Rutas reales con choferes"], [fa.FaIdBadge, "Un código por chofer"], [fa.FaUserShield, "Aviso de privacidad y consentimiento"], [fa.FaCloud, "Despliegue público"], [fa.FaSignal, "Pruebas en redes móviles"], [fa.FaSave, "Guardar lo aprendido"]];
    for (let i = 0; i < 6; i++) {
      const x = 0.6 + (i % 3) * 3.0, y = 1.6 + Math.floor(i / 3) * 1.6;
      await circulo(s, it[i][0], x, y, 0.7, i % 2 ? NAVY : ORANGE);
      T(s, it[i][1], { x: x + 0.85, y, w: 1.95, h: 0.7, fontSize: 15, bold: true, color: INK, valign: "middle" });
    }
  }

  // 14 · Cierre
  {
    const s = pres.addSlide({ masterName: "CIERRE" });
    nota(s, "Cumplimos lo pedido: aplicativo web y móvil funcional, código en GitHub, ejecución en Linux y tres manuales. Gracias.");
    T(s, "Conclusiones", { x: 0.6, y: 0.5, w: 8.8, h: 0.7, fontFace: HEAD, fontSize: 36, bold: true, color: WHITE });
    const c = ["Aplicativo web y móvil (PWA) funcionando en Linux", "Código en GitHub y tres manuales", "Demo completa sin choferes: modo desarrollo"];
    T(s, c.map((t, i) => ({ text: t, options: { breakLine: i < c.length - 1, bullet: true } })), { x: 0.6, y: 1.5, w: 8.8, h: 1.8, fontSize: 20, color: WHITE, valign: "top", paraSpaceAfter: 10 });
    T(s, [
      { text: "Referencias", options: { bold: true, color: ORANGE, breakLine: true } },
      { text: "Agafonkin, V. (2023). Leaflet (Versión 1.9.4) [Software]. https://leafletjs.com", options: { breakLine: true } },
      { text: "Broadcom Inc. (2024). Spring Boot (Versión 3.3) [Software]. https://spring.io/projects/spring-boot", options: { breakLine: true } },
      { text: "OpenStreetMap contributors. (s. f.). OpenStreetMap. https://www.openstreetmap.org" },
    ], { x: 0.6, y: 3.7, w: 8.8, h: 1.5, fontSize: 11, color: "C9CCE6", valign: "top", paraSpaceAfter: 2 });
  }

  const salida = path.join(RAIZ, "docs", clave, "Diapositivas_TrafiTrack.pptx");
  await pres.writeFile({ fileName: salida });
  console.log("OK", clave, salida);
}

(async () => { for (const k of Object.keys(CURSOS)) await construir(k); })();
