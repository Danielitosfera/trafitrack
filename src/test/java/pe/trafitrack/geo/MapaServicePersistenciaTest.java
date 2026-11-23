package pe.trafitrack.geo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MapaServicePersistenciaTest {
    private MapaService nuevo(Path dir) throws Exception {
        var m = new MapaService();
        ReflectionTestUtils.setField(m, "calles", new ClassPathResource("mapas/calles.geojson"));
        ReflectionTestUtils.setField(m, "paraderos", new ClassPathResource("mapas/puntos.json"));
        ReflectionTestUtils.setField(m, "datosDir", dir.toString());
        m.cargar();
        return m;
    }

    private String id(MapaService m, String prefijo) {
        return m.paraderos().stream().filter(p -> p.nombre().startsWith(prefijo)).findFirst().orElseThrow().id();
    }

    @Test
    void laRutaDelAdministradorSobreviveAlReinicioYSePuedeBorrar(@TempDir Path dir) throws Exception {
        var m = nuevo(dir);
        int base = m.lineas().size();
        var l = m.crearPersonalizada(id(m, "Universidad Nacional de Juliaca"), id(m, "Hospital Materno"));
        assertEquals("P1", l.id());
        assertTrue(Files.exists(dir.resolve("rutas-admin.json")));

        var reiniciado = nuevo(dir);                                     // "reinicio" del servidor
        assertEquals(base + 1, reiniciado.lineas().size());
        assertEquals("P1", reiniciado.lineasPersonalizadas().get(0).id());
        assertEquals(l.distanciaM(), reiniciado.lineasPersonalizadas().get(0).distanciaM(), 0.5, "misma geometria");

        assertFalse(reiniciado.eliminarPersonalizada("1"), "las lineas base no se borran");
        assertTrue(reiniciado.eliminarPersonalizada("P1"));
        assertEquals(base, nuevo(dir).lineas().size());
    }

    @Test
    void validaLosPuntos(@TempDir Path dir) throws Exception {
        var m = nuevo(dir);
        String a = id(m, "Universidad Nacional de Juliaca");
        assertThrows(IllegalArgumentException.class, () -> m.crearPersonalizada(a, a));
        assertThrows(IllegalArgumentException.class, () -> m.crearPersonalizada(a, "inexistente"));
        assertThrows(IllegalArgumentException.class, () -> m.crearPersonalizada(null, a));
    }
}
