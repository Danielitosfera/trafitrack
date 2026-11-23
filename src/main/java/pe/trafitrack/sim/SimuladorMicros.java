package pe.trafitrack.sim;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pe.trafitrack.geo.MapaService;
import pe.trafitrack.geo.Recorrido;
import pe.trafitrack.ml.ModeloServicio;
import pe.trafitrack.modelo.Linea;
import pe.trafitrack.modelo.Posicion;
import pe.trafitrack.ws.GpsWebSocketHandler;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Supplier;

/**
 * SOLO PARA DESARROLLO (perfil "dev" o trafitrack.simulacion.activa=true). En produccion no existe.
 *
 * Flota simulada: en cada linea circulan N micros que van y vienen. Aceleran, frenan en cada parada, esperan
 * (mas en terminales), la hora punta los frena y de vez en cuando ocurre un INCIDENTE (tramo casi detenido
 * 4-8 min) que el modelo de aprendizaje debe detectar. Antes de empezar se "entrena" el modelo con minutos
 * de historia simulada, para que arranque con velocidades aprendidas.
 */
@Component
@ConditionalOnProperty(name = "trafitrack.simulacion.activa", havingValue = "true")
public class SimuladorMicros {
    public static final double PASO_S = 3.0;                 // segundos simulados por tick (igual que un chofer real)
    static final double ACEL = 1.0, FRENADO = 1.5;           // m/s2
    static final double ESPERA_PARADA_S = 8, ESPERA_TERMINAL_S = 20, VEL_INCIDENTE = 1.5;   // m/s

    /** Lo que publica un micro simulado en cada tick. */
    public record Reporte(String linea, String sentido, String micro, double lat, double lon, double kmh) { }

    private static final class Micro {
        final String id; final Linea linea; final Recorrido[] rec = new Recorrido[2];   // 0 ida, 1 vuelta
        final Random rnd; int sentido; double s, v, espera, cruce, factor = 1, tTrafico; int prox;
        Micro(String id, Linea linea, Random rnd) { this.id = id; this.linea = linea; this.rnd = rnd; }
        Recorrido r() { return rec[sentido]; }
        String clave() { return linea.id() + "|" + sentido; }
    }

    private record Incidente(int tramo, long hastaMs) { }

    private final Supplier<List<Linea>> lineas;
    private final GpsWebSocketHandler gps;
    private final ModeloServicio modelo;
    private final boolean activa;
    private final int porLinea, entrenamientoMin;
    private final double incidenteCadaMin;
    private final Random azar = new Random(7);
    private final Map<String, Incidente> incidentes = new HashMap<>();
    private List<Micro> flota;

    @Autowired
    public SimuladorMicros(MapaService mapa, GpsWebSocketHandler gps, ModeloServicio modelo,
                           @Value("${trafitrack.simulacion.activa:true}") boolean activa,
                           @Value("${trafitrack.simulacion.micros-por-linea:2}") int porLinea,
                           @Value("${trafitrack.simulacion.entrenamiento-min:60}") int entrenamientoMin,
                           @Value("${trafitrack.simulacion.incidente-cada-min:8}") double incidenteCadaMin) {
        this(mapa::lineasBase, gps, modelo, activa, porLinea, entrenamientoMin, incidenteCadaMin);
    }

    SimuladorMicros(Supplier<List<Linea>> lineas, GpsWebSocketHandler gps, boolean activa, int porLinea) {
        this(lineas, gps, null, activa, porLinea, 0, 0);
    }

    SimuladorMicros(Supplier<List<Linea>> lineas, GpsWebSocketHandler gps, ModeloServicio modelo, boolean activa,
                    int porLinea, int entrenamientoMin, double incidenteCadaMin) {
        this.lineas = lineas; this.gps = gps; this.modelo = modelo; this.activa = activa;
        this.porLinea = Math.max(0, Math.min(porLinea, 6));
        this.entrenamientoMin = Math.max(0, entrenamientoMin);
        this.incidenteCadaMin = incidenteCadaMin;
    }

