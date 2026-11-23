package pe.trafitrack.api;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static pe.trafitrack.api.AdminService.Resultado.*;

class AdminServiceTest {
    @Test
    void aceptaSoloLaClaveCorrectaYBloqueaTrasVariosFallos() {
        AtomicLong t = new AtomicLong();
        var a = new AdminService("secreto", t::get);
        assertEquals(OK, a.verificar("1.1.1.1", "secreto"));
        assertEquals(NO_AUTORIZADO, a.verificar("1.1.1.1", null));
        for (int i = 0; i < 5; i++) assertEquals(NO_AUTORIZADO, a.verificar("2.2.2.2", "mala" + i));
        assertEquals(BLOQUEADO, a.verificar("2.2.2.2", "secreto"), "bloqueada aunque ahora acierte");
        assertEquals(OK, a.verificar("3.3.3.3", "secreto"), "otra IP no se ve afectada");
        t.set(5 * 60_000L + 1);
        assertEquals(OK, a.verificar("2.2.2.2", "secreto"), "el bloqueo expira");
    }

    @Test
    void sinClaveConfiguradaGeneraUnaAleatoria() {
        var a = new AdminService("", System::currentTimeMillis);
        assertEquals(NO_AUTORIZADO, a.verificar("x", "admin"));
        assertEquals(NO_AUTORIZADO, a.verificar("x", ""));
    }
}
