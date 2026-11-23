package pe.trafitrack.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;
import pe.trafitrack.sim.SimuladorMicros;

import java.util.Map;

/** Herramientas de demostracion. SOLO existe con la simulacion activa (modo dev); en produccion estas rutas dan 404. */
@RestController
@RequestMapping("/api/admin/dev")
@ConditionalOnProperty(name = "trafitrack.simulacion.activa", havingValue = "true")
public class DevController {
    private final AdminService admin;
    private final SimuladorMicros sim;

    public DevController(AdminService admin, SimuladorMicros sim) { this.admin = admin; this.sim = sim; }

    @PostMapping("/incidente/{linea}")
    public ResponseEntity<?> incidente(HttpServletRequest req, @RequestHeader(value = "X-Admin-Token", required = false) String t, @PathVariable String linea) {
        if (admin.verificar(req.getRemoteAddr(), t) != AdminService.Resultado.OK)
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Clave de administrador incorrecta."));
        String d = sim.provocarIncidente(linea);
        return d == null ? ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Esa línea no tiene micros simulados."))
                : ResponseEntity.ok(Map.of("descripcion", d));
    }
}
