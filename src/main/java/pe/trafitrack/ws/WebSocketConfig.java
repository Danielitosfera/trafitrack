package pe.trafitrack.ws;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
@org.springframework.scheduling.annotation.EnableScheduling
public class WebSocketConfig implements WebSocketConfigurer {
    @Bean(initMethod = "iniciarLotes", destroyMethod = "detener")
    public GpsWebSocketHandler gpsHandler(pe.trafitrack.api.CodigosChofer codigos) {
        var h = new GpsWebSocketHandler();
        if (codigos.cerrada()) h.setAutenticador(codigos::empresaDe);
        return h;
    }

    /** Origenes permitidos separados por coma. Vacio = solo el mismo origen (seguro por defecto). */
    @org.springframework.beans.factory.annotation.Value("${trafitrack.ws.origenes:}")
    private String origenes;

    @org.springframework.beans.factory.annotation.Autowired
    private pe.trafitrack.api.CodigosChofer codigos;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry r) {
        var reg = r.addHandler(gpsHandler(codigos), "/ws/gps");
        if (origenes != null && !origenes.isBlank()) reg.setAllowedOriginPatterns(origenes.split("\\s*,\\s*"));
    }

    /** Mensajes de texto de maximo 2 KB: un paquete GPS pesa ~100 bytes. */
    @Bean
    public org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean contenedorWs() {
        var c = new org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean();
        c.setMaxTextMessageBufferSize(2048);
        return c;
    }
}
