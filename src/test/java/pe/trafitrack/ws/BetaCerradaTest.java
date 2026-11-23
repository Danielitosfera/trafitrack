package pe.trafitrack.ws;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BetaCerradaTest {
    private WebSocketSession sesion(String id, String query) {
        WebSocketSession s = mock(WebSocketSession.class);
        when(s.getId()).thenReturn(id);
        when(s.isOpen()).thenReturn(true);
        when(s.getAttributes()).thenReturn(new HashMap<>());
        when(s.getUri()).thenReturn(URI.create("ws://x/ws/gps" + (query == null ? "" : "?" + query)));
        return s;
    }

    private GpsWebSocketHandler handler(Map<String, String> codigos, AtomicLong t) {
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        h.setAutenticador(c -> c == null ? null : codigos.get(c));
        return h;
    }

    private static final String GPS = "{\"ruta\":\"1\",\"micro\":\"E9-01\",\"empresa\":\"FALSA\",\"lat\":-15.5,\"lon\":-70.1}";

    @Test
    void sinCodigoNoTransmite() {
        var h = handler(Map.of("ABC123", "E1"), new AtomicLong());
        var pasajero = sesion("p", null);
        h.afterConnectionEstablished(pasajero);
        h.handleTextMessage(pasajero, new TextMessage(GPS));
        assertEquals(0, h.microsActivos());
    }

    @Test
    void codigoInvalidoNoTransmite() {
        var h = handler(Map.of("ABC123", "E1"), new AtomicLong());
        var s = sesion("s", "codigo=MALO");
        h.afterConnectionEstablished(s);
        h.handleTextMessage(s, new TextMessage(GPS));
        assertEquals(0, h.microsActivos());
    }

    @Test
    void codigoValidoTransmiteYFuerzaLaEmpresaDelCodigo() throws Exception {
        var h = handler(Map.of("ABC123", "E1"), new AtomicLong());
        var chofer = sesion("c", "codigo=ABC123");
        var pasajero = sesion("p", null);
        var recibidos = new java.util.ArrayList<String>();
        doAnswer(i -> recibidos.add(((TextMessage) i.getArgument(0)).getPayload())).when(pasajero).sendMessage(any());
        h.afterConnectionEstablished(chofer);
        h.afterConnectionEstablished(pasajero);
        h.handleTextMessage(chofer, new TextMessage(GPS));
        assertEquals(1, h.microsActivos());
        h.enviarLote();
        assertTrue(recibidos.get(0).contains("\"empresa\":\"E1\""), recibidos.get(0));
        assertFalse(recibidos.get(0).contains("FALSA"));
    }

    @Test
    void revocarElCodigoCortaLaTransmisionAlInstante() {
        Map<String, String> codigos = new java.util.concurrent.ConcurrentHashMap<>(Map.of("ABC123", "E1"));
        AtomicLong t = new AtomicLong();
        var h = handler(codigos, t);
        var chofer = sesion("c", "codigo=ABC123");
        h.afterConnectionEstablished(chofer);
        h.handleTextMessage(chofer, new TextMessage(GPS));
        assertEquals(1, h.microsActivos());
        codigos.remove("ABC123");
        t.set(1000);
        h.handleTextMessage(chofer, new TextMessage(GPS.replace("E9-01", "E9-02")));
        assertEquals(1, h.microsActivos(), "el segundo micro ya no entra");
    }
}
