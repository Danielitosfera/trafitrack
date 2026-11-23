package pe.trafitrack.geo;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Lee solo las lineas (LineString / MultiLineString) de un GeoJSON, en streaming.
 * Extraido de JPGYGeoJsonParser: sin velocidades, carriles, sentidos ni puentes (eso era del simulador).
 */
public final class GeoJsonCallesParser {
    private final ObjectMapper mapper = new ObjectMapper();

    public List<Via> parsear(InputStream input) throws IOException {
        List<Via> vias = new ArrayList<>(8000);
        try (JsonParser json = mapper.getFactory().createParser(input)) {
            if (json.nextToken() != JsonToken.START_OBJECT) {
                throw new IOException("La raiz GeoJSON debe ser un objeto.");
            }
            while (json.nextToken() != JsonToken.END_OBJECT) {
                String campo = json.currentName();
                JsonToken valor = json.nextToken();
                if ("features".equals(campo) && valor == JsonToken.START_ARRAY) {
                    while (json.nextToken() != JsonToken.END_ARRAY) {
                        if (json.currentToken() != JsonToken.START_OBJECT) {
                            json.skipChildren();
                            continue;
                        }
                        agregarFeature(vias, mapper.readTree(json));
                    }
                } else {
                    json.skipChildren();
                }
            }
        }
        if (vias.isEmpty()) throw new IOException("El GeoJSON no contiene calles LineString.");
        return vias;
    }

    private void agregarFeature(List<Via> vias, JsonNode feature) {
        JsonNode geometry = feature.get("geometry");
        if (geometry == null || !geometry.path("type").isTextual()) return;
        JsonNode coords = geometry.get("coordinates");
        if (coords == null) return;
        JsonNode props = feature.get("properties");
        switch (geometry.get("type").asText()) {
            case "LineString" -> agregarVia(vias, coords, props, feature);
            case "MultiLineString" -> coords.forEach(linea -> agregarVia(vias, linea, props, feature));
            default -> { }
        }
    }

    private void agregarVia(List<Via> vias, JsonNode coordsNode, JsonNode props, JsonNode feature) {
        if (coordsNode.size() < 2) return;
        List<double[]> coords = new ArrayList<>(coordsNode.size());
        for (JsonNode p : coordsNode) {
            if (!p.isArray() || p.size() < 2 || !p.get(0).isNumber() || !p.get(1).isNumber()) return;
            double lon = p.get(0).asDouble(), lat = p.get(1).asDouble();
            if (!Double.isFinite(lon) || !Double.isFinite(lat)
                    || lon < -180 || lon > 180 || lat < -90 || lat > 90) return;
            coords.add(new double[]{lon, lat});
        }
        vias.add(new Via(texto(props, "@id", feature), texto(props, "name", null),
                texto(props, "highway", null), coords));
    }

    private static String texto(JsonNode props, String clave, JsonNode feature) {
        if (props != null && props.hasNonNull(clave)) return props.get(clave).asText();
        if (feature != null && feature.hasNonNull("id")) return feature.get("id").asText();
        return null;
    }
}
