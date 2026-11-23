package pe.trafitrack.sim;

import org.junit.jupiter.api.Test;
import pe.trafitrack.ml.ModeloServicio;
import pe.trafitrack.modelo.Linea;
import pe.trafitrack.modelo.Paradero;
import pe.trafitrack.ws.GpsWebSocketHandler;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** El simulador provoca un incidente y el modelo (entrenado con la historia simulada) lo detecta. */
class SimuladorModeloTest {
    private static Linea linea() {            // recta de ~6,6 km, 4 paradas
        List<double[]> tr = new ArrayList<>();
        for (int i = 0; i <= 60; i++) tr.add(new double[]{-15.52 + i * 0.001, -70.10});
        return new Linea("1", "A ⇄ D", 6600, List.of(new Paradero("a", "A", -15.52, -70.10, "POI"), new Paradero("b", "B", -15.50, -70.10, "POI"),
                new Paradero("c", "C", -15.48, -70.10, "POI"), new Paradero("d", "D", -15.46, -70.10, "POI")), tr);
    }

    @Test
    void elModeloDetectaElIncidenteDelSimulador() {
        long ahora = System.currentTimeMillis();
        var modelo = new ModeloServicio(() -> List.of(linea()), () -> ahora);
        var sim = new SimuladorMicros(() -> List.of(linea()), new GpsWebSocketHandler(() -> ahora), modelo, true, 2, 0, 0);
        long t = ahora - 90 * 60_000L;
        for (; t < ahora; t += 3000) { long ms = t; sim.avanzar(3.0, ms, r -> modelo.observar(r.linea(), r.sentido(), r.lat(), r.lon(), r.kmh(), r.micro(), ms)); }
        assertTrue(modelo.eventosActivos().isEmpty());
        assertNotNull(sim.provocarIncidente("1", t));
        boolean detectado = false;
        for (int i = 0; i < 100 && !detectado; i++, t += 3000) {          // hasta 5 min
            long ms = t;
            sim.avanzar(3.0, ms, r -> modelo.observar(r.linea(), r.sentido(), r.lat(), r.lon(), r.kmh(), r.micro(), ms));
            detectado = !modelo.eventosActivos().isEmpty();
        }
        assertTrue(detectado, "el incidente debia detectarse en menos de 5 min");
    }
}
