package com.mnlatam.catalogosmn;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Lector de PDF en Java puro (sin librerías): saca de cada hoja los textos con su posición y
 * tamaño de letra, y las fotos con el lugar donde se dibujaron. Sirve para recuperar los
 * artículos de catálogos viejos (los de la versión web, los de esta app o casi cualquier otro).
 *
 * Las coordenadas que entrega son "como se ve la hoja": en puntos, con el (0,0) arriba a la
 * izquierda y ya con la hoja girada si el PDF lo pide.
 */
final class PdfLector implements Closeable {

    // ═════════════════════════ Lo que entrega ═════════════════════════

    /** Un pedazo de texto en una línea. y = renglón base (desde arriba). */
    static final class Texto {
        String s;
        float x0;
        float x1;
        float y;
        float tam;
        boolean negrita;
        boolean horizontal = true;

        @Override
        public String toString() {
            return String.format(java.util.Locale.US, "[%.1f,%.1f %.1f→%.1f t%.1f%s] %s", y, x0, x0, x1, tam, negrita ? "B" : "", s);
        }
    }

    /** Una foto dibujada en la hoja. */
    static final class Imagen {
        int pagina;
        Object fuente;
        float x0;
        float y0;
        float x1;
        float y1;
        int ancho;
        int alto;
        boolean enLinea;
        /** Tamaño de la hoja donde está (para recortarla con el lector de Android). */
        float anchoHoja;
        float altoHoja;

        float area() {
            return Math.max(0, x1 - x0) * Math.max(0, y1 - y0);
        }

        /** Número de objeto en el PDF (para no repetir la misma foto), o -1. */
        int objeto() {
            return fuente instanceof Ref ? ((Ref) fuente).num : -1;
        }
    }

    static final class Pagina {
        int numero;
        float ancho;
        float alto;
        int rotacion;
        /** El texto está cifrado o en una fuente sin tabla de letras: no se puede leer. */
        boolean ilegible;
        final List<Texto> textos = new ArrayList<>();
        final List<Imagen> imagenes = new ArrayList<>();
    }

    /** Pixeles de una foto (ARGB), para las que no vienen en JPEG. */
    static final class Pixeles {
        final int ancho;
        final int alto;
        final int[] argb;

        Pixeles(int ancho, int alto, int[] argb) {
            this.ancho = ancho;
            this.alto = alto;
            this.argb = argb;
        }
    }

    static final class Ref {
        final int num;
        final int gen;

        Ref(int num, int gen) {
            this.num = num;
            this.gen = gen;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Ref && ((Ref) o).num == num && ((Ref) o).gen == gen;
        }

        @Override
        public int hashCode() {
            return num * 31 + gen;
        }
    }

    static final class Nombre {
        final String n;

        Nombre(String n) {
            this.n = n;
        }

        @Override
        public String toString() {
            return n;
        }
    }

    static final class Op {
        final String s;

        Op(String s) {
            this.s = s;
        }

        @Override
        public String toString() {
            return s;
        }
    }

    static final class Flujo {
        final Map<String, Object> dic;
        final long inicio;
        final int largo;
        final byte[] memoria;

        Flujo(Map<String, Object> dic, long inicio, int largo, byte[] memoria) {
            this.dic = dic;
            this.inicio = inicio;
            this.largo = largo;
            this.memoria = memoria;
        }
    }

    static final Object NULO = new Object();

    /** El PDF está roto de una forma que no se puede leer. */
    static final class Malo extends IOException {
        Malo(String m) {
            super(m);
        }
    }

    // ═════════════════════════ Abrir ═════════════════════════

    private final RandomAccessFile raf;
    private final long largo;
    private final Map<Integer, Long> posiciones = new HashMap<>();
    private final Map<Integer, int[]> enFlujos = new HashMap<>();
    private final Set<Integer> libres = new HashSet<>();
    private final Map<Integer, Object> cache = new HashMap<>();
    private final Map<Integer, Object[]> flujosDeObjetos = new HashMap<>();
    private final Set<Integer> resolviendo = new HashSet<>();
    private final Map<String, Object> trailer = new HashMap<>();
    private final List<Map<String, Object>> paginas = new ArrayList<>();
    private final Map<Object, Fuente> fuentes = new IdentityHashMap<>();
    private final Map<Integer, Fuente> fuentesPorObjeto = new HashMap<>();
    final boolean cifrado;

    /** Límite al descomprimir (así un PDF dañado o malicioso no se come la memoria). */
    static final int MAX_FLUJO = 48 * 1024 * 1024;

    PdfLector(File archivo) throws IOException {
        raf = new RandomAccessFile(archivo, "r");
        largo = raf.length();
        try {
            if (largo < 32) throw new Malo("El archivo está vacío o incompleto");
            byte[] cab = leerBytes(0, (int) Math.min(1024, largo));
            if (indice(cab, "%PDF-".getBytes(StandardCharsets.ISO_8859_1), 0) < 0) throw new Malo("Ese archivo no es un PDF");
            try {
                leerIndice();
            } catch (IOException | RuntimeException e) {
                posiciones.clear();
                enFlujos.clear();
                libres.clear();
                trailer.clear();
            }
            if (posiciones.isEmpty() || !(trailer.get("Root") instanceof Ref)) reconstruir();
            cifrado = trailer.get("Encrypt") != null && trailer.get("Encrypt") != NULO;
            juntarPaginas();
            if (paginas.isEmpty()) throw new Malo("No encontré hojas en ese PDF");
        } catch (IOException | RuntimeException e) {
            raf.close();
            throw e;
        }
    }

    @Override
    public void close() throws IOException {
        raf.close();
    }

    int totalPaginas() {
        return paginas.size();
    }

    /** "jsPDF 2.5.1", "Catalogo MN", "Microsoft Word"… o "". */
    String productor() {
        return textoInfo("Producer");
    }

    String titulo() {
        return textoInfo("Title");
    }

