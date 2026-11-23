package pe.trafitrack.modelo;

/**
 * Mensaje GPS que envia el chofer. {@code empresa} y {@code micro} son opcionales: si no viene
 * {@code micro}, el micro se identifica por su {@code ruta} (compatibilidad con clientes simples).
 * {@code sentido} es opcional: "ida" (A a B, por defecto) o "vuelta" (B a A).
 */
public record Posicion(String ruta, double lat, double lon, String empresa, String micro, String sentido) {
    public Posicion {
        if (!idValido(ruta) || (empresa != null && !idValido(empresa)) || (micro != null && !idValido(micro))
                || ruta == null || ruta.isBlank()
                || (sentido != null && !sentido.equals("ida") && !sentido.equals("vuelta")) || !Double.isFinite(lat) || !Double.isFinite(lon)
                || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
            throw new IllegalArgumentException("Posicion invalida.");
        }
    }

    /** Identificadores cortos y sin caracteres especiales: se muestran en el mapa de otros usuarios. */
    private static boolean idValido(String s) {
        return s == null || s.matches("[A-Za-z0-9_-]{1,32}");
    }

    /** Identificador unico del micro en el mapa. */
    public String clave() {
        return micro == null || micro.isBlank() ? ruta : micro;
    }
}
