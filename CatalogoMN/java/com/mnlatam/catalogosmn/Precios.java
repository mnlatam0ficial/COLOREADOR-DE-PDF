package com.mnlatam.catalogosmn;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Leer y mostrar precios ("1,500", "$1.500", "1500.50 MXN") en Java puro. */
final class Precios {
    private Precios() {}

    private static final Pattern NUMERO = Pattern.compile("\\d[\\d.,]*");

    /** $1,500 · $1,499.50 · "Consultar" si no tiene precio. */
    static String formato(Double v) {
        return v == null ? "Consultar" : "$" + numero(v);
    }

    static String numero(double v) {
        long centavos = Math.round(v * 100);
        if (centavos % 100 == 0) return String.format(Locale.US, "%,d", centavos / 100);
        return String.format(Locale.US, "%,.2f", centavos / 100.0);
    }

    static String conMoneda(Double v, String moneda) {
        return v == null ? "Consultar" : formato(v) + " " + (Textos.vacio(moneda) ? "MXN" : moneda.trim());
    }

    /** Para mostrar en un campo de texto: 1500 → "1500", 1499.5 → "1499.50", sin precio → "". */
    static String paraEditar(Double v) {
        if (v == null) return "";
        long centavos = Math.round(v * 100);
        if (centavos % 100 == 0) return String.valueOf(centavos / 100);
        return String.format(Locale.US, "%.2f", centavos / 100.0);
    }

    /**
     * Lee lo que escribió el usuario. Entiende miles con coma o punto ("1,500", "1.500", "1.234,50").
     * Regresa null si no hay número o es 0 (se muestra "Consultar").
     */
    static Double leer(String texto) {
        if (texto == null) return null;
        Matcher m = NUMERO.matcher(texto);
        if (!m.find()) return null;
        String s = m.group();
        while (s.endsWith(".") || s.endsWith(",")) s = s.substring(0, s.length() - 1);
        int comas = contar(s, ','), puntos = contar(s, '.');
        if (comas > 0 && puntos > 0) {
            if (s.lastIndexOf(',') > s.lastIndexOf('.')) s = s.replace(".", "").replace(',', '.');
            else s = s.replace(",", "");
        } else if (comas > 0) {
            s = unSeparador(s, ',');
        } else if (puntos > 0) {
            s = unSeparador(s, '.');
        }
        try {
            double d = Double.parseDouble(s);
            if (Double.isNaN(d) || Double.isInfinite(d) || d <= 0 || d > 1e12) return null;
            return Math.round(d * 100) / 100.0;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** ¿El texto trae algo más que el precio? ("2x$300", "desde 500") — para no perder esa nota al importar. */
    static boolean traeNotas(String texto) {
        if (texto == null) return false;
        String t = Textos.sinAcentos(texto).replaceAll("mxn|usd|pesos|peso|mx|dlls|dls|\\$|\\s", "");
        Matcher m = NUMERO.matcher(t);
        if (!m.find()) return !t.isEmpty();
        return m.start() > 0 || m.end() < t.length();
    }

    private static String unSeparador(String s, char sep) {
        int n = contar(s, sep);
        int despues = s.length() - s.lastIndexOf(sep) - 1;
        if (n > 1 || despues == 3) return s.replace(String.valueOf(sep), "");
        return s.replace(sep, '.');
    }

    private static int contar(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++;
        return n;
    }
}