    private String textoInfo(String clave) {
        try {
            Map<String, Object> info = dic(resolver(trailer.get("Info")));
            Object v = resolver(info.get(clave));
            return v instanceof byte[] && !cifrado ? textoPdf((byte[]) v) : "";
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** Los datos exactos que este app guarda dentro de sus PDFs (desde la 1.2), o null. */
    String datosCatalogoMN() {
        try {
            Object v = resolver(dic(resolver(trailer.get("Root"))).get("MNCatalogo"));
            if (!(v instanceof Flujo)) return null;
            return new String(decodificar((Flujo) v, 8 * 1024 * 1024), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ═════════════════════════ Archivo ═════════════════════════

    private byte[] leerBytes(long pos, int n) throws IOException {
        byte[] b = new byte[Math.max(0, n)];
        raf.seek(pos);
        raf.readFully(b);
        return b;
    }

    private static int indice(byte[] b, byte[] patron, int desde) {
        outer:
        for (int i = Math.max(0, desde); i <= b.length - patron.length; i++) {
            for (int k = 0; k < patron.length; k++) if (b[i + k] != patron[k]) continue outer;
            return i;
        }
        return -1;
    }

    private static boolean coincide(byte[] b, int i, byte[] patron) {
        if (i < 0 || i + patron.length > b.length) return false;
        for (int k = 0; k < patron.length; k++) if (b[i + k] != patron[k]) return false;
        return true;
    }

    private static int ultimoIndice(byte[] b, byte[] patron) {
        outer:
        for (int i = b.length - patron.length; i >= 0; i--) {
            for (int k = 0; k < patron.length; k++) if (b[i + k] != patron[k]) continue outer;
            return i;
        }
        return -1;
    }

    // ═════════════════════════ Lector de símbolos ═════════════════════════

    /** Se acabó la ventana de bytes leída antes de terminar el objeto: hay que leer más. */
    private static final class FaltaVentana extends RuntimeException {
        FaltaVentana() {
            super(null, null, false, false);
        }
    }

    static final class Lex {
        final byte[] b;
        int p;
        final int fin;
        final boolean cortado;

        Lex(byte[] b, int p, int fin, boolean cortado) {
            this.b = b;
            this.p = p;
            this.fin = fin;
            this.cortado = cortado;
        }

        static boolean blanco(int c) {
            return c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32;
        }

        static boolean delimitador(int c) {
            return c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']' || c == '{' || c == '}' || c == '/' || c == '%';
        }

        private void falta() {
            if (cortado) throw new FaltaVentana();
        }

        void saltar() {
            while (p < fin) {
                int c = b[p] & 0xFF;
                if (blanco(c)) {
                    p++;
                } else if (c == '%') {
                    while (p < fin && b[p] != '\n' && b[p] != '\r') p++;
                } else {
                    return;
                }
            }
        }

        /** Siguiente símbolo: Double, Nombre, byte[] (cadena), Op, o null al final. */
        Object token() {
            saltar();
            if (p >= fin) {
                falta();
                return null;
            }
            int c = b[p] & 0xFF;
            switch (c) {
                case '(':
                    return cadena();
                case '/':
                    return nombre();
                case '[':
                    p++;
                    return new Op("[");
                case ']':
                    p++;
                    return new Op("]");
                case '{':
                    p++;
                    return new Op("{");
                case '}':
                    p++;
                    return new Op("}");
                case '<':
                    if (p + 1 < fin && b[p + 1] == '<') {
                        p += 2;
                        return new Op("<<");
                    }
                    if (p + 1 >= fin) falta();
                    return hexadecimal();
                case '>':
                    if (p + 1 < fin && b[p + 1] == '>') {
                        p += 2;
                        return new Op(">>");
                    }
                    if (p + 1 >= fin) falta();
                    p++;
                    return new Op(">");
                case ')':
                    p++;
                    return new Op(")");
                default:
                    break;
            }
            int ini = p;
            while (p < fin && !blanco(b[p] & 0xFF) && !delimitador(b[p] & 0xFF)) p++;
            if (p >= fin) falta();
            String s = new String(b, ini, p - ini, StandardCharsets.ISO_8859_1);
            Double n = numero(s);
            return n != null ? n : new Op(s);
        }

        static Double numero(String s) {
            int n = s.length();
            if (n == 0 || n > 40) return null;
            boolean digito = false;
            for (int i = 0; i < n; i++) {
                char ch = s.charAt(i);
                if (ch >= '0' && ch <= '9') digito = true;
                else if (!(ch == '.' || ((ch == '-' || ch == '+') && i == 0))) return null;
            }
            if (!digito) return null;
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException e) {
                return null;
            }
        }

        private Nombre nombre() {
            p++;
            ByteArrayOutputStream o = new ByteArrayOutputStream(16);
            while (p < fin) {
                int c = b[p] & 0xFF;
                if (blanco(c) || delimitador(c)) break;
                if (c == '#' && p + 2 < fin && hex(b[p + 1]) >= 0 && hex(b[p + 2]) >= 0) {
                    o.write(hex(b[p + 1]) * 16 + hex(b[p + 2]));
                    p += 3;
                } else {
                    o.write(c);
                    p++;
                }
            }
            if (p >= fin) falta();
            byte[] r = o.toByteArray();
            return new Nombre(new String(r, StandardCharsets.ISO_8859_1));
        }

        static int hex(int c) {
            if (c >= '0' && c <= '9') return c - '0';
            if (c >= 'a' && c <= 'f') return c - 'a' + 10;
            if (c >= 'A' && c <= 'F') return c - 'A' + 10;
            return -1;
        }

        private byte[] hexadecimal() {
            p++;
            ByteArrayOutputStream o = new ByteArrayOutputStream(32);
            int alto = -1;
            while (p < fin) {
                int c = b[p++] & 0xFF;
                if (c == '>') {
                    if (alto >= 0) o.write(alto << 4);
                    return o.toByteArray();
                }
                int v = hex(c);
                if (v < 0) continue;
                if (alto < 0) {
                    alto = v;
                } else {
                    o.write((alto << 4) | v);
                    alto = -1;
                }
            }
            falta();
            return o.toByteArray();
        }

        private byte[] cadena() {
            p++;
            ByteArrayOutputStream o = new ByteArrayOutputStream(32);
            int nivel = 1;
            while (p < fin) {
                int c = b[p++] & 0xFF;
                if (c == '\\') {
                    if (p >= fin) break;
                    int d = b[p++] & 0xFF;
                    switch (d) {
                        case 'n': o.write('\n'); break;
                        case 'r': o.write('\r'); break;
                        case 't': o.write('\t'); break;
                        case 'b': o.write('\b'); break;
                        case 'f': o.write('\f'); break;
                        case '\r':
                            if (p < fin && b[p] == '\n') p++;
                            break;
                        case '\n':
                            break;
                        default:
                            if (d >= '0' && d <= '7') {
                                int v = d - '0';
                                for (int k = 0; k < 2 && p < fin && b[p] >= '0' && b[p] <= '7'; k++) v = v * 8 + (b[p++] - '0');
                                o.write(v & 0xFF);
                            } else {
                                o.write(d);
                            }
                            break;
                    }
                } else if (c == '(') {
                    nivel++;
                    o.write(c);
                } else if (c == ')') {
                    if (--nivel == 0) return o.toByteArray();
                    o.write(c);
                } else {
                    o.write(c);
                }
            }
            falta();
            return o.toByteArray();
        }
    }

    /** Un valor completo: número, nombre, cadena, lista, diccionario, referencia (n g R), true/false/null u operador. */
    static Object valor(Lex lx, boolean conReferencias) {
        Object t = lx.token();
        if (t instanceof Op) {
            String s = ((Op) t).s;
            switch (s) {
                case "[": {
                    List<Object> l = new ArrayList<>();
                    while (true) {
                        int antes = lx.p;
                        Object v = valor(lx, conReferencias);
                        if (v == null) return l;
                        if (v instanceof Op) {
                            String o = ((Op) v).s;
                            if (o.equals("]")) return l;
                            if (o.equals(">>") || o.equals("endobj") || o.equals("stream")) {
                                lx.p = antes;
                                return l;
                            }
                            continue;
                        }
                        l.add(v);
                    }
                }
                case "<<": {
                    Map<String, Object> d = new LinkedHashMap<>();
                    while (true) {
                        Object k = lx.token();
                        if (k == null) return d;
                        if (k instanceof Op && ((Op) k).s.equals(">>")) return d;
                        if (!(k instanceof Nombre)) continue;
                        int antes = lx.p;
                        Object v = valor(lx, conReferencias);
                        if (v instanceof Op && ((Op) v).s.equals(">>")) {
                            d.put(((Nombre) k).n, NULO);
                            return d;
                        }
                        if (v instanceof Op && (((Op) v).s.equals("endobj") || ((Op) v).s.equals("stream"))) {
                            lx.p = antes;
                            return d;
                        }
                        d.put(((Nombre) k).n, v == null ? NULO : v);
                    }
                }
                case "true":
                    return Boolean.TRUE;
                case "false":
                    return Boolean.FALSE;
                case "null":
                    return NULO;
                default:
                    return t;
            }
        }
        if (conReferencias && t instanceof Double) {
            int antes = lx.p;
            try {
                Object t2 = lx.token();
                if (t2 instanceof Double) {
                    Object t3 = lx.token();
                    if (t3 instanceof Op && ((Op) t3).s.equals("R")) {
                        return new Ref(((Double) t).intValue(), ((Double) t2).intValue());
                    }
                }
            } catch (FaltaVentana f) {
                throw f;
            }
            lx.p = antes;
        }
        return t;
    }

    // ═════════════════════════ Objetos ═════════════════════════

    Object resolver(Object o) throws IOException {
        int vueltas = 0;
        while (o instanceof Ref && vueltas++ < 16) o = obtener(((Ref) o).num);
        return o == NULO ? null : o;
    }

    private Object obtener(int num) throws IOException {
        if (cache.containsKey(num)) return cache.get(num);
        if (!resolviendo.add(num)) return null;
        try {
            Object v = null;
            Long pos = posiciones.get(num);
            int[] ef = enFlujos.get(num);
            if (pos != null) {
                v = leerObjetoEn(pos, num);
            } else if (ef != null) {
                v = deFlujoDeObjetos(ef[0], ef[1], num);
            }
            if (cache.size() > 4000) cache.clear();
            cache.put(num, v);
            return v;
        } catch (FaltaVentana f) {
            return null;
        } finally {
            resolviendo.remove(num);
        }
    }

    private Object leerObjetoEn(long pos, int numEsperado) throws IOException {
        int ventana = 4096;
        while (true) {
            int n = (int) Math.min(ventana, largo - pos);
            if (n <= 0) return null;
            byte[] buf = leerBytes(pos, n);
            boolean cortado = pos + n < largo;
            Lex lx = new Lex(buf, 0, n, cortado);
            try {
                Object a = lx.token();
                Object g = lx.token();
                Object o = lx.token();
                if (!(a instanceof Double) || !(g instanceof Double) || !(o instanceof Op) || !((Op) o).s.equals("obj")) return null;
                if (numEsperado >= 0 && ((Double) a).intValue() != numEsperado) return null;
                Object v = valor(lx, true);
                if (v instanceof Map) {
                    int antes = lx.p;
                    Object s = lx.token();
                    if (s instanceof Op && ((Op) s).s.equals("stream")) {
                        int d = lx.p;
                        if (d < n && buf[d] == '\r') d++;
                        if (d < n && buf[d] == '\n') d++;
                        @SuppressWarnings("unchecked") Map<String, Object> dic = (Map<String, Object>) v;
                        return flujoEn(dic, pos + d);
                    }
                    lx.p = antes;
                }
                return v;
            } catch (FaltaVentana f) {
                if (!cortado || ventana >= 32 * 1024 * 1024) return null;
                ventana *= 4;
            }
        }
    }

    private Flujo flujoEn(Map<String, Object> dic, long inicio) throws IOException {
        long l = -1;
        Object lo = dic.get("Length");
        try {
            Object r = lo instanceof Ref ? resolver(lo) : lo;
            if (r instanceof Double) l = ((Double) r).longValue();
        } catch (IOException e) {
            l = -1;
        }
        if (l >= 0 && inicio + l <= largo && terminaEnEndstream(inicio + l)) return new Flujo(dic, inicio, (int) l, null);
        // La longitud no cuadra: se busca "endstream"
        long fin = buscarEndstream(inicio);
        if (fin < 0) fin = l >= 0 ? Math.min(largo, inicio + l) : largo;
        return new Flujo(dic, inicio, (int) Math.max(0, fin - inicio), null);
    }

    private boolean terminaEnEndstream(long pos) throws IOException {
        int n = (int) Math.min(32, largo - pos);
        if (n < 9) return false;
        byte[] b = leerBytes(pos, n);
        int i = 0;
        while (i < n && Lex.blanco(b[i] & 0xFF)) i++;
        return indice(b, "endstream".getBytes(StandardCharsets.ISO_8859_1), i) == i;
    }

    private long buscarEndstream(long desde) throws IOException {
        byte[] patron = "endstream".getBytes(StandardCharsets.ISO_8859_1);
        long pos = desde;
        int bloque = 256 * 1024;
        while (pos < largo) {
            int n = (int) Math.min(bloque + patron.length, largo - pos);
            byte[] b = leerBytes(pos, n);
            int i = indice(b, patron, 0);
            if (i >= 0) {
                long fin = pos + i;
                // sin el salto de línea de antes de "endstream"
                byte[] antes = leerBytes(Math.max(desde, fin - 2), (int) Math.min(2, fin - desde));
                int quitar = 0;
                if (antes.length >= 1 && antes[antes.length - 1] == '\n') quitar++;
                if (antes.length >= 2 && antes[antes.length - 2] == '\r' && quitar == 1) quitar++;
                else if (antes.length >= 1 && antes[antes.length - 1] == '\r') quitar = 1;
                return fin - quitar;
            }
            pos += bloque;
        }
        return -1;
    }

    private Object deFlujoDeObjetos(int numFlujo, int indiceEn, int num) throws IOException {
        Object[] fo = flujosDeObjetos.get(numFlujo);
        if (fo == null) {
            Object f = obtener(numFlujo);
            if (!(f instanceof Flujo)) return null;
            Flujo fl = (Flujo) f;
            byte[] datos = decodificar(fl, MAX_FLUJO);
            int n = (int) numero(fl.dic.get("N"), 0);
            int primero = (int) numero(fl.dic.get("First"), 0);
            Lex lx = new Lex(datos, 0, datos.length, false);
            int[] nums = new int[n];
            int[] offs = new int[n];
            for (int i = 0; i < n; i++) {
                Object a = lx.token();
                Object b = lx.token();
                if (!(a instanceof Double) || !(b instanceof Double)) break;
                nums[i] = ((Double) a).intValue();
                offs[i] = ((Double) b).intValue();
            }
            fo = new Object[]{datos, primero, nums, offs};
            if (flujosDeObjetos.size() > 32) flujosDeObjetos.clear();
            flujosDeObjetos.put(numFlujo, fo);
        }
        byte[] datos = (byte[]) fo[0];
        int primero = (Integer) fo[1];
        int[] nums = (int[]) fo[2];
        int[] offs = (int[]) fo[3];
        int i = indiceEn;
        if (i < 0 || i >= nums.length || nums[i] != num) {
            i = -1;
            for (int k = 0; k < nums.length; k++) if (nums[k] == num) i = k;
            if (i < 0) return null;
        }
        int ini = primero + offs[i];
        if (ini < 0 || ini >= datos.length) return null;
        return valor(new Lex(datos, ini, datos.length, false), true);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> dic(Object o) {
        if (o instanceof Map) return (Map<String, Object>) o;
        if (o instanceof Flujo) return ((Flujo) o).dic;
        return Collections.emptyMap();
    }

    @SuppressWarnings("unchecked")
    static List<Object> lista(Object o) {
        return o instanceof List ? (List<Object>) o : Collections.emptyList();
    }

    static double numero(Object o, double porDefecto) {
        return o instanceof Double ? (Double) o : porDefecto;
    }

    static String nombre(Object o) {
        return o instanceof Nombre ? ((Nombre) o).n : "";
    }

    // ═════════════════════════ Índice (xref) ═════════════════════════

    private void leerIndice() throws IOException {
        int n = (int) Math.min(2048, largo);
        byte[] cola = leerBytes(largo - n, n);
        int i = ultimoIndice(cola, "startxref".getBytes(StandardCharsets.ISO_8859_1));
        if (i < 0) throw new Malo("Sin startxref");
        Lex lx = new Lex(cola, i + 9, cola.length, false);
        Object v = lx.token();
        if (!(v instanceof Double)) throw new Malo("startxref raro");
        long pos = ((Double) v).longValue();
        Set<Long> vistos = new HashSet<>();
        boolean primero = true;
        while (pos > 0 && pos < largo && vistos.add(pos) && vistos.size() < 64) {
            Map<String, Object> t = leerSeccion(pos);
            if (t == null) {
                if (primero) throw new Malo("xref raro");
                break;
            }
            if (primero) {
                trailer.putAll(t);
                primero = false;
            } else {
                for (Map.Entry<String, Object> e : t.entrySet()) if (!trailer.containsKey(e.getKey())) trailer.put(e.getKey(), e.getValue());
            }
            Object stm = t.get("XRefStm");
            if (stm instanceof Double && vistos.add(((Double) stm).longValue())) leerSeccion(((Double) stm).longValue());
            Object prev = t.get("Prev");
            pos = prev instanceof Double ? ((Double) prev).longValue() : -1;
        }
        trailer.remove("Prev");
        trailer.remove("XRefStm");
    }

    private void registrar(int num, long pos) {
        if (num <= 0 || posiciones.containsKey(num) || enFlujos.containsKey(num) || libres.contains(num)) return;
        posiciones.put(num, pos);
    }

    private void registrarEnFlujo(int num, int flujo, int idx) {
        if (num <= 0 || posiciones.containsKey(num) || enFlujos.containsKey(num) || libres.contains(num)) return;
        enFlujos.put(num, new int[]{flujo, idx});
    }

    private void registrarLibre(int num) {
        if (num <= 0 || posiciones.containsKey(num) || enFlujos.containsKey(num)) return;
        libres.add(num);
    }

    /** Lee una tabla "xref" clásica o un flujo /XRef; regresa su trailer. */
    private Map<String, Object> leerSeccion(long pos) throws IOException {
        int ventana = 64 * 1024;
        while (true) {
            int n = (int) Math.min(ventana, largo - pos);
            byte[] buf = leerBytes(pos, n);
            boolean cortado = pos + n < largo;
            Lex lx = new Lex(buf, 0, n, cortado);
            try {
                lx.saltar();
                int ini = lx.p;
                Object t = lx.token();
                if (t instanceof Op && ((Op) t).s.equals("xref")) {
                    List<long[]> entradas = new ArrayList<>();
                    while (true) {
                        Object a = lx.token();
                        if (a instanceof Op && ((Op) a).s.equals("trailer")) break;
                        if (!(a instanceof Double)) return null;
                        Object c = lx.token();
                        if (!(c instanceof Double)) return null;
                        int inicio = ((Double) a).intValue(), cuantos = ((Double) c).intValue();
                        for (int k = 0; k < cuantos; k++) {
                            Object off = lx.token(), gen = lx.token(), tipo = lx.token();
                            if (!(off instanceof Double) || !(tipo instanceof Op)) return null;
                            entradas.add(new long[]{inicio + k, ((Double) off).longValue(), ((Op) tipo).s.equals("n") ? 1 : 0});
                        }
                    }
                    Object tr = valor(lx, true);
                    // Algunos PDFs numeran mal la primera subsección (empiezan en 1 en vez de 0)
                    boolean corrido = !entradas.isEmpty() && entradas.get(0)[0] == 1 && entradas.get(0)[1] == 0 && entradas.get(0)[2] == 0;
                    for (long[] e : entradas) {
                        int num = (int) e[0] - (corrido ? 1 : 0);
                        if (e[2] == 1) registrar(num, e[1]);
                        else registrarLibre(num);
                    }
                    return tr instanceof Map ? dic(tr) : new HashMap<>();
                }
                lx.p = ini;
                Object obj = leerObjetoEn(pos, -1);
                if (!(obj instanceof Flujo)) return null;
                Flujo f = (Flujo) obj;
                if (!"XRef".equals(nombre(f.dic.get("Type")))) return null;
                leerFlujoXref(f);
                return new HashMap<>(f.dic);
            } catch (FaltaVentana fv) {
                if (!cortado || ventana >= 64 * 1024 * 1024) return null;
                ventana *= 4;
            }
        }
    }

    private void leerFlujoXref(Flujo f) throws IOException {
        byte[] d = decodificar(f, MAX_FLUJO);
        List<Object> w = lista(f.dic.get("W"));
        if (w.size() < 3) return;
        int w1 = (int) numero(w.get(0), 1), w2 = (int) numero(w.get(1), 0), w3 = (int) numero(w.get(2), 0);
        int ancho = w1 + w2 + w3;
        if (ancho <= 0) return;
        List<Object> idx = lista(f.dic.get("Index"));
        if (idx.isEmpty()) {
            idx = new ArrayList<>();
            idx.add(0.0);
            idx.add(numero(f.dic.get("Size"), d.length / ancho));
        }
        int p = 0;
        for (int s = 0; s + 1 < idx.size(); s += 2) {
            int inicio = (int) numero(idx.get(s), 0), cuantos = (int) numero(idx.get(s + 1), 0);
            for (int k = 0; k < cuantos && p + ancho <= d.length; k++, p += ancho) {
                long tipo = w1 == 0 ? 1 : campo(d, p, w1);
                long b = campo(d, p + w1, w2);
                long c = campo(d, p + w1 + w2, w3);
                int num = inicio + k;
                if (tipo == 1) registrar(num, b);
                else if (tipo == 2) registrarEnFlujo(num, (int) b, (int) c);
                else if (tipo == 0) registrarLibre(num);
            }
        }
    }

    private static long campo(byte[] d, int p, int n) {
        long v = 0;
        for (int i = 0; i < n; i++) v = (v << 8) | (d[p + i] & 0xFF);
        return v;
    }

    /** Si el índice está roto, se recorre todo el archivo buscando "n g obj". */
    private void reconstruir() throws IOException {
        posiciones.clear();
        enFlujos.clear();
        libres.clear();
        cache.clear();
        int bloque = 1024 * 1024;
        byte[] obj = " obj".getBytes(StandardCharsets.ISO_8859_1);
        byte[] tra = "trailer".getBytes(StandardCharsets.ISO_8859_1);
        long ultimoTrailer = -1;
        for (long pos = 0; pos < largo; pos += bloque) {
            int n = (int) Math.min(bloque + 64, largo - pos);
            byte[] b = leerBytes(pos, n);
            for (int i = 0; i < Math.min(n, bloque); i++) {
                if (b[i] == 't' && coincide(b, i, tra)) ultimoTrailer = pos + i;
                if (b[i] != ' ' || !coincide(b, i, obj)) continue;
                if (i + obj.length < n && !Lex.blanco(b[i + obj.length] & 0xFF) && !Lex.delimitador(b[i + obj.length] & 0xFF)) continue;
                // hacia atrás: "num gen"
                int j = i - 1;
                while (j >= 0 && b[j] >= '0' && b[j] <= '9') j--;
                if (j == i - 1 || j < 0 || !Lex.blanco(b[j] & 0xFF)) continue;
                int finNum = j;
                int k = j - 1;
                while (k >= 0 && b[k] >= '0' && b[k] <= '9') k--;
                if (k == j - 1) continue;
                if (k >= 0 && !Lex.blanco(b[k] & 0xFF)) continue;
                try {
                    int num = Integer.parseInt(new String(b, k + 1, finNum - k - 1, StandardCharsets.ISO_8859_1));
                    posiciones.put(num, pos + k + 1); // las versiones nuevas quedan encima
                } catch (NumberFormatException ignorado) {
                    // número enorme: no es un objeto
                }
            }
        }
        // Objetos que viven dentro de flujos de objetos
        for (Integer num : new ArrayList<>(posiciones.keySet())) {
            Object o = obtener(num);
            if (o instanceof Flujo && "ObjStm".equals(nombre(((Flujo) o).dic.get("Type")))) {
                try {
                    Flujo fl = (Flujo) o;
                    byte[] datos = decodificar(fl, MAX_FLUJO);
                    Lex lx = new Lex(datos, 0, datos.length, false);
                    int cuantos = (int) numero(fl.dic.get("N"), 0);
                    for (int i = 0; i < cuantos; i++) {
                        Object a = lx.token();
                        Object b = lx.token();
                        if (!(a instanceof Double) || !(b instanceof Double)) break;
                        int n = ((Double) a).intValue();
                        if (!posiciones.containsKey(n) && !enFlujos.containsKey(n)) enFlujos.put(n, new int[]{num, i});
                    }
                } catch (IOException | RuntimeException ignorado) {
                    // flujo dañado
                }
            }
        }
        cache.clear();
        if (ultimoTrailer >= 0) {
            try {
                byte[] b = leerBytes(ultimoTrailer + 7, (int) Math.min(64 * 1024, largo - ultimoTrailer - 7));
                Object t = valor(new Lex(b, 0, b.length, false), true);
                if (t instanceof Map) trailer.putAll(dic(t));
            } catch (IOException | RuntimeException ignorado) {
                // sin trailer
            }
        }
        if (!(trailer.get("Root") instanceof Ref)) {
            for (Integer num : new ArrayList<>(posiciones.keySet())) {
                Object o = obtener(num);
                if (o instanceof Map && "Catalog".equals(nombre(dic(o).get("Type")))) {
                    trailer.put("Root", new Ref(num, 0));
                    break;
                }
            }
            if (!(trailer.get("Root") instanceof Ref)) {
                for (Map.Entry<Integer, int[]> e : enFlujos.entrySet()) {
                    Object o = obtener(e.getKey());
                    if (o instanceof Map && "Catalog".equals(nombre(dic(o).get("Type")))) {
                        trailer.put("Root", new Ref(e.getKey(), 0));
                        break;
                    }
                }
            }
        }
        if (!(trailer.get("Root") instanceof Ref)) throw new Malo("Ese PDF está dañado y no se puede leer");
    }

    // ═════════════════════════ Hojas ═════════════════════════

    private static final String[] HEREDABLES = {"Resources", "MediaBox", "CropBox", "Rotate"};

    private void juntarPaginas() throws IOException {
        Object raiz = resolver(trailer.get("Root"));
        Object pags = dic(raiz).get("Pages");
        recorrer(pags, new HashMap<>(), new HashSet<>(), 0);
    }

    private void recorrer(Object nodo, Map<String, Object> heredado, Set<Integer> vistos, int prof) throws IOException {
        if (prof > 48 || paginas.size() > 5000) return;
        if (nodo instanceof Ref && !vistos.add(((Ref) nodo).num)) return;
        Map<String, Object> d = dic(resolver(nodo));
        if (d.isEmpty()) return;
        Map<String, Object> h = new HashMap<>(heredado);
        for (String k : HEREDABLES) if (d.containsKey(k)) h.put(k, d.get(k));
        String tipo = nombre(d.get("Type"));
        Object kids = resolver(d.get("Kids"));
        if ("Pages".equals(tipo) || (kids instanceof List && !"Page".equals(tipo))) {
            for (Object k : lista(kids)) recorrer(k, h, vistos, prof + 1);
        } else {
            Map<String, Object> pg = new HashMap<>(d);
            for (String k : HEREDABLES) if (!pg.containsKey(k) && h.containsKey(k)) pg.put(k, h.get(k));
            paginas.add(pg);
        }
    }

    /**
     * Los números de objeto de lo que la hoja tiene en sus recursos XObject (sus fotos), sin leer el contenido:
     * rápido, para revisar que los números guardados en los datos del catálogo sigan apuntando a sus fotos.
     * -1 si alguna no tiene número.
     */
    Set<Integer> fotosDeHoja(int i) throws IOException {
        Set<Integer> r = new HashSet<>();
        if (i < 0 || i >= paginas.size()) return r;
        Map<String, Object> recursos = dic(resolver(paginas.get(i).get("Resources")));
        for (Object v : dic(resolver(recursos.get("XObject"))).values()) r.add(v instanceof Ref ? ((Ref) v).num : -1);
        return r;
    }

    /** Lee una hoja (0 = la primera). */
    Pagina pagina(int i) throws IOException {
        Map<String, Object> pd = paginas.get(i);
        Pagina pg = new Pagina();
        pg.numero = i + 1;
        float[] caja = caja(resolver(pd.get("CropBox")));
        if (caja == null) caja = caja(resolver(pd.get("MediaBox")));
        if (caja == null) caja = new float[]{0, 0, 612, 792};
        int rot = (int) numero(resolver(pd.get("Rotate")), 0);
        rot = ((rot % 360) + 360) % 360;
        rot = (rot / 90) * 90;
        pg.rotacion = rot;
        float w = caja[2] - caja[0], h = caja[3] - caja[1];
        pg.ancho = rot == 90 || rot == 270 ? h : w;
        pg.alto = rot == 90 || rot == 270 ? w : h;
        if (cifrado) {
            pg.ilegible = true;
            return pg;
        }
        Interprete it = new Interprete(pg, caja, rot);
        Map<String, Object> recursos = dic(resolver(pd.get("Resources")));
        byte[] contenido = contenido(pd.get("Contents"));
        it.ejecutar(contenido, recursos, 0);
        if (it.ilegibles > 0 && it.ilegibles * 2 >= it.legibles) pg.ilegible = true;
        return pg;
    }

    private float[] caja(Object o) throws IOException {
        List<Object> l = lista(o);
        if (l.size() < 4) return null;
        float[] v = new float[4];
        for (int k = 0; k < 4; k++) {
            Object x = resolver(l.get(k));
            if (!(x instanceof Double)) return null;
            v[k] = ((Double) x).floatValue();
        }
        float x0 = Math.min(v[0], v[2]), x1 = Math.max(v[0], v[2]), y0 = Math.min(v[1], v[3]), y1 = Math.max(v[1], v[3]);
        if (x1 - x0 < 1 || y1 - y0 < 1) return null;
        return new float[]{x0, y0, x1, y1};
    }

    private byte[] contenido(Object c) throws IOException {
        Object r = resolver(c);
        if (r instanceof Flujo) return decodificar((Flujo) r, MAX_FLUJO);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (Object x : lista(r)) {
            Object f = resolver(x);
            if (!(f instanceof Flujo)) continue;
            try {
                o.write(decodificar((Flujo) f, MAX_FLUJO));
                o.write('\n');
            } catch (IOException e) {
                // un pedazo dañado no tira toda la hoja
            }
            if (o.size() > MAX_FLUJO) break;
        }
        return o.toByteArray();
    }

    // ═════════════════════════ Fuentes ═════════════════════════

    static final class Fuente {
        String base = "";
        boolean negrita;
        boolean compuesta;
        boolean legible = true;
        String[] tabla = Glifos.WIN_ANSI;
        Map<Integer, String> aUnicode;
        List<int[]> rangos;
        float[] anchos;
        int primerCodigo;
        Map<Integer, Float> anchosCid;
        float anchoDefecto = 500;
        float escala = 0.001f;
        int[] estandar;
        float factorEstandar = 1f;

        String unicode(int codigo) {
            if (aUnicode != null) {
                String u = aUnicode.get(codigo);
                if (u != null) return u;
                if (compuesta) return "";
            }
            if (compuesta) return "";
            return codigo >= 0 && codigo < 256 ? tabla[codigo] : "";
        }

        float ancho(int codigo) {
            if (compuesta) {
                if (anchosCid != null) {
                    Float w = anchosCid.get(codigo);
                    if (w != null) return w;
                }
                return anchoDefecto;
            }
            if (anchos != null) {
                int i = codigo - primerCodigo;
                if (i >= 0 && i < anchos.length && anchos[i] > 0) return anchos[i];
            }
            if (estandar != null && codigo >= 0 && codigo < 256 && estandar[codigo] > 0) return estandar[codigo] * factorEstandar;
            return anchoDefecto;
        }
    }

    private Fuente fuente(Object ref) throws IOException {
        if (ref instanceof Ref) {
            Fuente f = fuentesPorObjeto.get(((Ref) ref).num);
            if (f != null) return f;
        }
        Object o = resolver(ref);
        if (o == null) return null;
        Fuente f = fuentes.get(o);
        if (f != null) return f;
        f = cargarFuente(dic(o));
        fuentes.put(o, f);
        if (ref instanceof Ref) fuentesPorObjeto.put(((Ref) ref).num, f);
        return f;
    }

    private Fuente cargarFuente(Map<String, Object> d) throws IOException {
        Fuente f = new Fuente();
        String subtipo = nombre(d.get("Subtype"));
        String base = nombre(d.get("BaseFont"));
        int mas = base.indexOf('+');
        if (mas == 6) base = base.substring(7);
        f.base = base;
        String bl = base.toLowerCase(java.util.Locale.ROOT);
        f.negrita = bl.contains("bold") || bl.contains("black") || bl.contains("heavy") || bl.contains("semibold") || bl.contains("demi");

        Map<String, Object> desc = dic(resolver(d.get("FontDescriptor")));
        Map<String, Object> descendiente = null;
        if ("Type0".equals(subtipo)) {
            List<Object> desc0 = lista(resolver(d.get("DescendantFonts")));
            if (!desc0.isEmpty()) {
                descendiente = dic(resolver(desc0.get(0)));
                desc = dic(resolver(descendiente.get("FontDescriptor")));
            }
        }
        if (numero(resolver(desc.get("FontWeight")), 400) >= 600) f.negrita = true;
        if ((((long) numero(resolver(desc.get("Flags")), 0)) & (1L << 18)) != 0) f.negrita = true;

        Object tu = resolver(d.get("ToUnicode"));
        if (tu instanceof Flujo) {
            try {
                leerCMap(decodificar((Flujo) tu, 4 * 1024 * 1024), f);
            } catch (IOException | RuntimeException e) {
                f.aUnicode = null;
            }
        }

        if ("Type0".equals(subtipo)) {
            f.compuesta = true;
            f.anchoDefecto = 1000;
            Object enc = resolver(d.get("Encoding"));
            if (enc instanceof Flujo && f.rangos == null) {
                try {
                    Fuente tmp = new Fuente();
                    leerCMap(decodificar((Flujo) enc, 1024 * 1024), tmp);
                    f.rangos = tmp.rangos;
                } catch (IOException | RuntimeException ignorado) {
                    // se queda en 2 bytes
                }
            }
            if (descendiente != null) {
                f.anchoDefecto = (float) numero(resolver(descendiente.get("DW")), 1000);
                f.anchosCid = anchosCid(lista(resolver(descendiente.get("W"))));
            }
            if (f.aUnicode == null || f.aUnicode.isEmpty()) f.legible = false;
            return f;
        }

        // Fuentes sencillas: tabla de letras según su codificación
        boolean simbolica = bl.contains("symbol") || bl.contains("dingbat") || bl.contains("wingding");
        String[] tabla = "TrueType".equals(subtipo) ? Glifos.WIN_ANSI : Glifos.ESTANDAR;
        Object enc = resolver(d.get("Encoding"));
        List<Object> diferencias = null;
        String nombreEnc = nombre(enc);
        if (enc instanceof Map) {
            nombreEnc = nombre(resolver(dic(enc).get("BaseEncoding")));
            diferencias = lista(resolver(dic(enc).get("Differences")));
        }
        if ("WinAnsiEncoding".equals(nombreEnc)) tabla = Glifos.WIN_ANSI;
        else if ("MacRomanEncoding".equals(nombreEnc)) tabla = Glifos.MAC_ROMAN;
        else if ("StandardEncoding".equals(nombreEnc)) tabla = Glifos.ESTANDAR;
        else if (nombreEnc.isEmpty() && (simbolica || "Type3".equals(subtipo))) tabla = Glifos.WIN_ANSI;
        if (diferencias != null && !diferencias.isEmpty()) {
            tabla = tabla.clone();
            int codigo = 0;
            for (Object x : diferencias) {
                if (x instanceof Double) {
                    codigo = ((Double) x).intValue();
                } else if (x instanceof Nombre) {
                    if (codigo >= 0 && codigo < 256) {
                        String u = Glifos.deNombre(((Nombre) x).n);
                        if (u != null) tabla[codigo] = u;
                    }
                    codigo++;
                }
            }
        }
        f.tabla = tabla;

        if ("Type3".equals(subtipo)) {
            List<Object> m = lista(resolver(d.get("FontMatrix")));
            if (m.size() >= 4) f.escala = (float) Math.abs(numero(resolver(m.get(0)), 0.001));
            f.anchoDefecto = 0;
        }
        List<Object> w = lista(resolver(d.get("Widths")));
        if (!w.isEmpty()) {
            f.primerCodigo = (int) numero(resolver(d.get("FirstChar")), 0);
            f.anchos = new float[w.size()];
            for (int i = 0; i < w.size(); i++) f.anchos[i] = (float) numero(resolver(w.get(i)), 0);
        }
        double faltante = numero(resolver(desc.get("MissingWidth")), -1);
        if (faltante > 0) f.anchoDefecto = (float) faltante;
        // Las 14 fuentes estándar no traen anchos: se usan los de Helvetica (Courier mide 600)
        if (f.anchos == null) {
            if (bl.contains("courier") || bl.contains("mono")) {
                f.anchoDefecto = 600;
            } else if (!simbolica) {
                f.estandar = f.negrita ? Helvetica.NEGRITA : Helvetica.NORMAL;
                if (bl.contains("times") || bl.contains("serif")) f.factorEstandar = 0.92f;
            }
        }
        return f;
    }

    private static Map<Integer, Float> anchosCid(List<Object> w) {
        Map<Integer, Float> r = new HashMap<>();
        int i = 0;
        while (i < w.size()) {
            Object a = w.get(i);
            if (!(a instanceof Double)) {
                i++;
                continue;
            }
            int c = ((Double) a).intValue();
            if (i + 1 < w.size() && w.get(i + 1) instanceof List) {
                List<Object> l = lista(w.get(i + 1));
                for (int k = 0; k < l.size() && k < 65536; k++) r.put(c + k, (float) numero(l.get(k), 0));
                i += 2;
            } else if (i + 2 < w.size()) {
                int c2 = (int) numero(w.get(i + 1), c);
                float v = (float) numero(w.get(i + 2), 0);
                for (int k = c; k <= c2 && k - c < 65536; k++) r.put(k, v);
                i += 3;
            } else {
                break;
            }
        }
        return r;
    }

    /** Lee una tabla CMap (ToUnicode): rangos de códigos y a qué letra va cada uno. */
    static void leerCMap(byte[] datos, Fuente f) {
        Lex lx = new Lex(datos, 0, datos.length, false);
        Map<Integer, String> m = new HashMap<>();
        List<int[]> rangos = new ArrayList<>();
        List<Object> pila = new ArrayList<>();
        while (true) {
            Object t = lx.token();
            if (t == null) break;
            if (!(t instanceof Op)) {
                pila.add(t);
                if (pila.size() > 64) pila.remove(0);
                continue;
            }
            String op = ((Op) t).s;
            pila.clear();
            if (op.equals("begincodespacerange")) {
                while (true) {
                    Object a = lx.token();
                    if (!(a instanceof byte[])) break;
                    Object b = lx.token();
                    if (!(b instanceof byte[])) break;
                    byte[] lo = (byte[]) a, hi = (byte[]) b;
                    rangos.add(new int[]{lo.length, (int) entero(lo), (int) entero(hi)});
                }
            } else if (op.equals("beginbfchar")) {
                while (true) {
                    Object a = lx.token();
                    if (!(a instanceof byte[])) break;
                    Object b = lx.token();
                    if (b instanceof byte[]) m.put((int) entero((byte[]) a), utf16((byte[]) b));
                    else if (b instanceof Nombre) {
                        String u = Glifos.deNombre(((Nombre) b).n);
                        if (u != null) m.put((int) entero((byte[]) a), u);
                    } else break;
                }
            } else if (op.equals("beginbfrange")) {
                while (true) {
                    Object a = lx.token();
                    if (!(a instanceof byte[])) break;
                    Object b = lx.token();
                    if (!(b instanceof byte[])) break;
                    int lo = (int) entero((byte[]) a), hi = (int) entero((byte[]) b);
                    if (hi < lo || hi - lo > 65535) hi = lo;
                    Object c = lx.token();
                    if (c instanceof byte[]) {
                        String inicio = utf16((byte[]) c);
                        if (inicio.isEmpty()) continue;
                        int ultimo = inicio.charAt(inicio.length() - 1);
                        String pre = inicio.substring(0, inicio.length() - 1);
                        for (int k = lo; k <= hi; k++) m.put(k, pre + (char) (ultimo + (k - lo)));
                    } else if (c instanceof Op && ((Op) c).s.equals("[")) {
                        int k = lo;
                        while (true) {
                            Object e = lx.token();
                            if (!(e instanceof byte[])) break;
                            if (k <= hi) m.put(k, utf16((byte[]) e));
                            k++;
                        }
                    } else {
                        break;
                    }
                }
            }
        }
        if (!m.isEmpty()) f.aUnicode = m;
        if (!rangos.isEmpty()) f.rangos = rangos;
    }

    private static long entero(byte[] b) {
        long v = 0;
        for (int i = 0; i < b.length && i < 4; i++) v = (v << 8) | (b[i] & 0xFF);
        return v;
    }

    private static String utf16(byte[] b) {
        if (b.length == 1) return String.valueOf((char) (b[0] & 0xFF));
        int n = b.length / 2 * 2;
        return new String(b, 0, n, StandardCharsets.UTF_16BE);
    }

    /** Texto de metadatos: UTF-16 con BOM, UTF-8 con BOM o PDFDocEncoding (≈ Latin-1). */
    static String textoPdf(byte[] b) {
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
        if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
            return new String(b, 3, b.length - 3, StandardCharsets.UTF_8);
        }
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(Glifos.WIN_ANSI[x & 0xFF]);
        return sb.toString();
    }

    // ═════════════════════════ Intérprete del contenido de la hoja ═════════════════════════

    private static float[] multiplicar(float[] m, float[] n) {
        return new float[]{
                m[0] * n[0] + m[1] * n[2], m[0] * n[1] + m[1] * n[3],
                m[2] * n[0] + m[3] * n[2], m[2] * n[1] + m[3] * n[3],
                m[4] * n[0] + m[5] * n[2] + n[4], m[4] * n[1] + m[5] * n[3] + n[5]};
    }

    private static final float[] IDENTIDAD = {1, 0, 0, 1, 0, 0};

    private final class Estado {
        float[] ctm = IDENTIDAD;
        Fuente fuente;
        float tam = 1;
        float tc;
        float tw;
        float tz = 1;
        float tl;
        float ts;

        Estado copia() {
            Estado e = new Estado();
            e.ctm = ctm;
            e.fuente = fuente;
            e.tam = tam;
            e.tc = tc;
            e.tw = tw;
            e.tz = tz;
            e.tl = tl;
            e.ts = ts;
            return e;
        }
    }

    private final class Interprete {
        final Pagina pg;
        final float[] caja;
        final int rot;
        Estado es = new Estado();
        final List<Estado> pila = new ArrayList<>();
        float[] tm = IDENTIDAD;
        float[] tlm = IDENTIDAD;
        final Set<Object> formas = new HashSet<>();
        int legibles;
        int ilegibles;
        // corrida de texto en curso
        StringBuilder corrida;
        float[] inicioCorrida;
        float tamCorrida;
        Fuente fuenteCorrida;
        int operaciones;

        Interprete(Pagina pg, float[] caja, int rot) {
            this.pg = pg;
            this.caja = caja;
            this.rot = rot;
        }

        /** Del espacio de la hoja (PDF) a como se ve: (0,0) arriba a la izquierda. */
        float[] vista(float x, float y) {
            float x0 = caja[0], y0 = caja[1], x1 = caja[2], y1 = caja[3];
            switch (rot) {
                case 90:
                    return new float[]{y - y0, x - x0};
                case 180:
                    return new float[]{x1 - x, y - y0};
                case 270:
                    return new float[]{y1 - y, x1 - x};
                default:
                    return new float[]{x - x0, y1 - y};
            }
        }

        void ejecutar(byte[] datos, Map<String, Object> recursos, int prof) {
            Lex lx = new Lex(datos, 0, datos.length, false);
            List<Object> ops = new ArrayList<>();
            while (operaciones < 400000) {
                Object v;
                try {
                    v = valor(lx, false);
                } catch (RuntimeException e) {
                    break;
                }
                if (v == null) break;
                if (!(v instanceof Op)) {
                    if (ops.size() < 64) ops.add(v);
                    continue;
                }
                String op = ((Op) v).s;
                operaciones++;
                try {
                    if (op.equals("BI")) {
                        imagenEnLinea(lx);
                    } else {
                        operar(op, ops, recursos, prof);
                    }
                } catch (IOException | RuntimeException e) {
                    // una instrucción rara no tira la hoja
                }
                ops.clear();
            }
            cerrarCorrida();
        }

        private float n(List<Object> ops, int i) {
            Object o = i < ops.size() ? ops.get(i) : null;
            return o instanceof Double ? ((Double) o).floatValue() : 0;
        }

        private void operar(String op, List<Object> ops, Map<String, Object> recursos, int prof) throws IOException {
            switch (op) {
                case "q":
                    if (pila.size() < 256) pila.add(es.copia());
                    break;
                case "Q":
                    cerrarCorrida();
                    if (!pila.isEmpty()) es = pila.remove(pila.size() - 1);
                    break;
                case "cm":
                    if (ops.size() >= 6) es.ctm = multiplicar(new float[]{n(ops, 0), n(ops, 1), n(ops, 2), n(ops, 3), n(ops, 4), n(ops, 5)}, es.ctm);
                    break;
                case "BT":
                    tm = IDENTIDAD;
                    tlm = IDENTIDAD;
                    break;
                case "ET":
                    cerrarCorrida();
                    break;
                case "Tf": {
                    cerrarCorrida();
                    Object nom = ops.isEmpty() ? null : ops.get(0);
                    Map<String, Object> fs = dic(resolver(recursos.get("Font")));
                    Object ref = nom instanceof Nombre ? fs.get(((Nombre) nom).n) : null;
                    Fuente f = ref == null ? null : fuente(ref);
                    es.fuente = f;
                    es.tam = n(ops, 1);
                    break;
                }
                case "Tc":
                    es.tc = n(ops, 0);
                    break;
                case "Tw":
                    es.tw = n(ops, 0);
                    break;
                case "Tz":
                    es.tz = n(ops, 0) / 100f;
                    break;
                case "TL":
                    es.tl = n(ops, 0);
                    break;
                case "Ts":
                    es.ts = n(ops, 0);
                    break;
                case "Td":
                    cerrarCorrida();
                    tlm = multiplicar(new float[]{1, 0, 0, 1, n(ops, 0), n(ops, 1)}, tlm);
                    tm = tlm;
                    break;
                case "TD":
                    cerrarCorrida();
                    es.tl = -n(ops, 1);
                    tlm = multiplicar(new float[]{1, 0, 0, 1, n(ops, 0), n(ops, 1)}, tlm);
                    tm = tlm;
                    break;
                case "Tm":
                    cerrarCorrida();
                    if (ops.size() >= 6) {
                        tlm = new float[]{n(ops, 0), n(ops, 1), n(ops, 2), n(ops, 3), n(ops, 4), n(ops, 5)};
                        tm = tlm;
                    }
                    break;
                case "T*":
                    cerrarCorrida();
                    siguienteLinea();
                    break;
                case "Tj":
                    if (!ops.isEmpty() && ops.get(0) instanceof byte[]) mostrar((byte[]) ops.get(0));
                    cerrarCorrida();
                    break;
                case "'":
                    cerrarCorrida();
                    siguienteLinea();
                    if (!ops.isEmpty() && ops.get(0) instanceof byte[]) mostrar((byte[]) ops.get(0));
                    cerrarCorrida();
                    break;
                case "\"":
                    cerrarCorrida();
                    es.tw = n(ops, 0);
                    es.tc = n(ops, 1);
                    siguienteLinea();
                    if (ops.size() >= 3 && ops.get(2) instanceof byte[]) mostrar((byte[]) ops.get(2));
                    cerrarCorrida();
                    break;
                case "TJ":
                    for (Object o : ops.isEmpty() ? Collections.emptyList() : lista(ops.get(0))) {
                        if (o instanceof byte[]) {
                            mostrar((byte[]) o);
                        } else if (o instanceof Double) {
                            float ajuste = ((Double) o).floatValue();
                            float em = -ajuste / 1000f;
                            if (em > 2.5f) cerrarCorrida();
                            else if (em > 0.18f && corrida != null && corrida.length() > 0 && corrida.charAt(corrida.length() - 1) != ' ') corrida.append(' ');
                            tm = multiplicar(new float[]{1, 0, 0, 1, em * es.tam * es.tz, 0}, tm);
                        }
                    }
                    cerrarCorrida();
                    break;
                case "Do":
                    if (!ops.isEmpty() && ops.get(0) instanceof Nombre) objeto(((Nombre) ops.get(0)).n, recursos, prof);
                    break;
                default:
                    break;
            }
        }

        private void siguienteLinea() {
            tlm = multiplicar(new float[]{1, 0, 0, 1, 0, -es.tl}, tlm);
            tm = tlm;
        }

        private float[] trm() {
            return multiplicar(multiplicar(new float[]{es.tam * es.tz, 0, 0, es.tam, 0, es.ts}, tm), es.ctm);
        }

        private void mostrar(byte[] s) {
            Fuente f = es.fuente;
            if (f == null) {
                f = new Fuente();
                f.estandar = Helvetica.NORMAL;
                es.fuente = f;
            }
            if (corrida != null && fuenteCorrida != f) cerrarCorrida();
            int i = 0;
            while (i < s.length) {
                int codigo;
                int nb = 1;
                if (f.compuesta) {
                    nb = largoCodigo(f, s, i);
                    codigo = 0;
                    for (int k = 0; k < nb && i + k < s.length; k++) codigo = (codigo << 8) | (s[i + k] & 0xFF);
                } else {
                    codigo = s[i] & 0xFF;
                }
                i += nb;
                String u = f.unicode(codigo);
                if (f.legible) legibles++;
                else ilegibles++;
                if (corrida == null) {
                    corrida = new StringBuilder();
                    float[] t = trm();
                    inicioCorrida = new float[]{t[4], t[5]};
                    tamCorrida = (float) Math.hypot(t[2], t[3]);
                    fuenteCorrida = f;
                }
                if (u != null) corrida.append(u);
                float w0 = f.ancho(codigo) * f.escala;
                float tx = (w0 * es.tam + es.tc + (nb == 1 && codigo == 32 ? es.tw : 0)) * es.tz;
                tm = multiplicar(new float[]{1, 0, 0, 1, tx, 0}, tm);
            }
        }

        private int largoCodigo(Fuente f, byte[] s, int i) {
            if (f.rangos != null) {
                for (int n = 1; n <= 4 && i + n <= s.length; n++) {
                    long v = 0;
                    for (int k = 0; k < n; k++) v = (v << 8) | (s[i + k] & 0xFF);
                    for (int[] r : f.rangos) if (r[0] == n && v >= r[1] && v <= r[2]) return n;
                }
            }
            return Math.min(2, s.length - i);
        }

        private void cerrarCorrida() {
            if (corrida == null) return;
            String s = Glifos.limpiar(corrida.toString());
            float[] t = trm();
            float[] a = vista(inicioCorrida[0], inicioCorrida[1]);
            float[] b = vista(t[4], t[5]);
            corrida = null;
            if (s.trim().isEmpty() || tamCorrida < 0.5f) return;
            Texto tx = new Texto();
            tx.s = s;
            float dx = b[0] - a[0], dy = b[1] - a[1];
            if (Math.abs(dy) > Math.abs(dx) * 0.35f && Math.abs(dx) + Math.abs(dy) > 0.5f) tx.horizontal = false;
            tx.x0 = Math.min(a[0], b[0]);
            tx.x1 = Math.max(a[0], b[0]);
            if (tx.x1 - tx.x0 < 0.1f) tx.x1 = tx.x0 + tamCorrida * 0.5f * s.length();
            tx.y = a[1];
            tx.tam = tamCorrida;
            tx.negrita = fuenteCorrida != null && fuenteCorrida.negrita;
            if (pg.textos.size() < 20000) pg.textos.add(tx);
        }

        private void objeto(String nombre, Map<String, Object> recursos, int prof) throws IOException {
            Map<String, Object> xs = dic(resolver(recursos.get("XObject")));
            Object ref = xs.get(nombre);
            Object o = resolver(ref);
            if (!(o instanceof Flujo)) return;
            Flujo f = (Flujo) o;
            String sub = nombre(f.dic.get("Subtype"));
            if ("Image".equals(sub)) {
                if (Boolean.TRUE.equals(resolver(f.dic.get("ImageMask")))) return;
                Imagen im = new Imagen();
                im.pagina = pg.numero;
                im.fuente = ref instanceof Ref ? ref : f;
                im.ancho = (int) numero(resolver(f.dic.get("Width")), 0);
                im.alto = (int) numero(resolver(f.dic.get("Height")), 0);
                ubicar(im);
                if (im.area() >= 4 && pg.imagenes.size() < 2000) pg.imagenes.add(im);
            } else if ("Form".equals(sub)) {
                if (prof >= 8 || !formas.add(f)) return;
                cerrarCorrida();
                Estado guardado = es.copia();
                float[] tmG = tm, tlmG = tlm;
                List<Object> mat = lista(resolver(f.dic.get("Matrix")));
                if (mat.size() >= 6) {
                    float[] m = new float[6];
                    for (int k = 0; k < 6; k++) m[k] = (float) numero(resolver(mat.get(k)), k == 0 || k == 3 ? 1 : 0);
                    es.ctm = multiplicar(m, es.ctm);
                }
                Map<String, Object> rf = dic(resolver(f.dic.get("Resources")));
                try {
                    ejecutar(decodificar(f, MAX_FLUJO), rf.isEmpty() ? recursos : rf, prof + 1);
                } catch (IOException e) {
                    // forma dañada
                }
                es = guardado;
                tm = tmG;
                tlm = tlmG;
                formas.remove(f);
            }
        }

        private void ubicar(Imagen im) {
            im.anchoHoja = pg.ancho;
            im.altoHoja = pg.alto;
            float[] c = es.ctm;
            float[][] esquinas = {{c[4], c[5]}, {c[0] + c[4], c[1] + c[5]}, {c[2] + c[4], c[3] + c[5]}, {c[0] + c[2] + c[4], c[1] + c[3] + c[5]}};
            im.x0 = Float.MAX_VALUE;
            im.y0 = Float.MAX_VALUE;
            im.x1 = -Float.MAX_VALUE;
            im.y1 = -Float.MAX_VALUE;
            for (float[] e : esquinas) {
                float[] v = vista(e[0], e[1]);
                im.x0 = Math.min(im.x0, v[0]);
                im.x1 = Math.max(im.x1, v[0]);
                im.y0 = Math.min(im.y0, v[1]);
                im.y1 = Math.max(im.y1, v[1]);
            }
            im.x0 = Math.max(0, im.x0);
            im.y0 = Math.max(0, im.y0);
            im.x1 = Math.min(pg.ancho, im.x1);
            im.y1 = Math.min(pg.alto, im.y1);
        }

        /** BI … ID datos EI: se anota dónde va y se brincan los datos. */
        private void imagenEnLinea(Lex lx) {
            Map<String, Object> d = new HashMap<>();
            while (true) {
                Object k = lx.token();
                if (k == null) return;
                if (k instanceof Op && ((Op) k).s.equals("ID")) break;
                if (k instanceof Nombre) d.put(((Nombre) k).n, valor(lx, false));
            }
            if (lx.p < lx.fin) lx.p++;
            int w = (int) numero(d.containsKey("W") ? d.get("W") : d.get("Width"), 0);
            int h = (int) numero(d.containsKey("H") ? d.get("H") : d.get("Height"), 0);
            Object filtro = d.containsKey("F") ? d.get("F") : d.get("Filter");
            boolean mascara = Boolean.TRUE.equals(d.get("IM")) || Boolean.TRUE.equals(d.get("ImageMask"));
            int bpc = (int) numero(d.containsKey("BPC") ? d.get("BPC") : d.get("BitsPerComponent"), mascara ? 1 : 8);
            Object cs = d.containsKey("CS") ? d.get("CS") : d.get("ColorSpace");
            String csn = nombre(cs);
            int comps = csn.equals("G") || csn.equals("DeviceGray") || mascara ? 1 : csn.equals("CMYK") || csn.equals("DeviceCMYK") ? 4 : 3;
            if (filtro == null && w > 0 && h > 0 && !(cs instanceof List)) {
                long bytes = (long) h * ((w * (long) comps * bpc + 7) / 8);
                if (bytes > 0 && lx.p + bytes <= lx.fin) lx.p += (int) bytes;
            }
            // hasta "EI" rodeado de espacios
            while (lx.p + 1 < lx.fin) {
                if (lx.b[lx.p] == 'E' && lx.b[lx.p + 1] == 'I' && (lx.p == 0 || Lex.blanco(lx.b[lx.p - 1] & 0xFF))
                        && (lx.p + 2 >= lx.fin || Lex.blanco(lx.b[lx.p + 2] & 0xFF))) {
                    lx.p += 2;
                    break;
                }
                lx.p++;
            }
            if (mascara) return;
            Imagen im = new Imagen();
            im.pagina = pg.numero;
            im.enLinea = true;
            im.ancho = w;
            im.alto = h;
            ubicar(im);
            if (im.area() >= 4 && pg.imagenes.size() < 2000) pg.imagenes.add(im);
        }
    }

    // ═════════════════════════ Flujos: filtros ═════════════════════════

    private byte[] crudo(Flujo f, int limite) throws IOException {
        if (f.memoria != null) return f.memoria;
        if (f.largo > limite) throw new Malo("Flujo demasiado grande");
        return leerBytes(f.inicio, f.largo);
    }

    private List<String> filtros(Map<String, Object> d) throws IOException {
        List<String> r = new ArrayList<>();
        Object fo = resolver(d.get("Filter"));
        if (fo instanceof Nombre) r.add(((Nombre) fo).n);
        else for (Object x : lista(fo)) r.add(nombre(resolver(x)));
        return r;
    }

    private List<Map<String, Object>> parametros(Map<String, Object> d, int n) throws IOException {
        List<Map<String, Object>> r = new ArrayList<>();
        Object po = resolver(d.get("DecodeParms"));
        if (po instanceof Map) r.add(dic(po));
        else for (Object x : lista(po)) r.add(dic(resolver(x)));
        while (r.size() < n) r.add(Collections.<String, Object>emptyMap());
        return r;
    }

    /** Los datos del flujo ya descomprimidos. Falla si usa un filtro de imagen (JPEG y similares). */
    byte[] decodificar(Flujo f, int limite) throws IOException {
        byte[] d = crudo(f, limite);
        List<String> fs = filtros(f.dic);
        List<Map<String, Object>> ps = parametros(f.dic, fs.size());
        for (int i = 0; i < fs.size(); i++) d = aplicar(fs.get(i), ps.get(i), d, limite);
        return d;
    }

    private byte[] aplicar(String filtro, Map<String, Object> p, byte[] d, int limite) throws IOException {
        switch (filtro) {
            case "FlateDecode":
            case "Fl":
                return predictor(inflar(d, limite), p);
            case "LZWDecode":
            case "LZW":
                return predictor(lzw(d, (int) numero(resolver(p.get("EarlyChange")), 1), limite), p);
            case "ASCIIHexDecode":
            case "AHx":
                return asciiHex(d);
            case "ASCII85Decode":
            case "A85":
                return ascii85(d);
            case "RunLengthDecode":
            case "RL":
                return runLength(d, limite);
            case "Crypt":
                return d;
            default:
                throw new Malo("Filtro de imagen " + filtro);
        }
    }

    static byte[] inflar(byte[] d, int limite) throws IOException {
        byte[] r = inflar(d, limite, false);
        if (r == null) r = inflar(d, limite, true);
        if (r == null) throw new Malo("Datos comprimidos dañados");
        return r;
    }

    private static byte[] inflar(byte[] d, int limite, boolean sinCabecera) {
        Inflater inf = new Inflater(sinCabecera);
        try {
            inf.setInput(d);
            ByteArrayOutputStream o = new ByteArrayOutputStream(Math.min(limite, Math.max(1024, d.length * 4)));
            byte[] buf = new byte[64 * 1024];
            while (!inf.finished()) {
                int n;
                try {
                    n = inf.inflate(buf);
                } catch (DataFormatException e) {
                    // Datos dañados al final: se queda lo que sí salió (muy común en PDFs viejos)
                    return o.size() > 0 ? o.toByteArray() : null;
                }
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break;
                }
                o.write(buf, 0, n);
                if (o.size() > limite) throw new IllegalStateException("Flujo demasiado grande");
            }
            return o.size() > 0 || d.length == 0 ? o.toByteArray() : (inf.finished() ? o.toByteArray() : null);
        } finally {
            inf.end();
        }
    }

    private byte[] predictor(byte[] d, Map<String, Object> p) throws IOException {
        int pred = (int) numero(resolver(p.get("Predictor")), 1);
        if (pred < 2) return d;
        int colores = Math.max(1, (int) numero(resolver(p.get("Colors")), 1));
        int bpc = Math.max(1, (int) numero(resolver(p.get("BitsPerComponent")), 8));
        int columnas = Math.max(1, (int) numero(resolver(p.get("Columns")), 1));
        int bpp = Math.max(1, colores * bpc / 8);
        int fila = (colores * bpc * columnas + 7) / 8;
        if (pred == 2) {
            if (bpc != 8) return d;
            byte[] r = d.clone();
            for (int y = 0; y + fila <= r.length; y += fila) {
                for (int x = bpp; x < fila; x++) r[y + x] = (byte) (r[y + x] + r[y + x - bpp]);
            }
            return r;
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream(d.length);
        byte[] prev = new byte[fila];
        byte[] cur = new byte[fila];
        int i = 0;
        while (i < d.length) {
            int tipo = d[i++] & 0xFF;
            int n = Math.min(fila, d.length - i);
            System.arraycopy(d, i, cur, 0, n);
            for (int k = n; k < fila; k++) cur[k] = 0;
            i += n;
            for (int x = 0; x < fila; x++) {
                int a = x >= bpp ? cur[x - bpp] & 0xFF : 0;
                int b = prev[x] & 0xFF;
                int c = x >= bpp ? prev[x - bpp] & 0xFF : 0;
                int v = cur[x] & 0xFF;
                switch (tipo) {
                    case 1: v += a; break;
                    case 2: v += b; break;
                    case 3: v += (a + b) / 2; break;
                    case 4: {
                        int pp = a + b - c, pa = Math.abs(pp - a), pb = Math.abs(pp - b), pc = Math.abs(pp - c);
                        v += pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
                        break;
                    }
                    default:
                        break;
                }
                cur[x] = (byte) v;
            }
            o.write(cur, 0, n);
            byte[] t = prev;
            prev = cur;
            cur = t;
        }
        return o.toByteArray();
    }

    static byte[] lzw(byte[] d, int temprano, int limite) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(d.length * 3);
        byte[][] tabla = new byte[4096][];
        for (int i = 0; i < 256; i++) tabla[i] = new byte[]{(byte) i};
        int siguiente = 258, bits = 9;
        long buffer = 0;
        int enBuffer = 0;
        byte[] anterior = null;
        for (byte x : d) {
            buffer = (buffer << 8) | (x & 0xFF);
            enBuffer += 8;
            while (enBuffer >= bits) {
                int codigo = (int) ((buffer >> (enBuffer - bits)) & ((1 << bits) - 1));
                enBuffer -= bits;
                if (codigo == 256) {
                    siguiente = 258;
                    bits = 9;
                    anterior = null;
                    continue;
                }
                if (codigo == 257) return o.toByteArray();
                byte[] entrada;
                if (codigo < siguiente && tabla[codigo] != null) {
                    entrada = tabla[codigo];
                } else if (anterior != null) {
                    entrada = new byte[anterior.length + 1];
                    System.arraycopy(anterior, 0, entrada, 0, anterior.length);
                    entrada[anterior.length] = anterior[0];
                } else {
                    return o.toByteArray();
                }
                o.write(entrada, 0, entrada.length);
                if (o.size() > limite) return o.toByteArray();
                if (anterior != null && siguiente < 4096) {
                    byte[] nueva = new byte[anterior.length + 1];
                    System.arraycopy(anterior, 0, nueva, 0, anterior.length);
                    nueva[anterior.length] = entrada[0];
                    tabla[siguiente++] = nueva;
                }
                anterior = entrada;
                if (siguiente + temprano >= (1 << bits) && bits < 12) bits++;
            }
        }
        return o.toByteArray();
    }

    static byte[] asciiHex(byte[] d) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(d.length / 2 + 1);
        int alto = -1;
        for (byte x : d) {
            if (x == '>') break;
            int v = Lex.hex(x);
            if (v < 0) continue;
            if (alto < 0) {
                alto = v;
            } else {
                o.write((alto << 4) | v);
                alto = -1;
            }
        }
        if (alto >= 0) o.write(alto << 4);
        return o.toByteArray();
    }

    static byte[] ascii85(byte[] d) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(d.length);
        int[] g = new int[5];
        int n = 0;
        int i = 0;
        if (d.length >= 2 && d[0] == '<' && d[1] == '~') i = 2;
        for (; i < d.length; i++) {
            int c = d[i] & 0xFF;
            if (c == '~') break;
            if (Lex.blanco(c)) continue;
            if (c == 'z' && n == 0) {
                o.write(0);
                o.write(0);
                o.write(0);
                o.write(0);
                continue;
            }
            if (c < '!' || c > 'u') continue;
            g[n++] = c - '!';
            if (n == 5) {
                long v = 0;
                for (int k = 0; k < 5; k++) v = v * 85 + g[k];
                o.write((int) (v >>> 24));
                o.write((int) (v >>> 16));
                o.write((int) (v >>> 8));
                o.write((int) v);
                n = 0;
            }
        }
        if (n > 1) {
            for (int k = n; k < 5; k++) g[k] = 84;
            long v = 0;
            for (int k = 0; k < 5; k++) v = v * 85 + g[k];
            for (int k = 0; k < n - 1; k++) o.write((int) (v >>> (24 - 8 * k)));
        }
        return o.toByteArray();
    }

    static byte[] runLength(byte[] d, int limite) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(d.length * 2);
        int i = 0;
        while (i < d.length && o.size() < limite) {
            int l = d[i++] & 0xFF;
            if (l == 128) break;
            if (l < 128) {
                int n = Math.min(l + 1, d.length - i);
                o.write(d, i, n);
                i += n;
            } else if (i < d.length) {
                for (int k = 0; k < 257 - l; k++) o.write(d[i]);
                i++;
            }
        }
        return o.toByteArray();
    }

