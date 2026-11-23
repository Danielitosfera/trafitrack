package pe.trafitrack.ml;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import pe.trafitrack.geo.MapaService;
import pe.trafitrack.geo.Recorrido;
import pe.trafitrack.modelo.Linea;
import pe.trafitrack.modelo.Posicion;
import pe.trafitrack.ws.GpsWebSocketHandler;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Aprendizaje en linea (estadistico, sin datos externos) a partir de cada posicion que reporta un micro,
 * real o simulado. Aprende:
 * <ul>
 *   <li><b>Velocidad comercial</b> por linea y franja horaria (incluye paradas): da el ETA al pasajero, que
 *       mejora solo con mas datos en vez de usar una velocidad fija.</li>
 *   <li><b>Velocidad en via</b> por linea, sentido, tramo (entre dos paradas) y franja: una linea base lenta
 *       y una lectura rapida. Si la rapida cae por debajo del 45 % de la base se declara una
 *       <b>congestion</b> (deteccion de anomalias) y se avisa a los pasajeros; se retira cuando se recupera.
 *       Mientras hay congestion no se aprende de ella (no contamina la base).</li>
 * </ul>
 */
@Component
public class ModeloServicio {
    public static final int MIN_LECTURAS = 40;
    static final double ALFA_RAPIDA = 0.35, UMBRAL_CONGESTION = 0.45, UMBRAL_RECUPERA = 0.75;
    static final long EXPIRA_EVENTO_MS = 10 * 60_000L;
    static final ZoneId LIMA = ZoneId.of("America/Lima");

    public static final class Evento {
        public final String id, tipo, linea, sentido, descripcion;
        public final long desdeMs;
        volatile long ultimaMs;
        Evento(String id, String tipo, String linea, String sentido, String descripcion, long ms) {
            this.id = id; this.tipo = tipo; this.linea = linea; this.sentido = sentido; this.descripcion = descripcion; this.desdeMs = ms; this.ultimaMs = ms;
        }
    }

    private static final class Aprendiz { int n; double media, rapida; }

    private final Supplier<List<Linea>> lineas;
    private final LongSupplier reloj;
    private final Map<String, Object[]> recorridos = new HashMap<>();          // idLinea -> {Linea, Recorrido[2]}
    private final Map<String, Aprendiz> via = new HashMap<>();                 // linea|sentido|tramo|franja
    private final Map<String, double[]> comercial = new HashMap<>();           // linea|franja -> {n, media}
    private final Map<String, Evento> eventos = new LinkedHashMap<>();         // linea|sentido|tramo
    private long lecturas;

    @Autowired
    public ModeloServicio(MapaService mapa, GpsWebSocketHandler gps) {
        this(mapa::lineas, System::currentTimeMillis);
        this.gps = gps;
    }

    private GpsWebSocketHandler gps;

    public ModeloServicio(Supplier<List<Linea>> lineas, LongSupplier reloj) { this.lineas = lineas; this.reloj = reloj; }

    @PostConstruct
    void conectar() {
        if (gps != null) gps.setObservador((p, kmh, ms) -> observar(p.ruta(), p.sentido() == null ? "ida" : p.sentido(), p.lat(), p.lon(), kmh, p.clave(), ms));
    }

