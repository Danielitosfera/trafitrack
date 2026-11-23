package pe.trafitrack.sim;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import pe.trafitrack.modelo.Linea;
import pe.trafitrack.modelo.Paradero;
import pe.trafitrack.ws.GpsWebSocketHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SimuladorMicrosTest {
    /** Linea recta de ~2,2 km hacia el norte con 3 paradas. */
    private static Linea linea() {
        List<double[]> tr = new ArrayList<>();
        for (int i = 0; i <= 20; i++) tr.add(new double[]{-15.50 + i * 0.001, -70.10});
        return new Linea("1", "A ⇄ B", 2200,
                List.of(new Paradero("a", "A", -15.50, -70.10, "POI"), new Paradero("m", "M", -15.49, -70.10, "POI"),
                        new Paradero("b", "B", -15.48, -70.10, "POI")), tr);
    }

    @Test
    void losMicrosFrenanEnLasParadasNoSuperanLaVelocidadYDanLaVuelta() throws Exception {
        AtomicLong t = new AtomicLong();
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        List<String> rx = new ArrayList<>();
        WebSocketSession p = mock(WebSocketSession.class);
        when(p.getId()).thenReturn("p");
        when(p.isOpen()).thenReturn(true);
        doAnswer(i -> rx.add(((TextMessage) i.getArgument(0)).getPayload())).when(p).sendMessage(any());
        h.afterConnectionEstablished(p);
        assertTrue(h.hayClientes());

        SimuladorMicros sim = new SimuladorMicros(() -> List.of(linea()), h, true, 2);
        for (int i = 0; i < 600; i++) { sim.avanzar(SimuladorMicros.PASO_S); h.enviarLote(); t.addAndGet(3000); }   // 30 min simulados

        double max = 0; int paradas = 0; boolean ida = false, vuelta = false;
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        for (String m : rx) {
            for (var n : mapper.readTree(m).get("micros")) {
                assertTrue(n.get("simulado").asBoolean());
                double kmh = n.get("velocidad").asDouble(), y = n.get("lat").asDouble();
                max = Math.max(max, kmh);
                if (kmh == 0) paradas++;
                assertTrue(y >= -15.5001 && y <= -15.4799, "se salio del trazado: " + y);
                ida |= n.get("sentido").asText().equals("ida"); vuelta |= n.get("sentido").asText().equals("vuelta");
            }
        }
        assertTrue(max > 15 && max < 45, "velocidad de crucero urbana, fue " + max);
        assertTrue(paradas > 20, "debe detenerse en las paradas");
        assertTrue(ida && vuelta);
        assertEquals(2, h.clavesActivas().size());
    }
}
