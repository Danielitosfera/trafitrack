package pe.trafitrack.ws;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SuscripcionTest {
    private WebSocketSession sesion(String id, List<String> recibidos) throws Exception {
        WebSocketSession s = mock(WebSocketSession.class);
        when(s.getId()).thenReturn(id);
        when(s.isOpen()).thenReturn(true);
        when(s.getAttributes()).thenReturn(new HashMap<>());
        doAnswer(i -> recibidos.add(((TextMessage) i.getArgument(0)).getPayload())).when(s).sendMessage(any());
        return s;
    }

    private void gps(GpsWebSocketHandler h, WebSocketSession s, String ruta, String micro, double lat, double lon) {
        h.handleTextMessage(s, new TextMessage("{\"ruta\":\"" + ruta + "\",\"micro\":\"" + micro + "\",\"lat\":" + lat + ",\"lon\":" + lon + "}"));
    }

    /** Llena el servidor con micros de la linea indicada, repartidos fuera de la zona de interes (cada micro con su propio chofer). */
    private void llenar(GpsWebSocketHandler h, AtomicLong t, int n, String ruta, double lat) throws Exception {
        for (int i = 0; i < n; i++) { gps(h, sesion("lleno-" + ruta + i, new ArrayList<>()), ruta, "L" + ruta + "-" + i, lat, -70.1); t.addAndGet(1); }
    }

    @Test
    void conMuchosMicrosElQueNoSeSuscribeNoRecibeNada() throws Exception {
        AtomicLong t = new AtomicLong();
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        llenar(h, t, GpsWebSocketHandler.LIMITE_SIN_FILTRO + 50, "1", -15.4);
        List<String> mudo = new ArrayList<>();
        h.afterConnectionEstablished(sesion("mudo", mudo));
        h.enviarLote();
        assertTrue(mudo.isEmpty(), "sin suscripcion y con muchos micros no se manda nada");
    }

    @Test
    void recibeSoloSuLineaYLaZonaVisible() throws Exception {
        AtomicLong t = new AtomicLong();
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        llenar(h, t, GpsWebSocketHandler.LIMITE_SIN_FILTRO + 50, "1", -15.4);       // linea 1, lejos
        gps(h, sesion("a", new ArrayList<>()), "2", "L2-0", -15.5, -70.1);          // linea 2, dentro de la zona
        gps(h, sesion("b", new ArrayList<>()), "3", "L3-0", -15.5, -70.1);          // linea 3, dentro de la zona
        gps(h, sesion("c", new ArrayList<>()), "3", "L3-1", -15.6, -70.1);          // linea 3, fuera de la zona
        List<String> rec = new ArrayList<>();
        WebSocketSession p = sesion("p", rec);
        h.afterConnectionEstablished(p);
        h.handleTextMessage(p, new TextMessage("{\"tipo\":\"suscribir\",\"lineas\":[\"3\"],\"bbox\":[-15.51,-70.11,-15.49,-70.09]}"));
        assertEquals(1, rec.size(), "responde al suscribirse con el estado filtrado");
        String r = rec.get(0);
        assertTrue(r.contains("L2-0") && r.contains("L3-0") && r.contains("L3-1"), r);   // linea 3 entera + lo que cae en la zona
        assertFalse(r.contains("\"id\":\"L1-"), "no llegan los micros de la linea 1");
        assertTrue(r.contains("\"lineas\":{"), "el lote completo trae el conteo por linea");
    }

    @Test
    void unChoferNoRecibeLotes() throws Exception {
        AtomicLong t = new AtomicLong();
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        List<String> rec = new ArrayList<>();
        WebSocketSession c = sesion("c", rec);
        h.afterConnectionEstablished(c);
        gps(h, c, "1", "E1-01", -15.5, -70.1);
        h.enviarLote();
        assertTrue(rec.isEmpty(), "el chofer ya transmite: no necesita las posiciones de los demas");
    }

    @Test
    void suscripcionInvalidaOEnormeSeIgnora() throws Exception {
        GpsWebSocketHandler h = new GpsWebSocketHandler(new AtomicLong()::get);
        List<String> rec = new ArrayList<>();
        WebSocketSession p = sesion("p", rec);
        h.afterConnectionEstablished(p);
        h.handleTextMessage(p, new TextMessage("{\"tipo\":\"suscribir\",\"bbox\":[-16,-71,-15,-70]}"));      // 1 grado = toda la region
        h.handleTextMessage(p, new TextMessage("{\"tipo\":\"suscribir\",\"lineas\":\"x\",\"bbox\":[\"a\",1,2,3]}"));
        assertEquals(0, h.microsActivos());
    }
}
