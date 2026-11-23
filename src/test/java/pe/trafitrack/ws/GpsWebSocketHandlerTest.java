package pe.trafitrack.ws;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GpsWebSocketHandlerTest {
    private WebSocketSession sesion(String id, List<String> recibidos) throws Exception {
        WebSocketSession s = mock(WebSocketSession.class);
        when(s.getId()).thenReturn(id);
        when(s.isOpen()).thenReturn(true);
        doAnswer(i -> recibidos.add(((TextMessage) i.getArgument(0)).getPayload()))
                .when(s).sendMessage(any());
        return s;
    }

    @Test
    void microSinSenalPor30sSeRetiraYSeAvisa() throws Exception {
        AtomicLong t = new AtomicLong(0);
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        List<String> chofer = new ArrayList<>(), pasajero = new ArrayList<>();
        WebSocketSession c = sesion("c", chofer), p = sesion("p", pasajero);
        h.afterConnectionEstablished(c);
        h.afterConnectionEstablished(p);

        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"R1\",\"lat\":-15.49,\"lon\":-70.13}"));
        assertEquals(0, pasajero.size(), "nada se envia hasta el siguiente lote");
        h.enviarLote();
        assertEquals(1, pasajero.size());
        assertTrue(pasajero.get(0).contains("\"activo\""));

        t.set(29_000); h.limpiarInactivos();
        assertEquals(1, h.microsActivos());
        t.set(31_000); h.limpiarInactivos();
        assertEquals(0, h.microsActivos());
        h.enviarLote();
        assertTrue(pasajero.get(1).contains("\"inactivos\":[\"R1\"]"), pasajero.get(1));
    }

    @Test
    void clienteNuevoRecibeMicrosActivos() throws Exception {
        GpsWebSocketHandler h = new GpsWebSocketHandler(() -> 0);
        List<String> nuevo = new ArrayList<>();
        h.handleTextMessage(sesion("c", new ArrayList<>()),
                new TextMessage("{\"ruta\":\"R2\",\"lat\":-15.5,\"lon\":-70.1}"));
        h.afterConnectionEstablished(sesion("n", nuevo));
        assertEquals(1, nuevo.size());
    }

    @Test
    void dosMicrosDeLaMismaRutaNoSePisan() throws Exception {
        AtomicLong t = new AtomicLong(0);
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        WebSocketSession c = sesion("c", new ArrayList<>());
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"1\",\"micro\":\"E1-01\",\"empresa\":\"E1\",\"lat\":-15.5,\"lon\":-70.1}"));
        t.set(1000);
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"1\",\"micro\":\"E1-02\",\"empresa\":\"E1\",\"lat\":-15.5,\"lon\":-70.1}"));
        assertEquals(2, h.microsActivos());
        assertTrue(h.clavesActivas().containsAll(List.of("E1-01", "E1-02")));
    }

    @Test
    void otraSesionNoPuedeSuplantarUnMicroActivo() throws Exception {
        AtomicLong t = new AtomicLong(0);
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        List<String> rx = new ArrayList<>();
        WebSocketSession dueno = sesion("dueno", new ArrayList<>()), intruso = sesion("intruso", new ArrayList<>()),
                pasajero = sesion("p", rx);
        h.afterConnectionEstablished(dueno); h.afterConnectionEstablished(intruso); h.afterConnectionEstablished(pasajero);
        h.handleTextMessage(dueno, new TextMessage("{\"ruta\":\"1\",\"micro\":\"E1-01\",\"lat\":-15.5,\"lon\":-70.1}"));
        t.set(1000);
        h.handleTextMessage(intruso, new TextMessage("{\"ruta\":\"1\",\"micro\":\"E1-01\",\"lat\":-15.0,\"lon\":-70.0}"));
        h.enviarLote();
        assertEquals(1, rx.size());
        assertFalse(rx.get(0).contains("-15.0,"), "la posicion falsa no debe retransmitirse: " + rx.get(0));
    }

    @Test
    void descartaFloodYIdsConCaracteresPeligrosos() throws Exception {
        AtomicLong t = new AtomicLong(0);
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        List<String> rx = new ArrayList<>();
        WebSocketSession c = sesion("c", new ArrayList<>());
        h.afterConnectionEstablished(sesion("p", rx));
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"1\",\"micro\":\"<img src=x onerror=alert(1)>\",\"lat\":-15.5,\"lon\":-70.1}"));
        assertEquals(0, rx.size());
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"1\",\"lat\":-15.5,\"lon\":-70.1}"));
        t.set(100);
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"1\",\"lat\":-15.5,\"lon\":-70.2}"));
        h.enviarLote();
        assertEquals(1, rx.size());
        assertTrue(rx.get(0).contains("-70.1") && !rx.get(0).contains("-70.2"), "el segundo mensaje a 100 ms debe descartarse: " + rx.get(0));
    }

    @Test
    void calculaVelocidadYSentidoDelMicro() throws Exception {
        AtomicLong t = new AtomicLong(0);
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        List<String> rx = new ArrayList<>();
        WebSocketSession c = sesion("c", new ArrayList<>());
        h.afterConnectionEstablished(sesion("p", rx));
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"1\",\"micro\":\"E1-01\",\"sentido\":\"vuelta\",\"lat\":-15.5000,\"lon\":-70.1}"));
        h.enviarLote();
        assertTrue(rx.get(0).contains("\"velocidad\":0.0"), rx.get(0));
        assertTrue(rx.get(0).contains("\"sentido\":\"vuelta\""));
        t.set(10_000);                                   // ~111 m al norte en 10 s = ~40 km/h
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"1\",\"micro\":\"E1-01\",\"sentido\":\"vuelta\",\"lat\":-15.4990,\"lon\":-70.1}"));
        h.enviarLote();
        var v = Double.parseDouble(rx.get(1).replaceAll(".*\"velocidad\":([0-9.]+).*", "$1"));
        assertEquals(40, v, 2);
    }

    @Test
    void rechazaSentidoInvalido() throws Exception {
        GpsWebSocketHandler h = new GpsWebSocketHandler(() -> 0);
        List<String> rx = new ArrayList<>();
        h.afterConnectionEstablished(sesion("p", rx));
        h.handleTextMessage(sesion("c", new ArrayList<>()),
                new TextMessage("{\"ruta\":\"1\",\"sentido\":\"<b>\",\"lat\":-15.5,\"lon\":-70.1}"));
        assertEquals(0, rx.size());
    }

    @Test
    void elChoferPuedeCambiarDeRutaSinDetenerse() throws Exception {
        AtomicLong t = new AtomicLong(0);
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        List<String> rx = new ArrayList<>();
        WebSocketSession c = sesion("c", new ArrayList<>());
        h.afterConnectionEstablished(sesion("p", rx));
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"1\",\"micro\":\"E1-01\",\"lat\":-15.5,\"lon\":-70.1}"));
        t.set(3000);
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"2\",\"micro\":\"E1-01\",\"lat\":-15.5,\"lon\":-70.1}"));
        assertEquals(1, h.microsActivos());
        h.enviarLote();
        assertTrue(rx.get(0).contains("\"ruta\":\"2\""), rx.get(0));
    }

    @Test
    void ignoraSaltosDeGpsAlCalcularVelocidad() throws Exception {
        AtomicLong t = new AtomicLong(0);
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        List<String> rx = new ArrayList<>();
        WebSocketSession c = sesion("c", new ArrayList<>());
        h.afterConnectionEstablished(sesion("p", rx));
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"1\",\"micro\":\"E1-01\",\"lat\":-15.5,\"lon\":-70.1}"));
        t.set(3000);                                      // ~5 km en 3 s: imposible
        h.handleTextMessage(c, new TextMessage("{\"ruta\":\"2\",\"micro\":\"E1-01\",\"lat\":-15.46,\"lon\":-70.1}"));
        h.enviarLote();
        assertTrue(rx.get(0).contains("\"velocidad\":0.0"), rx.get(0));
    }

    @Test
    void unClienteNoPuedeUsarIdsDelSimulador() throws Exception {
        GpsWebSocketHandler h = new GpsWebSocketHandler(() -> 0);
        h.handleTextMessage(sesion("c", new ArrayList<>()),
                new TextMessage("{\"ruta\":\"1\",\"micro\":\"SIM-L1-1\",\"lat\":-15.5,\"lon\":-70.1}"));
        assertTrue(h.clavesActivas().isEmpty());
    }

    @Test
    void variasPosicionesSalenEnUnSoloMensajePorSegundo() throws Exception {
        AtomicLong t = new AtomicLong(0);
        GpsWebSocketHandler h = new GpsWebSocketHandler(t::get);
        List<String> rx = new ArrayList<>();
        h.afterConnectionEstablished(sesion("p", rx));
        for (int i = 0; i < 50; i++) {                           // 50 choferes distintos reportan en el mismo segundo
            WebSocketSession c = sesion("c" + i, new ArrayList<>());
            h.handleTextMessage(c, new TextMessage("{\"ruta\":\"1\",\"micro\":\"M" + i + "\",\"lat\":-15.5,\"lon\":-70.1}"));
        }
        assertEquals(0, rx.size());
        h.enviarLote();
        assertEquals(1, rx.size(), "50 posiciones = 1 solo mensaje");
        var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(rx.get(0));
        assertEquals("lote", json.get("tipo").asText());
        assertEquals(50, json.get("micros").size());
        assertFalse(json.get("completo").asBoolean());
        h.enviarLote();
        assertEquals(1, rx.size(), "sin cambios no se envia nada");
        h.handleTextMessage(sesion("c0", new ArrayList<>()), new TextMessage("{\"ruta\":\"1\",\"micro\":\"M0\",\"lat\":-15.5,\"lon\":-70.1}"));
        t.set(3000);
        h.handleTextMessage(sesion("c0", new ArrayList<>()), new TextMessage("{\"ruta\":\"1\",\"micro\":\"M0\",\"lat\":-15.4999,\"lon\":-70.1}"));
        h.enviarLote();
        assertEquals(2, rx.size());
        assertEquals(1, new com.fasterxml.jackson.databind.ObjectMapper().readTree(rx.get(1)).get("micros").size(), "solo viaja lo que cambio");
    }

    @Test
    void cadaQuinceLotesViajaElEstadoCompletoYElClienteNuevoLoRecibeAlConectarse() throws Exception {
        GpsWebSocketHandler h = new GpsWebSocketHandler(() -> 0);
        h.handleTextMessage(sesion("c", new ArrayList<>()), new TextMessage("{\"ruta\":\"1\",\"micro\":\"M1\",\"lat\":-15.5,\"lon\":-70.1}"));
        List<String> nuevo = new ArrayList<>();
        h.afterConnectionEstablished(sesion("n", nuevo));
        assertEquals(1, nuevo.size());
        assertTrue(nuevo.get(0).contains("\"completo\":true") && nuevo.get(0).contains("M1"));
        List<String> rx = new ArrayList<>();
        h.afterConnectionEstablished(sesion("p", rx));
        h.enviarLote();                                          // lote 1: lleva la posicion pendiente de M1
        rx.clear();
        for (int i = 1; i < GpsWebSocketHandler.LOTES_POR_COMPLETO; i++) h.enviarLote();
        assertEquals(1, rx.size(), "solo el lote 15 se emite aunque no haya cambios: es el completo");
        assertTrue(rx.get(0).contains("\"completo\":true") && rx.get(0).contains("M1"));
    }
}
