package pe.trafitrack.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import pe.trafitrack.geo.MapaService;
import pe.trafitrack.ml.ModeloServicio;
import pe.trafitrack.ws.GpsWebSocketHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/** Todo lo que cambia el servicio exige la clave de administrador (cabecera X-Admin-Token). */
@RestController
@RequestMapping("/api/admin")
public class AdminController {
    public record PedidoRuta(String origen, String destino) { }

    private final AdminService admin;
    private final MapaService mapa;
    private final GpsWebSocketHandler gps;
    private final ModeloServicio modelo;

    private final CodigosChofer codigos;

    public AdminController(AdminService admin, MapaService mapa, GpsWebSocketHandler gps, ModeloServicio modelo, CodigosChofer codigos) {
        this.admin = admin; this.mapa = mapa; this.gps = gps; this.modelo = modelo; this.codigos = codigos;
    }

    public record PedidoCodigo(String empresa) { }

    /** Beta cerrada: emitir, listar y revocar codigos de chofer. */
    @PostMapping("/codigos")
    public ResponseEntity<?> emitirCodigo(HttpServletRequest req, @RequestHeader(value = "X-Admin-Token", required = false) String t, @RequestBody PedidoCodigo p) {
        var r = admin.verificar(req.getRemoteAddr(), t);
        if (r != AdminService.Resultado.OK) return denegar(r);
        try { return ResponseEntity.ok(Map.of("codigo", codigos.emitir(p.empresa()), "empresa", p.empresa())); }
        catch (IllegalArgumentException e) { return ResponseEntity.unprocessableEntity().body(Map.of("error", e.getMessage())); }
    }

    @GetMapping("/codigos")
    public ResponseEntity<?> listarCodigos(HttpServletRequest req, @RequestHeader(value = "X-Admin-Token", required = false) String t) {
        var r = admin.verificar(req.getRemoteAddr(), t);
        if (r != AdminService.Resultado.OK) return denegar(r);
        return ResponseEntity.ok(Map.of("cerrada", codigos.cerrada(), "codigos", codigos.listar()));
    }

    @DeleteMapping("/codigos/{codigo}")
    public ResponseEntity<?> revocarCodigo(HttpServletRequest req, @RequestHeader(value = "X-Admin-Token", required = false) String t, @PathVariable String codigo) {
        var r = admin.verificar(req.getRemoteAddr(), t);
        if (r != AdminService.Resultado.OK) return denegar(r);
        return codigos.revocar(codigo) ? ResponseEntity.ok(Map.of("ok", true))
                : ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Ese codigo no existe."));
    }

    private ResponseEntity<?> denegar(AdminService.Resultado r) {
        return r == AdminService.Resultado.BLOQUEADO
                ? ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", "Demasiados intentos fallidos. Espera 5 minutos."))
                : ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Clave de administrador incorrecta."));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(HttpServletRequest req, @RequestHeader(value = "X-Admin-Token", required = false) String t) {
        var r = admin.verificar(req.getRemoteAddr(), t);
        return r == AdminService.Resultado.OK ? ResponseEntity.ok(Map.of("ok", true)) : denegar(r);
    }

    /** Genera una ruta entre dos paraderos (ids de /api/paraderos). */
    @PostMapping("/lineas")
    public ResponseEntity<?> crear(HttpServletRequest req, @RequestHeader(value = "X-Admin-Token", required = false) String t, @RequestBody PedidoRuta p) {
        var r = admin.verificar(req.getRemoteAddr(), t);
        if (r != AdminService.Resultado.OK) return denegar(r);
        try {
            return ResponseEntity.ok(mapa.crearPersonalizada(p.origen(), p.destino()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.unprocessableEntity().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/lineas/{id}")
    public ResponseEntity<?> eliminar(HttpServletRequest req, @RequestHeader(value = "X-Admin-Token", required = false) String t, @PathVariable String id) {
        var r = admin.verificar(req.getRemoteAddr(), t);
        if (r != AdminService.Resultado.OK) return denegar(r);
        return mapa.eliminarPersonalizada(id) ? ResponseEntity.ok(Map.of("ok", true))
                : ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Solo se pueden borrar las rutas propias (P1, P2...)."));
    }

    /** Estado del servicio para el panel del administrador. */
    @GetMapping("/estado")
    public ResponseEntity<?> estado(HttpServletRequest req, @RequestHeader(value = "X-Admin-Token", required = false) String t) {
        var r = admin.verificar(req.getRemoteAddr(), t);
        if (r != AdminService.Resultado.OK) return denegar(r);
        Map<String, Object> m = new LinkedHashMap<>();
        var rt = Runtime.getRuntime();
        m.put("clientesConectados", gps.clientesConectados());
        m.put("microsActivos", gps.clavesActivas().size());
        m.put("memoriaMB", (rt.totalMemory() - rt.freeMemory()) / 1_048_576);
        m.put("memoriaMaxMB", rt.maxMemory() / 1_048_576);
        m.put("rutasPropias", mapa.lineasPersonalizadas().stream().map(l -> Map.of("id", l.id(), "nombre", l.nombre(), "km", Math.round(l.distanciaM() / 100.0) / 10.0)).toList());
        m.put("modelo", modelo.resumen());
        m.put("eventos", modelo.eventosActivos().stream().map(AdminController::evento).toList());
        return ResponseEntity.ok(m);
    }

    static Map<String, Object> evento(ModeloServicio.Evento e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.id); m.put("tipo", e.tipo); m.put("linea", e.linea); m.put("sentido", e.sentido);
        m.put("descripcion", e.descripcion); m.put("desdeMs", e.desdeMs);
        return m;
    }
}
