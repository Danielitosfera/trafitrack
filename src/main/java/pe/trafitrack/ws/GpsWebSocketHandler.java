package pe.trafitrack.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import pe.trafitrack.modelo.Posicion;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Hub GPS con ENVIO POR LOTES (batching).
 * Entrada del chofer: {"ruta","lat","lon"} (+ "empresa","micro","sentido" opcionales).
 * Salida: en vez de reenviar cada posicion a cada pasajero (coste = pasajeros x micros), un ScheduledExecutorService emite
 * UNA vez por segundo un unico mensaje a todos con las posiciones que cambiaron:
 * {"tipo":"lote","completo":false,"micros":[{"id","ruta","sentido","lat","lon","velocidad","estado":"activo",...}],"inactivos":["id"]}
 * Cada {@link #LOTES_POR_COMPLETO} lotes se envia el estado completo ("completo":true) y el cliente descarta los micros que
 * no aparezcan: asi un lote perdido por un cliente lento se corrige solo. Un cliente nuevo recibe primero un lote completo.
 */
public class GpsWebSocketHandler extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(GpsWebSocketHandler.class);
    static final Duration TIMEOUT_INACTIVO = Duration.ofSeconds(30);

    /** Los micros del simulador del servidor llevan este prefijo; un cliente no puede usarlo. */
    public static final String PREFIJO_SIMULADO = "SIM-";

    static final long INTERVALO_MIN_MS = 500;
    /** Periodo del lote y cada cuantos lotes se manda el estado completo (15 s). */
    static final long PERIODO_LOTE_MS = 1000;
    static final int LOTES_POR_COMPLETO = 15;      // limite por sesion: el chofer legitimo envia cada 3 s

    private record Ultima(Posicion pos, long cuandoMs, String sesion, double velocidadKmh, boolean simulado) { }

    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, WebSocketSession> sesiones = new ConcurrentHashMap<>();
    private final Map<String, Ultima> micros = new ConcurrentHashMap<>();
    private final Map<String, Long> ultimoMensaje = new ConcurrentHashMap<>();
    private final java.util.function.LongSupplier reloj;
    private volatile Observador observador;
    private final Set<String> sucios = ConcurrentHashMap.newKeySet();      // micros con posicion nueva desde el ultimo lote
    private final Set<String> retirados = ConcurrentHashMap.newKeySet();   // micros que dejaron de transmitir
    private final java.util.concurrent.atomic.AtomicLong lotes = new java.util.concurrent.atomic.AtomicLong();
    private ScheduledExecutorService reloj1s;

    // ---- Suscripcion (para escalar): cada cliente dice que quiere ver y solo recibe eso ----
    /** Maximo de micros que recibe un cliente por lote (acota CPU y ancho de banda por pasajero). */
    static final int MAX_MICROS_POR_CLIENTE = 300;
    /** Con mas micros activos que esto, un cliente SIN suscripcion no recibe nada (hay que suscribirse). Por debajo, recibe todo. */
    static final int LIMITE_SIN_FILTRO = 200;
    static final long INTERVALO_SUB_MS = 200;

    /** Celdas de la zona: la zona pedida se ajusta a una cuadricula de ~550 m, asi miles de pasajeros comparten el MISMO mensaje. */
    static final int CELDAS_POR_GRADO = 200;

    /**
     * Quiere los micros de {@code lineas} Y los de la zona (celdas sur, oeste, norte, este; zona=false: sin zona). Vacio = nada.
     * Es un record: dos pasajeros con el mismo filtro son iguales y el lote se serializa una sola vez para todos.
     */
    record Filtro(Set<String> lineas, boolean zona, int s, int w, int n, int e) {
        static final Filtro NINGUNO = new Filtro(Set.of(), false, 0, 0, 0, 0);
        static Filtro de(Set<String> lineas, double[] bbox) {
            if (bbox == null) return new Filtro(Set.copyOf(lineas), false, 0, 0, 0, 0);
            return new Filtro(Set.copyOf(lineas), true, celda(bbox[0]), celda(bbox[1]), celda(bbox[2]), celda(bbox[3]));
        }
        private static int celda(double grados) { return (int) Math.floor(grados * CELDAS_POR_GRADO); }
        boolean acepta(Ultima u) {
            Posicion p = u.pos();
            if (lineas.contains(p.ruta())) return true;
            if (!zona) return false;
            int cy = celda(p.lat()), cx = celda(p.lon());
            return cy >= s && cy <= n && cx >= w && cx <= e;
        }
    }
    private final Map<String, Filtro> filtros = new ConcurrentHashMap<>();
    private final Map<String, Long> ultimaSub = new ConcurrentHashMap<>();

    /** Quien quiera aprender de cada posicion (modelo de servicio). */
    @FunctionalInterface
    public interface Observador { void alActualizar(Posicion pos, double velocidadKmh, long ms); }

    public void setObservador(Observador o) { this.observador = o; }

    /**
     * Beta cerrada: traduce un codigo de chofer en su empresa (null = codigo invalido). Si se define, solo transmiten
     * las sesiones conectadas con ?codigo=XXXX valido; el resto (pasajeros) solo recibe.
     */
    private volatile java.util.function.Function<String, String> autenticador;
    public void setAutenticador(java.util.function.Function<String, String> a) { this.autenticador = a; }

    private static String codigoDe(WebSocketSession s) {
        java.net.URI uri = s.getUri();
        if (uri == null || uri.getQuery() == null) return null;
        for (String par : uri.getQuery().split("&")) {
            if (par.startsWith("codigo=")) return java.net.URLDecoder.decode(par.substring(7), java.nio.charset.StandardCharsets.UTF_8);
        }
        return null;
    }

    public GpsWebSocketHandler() { this(System::currentTimeMillis); }

    /** Reloj inyectable (pruebas y simulador). */
    public GpsWebSocketHandler(java.util.function.LongSupplier reloj) { this.reloj = reloj; }

    @Override
    public void afterConnectionEstablished(WebSocketSession s) {
        WebSocketSession seguro = new ConcurrentWebSocketSessionDecorator(s, 3000, 128 * 1024);
        String cod = codigoDe(s);
        if (cod != null) s.getAttributes().put("codigo", cod);
        if (!micros.isEmpty() && micros.size() <= LIMITE_SIN_FILTRO)
            enviar(seguro, new TextMessage(lote(new ArrayList<>(micros.keySet()), List.of(), true)));
        sesiones.put(s.getId(), seguro);
    }

    @Override
    protected void handleTextMessage(WebSocketSession origen, TextMessage msg) {
        if (msg.getPayload().contains("\"suscribir\"")) { suscribir(origen, msg.getPayload()); return; }
        Posicion pos;
        try {
            pos = mapper.readValue(msg.getPayload(), Posicion.class);
        } catch (IOException | IllegalArgumentException e) {
            log.debug("Mensaje GPS descartado: {}", e.getMessage());
            return;
        }
        if (pos.clave().startsWith(PREFIJO_SIMULADO)) return;                       // ids reservados al simulador
        var aut = autenticador;
        if (aut != null) {                                                           // beta cerrada: solo choferes con codigo vigente
            String empresa = aut.apply((String) origen.getAttributes().get("codigo"));   // se revalida en cada mensaje: revocar corta al instante
            if (empresa == null) { log.debug("Sesion {} sin codigo de chofer valido", origen.getId()); return; }
            pos = new Posicion(pos.ruta(), pos.lat(), pos.lon(), empresa, pos.micro(), pos.sentido());
        }
        long ahora = reloj.getAsLong();
        Long previo = ultimoMensaje.put(origen.getId(), ahora);
        if (previo != null && ahora - previo < INTERVALO_MIN_MS) return;          // flood
        Ultima actual = micros.get(pos.clave());
        if (actual != null && !actual.sesion().equals(origen.getId()) && sesiones.containsKey(actual.sesion())
                && sesiones.get(actual.sesion()).isOpen()) {
            log.warn("Sesion {} intento suplantar al micro {}", origen.getId(), pos.clave());
            return;                                                                // el micro ya lo transmite otra sesion
        }
        Ultima nueva = new Ultima(pos, ahora, origen.getId(), velocidad(actual, pos, ahora), false);
        micros.put(pos.clave(), nueva);
        filtros.putIfAbsent(origen.getId(), Filtro.NINGUNO);                        // un chofer no necesita ver a los demas
        if (observador != null) observador.alActualizar(pos, nueva.velocidadKmh(), ahora);
        retirados.remove(pos.clave());
        sucios.add(pos.clave());
    }

    /** {"tipo":"suscribir","lineas":["1","4"],"bbox":[sur,oeste,norte,este]} (ambos opcionales). Responde al instante con el estado filtrado. */
    private void suscribir(WebSocketSession origen, String json) {
        long ahora = reloj.getAsLong();
        Long previa = ultimaSub.put(origen.getId(), ahora);
        if (previa != null && ahora - previa < INTERVALO_SUB_MS) return;
        Set<String> lineas = new java.util.HashSet<>();
        double[] bbox = null;
        try {
            var n = mapper.readTree(json);
            if (n.path("lineas").isArray()) {
                for (var l : n.get("lineas")) { String id = l.asText(""); if (id.matches("[A-Za-z0-9_-]{1,32}") && lineas.size() < 20) lineas.add(id); }
            }
            if (n.path("bbox").isArray() && n.get("bbox").size() == 4) {
                double[] b = new double[4];
                for (int i = 0; i < 4; i++) { b[i] = n.get("bbox").get(i).asDouble(Double.NaN); if (!Double.isFinite(b[i])) return; }
                if (b[0] <= b[2] && b[1] <= b[3] && b[2] - b[0] <= 0.2 && b[3] - b[1] <= 0.2) bbox = b;   // ~22 km max: no vale pedir toda la ciudad
            }
        } catch (IOException | RuntimeException e) { return; }
        filtros.put(origen.getId(), Filtro.de(lineas, bbox));
        WebSocketSession s = sesiones.get(origen.getId());
        if (s != null) enviar(s, new TextMessage(loteFiltrado(filtros.get(origen.getId()), new ArrayList<>(micros.keySet()), List.of(), true)));
    }

    /** Lote con solo los micros que acepta el filtro (hasta MAX_MICROS_POR_CLIENTE). Si es completo agrega el conteo por linea. */
    private String loteFiltrado(Filtro f, List<String> ids, List<String> inactivos, boolean completo) {
        ObjectNode n = mapper.createObjectNode().put("tipo", "lote").put("completo", completo);
        ArrayNode arr = n.putArray("micros");
        int c = 0;
        for (String id : ids) {
            Ultima u = micros.get(id);
            if (u == null || !f.acepta(u)) continue;
            if (c++ >= MAX_MICROS_POR_CLIENTE) break;
            arr.add(nodo(u));
        }
        ArrayNode ina = n.putArray("inactivos");
        inactivos.forEach(ina::add);
        if (completo) {
            ObjectNode res = n.putObject("lineas");                                  // cuantos micros activos tiene cada linea (para la lista)
            Map<String, Integer> cuenta = new java.util.TreeMap<>();
            micros.values().forEach(u -> cuenta.merge(u.pos().ruta(), 1, Integer::sum));
            cuenta.forEach(res::put);
        }
        return n.toString();
    }

    /**
     * Velocidad en km/h a partir del desplazamiento entre dos reportes. Se suaviza con la lectura anterior
     * (el GPS salta) salvo que haya pasado tiempo de sobra, y se ignoran los saltos de mas de 120 km/h.
     */
    static double velocidad(Ultima previa, Posicion pos, long ahora) {
        if (previa == null || ahora <= previa.cuandoMs()) return 0;
        double dt = (ahora - previa.cuandoMs()) / 1000.0;
        double metros = pe.trafitrack.geo.GrafoVial.metros(previa.pos().lat(), previa.pos().lon(), pos.lat(), pos.lon());
        double kmh = metros / dt * 3.6;
        if (kmh > 120) return previa.velocidadKmh();            // salto de GPS o cambio brusco de ruta: no es velocidad real
        double v = dt >= 10 ? kmh : 0.5 * previa.velocidadKmh() + 0.5 * kmh;
        return Math.round(v * 10) / 10.0;
    }

    /** Cada 5 s retira los micros sin senal en los ultimos 30 s y avisa a los pasajeros. */
    @Scheduled(fixedDelay = 5000)
    public void limpiarInactivos() {
        long limite = reloj.getAsLong() - TIMEOUT_INACTIVO.toMillis();
        micros.forEach((ruta, u) -> {
            if (u.cuandoMs() < limite && micros.remove(ruta, u)) {
                sucios.remove(ruta);
                retirados.add(ruta);                                 // se avisa en el siguiente lote
            }
        });
    }

    int microsActivos() { return micros.size(); }

    /** Hay pasajeros (o choferes) conectados: si no, el simulador no gasta CPU. */
    public boolean hayClientes() { return !sesiones.isEmpty(); }

    public int clientesConectados() { return sesiones.size(); }

    /** Posicion generada por el simulador del servidor: no pasa por sesiones ni por el filtro anti-flood. */
    public void reportarSimulado(Posicion pos, double velocidadKmh) {
        Ultima u = new Ultima(pos, reloj.getAsLong(), "sim", Math.round(velocidadKmh * 10) / 10.0, true);
        micros.put(pos.clave(), u);
        if (observador != null) observador.alActualizar(pos, u.velocidadKmh(), u.cuandoMs());
        retirados.remove(pos.clave());
        sucios.add(pos.clave());
    }

    /** Claves de los micros que estan transmitiendo ahora. */
    public java.util.Set<String> clavesActivas() { return java.util.Set.copyOf(micros.keySet()); }

    private ObjectNode nodo(Ultima u) {
        Posicion p = u.pos();
        ObjectNode n = mapper.createObjectNode().put("id", p.clave()).put("ruta", p.ruta())
                .put("lat", Math.round(p.lat() * 1e6) / 1e6).put("lon", Math.round(p.lon() * 1e6) / 1e6).put("estado", "activo")
                .put("velocidad", u.velocidadKmh()).put("sentido", p.sentido() == null ? "ida" : p.sentido());
        if (u.simulado()) n.put("simulado", true);
        if (p.empresa() != null) n.put("empresa", p.empresa());
        if (p.micro() != null) n.put("micro", p.micro());
        return n;
    }

    /** Un unico JSON con las posiciones de {@code ids} y los micros retirados. */
    private String lote(List<String> ids, List<String> inactivos, boolean completo) {
        ObjectNode n = mapper.createObjectNode().put("tipo", "lote").put("completo", completo);
        ArrayNode arr = n.putArray("micros");
        for (String id : ids) { Ultima u = micros.get(id); if (u != null) arr.add(nodo(u)); }
        ArrayNode ina = n.putArray("inactivos");
        inactivos.forEach(ina::add);
        return n.toString();
    }

    /** Arranca el emisor de lotes (1 por segundo). Lo llama Spring al crear el bean. */
    public synchronized void iniciarLotes() {
        if (reloj1s != null) return;
        reloj1s = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "lotes-gps"); t.setDaemon(true); return t; });
        reloj1s.scheduleAtFixedRate(() -> {
            try { enviarLote(); } catch (RuntimeException e) { log.warn("Fallo al emitir el lote: {}", e.getMessage()); }
        }, PERIODO_LOTE_MS, PERIODO_LOTE_MS, TimeUnit.MILLISECONDS);
    }

    public synchronized void detener() { if (reloj1s != null) { reloj1s.shutdownNow(); reloj1s = null; } }

    private static List<String> vaciar(Set<String> s) {
        List<String> res = new ArrayList<>();
        for (String x : s) if (s.remove(x)) res.add(x);
        return res;
    }

    /** Emite un lote a todos los clientes: solo lo que cambio (o el estado completo cada 15 lotes). No envia nada si no hay cambios. */
    public void enviarLote() {
        boolean completo = lotes.incrementAndGet() % LOTES_POR_COMPLETO == 0;
        List<String> ids = vaciar(sucios), retirados = vaciar(this.retirados);
        if (completo) ids = new ArrayList<>(micros.keySet());
        if (!completo && ids.isEmpty() && retirados.isEmpty()) return;
        if (sesiones.isEmpty()) return;
        final List<String> cambios = ids, bajas = retirados;
        final List<String> todos = completo ? new ArrayList<>(micros.keySet()) : null;
        TextMessage[] comun = new TextMessage[1];                                // clientes sin filtro (pocos micros): un solo mensaje
        boolean pocos = micros.size() <= LIMITE_SIN_FILTRO;
        Map<Filtro, TextMessage> porFiltro = new ConcurrentHashMap<>();         // cada filtro distinto se serializa UNA vez, no una por pasajero
        sesiones.entrySet().parallelStream().forEach(en -> {                     // armado y envio repartidos en todos los nucleos
            WebSocketSession s = en.getValue();
            Filtro f = filtros.get(en.getKey());
            if (f == null) {
                if (!pocos) return;
                synchronized (comun) { if (comun[0] == null) comun[0] = new TextMessage(lote(cambios, bajas, completo)); }
                enviar(s, comun[0]);
            } else if (!Filtro.NINGUNO.equals(f)) {
                enviar(s, porFiltro.computeIfAbsent(f, k -> new TextMessage(loteFiltrado(k, completo ? todos : cambios, bajas, completo))));
            }
        });
    }

    /** Un cliente con mas de esto sin entregar es lento: se le salta el lote (el siguiente o el completo lo ponen al dia). */
    static final int BUFFER_LENTO_BYTES = 48 * 1024;

    private void enviar(WebSocketSession s, TextMessage m) {
        if (!s.isOpen()) return;
        if (s instanceof ConcurrentWebSocketSessionDecorator c && c.getBufferSize() > BUFFER_LENTO_BYTES) return;
        try { s.sendMessage(m); } catch (IOException | RuntimeException e) {
            log.debug("Fallo al enviar a {}: {}", s.getId(), e.getMessage());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession s, CloseStatus status) {
        sesiones.remove(s.getId());
        ultimoMensaje.remove(s.getId());
        filtros.remove(s.getId());
        ultimaSub.remove(s.getId());
    }
}
