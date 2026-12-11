package com.mnlatam.catalogosmn;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tus reglas para poner el precio en MXN sin escribirlo: la IA solo dice el nivel del artículo (1 a 5, según en
 * cuánto se consigue en internet) y su categoría; aquí cada nivel o categoría tiene tu precio. En Java puro.
 *
 * Qué regla gana: categoría + nivel → categoría → nivel. Si ninguna aplica, el precio no se toca.
 */
final class ReglasPrecio {
    static final int NIVELES = 5;
    /** Límites (en pesos) entre los niveles 1|2|3|4|5 de lo que vale en internet. */
    static final long[] RANGOS_INICIALES = {500, 1500, 3000, 6000};

    boolean activo = true;
    final long[] rangos = RANGOS_INICIALES.clone();
    /** Índices 1 a 5 (el 0 no se usa). */
    final Double[] porNivel = new Double[NIVELES + 1];
    final List<Categoria> categorias = new ArrayList<>();

    static final class Categoria {
        String nombre = "";
        Double todos;
        final Double[] porNivel = new Double[NIVELES + 1];

        boolean vacia() {
            if (todos != null) return false;
            for (Double d : porNivel) if (d != null) return false;
            return true;
        }

        boolean conNiveles() {
            for (Double d : porNivel) if (d != null) return true;
            return false;
        }
    }

    static final class Resultado {
        final double precio;
        /** De dónde salió: "Tenis · nivel 3", "Tenis" o "Nivel 3". */
        final String regla;

        Resultado(double precio, String regla) {
            this.precio = precio;
            this.regla = regla;
        }
    }

    static boolean nivelValido(int n) {
        return n >= 1 && n <= NIVELES;
    }

    Categoria categoria(String nombre) {
        String b = Textos.sinAcentos(nombre).trim();
        if (b.isEmpty()) return null;
        for (Categoria c : categorias) if (Textos.sinAcentos(c.nombre).trim().equals(b)) return c;
        return null;
    }

    Categoria categoriaOCrear(String nombre) {
        Categoria c = categoria(nombre);
        if (c != null) return c;
        c = new Categoria();
        c.nombre = Textos.capitalizar(Textos.corto(nombre, 30));
        categorias.add(c);
        return c;
    }

    /** El precio que dicen tus reglas para esa categoría y nivel, o null si ninguna aplica (o están apagadas). */
    Resultado precio(String categoria, int nivel) {
        if (!activo) return null;
        Categoria c = categoria(categoria);
        if (c != null) {
            if (nivelValido(nivel) && c.porNivel[nivel] != null) return new Resultado(c.porNivel[nivel], c.nombre + " · nivel " + nivel);
            if (c.todos != null) return new Resultado(c.todos, c.nombre);
        }
        if (nivelValido(nivel) && porNivel[nivel] != null) return new Resultado(porNivel[nivel], "Nivel " + nivel);
        return null;
    }

    boolean hayReglas() {
        for (int i = 1; i <= NIVELES; i++) if (porNivel[i] != null) return true;
        for (Categoria c : categorias) if (!c.vacia()) return true;
        return false;
    }

    /** Producto con precio automático: le pone el de tus reglas. true si cambió algo. */
    boolean aplicar(Producto p) {
        if (!p.precioAuto) return false;
        Resultado r = precio(p.categoria, p.nivel);
        if (r == null) return false;
        boolean cambio = p.precio == null || Math.abs(p.precio - r.precio) > 0.004 || !"MXN".equals(p.moneda);
        p.precio = r.precio;
        p.moneda = "MXN";
        return cambio;
    }

    /** Producto nuevo sin precio: si alguna regla aplica, toma ese precio y queda en automático. */
    boolean precioInicial(Producto p) {
        if (p.precio != null) return false;
        Resultado r = precio(p.categoria, p.nivel);
        if (r == null) return false;
        p.precio = r.precio;
        p.moneda = "MXN";
        p.precioAuto = true;
        return true;
    }

    // ───────────────────────── Rangos (lo que vale en internet) ─────────────────────────

    /** "hasta $500", "de $500 a $1,500", "más de $6,000". */
    String rango(int nivel) {
        if (nivel <= 1) return "hasta $" + Precios.numero(rangos[0]);
        if (nivel >= NIVELES) return "más de $" + Precios.numero(rangos[NIVELES - 2]);
        return "de $" + Precios.numero(rangos[nivel - 2]) + " a $" + Precios.numero(rangos[nivel - 1]);
    }

