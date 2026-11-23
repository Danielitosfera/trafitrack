package pe.trafitrack.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CodigosChoferTest {
    @Test
    void emiteValidaRevocaYPersiste(@TempDir Path dir) {
        var c = new CodigosChofer(true, dir.toString());
        String cod = c.emitir("E1");
        assertEquals(10, cod.length());
        assertEquals("E1", c.empresaDe(cod));
        assertEquals("E1", c.empresaDe(cod.toLowerCase()), "no distingue mayusculas (se teclea en el celular)");
        assertNull(c.empresaDe("NOEXISTE"));
        assertNull(c.empresaDe(null));
        assertEquals("E1", new CodigosChofer(true, dir.toString()).empresaDe(cod), "sobrevive a un reinicio");
        assertTrue(c.revocar(cod));
        assertNull(c.empresaDe(cod));
        assertFalse(c.revocar(cod));
    }

    @Test
    void rechazaEmpresasConCaracteresEspeciales(@TempDir Path dir) {
        var c = new CodigosChofer(true, dir.toString());
        assertThrows(IllegalArgumentException.class, () -> c.emitir("<img onerror=x>"));
        assertThrows(IllegalArgumentException.class, () -> c.emitir(""));
    }
}
