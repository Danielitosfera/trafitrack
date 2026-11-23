package pe.trafitrack.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.trafitrack.geo.MapaService;
import pe.trafitrack.modelo.Paradero;

import java.time.Duration;
import java.util.List;

@RestController
@RequestMapping("/api")
public class RutasController {
    private final MapaService mapa;
    private final pe.trafitrack.ws.GpsWebSocketHandler gps;
    private final pe.trafitrack.ml.ModeloServicio modelo;
    private final boolean simulacionActiva;
    private final CodigosChofer codigos;

    public RutasController(MapaService mapa, pe.trafitrack.ws.GpsWebSocketHandler gps, pe.trafitrack.ml.ModeloServicio modelo,
                           @org.springframework.beans.factory.annotation.Value("${trafitrack.simulacion.activa:false}") boolean simulacionActiva,
                           CodigosChofer codigos) {
        this.mapa = mapa;
        this.gps = gps;
        this.modelo = modelo;
        this.simulacionActiva = simulacionActiva;
        this.codigos = codigos;
    }

    /** Micros que estan transmitiendo ahora (el chofer los ve como no disponibles). */
    @GetMapping("/micros/activos")
    public java.util.Set<String> microsActivos() { return gps.clavesActivas(); }

    /** Calles de Juliaca como FeatureCollection de LineString (solo lineas). */
    @GetMapping(value = "/rutas", produces = "application/geo+json")
    public ObjectNode rutas() { return mapa.calles(); }

    /** Lineas generadas desde los puntos de interes: paradas + trazado por calles. */
    @GetMapping("/lineas")
    public ResponseEntity<List<pe.trafitrack.modelo.Linea>> lineas() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(mapa.lineas());   // pueden aparecer lineas nuevas
    }

    /** Puntos de interes (terminales, universidades, hospitales, mercados): origen y destino al crear rutas. */
    @GetMapping("/paraderos")
    public ResponseEntity<List<Paradero>> paraderos() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofHours(1))).body(mapa.paraderos());
    }

    /** Modo de ejecucion: la simulacion solo existe en desarrollo. Lo usa la interfaz para ocultar herramientas de prueba. */
    @GetMapping("/config")
    public java.util.Map<String, Object> config() {
        boolean sim = simulacionActiva;
        return java.util.Map.of("modo", sim ? "dev" : "prod", "simulacion", sim, "betaCerrada", codigos.cerrada());
    }

    @GetMapping("/salud")
    public java.util.Map<String, String> salud() { return java.util.Map.of("estado", "ok"); }

    /** Avisos para los pasajeros (congestion detectada por el modelo). */
    @GetMapping("/eventos")
    public ResponseEntity<List<java.util.Map<String, Object>>> eventos() {
        // cache corto: miles de pasajeros consultan cada 15 s y el aviso no cambia por segundo
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofSeconds(10)).cachePublic())
                .body(modelo.eventosActivos().stream().map(AdminController::evento).toList());
    }

    /** Lo que ha aprendido el modelo por linea (velocidad esperada para el ETA). */
    @GetMapping("/ml/resumen")
    public ResponseEntity<java.util.Map<String, Object>> resumenModelo() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofSeconds(10)).cachePublic()).body(modelo.resumen());
    }
}
