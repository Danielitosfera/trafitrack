package pe.trafitrack.ml;

import org.junit.jupiter.api.Test;
import pe.trafitrack.modelo.Linea;
import pe.trafitrack.modelo.Paradero;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class ModeloServicioTest {
    private static Linea linea() {            // recta de ~2,2 km, paradas a 0 / 1,1 / 2,2 km
        List<double[]> tr = new ArrayList<>();
        for (int i = 0; i <= 20; i++) tr.add(new double[]{-15.50 + i * 0.001, -70.10});
        return new Linea("1", "A ⇄ B", 2200, List.of(new Paradero("a", "A", -15.50, -70.10, "POI"),
                new Paradero("m", "M", -15.49, -70.10, "POI"), new Paradero("b", "B", -15.48, -70.10, "POI")), tr);
    }

    private final AtomicLong reloj = new AtomicLong(1_700_000_000_000L);

    @Test
    void aprendeLaVelocidadYDetectaYRetiraUnaCongestion() {
        var m = new ModeloServicio(() -> List.of(linea()), reloj::get);
        assertEquals(25, m.velocidadEtaKmh("1"), 0.01, "sin datos usa el valor por defecto");

        for (int i = 0; i < 80; i++) { reloj.addAndGet(3000); m.observar("1", "ida", -15.4950, -70.10, 30, "m1", reloj.get()); }
        assertEquals(30, m.velocidadEtaKmh("1"), 1, "debe aprender ~30 km/h");
        assertTrue(m.eventosActivos().isEmpty(), "trafico normal: sin eventos");

        for (int i = 0; i < 6; i++) { reloj.addAndGet(3000); m.observar("1", "ida", -15.4950, -70.10, 3, "m1", reloj.get()); }
        var ev = m.eventosActivos();
        assertEquals(1, ev.size(), "tramo casi detenido: congestion");
        assertEquals("congestion", ev.get(0).tipo);
        assertTrue(ev.get(0).descripcion.contains("«A»") && ev.get(0).descripcion.contains("«M»"), ev.get(0).descripcion);

        for (int i = 0; i < 10; i++) { reloj.addAndGet(3000); m.observar("1", "ida", -15.4950, -70.10, 30, "m1", reloj.get()); }
        assertTrue(m.eventosActivos().isEmpty(), "al recuperarse el trafico el aviso se retira");
        assertEquals(30, m.velocidadEtaKmh("1"), 2, "la congestion no contamina lo aprendido");
    }

    @Test
    void ignoraParadasYLecturasFueraDeLaRuta() {
        var m = new ModeloServicio(() -> List.of(linea()), reloj::get);
        for (int i = 0; i < 100; i++) { reloj.addAndGet(3000); m.observar("1", "ida", -15.50, -70.10, 0, "m1", reloj.get()); }   // en la parada
        for (int i = 0; i < 100; i++) { reloj.addAndGet(3000); m.observar("1", "ida", -15.45, -70.30, 0, "m1", reloj.get()); }   // lejos de la ruta
        assertTrue(m.eventosActivos().isEmpty());
        assertEquals(0, ((Number) m.resumen().get("tramosAprendidos")).intValue());
    }

    @Test
    void elEventoCaducaSiNoHayMasLecturas() {
        var m = new ModeloServicio(() -> List.of(linea()), reloj::get);
        for (int i = 0; i < 80; i++) { reloj.addAndGet(3000); m.observar("1", "ida", -15.4950, -70.10, 30, "m1", reloj.get()); }
        for (int i = 0; i < 6; i++) { reloj.addAndGet(3000); m.observar("1", "ida", -15.4950, -70.10, 2, "m1", reloj.get()); }
        assertEquals(1, m.eventosActivos().size());
        reloj.addAndGet(11 * 60_000L);
        assertTrue(m.eventosActivos().isEmpty());
    }

    @Test
    void alCambiarDeFranjaHorariaSigueDetectandoConLoAprendidoAntes() {
        long diaMs = java.time.ZonedDateTime.of(2026, 3, 10, 12, 0, 0, 0, ModeloServicio.LIMA).toInstant().toEpochMilli();   // franja "dia"
        var m = new ModeloServicio(() -> List.of(linea()), () -> diaMs);
        for (int i = 0; i < 80; i++) m.observar("1", "ida", -15.4950, -70.10, 30, "m1", diaMs + i * 3000L);
        long tardeMs = java.time.ZonedDateTime.of(2026, 3, 10, 17, 0, 5, 0, ModeloServicio.LIMA).toInstant().toEpochMilli();   // franja nueva, sin datos propios
        for (int i = 0; i < 6; i++) m.observar("1", "ida", -15.4950, -70.10, 3, "m1", tardeMs + i * 3000L);
        assertEquals(1, m.eventosActivos().size(), "debe detectar aunque la franja actual aun no tenga datos");
    }
}
