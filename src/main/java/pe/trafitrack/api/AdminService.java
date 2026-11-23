package pe.trafitrack.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Clave de administrador. Se configura con TRAFITRACK_ADMIN_TOKEN (o trafitrack.admin.token). Si no se configura,
 * se genera una al azar en cada arranque y se imprime UNA vez en el log (nunca queda una clave por defecto).
 * Comparacion en tiempo constante y bloqueo temporal tras 5 intentos fallidos por IP.
 */
@Service
public class AdminService {
    private static final Logger log = LoggerFactory.getLogger(AdminService.class);
    static final int MAX_FALLOS = 5;
    static final long VENTANA_MS = 5 * 60_000L;

    private final String token;
    private final LongSupplier reloj;
    private final Map<String, long[]> fallos = new ConcurrentHashMap<>();    // ip -> {cantidad, inicioVentana}

    @org.springframework.beans.factory.annotation.Autowired
    public AdminService(@Value("${trafitrack.admin.token:}") String configurado) { this(configurado, System::currentTimeMillis); }

    AdminService(String configurado, LongSupplier reloj) {
        this.reloj = reloj;
        if (configurado == null || configurado.isBlank()) {
            byte[] b = new byte[12];
            new SecureRandom().nextBytes(b);
            this.token = java.util.HexFormat.of().formatHex(b);
            log.warn("No hay TRAFITRACK_ADMIN_TOKEN: clave de administrador TEMPORAL de este arranque = {}", token);
        } else this.token = configurado.trim();
    }

    public enum Resultado { OK, NO_AUTORIZADO, BLOQUEADO }

    public Resultado verificar(String ip, String intento) {
        long ahora = reloj.getAsLong();
        long[] f = fallos.get(ip);
        if (f != null && ahora - f[1] > VENTANA_MS) { fallos.remove(ip); f = null; }
        if (f != null && f[0] >= MAX_FALLOS) return Resultado.BLOQUEADO;
        boolean ok = intento != null && MessageDigest.isEqual(intento.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8));
        if (ok) { fallos.remove(ip); return Resultado.OK; }
        fallos.compute(ip, (k, v) -> v == null ? new long[]{1, ahora} : new long[]{v[0] + 1, v[1]});
        return Resultado.NO_AUTORIZADO;
    }
}
