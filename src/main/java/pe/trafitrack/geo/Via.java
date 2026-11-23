package pe.trafitrack.geo;

import java.util.List;

/** Una calle: linea (LineString) de pares [lon, lat] con sus datos basicos de OSM. */
public record Via(String id, String nombre, String highway, List<double[]> coords) {
}
