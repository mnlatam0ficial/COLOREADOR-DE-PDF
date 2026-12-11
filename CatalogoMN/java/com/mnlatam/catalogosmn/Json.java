package com.mnlatam.catalogosmn;

import java.io.Closeable;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON sin librerías (Java puro): escribir Map/List/String/Number/Boolean/null
 * y leer en "streaming", para respaldos grandes con fotos en base64 sin llenar la memoria.
 */
final class Json {
    private Json() {}

    // ───────────────────────── Escribir ─────────────────────────

    static String escribir(Object v) {
        StringBuilder sb = new StringBuilder();
        escribir(sb, v);
        return sb.toString();
    }

    static void escribir(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String) {
            cadena(sb, (String) v);
        } else if (v instanceof Boolean) {
            sb.append(((Boolean) v) ? "true" : "false");
        } else if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) sb.append("null");
            else if (d == Math.rint(d) && Math.abs(d) < 1e15) sb.append((long) d);
            else sb.append(d);
        } else if (v instanceof Map) {
            sb.append('{');
            boolean primero = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!primero) sb.append(',');
                primero = false;
                cadena(sb, String.valueOf(e.getKey()));
                sb.append(':');
                escribir(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof Collection) {
            sb.append('[');
            boolean primero = true;
            for (Object o : (Collection<?>) v) {
                if (!primero) sb.append(',');
                primero = false;
                escribir(sb, o);
            }
            sb.append(']');
        } else {
            cadena(sb, v.toString());
        }
    }

    static void cadena(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (ch < 0x20 || ch == 0x2028 || ch == 0x2029) sb.append(String.format("\\u%04x", (int) ch));
                    else sb.append(ch);
            }
        }
        sb.append('"');
    }

    // ───────────────────────── Leer ─────────────────────────

    static Object leer(String s) throws IOException {
        try (Lector l = new Lector(new StringReader(s))) {
            Object v = l.valor();
            if (l.tipo() != 0) throw new IOException("JSON con texto de más");
            return v;
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> objeto(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    static List<Object> lista(Object o) {
        return o instanceof List ? (List<Object>) o : new ArrayList<>();
    }

    static String texto(Map<String, Object> m, String k) {
        Object o = m.get(k);
        if (o == null) return "";
        if (o instanceof Double) {
            double d = (Double) o;
            if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
        }
        return String.valueOf(o);
    }

    static long numero(Map<String, Object> m, String k, long porDefecto) {
        Object o = m.get(k);
        if (o instanceof Number) return ((Number) o).longValue();
        try {
            return Long.parseLong(String.valueOf(o).trim());
        } catch (Exception e) {
            return porDefecto;
        }
    }

    static boolean booleano(Map<String, Object> m, String k, boolean porDefecto) {
        Object o = m.get(k);
        return o instanceof Boolean ? (Boolean) o : porDefecto;
    }

    /** Lector en streaming: el que llama conoce la forma del JSON y va pidiendo cada parte. */
    static final class Lector implements Closeable {
        private final Reader in;
        private int guardado = -2; // -2 = nada guardado

        Lector(Reader in) {
            this.in = in;
        }

        private int leerChar() throws IOException {
            if (guardado != -2) {
                int c = guardado;
                guardado = -2;
                return c;
            }
            return in.read();
        }

        private int verChar() throws IOException {
            if (guardado == -2) guardado = in.read();
            return guardado;
        }

        private int saltarEspacios() throws IOException {
            int c;
            while ((c = verChar()) == ' ' || c == '\n' || c == '\r' || c == '\t') leerChar();
            return c;
        }

        private void esperar(char ch) throws IOException {
            int c = saltarEspacios();
            if (c != ch) throw new IOException("JSON: se esperaba '" + ch + "'");
            leerChar();
        }

        /** Primer carácter del siguiente valor ('{', '[', '"', 'n', 't', 'f', dígito o '-'); 0 al final. */
        char tipo() throws IOException {
            int c = saltarEspacios();
            return c < 0 ? 0 : (char) c;
        }

        void inicioObjeto() throws IOException { esperar('{'); }
        void finObjeto() throws IOException { esperar('}'); }
        void inicioArreglo() throws IOException { esperar('['); }
        void finArreglo() throws IOException { esperar(']'); }

        /** ¿Sigue otro elemento en el objeto/arreglo actual? Se come la coma. */
        boolean hayMas() throws IOException {
            int c = saltarEspacios();
            if (c == ',') {
                leerChar();
                c = saltarEspacios();
            }
            return c != '}' && c != ']' && c >= 0;
        }

        String nombre() throws IOException {
            String n = cadena();
            esperar(':');
            return n;
        }

        String cadena() throws IOException {
            esperar('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                int c = leerChar();
                if (c < 0) throw new IOException("JSON: texto sin cerrar");
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    int e = leerChar();
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u': {
                            int v = 0;
                            for (int i = 0; i < 4; i++) {
                                int h = Character.digit(leerChar(), 16);
                                if (h < 0) throw new IOException("JSON: \\u inválido");
                                v = v * 16 + h;
                            }
                            sb.append((char) v);
                            break;
                        }
                        default: throw new IOException("JSON: escape inválido");
                    }
                } else {
                    sb.append((char) c);
                }
            }
        }

        private String palabra() throws IOException {
            StringBuilder sb = new StringBuilder();
            int c;
            while ((c = verChar()) >= 0 && (Character.isLetterOrDigit(c) || c == '-' || c == '+' || c == '.')) {
                sb.append((char) leerChar());
            }
            return sb.toString();
        }

        /** Lee cualquier valor completo como Map/List/String/Double/Boolean/null. */
        Object valor() throws IOException {
            char t = tipo();
            switch (t) {
                case '{': {
                    Map<String, Object> m = new LinkedHashMap<>();
                    inicioObjeto();
                    while (hayMas()) {
                        String k = nombre();
                        m.put(k, valor());
                    }
                    finObjeto();
                    return m;
                }
                case '[': {
                    List<Object> l = new ArrayList<>();
                    inicioArreglo();
                    while (hayMas()) l.add(valor());
                    finArreglo();
                    return l;
                }
                case '"':
                    return cadena();
                case 0:
                    throw new IOException("JSON: se acabó el texto");
                default: {
                    String p = palabra();
                    if (p.equals("true")) return Boolean.TRUE;
                    if (p.equals("false")) return Boolean.FALSE;
                    if (p.equals("null")) return null;
                    try {
                        return Double.parseDouble(p);
                    } catch (NumberFormatException e) {
                        throw new IOException("JSON: valor inválido '" + p + "'");
                    }
                }
            }
        }

        /** Salta un valor sin guardarlo (por ejemplo, una foto en base64 que no se usa). */
        void saltar() throws IOException {
            char t = tipo();
            if (t == '{') {
                inicioObjeto();
                while (hayMas()) {
                    cadena();
                    esperar(':');
                    saltar();
                }
                finObjeto();
            } else if (t == '[') {
                inicioArreglo();
                while (hayMas()) saltar();
                finArreglo();
            } else if (t == '"') {
                esperar('"');
                int c;
                while ((c = leerChar()) != '"') {
                    if (c < 0) throw new IOException("JSON: texto sin cerrar");
                    if (c == '\\') leerChar();
                }
            } else if (t == 0) {
                throw new IOException("JSON: se acabó el texto");
            } else {
                // Si no hay una palabra válida (un carácter raro como @ en un archivo dañado), palabra() no avanza:
                // sin este error, el arreglo que la contiene se quedaba dando vueltas para siempre.
                if (palabra().isEmpty()) throw new IOException("JSON: valor inválido");
            }
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}
