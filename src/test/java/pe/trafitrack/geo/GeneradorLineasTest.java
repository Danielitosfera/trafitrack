package pe.trafitrack.geo;

import org.junit.jupiter.api.Test;
import pe.trafitrack.modelo.Linea;

import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GeneradorLineasTest {
    private List<Linea> generar() throws Exception {
        try (InputStream c = getClass().getResourceAsStream("/mapas/calles.geojson");
             InputStream p = getClass().getResourceAsStream("/mapas/puntos.json")) {
            var vias = new GeoJsonCallesParser().parsear(c);
            return new GeneradorLineas(new GrafoVial(vias)).generar(new ParaderosLector().leer(p));
        }
    }

    @Test
    void generaLineasConParadasYTrazadoValidos() throws Exception {
        List<Linea> lineas = generar();
        assertTrue(lineas.size() >= 3, "se esperaban varias lineas, hubo " + lineas.size());
        for (Linea l : lineas) {
            assertTrue(l.paradas().size() >= 2);
            assertTrue(l.trazado().size() >= 2);
            assertTrue(l.distanciaM() > 1000);
            double[] ini = l.trazado().get(0), fin = l.trazado().get(l.trazado().size() - 1);
            assertTrue(GrafoVial.metros(ini[0], ini[1], l.paradas().get(0).lat(), l.paradas().get(0).lon()) < 400);
            assertTrue(GrafoVial.metros(fin[0], fin[1], l.paradas().get(l.paradas().size() - 1).lat(),
                    l.paradas().get(l.paradas().size() - 1).lon()) < 400);
        }
    }

    @Test
    void generaUnaRutaPersonalizadaEntreDosPuntosCualquiera() throws Exception {
        try (InputStream c = getClass().getResourceAsStream("/mapas/calles.geojson");
             InputStream p = getClass().getResourceAsStream("/mapas/puntos.json")) {
            var gen = new GeneradorLineas(new GrafoVial(new GeoJsonCallesParser().parsear(c)));
            var puntos = new ParaderosLector().leer(p);
            var a = puntos.stream().filter(x -> x.nombre().startsWith("Universidad Nacional de Juliaca")).findFirst().orElseThrow();
            var b = puntos.stream().filter(x -> x.nombre().startsWith("Hospital Materno")).findFirst().orElseThrow();
            Linea l = gen.personalizada("P1", a, b, puntos);
            assertNotNull(l);
            assertEquals("P1", l.id());
            assertEquals(a.id(), l.paradas().get(0).id());
            assertEquals(b.id(), l.paradas().get(l.paradas().size() - 1).id());
            assertTrue(l.trazado().size() > 10 && l.distanciaM() > 500);
        }
    }

    @Test
    void esDeterminista() throws Exception {
        assertEquals(generar().stream().map(Linea::nombre).toList(), generar().stream().map(Linea::nombre).toList());
    }
}
