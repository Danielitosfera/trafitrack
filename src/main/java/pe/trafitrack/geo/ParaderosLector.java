package pe.trafitrack.geo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import pe.trafitrack.modelo.Paradero;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Lee el formato propio {"puntos":[{id,nombre,x(lon),y(lat),tipo}]} de Trafiqueishon. */
public final class ParaderosLector {
    private final ObjectMapper mapper = new ObjectMapper();

    public List<Paradero> leer(InputStream in) throws IOException {
        List<Paradero> res = new ArrayList<>();
        for (JsonNode n : mapper.readTree(in).path("puntos")) {
            if (!n.hasNonNull("nombre") || !n.path("x").isNumber() || !n.path("y").isNumber()) continue;
            res.add(new Paradero(n.path("id").asText(), n.get("nombre").asText(),
                    n.get("y").asDouble(), n.get("x").asDouble(), n.path("tipo").asText("PARADA")));
        }
        return res;
    }
}