    // ═════════════════════════ Fotos ═════════════════════════

    private Flujo flujoDe(Imagen im) throws IOException {
        if (im == null || im.enLinea) return null;
        Object o = im.fuente instanceof Ref ? resolver(im.fuente) : im.fuente;
        return o instanceof Flujo ? (Flujo) o : null;
    }

    /** Cuántos colores usa la foto (1 gris, 3 RGB, 4 CMYK), o 0 si es un espacio raro. */
    private int componentes(Object cs) throws IOException {
        Object c = resolver(cs);
        if (c instanceof Nombre) {
            switch (((Nombre) c).n) {
                case "DeviceGray": case "CalGray": case "G":
                    return 1;
                case "DeviceRGB": case "CalRGB": case "RGB": case "Lab":
                    return 3;
                case "DeviceCMYK": case "CMYK":
                    return 4;
                default:
                    return 0;
            }
        }
        List<Object> l = lista(c);
        if (l.isEmpty()) return 0;
        String tipo = nombre(resolver(l.get(0)));
        if (tipo.equals("ICCBased") && l.size() > 1) {
            Object s = resolver(l.get(1));
            return (int) numero(resolver(dic(s).get("N")), 3);
        }
        if (tipo.equals("CalRGB") || tipo.equals("Lab")) return 3;
        if (tipo.equals("CalGray")) return 1;
        if (tipo.equals("Indexed") || tipo.equals("I")) return 1;
        return 0;
    }

