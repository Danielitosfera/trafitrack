package pe.trafitrack.geo;

import pe.trafitrack.modelo.Linea;
import pe.trafitrack.modelo.Paradero;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;

/**
 * Genera lineas de micro a partir de los puntos de interes: une pares de nodos importantes
 * (terminales, universidades, hospitales, aeropuerto, mercados) por las calles y toma como paradas
 * los puntos cercanos al trazado. Es determinista: los mismos datos dan las mismas lineas.
 */
public final class GeneradorLineas {
    static final double LAT_MIN = -15.55, LAT_MAX = -15.40, LON_MIN = -70.20, LON_MAX = -70.00;
    static final double DIST_MIN = 2500, DIST_MAX = 7500, DIST_IDEAL = 5000, SEPARACION_HUBS = 500;
    static final double RADIO_PARADA = 300, SEPARACION_PARADAS = 700;
    static final int MAX_LINEAS = 8, MAX_PARADAS_INTERMEDIAS = 6;

    private record Hub(Paradero p, int clase) { }   // clase: 0 terminal, 1 universidad, 2 hospital, 3 aeropuerto, 4 mercado

    private final GrafoVial grafo;

    public GeneradorLineas(GrafoVial grafo) { this.grafo = grafo; }

    public List<Linea> generar(List<Paradero> puntos) {
        List<Paradero> zona = puntos.stream().filter(GeneradorLineas::enZona).toList();
        List<Hub> hubs = elegirHubs(zona);
        List<int[]> pares = new ArrayList<>();
        for (int i = 0; i < hubs.size(); i++)
            for (int j = i + 1; j < hubs.size(); j++) {
                double d = distancia(hubs.get(i).p(), hubs.get(j).p());
                if (d >= DIST_MIN && d <= DIST_MAX) pares.add(new int[]{i, j});
            }
        // primero pares de clases distintas (lineas mas utiles), luego los de longitud cercana a 5 km
        pares.sort(Comparator.<int[]>comparingInt(x -> hubs.get(x[0]).clase() == hubs.get(x[1]).clase() ? 1 : 0)
                .thenComparingDouble(x -> Math.abs(distancia(hubs.get(x[0]).p(), hubs.get(x[1]).p()) - DIST_IDEAL)));

        int[] usos = new int[hubs.size()];
        List<Linea> lineas = new ArrayList<>();
        for (int[] par : pares) {
            if (lineas.size() >= MAX_LINEAS) break;
            if (usos[par[0]] >= 2 || usos[par[1]] >= 2) continue;
            Paradero a = hubs.get(par[0]).p(), b = hubs.get(par[1]).p();
            Linea l = construir(String.valueOf(lineas.size() + 1), a, b, zona);
            if (l == null) continue;
            usos[par[0]]++;
            usos[par[1]]++;
            lineas.add(l);
        }
        return lineas;
    }

    /** Linea a pedido entre dos puntos cualquiera (la crea un chofer). null si no hay ruta razonable por las calles. */
    public Linea personalizada(String id, Paradero a, Paradero b, List<Paradero> puntos) {
        return construir(id, a, b, puntos.stream().filter(GeneradorLineas::enZona).toList());
    }

    private Linea construir(String id, Paradero a, Paradero b, List<Paradero> zona) {
        int na = grafo.masCercano(a.lat(), a.lon(), 400), nb = grafo.masCercano(b.lat(), b.lon(), 400);
        if (na < 0 || nb < 0 || na == nb) return null;
        List<double[]> camino = grafo.camino(na, nb);
        if (camino == null || camino.size() < 2) return null;
        double[] acum = new double[camino.size()];
        for (int i = 1; i < camino.size(); i++) acum[i] = acum[i - 1] + GrafoVial.metros(camino.get(i - 1), camino.get(i));
        double total = acum[acum.length - 1];
        if (total > 1.6 * distancia(a, b)) return null;           // rodeo excesivo: descarta

        TreeMap<Double, Paradero> candidatas = new TreeMap<>();    // posicion en el trazado -> parada
        for (Paradero p : zona) {
            if (!esParada(p) || p.id().equals(a.id()) || p.id().equals(b.id())) continue;
            double mejorD = RADIO_PARADA;
            int k = -1;
            for (int i = 0; i < camino.size(); i++) {
                double d = GrafoVial.metros(p.lat(), p.lon(), camino.get(i)[0], camino.get(i)[1]);
                if (d < mejorD) { mejorD = d; k = i; }
            }
            if (k >= 0 && acum[k] > SEPARACION_PARADAS / 2 && acum[k] < total - SEPARACION_PARADAS / 2)
                candidatas.putIfAbsent(acum[k], p);
        }
        List<Paradero> paradas = new ArrayList<>();
        paradas.add(a);
        double ultimo = 0;
        Set<String> nombres = new java.util.HashSet<>(Set.of(clave(a.nombre()), clave(b.nombre())));
        for (var e : candidatas.entrySet()) {
            if (paradas.size() > MAX_PARADAS_INTERMEDIAS) break;
            if (e.getKey() - ultimo < SEPARACION_PARADAS || !nombres.add(clave(e.getValue().nombre()))) continue;
            paradas.add(e.getValue());
            ultimo = e.getKey();
        }
        paradas.add(b);
        return new Linea(id, a.nombre() + " ⇄ " + b.nombre(), Math.round(total), List.copyOf(paradas), List.copyOf(camino));
    }

    private List<Hub> elegirHubs(List<Paradero> zona) {
        List<Hub> res = new ArrayList<>();
        for (int clase = 0; clase <= 4; clase++) {
            final int c = clase;
            for (Paradero p : zona) {
                if (claseHub(p) != c) continue;
                boolean cerca = res.stream().anyMatch(h -> distancia(h.p(), p) < SEPARACION_HUBS);
                if (!cerca) res.add(new Hub(p, c));
            }
        }
        return res;
    }

    private static int claseHub(Paradero p) {
        String n = clave(p.nombre());
        if ("TRANSPORTE".equals(p.tipo()) && n.startsWith("terminal")) return 0;
        if ("EDUCACION".equals(p.tipo()) && n.startsWith("universidad")) return 1;
        if ("SALUD".equals(p.tipo()) && n.contains("hospital")) return 2;
        if ("POI".equals(p.tipo()) && (n.startsWith("aeropuerto") || n.startsWith("areopueto"))) return 3;
        if ("MERCADO".equals(p.tipo()) && n.startsWith("mercado")) return 4;
        return -1;
    }

    private static boolean esParada(Paradero p) {
        String n = clave(p.nombre());
        return switch (p.tipo()) {
            case "MERCADO", "SALUD", "TRANSPORTE", "INSTITUCION", "TURISMO" -> true;
            case "EDUCACION" -> n.startsWith("universidad") || n.startsWith("instituto") || n.startsWith("colegio mayor");
            case "POI" -> n.startsWith("plaza") || n.startsWith("parque") || n.startsWith("estadio")
                    || n.startsWith("coliseo") || n.startsWith("complejo");
            default -> false;
        };
    }

    private static boolean enZona(Paradero p) {
        return p.lat() >= LAT_MIN && p.lat() <= LAT_MAX && p.lon() >= LON_MIN && p.lon() <= LON_MAX;
    }

    private static double distancia(Paradero a, Paradero b) { return GrafoVial.metros(a.lat(), a.lon(), b.lat(), b.lon()); }

    private static String clave(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).trim();
    }
}
