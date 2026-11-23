package pe.trafitrack.geo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Grafo de calles transitables para micros, construido desde las Via del GeoJSON.
 * Solo sirve para dibujar el trazado de una linea entre paradas: no simula trafico.
 * Se ignora el sentido de las calles (oneway).
 */
public final class GrafoVial {
    private static final Set<String> NO_TRANSITABLES = Set.of("footway", "path", "steps", "pedestrian", "track",
            "construction", "cycleway", "corridor", "proposed", "service", "bridleway");
    private final Map<Long, Integer> indice = new HashMap<>();
    private final List<double[]> nodos = new ArrayList<>();           // [lat, lon]
    private final List<List<double[]>> ady = new ArrayList<>();        // por nodo: [destino, costo, metros]
    private int[] componente;
    private int mayorComponente = -1;

    public GrafoVial(List<Via> vias) {
        for (Via v : vias) {
            if (v.highway() == null || NO_TRANSITABLES.contains(v.highway())) continue;
            double factor = switch (v.highway()) {
                case "trunk", "primary", "secondary" -> 0.6;          // los micros prefieren avenidas
                case "tertiary" -> 0.8;
                default -> 1.0;
            };
            int previo = -1;
            for (double[] c : v.coords()) {
                int actual = nodo(c[1], c[0]);
                if (previo >= 0 && previo != actual) {
                    double m = metros(nodos.get(previo), nodos.get(actual));
                    ady.get(previo).add(new double[]{actual, m * factor, m});
                    ady.get(actual).add(new double[]{previo, m * factor, m});
                }
                previo = actual;
            }
        }
        etiquetarComponentes();
    }

    public int nodos() { return nodos.size(); }

    private int nodo(double lat, double lon) {
        long k = (Math.round((lat + 90) * 1e6) << 32) | Math.round((lon + 180) * 1e6);
        Integer i = indice.get(k);
        if (i != null) return i;
        indice.put(k, nodos.size());
        nodos.add(new double[]{lat, lon});
        ady.add(new ArrayList<>(4));
        return nodos.size() - 1;
    }

    private void etiquetarComponentes() {
        componente = new int[nodos.size()];
        Arrays.fill(componente, -1);
        int[] tam = new int[nodos.size()];
        int n = 0;
        int[] pila = new int[nodos.size()];
        for (int s = 0; s < nodos.size(); s++) {
            if (componente[s] >= 0) continue;
            int sp = 0;
            pila[sp++] = s;
            componente[s] = n;
            while (sp > 0) {
                int u = pila[--sp];
                tam[n]++;
                for (double[] e : ady.get(u)) {
                    int v = (int) e[0];
                    if (componente[v] < 0) { componente[v] = n; pila[sp++] = v; }
                }
            }
            n++;
        }
        int mejor = -1;
        for (int i = 0; i < n; i++) if (mejor < 0 || tam[i] > tam[mejor]) mejor = i;
        mayorComponente = mejor;
    }

    /** Nodo de la red principal mas cercano al punto, o -1 si esta a mas de maxMetros. */
    public int masCercano(double lat, double lon, double maxMetros) {
        int mejor = -1;
        double md = maxMetros;
        double[] p = {lat, lon};
        for (int i = 0; i < nodos.size(); i++) {
            if (componente[i] != mayorComponente) continue;
            double d = metros(p, nodos.get(i));
            if (d < md) { md = d; mejor = i; }
        }
        return mejor;
    }

    /** Camino de costo minimo (Dijkstra). Devuelve pares [lat, lon] o null si no hay camino. */
    public List<double[]> camino(int origen, int destino) {
        double[] dist = new double[nodos.size()];
        int[] previo = new int[nodos.size()];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        Arrays.fill(previo, -1);
        PriorityQueue<double[]> cola = new PriorityQueue<>((a, b) -> Double.compare(a[1], b[1]));
        dist[origen] = 0;
        cola.add(new double[]{origen, 0});
        while (!cola.isEmpty()) {
            double[] t = cola.poll();
            int u = (int) t[0];
            if (t[1] > dist[u]) continue;
            if (u == destino) break;
            for (double[] e : ady.get(u)) {
                int v = (int) e[0];
                double nd = dist[u] + e[1];
                if (nd < dist[v]) { dist[v] = nd; previo[v] = u; cola.add(new double[]{v, nd}); }
            }
        }
        if (previo[destino] < 0 && origen != destino) return null;
        List<double[]> res = new ArrayList<>();
        for (int v = destino; v != -1; v = previo[v]) res.add(nodos.get(v));
        java.util.Collections.reverse(res);
        return res;
    }

    public static double metros(double[] a, double[] b) { return metros(a[0], a[1], b[0], b[1]); }

    public static double metros(double lat1, double lon1, double lat2, double lon2) {
        double rad = Math.PI / 180, dLat = (lat2 - lat1) * rad, dLon = (lon2 - lon1) * rad;
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1 * rad) * Math.cos(lat2 * rad) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * 6371000 * Math.asin(Math.sqrt(h));
    }
}