    /** Una foto por su número de objeto (los datos guardados por esta app dicen qué fotos son de cada producto). */
    Imagen imagen(int objeto) {
        Imagen im = new Imagen();
        im.fuente = new Ref(objeto, 0);
        return im;
    }

    /** El JPEG tal cual viene dentro del PDF (fotos JPEG en color o gris), o null si la foto es de otro tipo. */
    byte[] jpeg(Imagen im) throws IOException {
        Flujo f = flujoDe(im);
        if (f == null) return null;
        List<String> fs = filtros(f.dic);
        if (fs.isEmpty()) return null;
        String ultimo = fs.get(fs.size() - 1);
        if (!ultimo.equals("DCTDecode") && !ultimo.equals("DCT")) return null;
        int comps = componentes(f.dic.get("ColorSpace"));
        if (comps != 1 && comps != 3) return null;
        byte[] d = crudo(f, MAX_FLUJO);
        List<Map<String, Object>> ps = parametros(f.dic, fs.size());
        for (int i = 0; i < fs.size() - 1; i++) d = aplicar(fs.get(i), ps.get(i), d, MAX_FLUJO);
        if (d.length < 4 || (d[0] & 0xFF) != 0xFF || (d[1] & 0xFF) != 0xD8) return null;
        return d;
    }