    /** 0 madrugada, 1 manana punta, 2 dia, 3 tarde punta, 4 noche. */
    static int franja(long ms) {
        int h = ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), LIMA).getHour();
        return h < 6 ? 0 : h < 10 ? 1 : h < 17 ? 2 : h < 21 ? 3 : 4;
    }

    private Recorrido[] recorridos(String id) {
        Linea actual = null;
        for (Linea l : lineas.get()) if (l.id().equals(id)) { actual = l; break; }
        if (actual == null) return null;
        Object[] c = recorridos.get(id);
        if (c == null || c[0] != actual) {                                      // linea nueva o regenerada
            c = new Object[]{actual, new Recorrido[]{Recorrido.de(actual, false), Recorrido.de(actual, true)}};
            recorridos.put(id, c);
        }
        return (Recorrido[]) c[1];
    }

    /** Una lectura de un micro (velocidad en km/h) en el instante ms. */
    public synchronized void observar(String linea, String sentido, double lat, double lon, double kmh, String micro, long ms) {
        if (ms <= 0) ms = reloj.getAsLong();
        Recorrido[] rr = recorridos(linea);
        if (rr == null || !Double.isFinite(kmh)) return;
        Recorrido r = rr["vuelta".equals(sentido) ? 1 : 0];
        double[] p = r.proyectar(lat, lon);
        if (p[1] > 150) return;                                                 // no esta sobre su ruta
        lecturas++;
        int f = franja(ms);
        double[] c = comercial.computeIfAbsent(linea + "|" + f, k -> new double[2]);
        c[0]++; c[1] += (kmh - c[1]) / Math.min(c[0], 3000);                    // media movil de todas las lecturas (con paradas)
        if (r.distanciaAParada(p[0]) < 60) return;                               // en una parada no se evalua la via
        int t = r.tramo(p[0]);
        Aprendiz a = via.computeIfAbsent(linea + "|" + sentido + "|" + t + "|" + f, k -> new Aprendiz());
        a.rapida = a.n == 0 ? kmh : a.rapida + ALFA_RAPIDA * (kmh - a.rapida);
        String ek = linea + "|" + sentido + "|" + t;
        // Linea base del tramo: la de esta franja si ya tiene datos; si no (franja recien empezada) la de todas las franjas juntas
        double n = a.n, media = a.media;
        if (n < MIN_LECTURAS) {
            n = 0; media = 0;
            for (int f2 = 0; f2 < 5; f2++) {
                Aprendiz b = via.get(linea + "|" + sentido + "|" + t + "|" + f2);
                if (b == null || b.n == 0) continue;
                media = (media * n + b.media * b.n) / (n + b.n);
                n += b.n;
            }
        }
        Evento ev = eventos.get(ek);
        if (ev == null) {
            a.n++;
            a.media += (kmh - a.media) / Math.min(a.n, 300);                    // la base solo aprende en condiciones normales
            if (n >= MIN_LECTURAS && media >= 8 && a.rapida < UMBRAL_CONGESTION * media)
                eventos.put(ek, new Evento(ek, "congestion", linea, sentido,
                        "Tráfico muy lento entre «" + r.nombreParada(t) + "» y «" + r.nombreParada(t + 1) + "» (~" + Math.round(a.rapida) + " km/h en vez de ~" + Math.round(media) + ")", ms));
        } else if (a.rapida > UMBRAL_RECUPERA * media) eventos.remove(ek);
        else ev.ultimaMs = ms;
    }

    /** Velocidad comercial esperada (km/h) de la linea en la franja actual; 25 si aun no hay datos suficientes. */
    public synchronized double velocidadEtaKmh(String linea) {
        double[] c = comercial.get(linea + "|" + franja(reloj.getAsLong()));
        if (c != null && c[0] >= MIN_LECTURAS) return Math.max(8, Math.min(60, c[1]));
        double n = 0, suma = 0;
        for (int f = 0; f < 5; f++) { double[] x = comercial.get(linea + "|" + f); if (x != null) { n += x[0]; suma += x[0] * x[1]; } }
        return n >= MIN_LECTURAS ? Math.max(8, Math.min(60, suma / n)) : 25;
    }

    public synchronized List<Evento> eventosActivos() {
        long ahora = reloj.getAsLong();
        eventos.values().removeIf(e -> ahora - e.ultimaMs > EXPIRA_EVENTO_MS);
        return new ArrayList<>(eventos.values());
    }

    public synchronized void limpiarEventos() { eventos.clear(); }

    /** Resumen publico: velocidad esperada por linea (para el ETA) y cuanto ha aprendido el modelo. */
    public synchronized Map<String, Object> resumen() {
        Map<String, Object> res = new LinkedHashMap<>();
        Map<String, Object> porLinea = new LinkedHashMap<>();
        for (Linea l : lineas.get()) {
            double n = 0;
            for (int f = 0; f < 5; f++) { double[] x = comercial.get(l.id() + "|" + f); if (x != null) n += x[0]; }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("velEtaKmh", Math.round(velocidadEtaKmh(l.id()) * 10) / 10.0);
            m.put("lecturas", (long) n);
            m.put("aprendida", n >= MIN_LECTURAS);
            porLinea.put(l.id(), m);
        }
        res.put("lineas", porLinea);
        res.put("lecturasTotales", lecturas);
        res.put("tramosAprendidos", via.size());
        res.put("eventosActivos", eventosActivos().size());
        return res;
    }
}
