// Datos compartidos por chofer.html e index.html.
// Las LINEAS se generan en el servidor desde los puntos de interes (GET /api/lineas).
// Las EMPRESAS y sus micros son EJEMPLOS: cambialos por los reales.
const EMPRESAS = [
  { id: 'E1', nombre: 'Transportes Ejemplo 1', micros: [
      { id: 'E1-01', nombre: 'Micro 01', placa: 'AAA-101' },
      { id: 'E1-02', nombre: 'Micro 02', placa: 'AAA-102' },
      { id: 'E1-03', nombre: 'Micro 03', placa: 'AAA-103' } ] },
  { id: 'E2', nombre: 'Transportes Ejemplo 2', micros: [
      { id: 'E2-01', nombre: 'Micro 01', placa: 'BBB-201' },
      { id: 'E2-02', nombre: 'Micro 02', placa: 'BBB-202' } ] },
  { id: 'E3', nombre: 'Transportes Ejemplo 3', micros: [
      { id: 'E3-01', nombre: 'Micro 01', placa: 'CCC-301' } ] }
];
const LINEAS = {};                                   // id -> {id, nombre, distanciaM, paradas, trazado}
const lineasListas = fetch('/api/lineas').then(r => r.json())
  .then(ls => ls.forEach(l => LINEAS[l.id] = l)).catch(e => console.error('No se cargaron las lineas', e));

// Vuelve a pedir las lineas (un chofer pudo crear una nueva).
const recargarLineas = () => fetch('/api/lineas').then(r => r.json()).then(ls => ls.forEach(l => LINEAS[l.id] = l));
const nombreRuta = id => LINEAS[id] ? `Ruta ${id}: ${LINEAS[id].nombre}` : `Ruta ${id}`;
const nombreEmpresa = id => id === 'SIM' ? 'Simulación' : (EMPRESAS.find(e => e.id === id) || {}).nombre || id;
// Todo texto que venga de la red y se pinte como HTML debe pasar por aqui.
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

// ---------- Colores y nombres de linea/sentido (compartidos por pasajero y chofer) ----------
const COLORES = ['#e11d48', '#059669', '#2563eb', '#d97706', '#7c3aed', '#0891b2', '#db2777', '#65a30d'];   // legibles con texto blanco
const COLOR_SIN_LINEA = '#64748b';
// Cada linea tiene siempre el mismo color, en el mapa, en la lista y en el panel del chofer.
const colorLinea = id => {
  const k = Object.keys(LINEAS).indexOf(String(id));
  return k < 0 ? COLOR_SIN_LINEA : COLORES[k % COLORES.length];
};
const extremos = l => [l.paradas[0].nombre, l.paradas[l.paradas.length - 1].nombre];
// ida = A -> B, vuelta = B -> A (mismas calles, orden de paradas invertido)
const textoSentido = (l, s) => { const [a, b] = extremos(l); return s === 'vuelta' ? `${b} → ${a}` : `${a} → ${b}`; };
const paradasSentido = (l, s) => s === 'vuelta' ? [...l.paradas].reverse() : l.paradas;
const trazadoSentido = (l, s) => s === 'vuelta' ? [...l.trazado].reverse() : l.trazado;
const etiquetaSentido = s => s === 'vuelta' ? 'Vuelta' : 'Ida';
const sinTildes = s => String(s ?? '').normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();

// ---------- Mapa base PROPIO: las calles de Juliaca (GeoJSON de /api/rutas) pintadas en canvas sobre fondo oscuro ----------
// Sin teselas de terceros: no hay claves de API, ni limites de uso, ni marcas de agua. Datos de OpenStreetMap (hay que citarlo).
const FONDO_MAPA = '#0b1220';
const ATRIBUCION_CALLES = 'Calles &copy; OpenStreetMap contributors';
const VIAS_PRINCIPALES = new Set(['trunk', 'primary', 'secondary']);
const VIAS_BARRIO = new Set(['residential', 'tertiary']);

/** Estilo de cada calle segun sus propiedades del GeoJSON. */
function estiloCalle(feature) {
  const p = feature.properties || {};
  if (p.waterway || p.natural === 'water') return { color: '#38bdf8', weight: 3, opacity: 0.9, fill: false };
  if (VIAS_PRINCIPALES.has(p.highway)) return { color: p.highway === 'secondary' ? '#f59e0b' : '#ffb020', weight: 4, opacity: 1, fill: false };
  if (VIAS_BARRIO.has(p.highway)) return { color: p.highway === 'tertiary' ? '#aab4c5' : '#8693a8', weight: 2, opacity: 0.9, fill: false };
  return { color: '#4a5568', weight: 1, opacity: 0.8, fill: false };            // servicio, senderos, caminos...
}