    /** Los pixeles de una foto comprimida sin JPEG (por ejemplo las PNG de jsPDF), sobre fondo blanco. null si no se puede. */
    Pixeles pixeles(Imagen im) throws IOException {
        Flujo f = flujoDe(im);
        if (f == null) return null;
        int w = (int) numero(resolver(f.dic.get("Width")), 0), h = (int) numero(resolver(f.dic.get("Height")), 0);
        if (w <= 0 || h <= 0 || (long) w * h > 9_000_000L) return null;
        for (String x : filtros(f.dic)) {
            if (!(x.equals("FlateDecode") || x.equals("Fl") || x.equals("LZWDecode") || x.equals("LZW") || x.equals("ASCIIHexDecode")
                    || x.equals("AHx") || x.equals("ASCII85Decode") || x.equals("A85") || x.equals("RunLengthDecode") || x.equals("RL"))) {
                return null;
            }
        }
        int bpc = (int) numero(resolver(f.dic.get("BitsPerComponent")), 8);
        if (bpc != 1 && bpc != 2 && bpc != 4 && bpc != 8 && bpc != 16) return null;
        Object cs = resolver(f.dic.get("ColorSpace"));
        int[] paleta = null;
        int comps;
        List<Object> lcs = lista(cs);
        if (!lcs.isEmpty() && (nombre(resolver(lcs.get(0))).equals("Indexed") || nombre(resolver(lcs.get(0))).equals("I")) && lcs.size() >= 4) {
            int base = componentes(lcs.get(1));
            int hival = (int) numero(resolver(lcs.get(2)), 255);
            Object tabla = resolver(lcs.get(3));
            byte[] t = tabla instanceof byte[] ? (byte[]) tabla : tabla instanceof Flujo ? decodificar((Flujo) tabla, 1 << 20) : null;
            if (t == null || base == 0) return null;
            paleta = new int[hival + 1];
            for (int i = 0; i <= hival; i++) {
                int o = i * base;
                if (o + base > t.length) break;
                paleta[i] = color(t, o, base, 8);
            }
            comps = 1;
        } else {
            comps = componentes(cs);
            if (comps != 1 && comps != 3 && comps != 4) return null;
        }
        byte[] d = decodificar(f, MAX_FLUJO);
        int fila = (w * comps * bpc + 7) / 8;
        if (d.length < (long) fila * h) return null;
        int[] px = new int[w * h];
        int max = (1 << bpc) - 1;
        for (int y = 0; y < h; y++) {
            int base = y * fila;
            for (int x = 0; x < w; x++) {
                if (paleta != null) {
                    int idx = muestra(d, base, x, bpc);
                    px[y * w + x] = idx < paleta.length ? paleta[idx] : 0xFF000000;
                } else if (bpc == 8) {
                    px[y * w + x] = color(d, base + x * comps, comps, 8);
                } else {
                    int[] v = new int[comps];
                    for (int k = 0; k < comps; k++) {
                        int s = bpc == 16 ? ((d[base + (x * comps + k) * 2] & 0xFF)) : muestra(d, base, x * comps + k, bpc) * 255 / max;
                        v[k] = s;
                    }
                    px[y * w + x] = colorDe(v);
                }
            }
        }
        // Transparencia (SMask): se pinta sobre blanco
        Object sm = resolver(f.dic.get("SMask"));
        if (sm instanceof Flujo) {
            try {
                Flujo m = (Flujo) sm;
                int mw = (int) numero(resolver(m.dic.get("Width")), 0), mh = (int) numero(resolver(m.dic.get("Height")), 0);
                int mb = (int) numero(resolver(m.dic.get("BitsPerComponent")), 8);
                if (mw == w && mh == h && mb == 8) {
                    byte[] a = decodificar(m, MAX_FLUJO);
                    if (a.length >= w * h) {
                        for (int i = 0; i < px.length; i++) {
                            int al = a[i] & 0xFF;
                            int c = px[i];
                            int r = ((c >> 16) & 0xFF) * al / 255 + (255 - al);
                            int g = ((c >> 8) & 0xFF) * al / 255 + (255 - al);
                            int b = (c & 0xFF) * al / 255 + (255 - al);
                            px[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
                        }
                    }
                }
            } catch (IOException | RuntimeException ignorado) {
                // sin máscara
            }
        }
        return new Pixeles(w, h, px);
    }

    private static int muestra(byte[] d, int base, int i, int bpc) {
        if (bpc == 8) return d[base + i] & 0xFF;
        if (bpc == 16) return d[base + i * 2] & 0xFF;
        int bit = i * bpc;
        int b = d[base + bit / 8] & 0xFF;
        int corrimiento = 8 - bpc - (bit % 8);
        return (b >> corrimiento) & ((1 << bpc) - 1);
    }

    private static int color(byte[] d, int o, int comps, int bpc) {
        int[] v = new int[comps];
        for (int k = 0; k < comps; k++) v[k] = d[o + k] & 0xFF;
        return colorDe(v);
    }

    private static int colorDe(int[] v) {
        int r, g, b;
        if (v.length == 1) {
            r = g = b = v[0];
        } else if (v.length == 3) {
            r = v[0];
            g = v[1];
            b = v[2];
        } else {
            int k = v[3];
            r = 255 - Math.min(255, v[0] + k);
            g = 255 - Math.min(255, v[1] + k);
            b = 255 - Math.min(255, v[2] + k);
        }
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