    /** Historia simulada: alimenta al modelo con minutos de operacion (sin enviar nada a los clientes). */
    @EventListener(ApplicationReadyEvent.class)
    public void entrenar() {
        if (!activa || modelo == null || entrenamientoMin <= 0) return;
        long ahora = System.currentTimeMillis(), t = ahora - entrenamientoMin * 60_000L;
        long inicio = System.nanoTime();
        for (; t < ahora; t += (long) (PASO_S * 1000))
            avanzar(PASO_S, t, r -> modelo.observar(r.linea(), r.sentido(), r.lat(), r.lon(), r.kmh(), r.micro(), 0));
        modelo.limpiarEventos();                                 // los incidentes del "pasado" ya no existen
        incidentes.clear();
        org.slf4j.LoggerFactory.getLogger(SimuladorMicros.class).info("Modelo entrenado con {} min de historia simulada en {} ms",
                entrenamientoMin, (System.nanoTime() - inicio) / 1_000_000);
    }

    @Scheduled(fixedRate = 3000, initialDelay = 2000)
    public void tick() {
        if (!activa || !gps.hayClientes()) return;
        avanzar(PASO_S, System.currentTimeMillis(), r -> gps.reportarSimulado(
                new Posicion(r.linea(), r.lat(), r.lon(), "SIM", r.micro(), r.sentido()), r.kmh()));
    }

    /** Version de pruebas: publica en el handler con el reloj del handler. */
    void avanzar(double dt) { avanzar(dt, 0, r -> gps.reportarSimulado(
            new Posicion(r.linea(), r.lat(), r.lon(), "SIM", r.micro(), r.sentido()), r.kmh())); }

    /** Avanza la simulacion dt segundos (en el instante ms) y entrega la posicion de cada micro. */
    synchronized void avanzar(double dt, long ms, java.util.function.Consumer<Reporte> salida) {
        if (flota == null) flota = crearFlota(lineas.get());
        if (incidenteCadaMin > 0 && !flota.isEmpty() && azar.nextDouble() < dt / (60 * incidenteCadaMin)) nuevoIncidente(ms);
        incidentes.values().removeIf(i -> i.hastaMs() < ms);
        double punta = horaPunta(ms) ? 0.75 : 1.0;
        for (Micro m : flota) {
            paso(m, dt, ms, punta);
            double[] p = m.r().posicion(m.s);
            salida.accept(new Reporte(m.linea.id(), m.sentido == 0 ? "ida" : "vuelta", m.id, p[0], p[1], m.v * 3.6));
        }
    }

    /**
     * Demostracion: provoca un incidente de 5 min en el tramo por el que va a pasar el primer micro de la linea.
     * Devuelve una descripcion, o null si la linea no tiene micros simulados.
     */
    public synchronized String provocarIncidente(String linea) { return provocarIncidente(linea, System.currentTimeMillis()); }

    synchronized String provocarIncidente(String linea, long ahoraMs) {
        if (flota == null) flota = crearFlota(lineas.get());
        for (Micro m : flota) {
            if (!m.linea.id().equals(linea)) continue;
            // el tramo POR EL QUE VA A PASAR el micro: el actual, el siguiente si esta esperando en una parada, o el primero
            // del sentido contrario si esta esperando en la terminal final (va a dar la vuelta)
            int sentido = m.sentido, tramo = m.r().tramo(m.s);
            if (m.espera > 0) {
                if (m.prox >= m.r().paradas().length - 1) { sentido = 1 - sentido; tramo = 0; }
                else tramo = Math.min(tramo + 1, m.r().nTramos() - 1);
            }
            Recorrido r = m.rec[sentido];
            incidentes.put(m.linea.id() + "|" + sentido, new Incidente(tramo, ahoraMs + 5 * 60_000L));
            return "Incidente de 5 min en la línea " + linea + " (" + (sentido == 0 ? "ida" : "vuelta") + ") entre «"
                    + r.nombreParada(tramo) + "» y «" + r.nombreParada(tramo + 1) + "»";
        }
        return null;
    }