/**
 * Dibuja las calles en el mapa y devuelve (promesa) los limites de la ciudad de Juliaca para encuadrar.
 * Optimizado: un solo renderizador canvas, smoothFactor 1.5, sin interaccion (no calcula clics) y por zoom solo se pintan
 * las calles que se distinguen: vias principales siempre, de barrio desde el zoom 12 y el resto desde el 15.
 */
async function cargarCalles(mapa) {
  const geo = await (await fetch('/api/rutas')).json();
  const canvas = L.canvas({ padding: 0.4 });
  const clase = f => {
    const p = f.properties || {};
    return p.waterway || p.natural === 'water' ? 'agua' : VIAS_PRINCIPALES.has(p.highway) ? 'principal' : VIAS_BARRIO.has(p.highway) ? 'barrio' : 'menor';
  };
  const grupos = { agua: [], menor: [], barrio: [], principal: [] };
  geo.features.forEach(f => grupos[clase(f)].push(f));
  const capa = (feats, estilo) => L.geoJSON({ type: 'FeatureCollection', features: feats },
    { renderer: canvas, smoothFactor: 1.5, interactive: false, style: estilo });
  const capas = {
    agua: capa(grupos.agua, estiloCalle),
    menor: capa(grupos.menor, estiloCalle),
    barrio: capa(grupos.barrio, estiloCalle),
    brillo: capa(grupos.principal, () => ({ color: '#ffb020', weight: 11, opacity: 0.13, fill: false })),   // resplandor bajo las vias principales
    principal: capa(grupos.principal, estiloCalle)
  };
  const minZoom = { agua: 0, menor: 15, barrio: 12, brillo: 0, principal: 0 };
  const orden = ['agua', 'menor', 'barrio', 'brillo', 'principal'];             // lo ultimo queda encima
  const ajustar = () => {
    const z = mapa.getZoom();
    orden.forEach(k => { const debe = z >= minZoom[k]; if (debe && !mapa.hasLayer(capas[k])) capas[k].addTo(mapa); else if (!debe && mapa.hasLayer(capas[k])) mapa.removeLayer(capas[k]); });
    orden.forEach(k => { if (mapa.hasLayer(capas[k]) && capas[k].bringToFront) capas[k].bringToFront(); });   // respeta el orden de dibujo
  };
  mapa.on('zoomend', ajustar);
  ajustar();
  mapa.attributionControl.addAttribution(ATRIBUCION_CALLES);
  // Limites de la CIUDAD: el GeoJSON trae carreteras largas hacia otras ciudades que alejarian demasiado el mapa. Se usa la zona
  // densa de calles de barrio (percentiles 2-98 de sus coordenadas) para encuadrar Juliaca.
  const base = grupos.barrio.length ? grupos.barrio : geo.features;
  const lats = [], lons = [];
  base.forEach(f => { const c = f.geometry.type === 'Polygon' ? f.geometry.coordinates[0][0] : f.geometry.coordinates[0]; lons.push(c[0]); lats.push(c[1]); });
  const pct = (v, q) => { v.sort((x, y) => x - y); return v[Math.min(v.length - 1, Math.max(0, Math.round(q * (v.length - 1))))]; };
  return L.latLngBounds([pct(lats, 0.02), pct(lons, 0.02)], [pct(lats, 0.98), pct(lons, 0.98)]);
}
const LOGO_SVG = '<svg viewBox="0 0 32 32" width="22" height="22" aria-hidden="true"><rect x="5" y="4" width="22" height="19" rx="5" fill="#fff"/><rect x="8" y="8" width="16" height="7" rx="1.5" fill="#2563eb"/><circle cx="10.5" cy="19" r="1.8" fill="#2563eb"/><circle cx="21.5" cy="19" r="1.8" fill="#2563eb"/><rect x="8" y="24" width="4" height="4" rx="1" fill="#fff"/><rect x="20" y="24" width="4" height="4" rx="1" fill="#fff"/></svg>';

// Explicacion de un error de geolocalizacion (el navegador solo da un codigo).
const mensajeErrorGps = e => e.code === 1 ? 'Permiso de ubicación bloqueado: actívalo en el candado del navegador y vuelve a intentar.'
  : e.code === 2 ? 'El navegador no pudo obtener la ubicación (en PC suele fallar sin GPS ni Wi-Fi, y Brave la bloquea).'
  : 'Se agotó el tiempo buscando la señal GPS. Reintenta al aire libre.';
const AVISO_HTTPS = 'La ubicación exige HTTPS o localhost. Desde el celular abre https://IP-DE-LA-PC:8443 (arranca con ./iniciar-https.sh).';
const JULIACA = [-15.49, -70.133];
