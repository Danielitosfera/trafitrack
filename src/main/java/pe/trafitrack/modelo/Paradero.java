package pe.trafitrack.modelo;

/** Paradero / punto de interes (estructura conservada de EPMFPuntoImportante, sin logica de simulacion). */
public record Paradero(String id, String nombre, double lat, double lon, String tipo) {
}
