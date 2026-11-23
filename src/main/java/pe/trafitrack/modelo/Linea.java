package pe.trafitrack.modelo;

import java.util.List;

/** Linea de transporte generada: paradas (POIs) y trazado sobre las calles, como pares [lat, lon]. */
public record Linea(String id, String nombre, double distanciaM, List<Paradero> paradas, List<double[]> trazado) {
}
