package pe.trafitrack.geo;

import pe.trafitrack.modelo.Linea;
import pe.trafitrack.modelo.Paradero;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Un sentido de una linea: puntos del trazado, distancia acumulada y la distancia (desde el inicio) a la que
 * esta cada parada. Sirve para ubicar un micro sobre su ruta (progreso, tramo) y para simularlo.
 */
public final class Recorrido {
    private final List<double[]> pts;
    private final double[] acum, paradas;
    private final String[] nombres;

    private Recorrido(List<double[]> pts, double[] acum, double[] paradas, String[] nombres) {
        this.pts = pts; this.acum = acum; this.paradas = paradas; this.nombres = nombres;
    }

    public static Recorrido de(Linea l, boolean vuelta) {
        List<double[]> pts = new ArrayList<>(l.trazado());
        List<Paradero> ps = new ArrayList<>(l.paradas());
        if (vuelta) { Collections.reverse(pts); Collections.reverse(ps); }
        double[] acum = new double[pts.size()];
        for (int i = 1; i < pts.size(); i++) acum[i] = acum[i - 1] + GrafoVial.metros(pts.get(i - 1), pts.get(i));
        List<Double> dist = new ArrayList<>();
        List<String> nom = new ArrayList<>();
        dist.add(0.0); nom.add(ps.get(0).nombre());
        for (Paradero p : ps) {
            int mejor = 0; double dm = Double.MAX_VALUE;
            for (int i = 0; i < pts.size(); i++) {
                double d = GrafoVial.metros(p.lat(), p.lon(), pts.get(i)[0], pts.get(i)[1]);
                if (d < dm) { dm = d; mejor = i; }
            }
            if (acum[mejor] > dist.get(dist.size() - 1) + 80) { dist.add(acum[mejor]); nom.add(p.nombre()); }   // separadas >= 80 m
        }
        double fin = acum[acum.length - 1];
        if (fin - dist.get(dist.size() - 1) < 80 && dist.size() > 1) { dist.remove(dist.size() - 1); nom.remove(nom.size() - 1); }
        dist.add(fin); nom.add(ps.get(ps.size() - 1).nombre());
        return new Recorrido(List.copyOf(pts), acum, dist.stream().mapToDouble(Double::doubleValue).toArray(), nom.toArray(new String[0]));
    }

    public double total() { return acum[acum.length - 1]; }
    public double[] paradas() { return paradas; }
    public int nTramos() { return paradas.length - 1; }

    /** Nombre de la parada i-esima de este sentido. */
    public String nombreParada(int i) { return nombres[Math.max(0, Math.min(i, nombres.length - 1))]; }

    /** Punto del trazado a s metros del inicio. */
    public double[] posicion(double s) {
        int lo = 0, hi = acum.length - 1;
        while (lo < hi - 1) { int mid = (lo + hi) >>> 1; if (acum[mid] <= s) lo = mid; else hi = mid; }
        double seg = acum[hi] - acum[lo], k = seg <= 0 ? 0 : Math.max(0, Math.min(1, (s - acum[lo]) / seg));
        double[] p = pts.get(lo), q = pts.get(hi);
        return new double[]{p[0] + (q[0] - p[0]) * k, p[1] + (q[1] - p[1]) * k};
    }

    /** {metros desde el inicio, distancia lateral al trazado} del vertice mas cercano a (lat, lon). */
    public double[] proyectar(double lat, double lon) {
        int mejor = 0; double dm = Double.MAX_VALUE;
        for (int i = 0; i < pts.size(); i++) {
            double d = GrafoVial.metros(lat, lon, pts.get(i)[0], pts.get(i)[1]);
            if (d < dm) { dm = d; mejor = i; }
        }
        return new double[]{acum[mejor], dm};
    }

    /** Indice del tramo (entre dos paradas consecutivas) que contiene a s. */
    public int tramo(double s) {
        for (int i = 0; i < paradas.length - 1; i++) if (s < paradas[i + 1]) return i;
        return Math.max(0, paradas.length - 2);
    }

    /** Distancia a la parada mas cercana. */
    public double distanciaAParada(double s) {
        double m = Double.MAX_VALUE;
        for (double p : paradas) m = Math.min(m, Math.abs(p - s));
        return m;
    }
}
