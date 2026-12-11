package com.mnlatam.catalogosmn;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.util.Calendar;
import java.util.Locale;

/** Utilidades de texto en Java puro: fechas en español, WhatsApp, búsquedas sin acentos, nombres de archivo. */
final class Textos {
    private Textos() {}

    private static final String[] MESES = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio",
            "agosto", "septiembre", "octubre", "noviembre", "diciembre"};

    static boolean vacio(String s) {
        return s == null || s.trim().isEmpty();
    }

    static String limpio(String s) {
        return s == null ? "" : s.trim();
    }

    /** "MN LATAM" → {"MN", "LATAM"}: la primera palabra va en rojo en la portada y en las hojas. */
    static String[] primeraPalabra(String s) {
        String t = limpio(s).replaceAll("\\s+", " ");
        int esp = t.indexOf(' ');
        if (esp < 0) return new String[]{t, ""};
        return new String[]{t.substring(0, esp), t.substring(esp + 1)};
    }

    /** Minúsculas y sin acentos, para buscar "camion" y encontrar "Camión". */
    static String sinAcentos(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            if (Character.getType(ch) != Character.NON_SPACING_MARK) sb.append(ch);
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    static int comparar(String a, String b) {
        return sinAcentos(a).compareTo(sinAcentos(b));
    }

    static String soloDigitos(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') sb.append(ch);
        }
        return sb.toString();
    }

    /** Enlace que abre un chat de WhatsApp con el mensaje ya escrito. "" si no hay número. */
    static String enlaceWhatsApp(String numero, String mensaje) {
        String d = soloDigitos(numero);
        if (d.length() < 8) return "";
        String url = "https://wa.me/" + d;
        if (!vacio(mensaje)) {
            try {
                url += "?text=" + URLEncoder.encode(mensaje.trim(), "UTF-8").replace("+", "%20");
            } catch (UnsupportedEncodingException e) {
                // UTF-8 siempre existe
            }
        }
        return url;
    }

    /** "5215512345678" → "+52 1 55 1234 5678"; "525512345678" → "+52 55 1234 5678". */
    static String numeroBonito(String numero) {
        String d = soloDigitos(numero);
        if (d.isEmpty()) return "";
        if (d.length() == 12 && d.startsWith("52")) {
            return "+52 " + d.substring(2, 4) + " " + d.substring(4, 8) + " " + d.substring(8);
        }
        if (d.length() == 13 && d.startsWith("521")) {
            return "+52 1 " + d.substring(3, 5) + " " + d.substring(5, 9) + " " + d.substring(9);
        }
        if (d.length() == 10) {
            return d.substring(0, 2) + " " + d.substring(2, 6) + " " + d.substring(6);
        }
        return "+" + d;
    }

    /** ¿Le falta la lada del país? (10 dígitos = número local, wa.me no lo encuentra). */
    static boolean faltaLada(String numero) {
        return soloDigitos(numero).length() == 10;
    }

    static String fechaLarga(Calendar c) {
        return c.get(Calendar.DAY_OF_MONTH) + " de " + MESES[c.get(Calendar.MONTH)] + " de " + c.get(Calendar.YEAR);
    }

    static String fechaCorta(Calendar c) {
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** Nombre de archivo seguro: letras, números, espacios, guion y guion bajo (sin acentos). */
    static String nombreArchivo(String s) {
        String n = Normalizer.normalize(limpio(s), Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            if (Character.getType(ch) == Character.NON_SPACING_MARK) continue;
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_') {
                sb.append(ch);
            } else if (ch == ' ' || ch == '.' || ch == '/' || ch == ',') {
                sb.append(' ');
            }
        }
        String r = sb.toString().trim().replaceAll(" +", " ");
        if (r.length() > 60) r = r.substring(0, 60).trim();
        return r.isEmpty() ? "Catalogo" : r;
    }

    /** "tenis" → "Tenis". */
    static String capitalizar(String s) {
        String t = limpio(s);
        if (t.isEmpty()) return t;
        return t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
    }

    static String corto(String s, int max) {
        String t = limpio(s);
        return t.length() <= max ? t : t.substring(0, max).trim();
    }

    static String plural(int n, String uno, String varios) {
        return n + " " + (n == 1 ? uno : varios);
    }

    /** "hace 3 días" / "hoy" / "nunca". */
    static String hace(long momento, long ahora) {
        if (momento <= 0) return "nunca";
        long dias = (ahora - momento) / (24L * 60 * 60 * 1000);
        if (dias <= 0) return "hoy";
        if (dias == 1) return "ayer";
        return "hace " + dias + " días";
    }
}
