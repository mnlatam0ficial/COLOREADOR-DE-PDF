package com.mnlatam.catalogosmn;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ficha técnica de un artículo, como la cartela de un museo: lo que la IA leyó grabado o impreso en la pieza
 * (etiquetas, códigos, caja) y lo que confirmó en internet. En Java puro (se prueba en la computadora).
 * Nunca lleva precios: el precio lo ponen tus reglas (ReglasPrecio).
 */
final class Ficha {
    static final String[] CLAVES = {"marca", "modelo", "variante", "medida", "codigo", "material", "anio", "origen"};
    static final String[] NOMBRES = {"Marca", "Modelo", "Color / versión", "Contenido", "Código", "Material", "Año", "Hecho en"};
    static final String[] PISTAS = {"Ej. Adidas", "Ej. Samba OG", "Ej. Core Black", "Ej. 100 ml", "Ej. B75807", "Ej. Piel y gamuza", "Ej. 2018", "Ej. Vietnam"};
    private static final int[] MAXIMO = {40, 60, 60, 30, 40, 80, 20, 30};
    static final int MAX_INSCRIPCIONES = 10;

    private final String[] valores = new String[CLAVES.length];
    /** Lo que se leyó tal cual en la pieza (códigos, "Made in…", contenido). */
    final List<String> inscripciones = new ArrayList<>();
    /** false = la IA no pudo confirmar qué pieza es (conviene revisarla). */
    boolean confirmada = true;

    Ficha() {
        Arrays.fill(valores, "");
    }

    static int indice(String clave) {
        for (int i = 0; i < CLAVES.length; i++) if (CLAVES[i].equals(clave)) return i;
        return -1;
    }

    String get(String clave) {
        int i = indice(clave);
        return i < 0 ? "" : valores[i];
    }

    void set(String clave, String valor) {
        int i = indice(clave);
        if (i < 0) return;
        String v = valor == null ? "" : valor.replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " ").trim();
        int max = MAXIMO[i];
        if (v.length() > max) {
            // Se corta en una palabra completa (si se puede)
            int espacio = v.lastIndexOf(' ', max);
            v = (espacio > max / 2 ? v.substring(0, espacio) : v.substring(0, max)).trim();
        }
        valores[i] = v;
    }

    boolean vacia() {
        for (String v : valores) if (!v.isEmpty()) return false;
        return inscripciones.isEmpty();
    }

    /** ¿Tiene algún dato de la ficha (sin contar las inscripciones)? */
    boolean conDatos() {
        for (String v : valores) if (!v.isEmpty()) return true;
        return false;
    }

    Ficha copia() {
        Ficha f = new Ficha();
        System.arraycopy(valores, 0, f.valores, 0, valores.length);
        f.inscripciones.addAll(inscripciones);
        f.confirmada = confirmada;
        return f;
    }

    /** Llena lo que falte con los datos de otra ficha (al juntar fotos del mismo artículo). */
    void completarCon(Ficha otra) {
        if (otra == null) return;
        for (int i = 0; i < valores.length; i++) if (valores[i].isEmpty()) valores[i] = otra.valores[i];
        for (String s : otra.inscripciones) {
            if (inscripciones.size() >= MAX_INSCRIPCIONES) break;
            if (!inscripciones.contains(s)) inscripciones.add(s);
        }
    }

    // ───────────────────────── Guardar y leer ─────────────────────────

    Map<String, Object> aMapa() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < CLAVES.length; i++) if (!valores[i].isEmpty()) m.put(CLAVES[i], valores[i]);
        if (!inscripciones.isEmpty()) m.put("inscripciones", new ArrayList<Object>(inscripciones));
        if (!confirmada) m.put("confirmada", false);
        return m;
    }

    static Ficha deMapa(Map<String, Object> m) {
        Ficha f = new Ficha();
        if (m == null) return f;
        for (String k : CLAVES) {
            Object v = m.get(k);
            if (v instanceof String) f.set(k, (String) v);
            else if (v instanceof Number) f.set(k, Json.texto(m, k));
        }
        for (Object o : Json.lista(m.get("inscripciones"))) {
            if (f.inscripciones.size() >= MAX_INSCRIPCIONES) break;
            if (!(o instanceof String)) continue;
            String s = Textos.corto(((String) o).replace('\n', ' ').trim(), 60);
            if (!s.isEmpty() && !f.inscripciones.contains(s)) f.inscripciones.add(s);
        }
        f.confirmada = !(m.get("confirmada") instanceof Boolean) || (Boolean) m.get("confirmada");
        return f;
    }

    /** "" si está vacía (así no ocupa nada en la base). */
    String aJson() {
        if (vacia() && confirmada) return "";
        return Json.escribir(aMapa());
    }

    static Ficha de(String json) {
        if (json == null || json.trim().isEmpty()) return new Ficha();
        try {
            return deMapa(Json.objeto(Json.leer(json)));
        } catch (IOException | RuntimeException e) {
            return new Ficha();
        }
    }

    // ───────────────────────── Para mostrar ─────────────────────────

    /** ¿El nombre ya dice este dato? (para no repetir la marca o el modelo debajo del nombre). */
    static boolean loDice(String nombre, String dato) {
        String n = " " + ImportarPdf.clave(nombre) + " ", d = ImportarPdf.clave(dato);
        return !d.isEmpty() && n.contains(" " + d + " ");
    }

    /**
     * Renglones [etiqueta, valor] para la ficha del PDF y de la pantalla: sin vacíos y sin repetir lo que ya
     * dice el nombre (la marca y el modelo casi siempre van en el nombre).
     */
    List<String[]> filas(String nombre, int max) {
        List<String[]> r = new ArrayList<>();
        for (int i = 0; i < CLAVES.length && r.size() < max; i++) {
            String v = valores[i];
            if (v.isEmpty()) continue;
            if ((i == 0 || i == 1) && loDice(nombre, v)) continue;
            r.add(new String[]{NOMBRES[i], v});
        }
        return r;
    }

    /** Una línea corta para las tarjetas: "Core Black · 100 ml · B75807". */
    String resumen(String nombre) {
        StringBuilder sb = new StringBuilder();
        for (String[] f : filas(nombre, 4)) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(f[1]);
        }
        return sb.toString();
    }
}