    /**
     * Un precio para empezar en cada nivel: la mitad de su rango (el nivel 1, la mitad de su tope; el 5, su piso + 25 %),
     * redondeado a $50 (o a $100 desde $1,000). Con los rangos de fábrica: 250 · 1,000 · 2,300 · 4,500 · 7,500.
     * Solo es una sugerencia para no empezar en blanco: el precio lo decides tú.
     */
    double sugerido(int nivel) {
        double v;
        if (nivel <= 1) v = rangos[0] / 2.0;
        else if (nivel >= NIVELES) v = rangos[NIVELES - 2] * 1.25;
        else v = (rangos[nivel - 2] + rangos[nivel - 1]) / 2.0;
        double paso = v >= 1000 ? 100 : 50;
        return Math.max(paso, Math.round(v / paso) * paso);
    }

    /** Para las instrucciones de la IA: "1 = hasta $500 · 2 = de $500 a $1,500 · …". */
    String paraIa() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= NIVELES; i++) {
            if (i > 1) sb.append(" · ");
            sb.append(i).append(" = ").append(rango(i));
        }
        return sb.toString();
    }

    /** Cuatro límites que suben (500 < 1,500 < 3,000 < 6,000). */
    static boolean rangosValidos(long[] r) {
        if (r == null || r.length != NIVELES - 1) return false;
        for (int i = 0; i < r.length; i++) {
            if (r[i] <= 0 || r[i] > 100_000_000L) return false;
            if (i > 0 && r[i] <= r[i - 1]) return false;
        }
        return true;
    }

    // ───────────────────────── Guardar y leer ─────────────────────────

    private static List<Object> niveles(Double[] d) {
        List<Object> l = new ArrayList<>();
        for (int i = 1; i <= NIVELES; i++) l.add(d[i]);
        return l;
    }

    private static void niveles(Object o, Double[] d) {
        List<Object> l = Json.lista(o);
        for (int i = 1; i <= NIVELES && i - 1 < l.size(); i++) d[i] = monto(l.get(i - 1));
    }

    private static Double monto(Object o) {
        if (o instanceof Number) {
            double v = ((Number) o).doubleValue();
            return v > 0 && v < 1e9 ? Math.round(v * 100) / 100.0 : null;
        }
        return o instanceof String ? Precios.leer((String) o) : null;
    }

    Map<String, Object> aMapa() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("activo", activo);
        List<Object> r = new ArrayList<>();
        for (long x : rangos) r.add(x);
        m.put("rangos", r);
        m.put("niveles", niveles(porNivel));
        List<Object> cs = new ArrayList<>();
        for (Categoria c : categorias) {
            if (c.vacia() || Textos.vacio(c.nombre)) continue;
            Map<String, Object> cm = new LinkedHashMap<>();
            cm.put("nombre", c.nombre);
            cm.put("todos", c.todos);
            if (c.conNiveles()) cm.put("niveles", niveles(c.porNivel));
            cs.add(cm);
        }
        m.put("categorias", cs);
        return m;
    }

    String aJson() {
        return Json.escribir(aMapa());
    }

    static ReglasPrecio deMapa(Map<String, Object> m) {
        ReglasPrecio r = new ReglasPrecio();
        if (m == null || m.isEmpty()) return r;
        r.activo = !(m.get("activo") instanceof Boolean) || (Boolean) m.get("activo");
        List<Object> rg = Json.lista(m.get("rangos"));
        if (rg.size() == NIVELES - 1) {
            long[] nuevos = new long[NIVELES - 1];
            for (int i = 0; i < nuevos.length; i++) nuevos[i] = rg.get(i) instanceof Number ? ((Number) rg.get(i)).longValue() : -1;
            if (rangosValidos(nuevos)) System.arraycopy(nuevos, 0, r.rangos, 0, nuevos.length);
        }
        niveles(m.get("niveles"), r.porNivel);
        for (Object o : Json.lista(m.get("categorias"))) {
            Map<String, Object> cm = Json.objeto(o);
            String nombre = Textos.limpio(Json.texto(cm, "nombre"));
            if (nombre.isEmpty() || r.categoria(nombre) != null) continue;
            Categoria c = new Categoria();
            c.nombre = Textos.corto(nombre, 30);
            c.todos = monto(cm.get("todos"));
            niveles(cm.get("niveles"), c.porNivel);
            if (!c.vacia()) r.categorias.add(c);
        }
        return r;
    }

    static ReglasPrecio de(String json) {
        if (json == null || json.trim().isEmpty()) return new ReglasPrecio();
        try {
            return deMapa(Json.objeto(Json.leer(json)));
        } catch (IOException | RuntimeException e) {
            return new ReglasPrecio();
        }
    }
}
