package pe.trafitrack.geo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import pe.trafitrack.modelo.Paradero;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Carga el mapa de Juliaca una vez y lo expone ya listo para el frontend. */
@Service
public class MapaService {
    private final ObjectMapper mapper = new ObjectMapper();
    @Value("${trafitrack.mapa.calles}") private Resource calles;
    @Value("${trafitrack.mapa.paraderos}") private Resource paraderos;
    @Value("${trafitrack.datos.dir:datos}") private String datosDir;
    private ObjectNode callesGeoJson;
    private List<Paradero> listaParaderos;
    private List<pe.trafitrack.modelo.Linea> listaLineas;
    private GeneradorLineas generador;
    /** Lineas creadas por el administrador (maximo 20), guardadas en datos/rutas-admin.json. */
    private final java.util.Map<String, pe.trafitrack.modelo.Linea> personalizadas = new java.util.LinkedHashMap<>();
    private static final int MAX_PERSONALIZADAS = 20;
    private int contador = 0;

    @PostConstruct
    void cargar() throws IOException {
        List<Via> vias;
        try (InputStream in = calles.getInputStream()) {
            vias = new GeoJsonCallesParser().parsear(in);
        }
        callesGeoJson = aGeoJson(vias);
        try (InputStream in = paraderos.getInputStream()) {
            listaParaderos = new ParaderosLector().leer(in);
        }
        generador = new GeneradorLineas(new GrafoVial(vias));
        listaLineas = generador.generar(listaParaderos);
        restaurar();
    }

    private ObjectNode aGeoJson(List<Via> vias) {
        ObjectNode fc = mapper.createObjectNode().put("type", "FeatureCollection");
        ArrayNode features = fc.putArray("features");
        for (Via v : vias) {
            ObjectNode f = features.addObject().put("type", "Feature");
            ObjectNode props = f.putObject("properties");
            if (v.nombre() != null) props.put("name", v.nombre());
            if (v.highway() != null) props.put("highway", v.highway());
            ObjectNode g = f.putObject("geometry").put("type", "LineString");
            ArrayNode cs = g.putArray("coordinates");
            for (double[] c : v.coords()) cs.addArray().add(c[0]).add(c[1]);
        }
        return fc;
    }

    public ObjectNode calles() { return callesGeoJson; }
    public List<Paradero> paraderos() { return listaParaderos; }
    /** Lineas generadas al arrancar. */
    public List<pe.trafitrack.modelo.Linea> lineasBase() { return listaLineas; }

    /** Lineas generadas + las creadas por el administrador. */
    public synchronized List<pe.trafitrack.modelo.Linea> lineas() {
        List<pe.trafitrack.modelo.Linea> res = new java.util.ArrayList<>(listaLineas);
        res.addAll(personalizadas.values());
        return res;
    }

    /** Lineas creadas por el administrador (ids P1, P2...). */
    public synchronized List<pe.trafitrack.modelo.Linea> lineasPersonalizadas() { return new java.util.ArrayList<>(personalizadas.values()); }

    /**
     * Genera una linea entre dos puntos de interes por las calles (mismo generador que las lineas base) y la
     * guarda en disco. La linea es bidireccional (A-B = B-A). Lanza IllegalArgumentException con un mensaje apto
     * para mostrar al administrador.
     */
    public synchronized pe.trafitrack.modelo.Linea crearPersonalizada(String idOrigen, String idDestino) {
        var l = generar("P" + (contador + 1), idOrigen, idDestino);
        if (personalizadas.values().stream().anyMatch(x -> x.id().equals(l.id()))) return l;
        contador++;
        personalizadas.put(l.id(), l);
        guardar();
        return l;
    }

    /** Borra una linea creada por el administrador. Las lineas base no se pueden borrar. */
    public synchronized boolean eliminarPersonalizada(String id) {
        boolean ok = personalizadas.remove(id) != null;
        if (ok) guardar();
        return ok;
    }

    private pe.trafitrack.modelo.Linea generar(String id, String idOrigen, String idDestino) {
        if (idOrigen == null || idDestino == null || idOrigen.isBlank() || idDestino.isBlank())
            throw new IllegalArgumentException("Elige un origen y un destino de la lista.");
        if (idOrigen.equals(idDestino)) throw new IllegalArgumentException("El origen y el destino deben ser distintos.");
        Paradero a = buscar(idOrigen), b = buscar(idDestino);
        double d = GrafoVial.metros(a.lat(), a.lon(), b.lat(), b.lon());
        if (d < 300) throw new IllegalArgumentException("Origen y destino están demasiado cerca (menos de 300 m).");
        if (d > 15000) throw new IllegalArgumentException("Origen y destino están demasiado lejos (más de 15 km).");
        for (var l : personalizadas.values()) {                                    // ya existe (en cualquier sentido)
            var p = l.paradas();
            String x = p.get(0).id(), y = p.get(p.size() - 1).id();
            if ((x.equals(idOrigen) && y.equals(idDestino)) || (x.equals(idDestino) && y.equals(idOrigen))) return l;
        }
        if (personalizadas.size() >= MAX_PERSONALIZADAS)
            throw new IllegalArgumentException("Ya hay " + MAX_PERSONALIZADAS + " rutas propias. Elimina una antes de crear otra.");
        var linea = generador.personalizada(id, a, b, listaParaderos);
        if (linea == null) throw new IllegalArgumentException("No hay una ruta razonable por calles entre esos dos puntos.");
        return linea;
    }

    // ---- persistencia: solo (id, origen, destino); la geometria se regenera igual (el generador es determinista) ----
    private record Guardada(String id, String origen, String destino) { }

    private java.nio.file.Path archivoRutas() { return java.nio.file.Path.of(datosDir, "rutas-admin.json"); }

    private void guardar() {
        try {
            var lista = personalizadas.values().stream()
                    .map(l -> new Guardada(l.id(), l.paradas().get(0).id(), l.paradas().get(l.paradas().size() - 1).id())).toList();
            java.nio.file.Files.createDirectories(archivoRutas().getParent());
            java.nio.file.Path tmp = java.nio.file.Files.createTempFile(archivoRutas().getParent(), "rutas", ".tmp");
            mapper.writeValue(tmp.toFile(), lista);
            java.nio.file.Files.move(tmp, archivoRutas(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger(MapaService.class).warn("No se pudieron guardar las rutas del administrador en {}: {}", archivoRutas(), e.getMessage());
        }
    }

    private void restaurar() {
        if (!java.nio.file.Files.exists(archivoRutas())) return;
        try {
            for (var g : mapper.readValue(archivoRutas().toFile(), Guardada[].class)) {
                try {
                    var l = generar(g.id(), g.origen(), g.destino());
                    personalizadas.put(l.id(), l);
                    contador = Math.max(contador, Integer.parseInt(l.id().substring(1)));
                } catch (RuntimeException e) {
                    org.slf4j.LoggerFactory.getLogger(MapaService.class).warn("Ruta guardada {} descartada: {}", g.id(), e.getMessage());
                }
            }
        } catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger(MapaService.class).warn("No se pudo leer {}: {}", archivoRutas(), e.getMessage());
        }
    }

    private Paradero buscar(String id) {
        return listaParaderos.stream().filter(p -> p.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Punto desconocido: elige uno de la lista."));
    }
}