    private void nuevoIncidente(long ms) {
        Micro m = flota.get(azar.nextInt(flota.size()));
        int sentido = azar.nextInt(2);
        String clave = m.linea.id() + "|" + sentido;
        if (incidentes.containsKey(clave) || m.rec[sentido].nTramos() < 1) return;
        incidentes.put(clave, new Incidente(azar.nextInt(m.rec[sentido].nTramos()), ms + (4 + azar.nextInt(5)) * 60_000L));
    }

    private static boolean horaPunta(long ms) {
        int h = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), ZoneId.of("America/Lima")).getHour();
        return (h >= 7 && h < 9) || (h >= 17 && h < 20);
    }

    private List<Micro> crearFlota(List<Linea> ls) {
        List<Micro> res = new ArrayList<>();
        for (Linea l : ls) {
            Recorrido ida = Recorrido.de(l, false), vuelta = Recorrido.de(l, true);
            for (int k = 0; k < porLinea; k++) {
                Micro m = new Micro(GpsWebSocketHandler.PREFIJO_SIMULADO + "L" + l.id() + "-" + (k + 1), l,
                        new Random(31L * l.id().hashCode() + k));
                m.rec[0] = ida; m.rec[1] = vuelta;
                m.sentido = k % 2;                                         // reparte los micros entre ida y vuelta
                m.s = m.r().total() * (k + 0.5) / porLinea * 0.9;           // y a lo largo del recorrido
                m.cruce = 6 + m.rnd.nextDouble() * 4.5;                    // 21-38 km/h
                m.prox = siguienteParada(m.r(), m.s);
                res.add(m);
            }
        }
        return res;
    }

    private static int siguienteParada(Recorrido t, double s) {
        for (int i = 0; i < t.paradas().length; i++) if (t.paradas()[i] > s + 1) return i;
        return t.paradas().length - 1;
    }

    private void paso(Micro m, double dt, long ms, double punta) {
        Recorrido t = m.r();
        if (m.espera > 0) {                                                // detenido en una parada
            m.espera -= dt; m.v = 0;
            if (m.espera > 0) return;
            if (m.prox >= t.paradas().length - 1) {                        // fin de linea: da la vuelta
                m.sentido = 1 - m.sentido; m.s = 0; m.prox = 1;
                if (m.r().paradas().length < 2) m.prox = 0;
            } else m.prox++;
            return;
        }
        m.tTrafico -= dt;
        if (m.tTrafico <= 0) { m.factor = 0.55 + m.rnd.nextDouble() * 0.5; m.tTrafico = 20 + m.rnd.nextDouble() * 30; }
        double faltan = Math.max(0, t.paradas()[m.prox] - m.s);
        double objetivo = Math.min(m.cruce * m.factor * punta, Math.sqrt(2 * ACEL * faltan));
        Incidente inc = incidentes.get(m.clave());
        if (inc != null && t.tramo(m.s) == inc.tramo()) objetivo = Math.min(objetivo, VEL_INCIDENTE);   // tramo casi detenido
        double dv = objetivo - m.v;
        double vNuevo = Math.max(0, m.v + Math.max(-FRENADO * dt, Math.min(ACEL * dt, dv)));
        double avance = (m.v + vNuevo) / 2 * dt;
        if (avance >= faltan - 1 || (vNuevo < 0.6 && faltan < 8 && objetivo > 0.5)) {   // llego a la parada
            m.s = t.paradas()[m.prox]; m.v = 0;
            m.espera = m.prox >= t.paradas().length - 1 ? ESPERA_TERMINAL_S : ESPERA_PARADA_S + m.rnd.nextDouble() * 8;
        } else { m.s += avance; m.v = vNuevo; }
    }
}
