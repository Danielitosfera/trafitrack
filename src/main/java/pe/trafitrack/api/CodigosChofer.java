package pe.trafitrack.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Beta cerrada: codigos de invitacion para choferes. El administrador emite un codigo por empresa; el chofer lo escribe
 * en su panel y el servidor solo acepta su GPS si el codigo es valido (y fuerza la empresa del codigo). Los pasajeros
 * no necesitan codigo. Se guardan en datos/codigos-chofer.json. Activo solo con trafitrack.beta.cerrada=true.
 */
@Service
public class CodigosChofer {
    private static final Logger log = LoggerFactory.getLogger(CodigosChofer.class);
    /** Sin caracteres ambiguos (0/O, 1/I/L): el chofer lo teclea en el celular. */
    private static final String ALFABETO = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int LARGO = 10;

    private final boolean cerrada;
    private final Path archivo;
    private final ObjectMapper mapper = new ObjectMapper();
    private final SecureRandom azar = new SecureRandom();
    private final Map<String, String> codigos = new ConcurrentHashMap<>();   // codigo -> empresa

    @Autowired
    public CodigosChofer(@Value("${trafitrack.beta.cerrada:false}") boolean cerrada,
                         @Value("${trafitrack.datos.dir:datos}") String datosDir) {
        this.cerrada = cerrada;
        this.archivo = Path.of(datosDir, "codigos-chofer.json");
        if (Files.exists(archivo)) {
            try {
                @SuppressWarnings("unchecked") Map<String, String> m = mapper.readValue(archivo.toFile(), Map.class);
                codigos.putAll(m);
            } catch (IOException e) { log.warn("No se pudo leer {}: {}", archivo, e.getMessage()); }
        }
        if (cerrada) log.info("BETA CERRADA activa: solo transmiten los choferes con codigo ({} codigos).", codigos.size());
    }

    public boolean cerrada() { return cerrada; }

    /** Empresa a la que pertenece el codigo, o null si no existe. */
    public String empresaDe(String codigo) {
        return codigo == null ? null : codigos.get(codigo.trim().toUpperCase());
    }

    /** Emite un codigo nuevo para la empresa (identificador corto sin caracteres especiales). */
    public String emitir(String empresa) {
        if (empresa == null || !empresa.matches("[A-Za-z0-9_-]{1,32}"))
            throw new IllegalArgumentException("La empresa debe tener 1 a 32 letras, numeros, guion o guion bajo.");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < LARGO; i++) sb.append(ALFABETO.charAt(azar.nextInt(ALFABETO.length())));
        codigos.put(sb.toString(), empresa);
        guardar();
        return sb.toString();
    }

    public boolean revocar(String codigo) {
        boolean r = codigo != null && codigos.remove(codigo.trim().toUpperCase()) != null;
        if (r) guardar();
        return r;
    }

    public Map<String, String> listar() { return new LinkedHashMap<>(codigos); }

    private synchronized void guardar() {
        try {
            Files.createDirectories(archivo.getParent());
            Path tmp = Files.createTempFile(archivo.getParent(), "codigos", ".tmp");
            mapper.writeValue(tmp.toFile(), codigos);
            Files.move(tmp, archivo, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) { log.warn("No se pudieron guardar los codigos en {}: {}", archivo, e.getMessage()); }
    }
}
