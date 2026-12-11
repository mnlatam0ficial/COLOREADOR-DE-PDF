package com.mnlatam.catalogosmn;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Escritor de PDF propio, en Java puro (sin librerías y sin Android).
 *
 * - Texto con Helvetica / Helvetica-Bold (vienen en todo lector de PDF, no hay que incrustarlas)
 *   y acentos, ñ, ¿ ¡ y € con la codificación WinAnsi.
 * - Fotos JPEG tal cual (DCTDecode): no se vuelven a comprimir, por eso el PDF sale rápido
 *   y cada foto se escribe una sola vez aunque se use en varias hojas.
 * - Enlaces (wa.me) que se pueden tocar en el celular.
 * - Se escribe en "streaming": las fotos van directo del archivo al PDF, sin llenar la memoria.
 *
 * Las coordenadas que recibe son como en pantalla: (0,0) arriba a la izquierda, en puntos.
 */
final class PdfWriter implements Closeable {
    static final float A4_ANCHO = 595.28f;
    static final float A4_ALTO = 841.89f;
    static final int NORMAL = 0;
    static final int NEGRITA = 1;

    private final Contador out;
    private final List<Long> posiciones = new ArrayList<>();
    private final List<Integer> paginas = new ArrayList<>();
    private final Map<String, Imagen> imagenes = new HashMap<>();
    private final int objPaginas;
    private final int objFuenteNormal;
    private final int objFuenteNegrita;
    private final int objVelo;
    private final String titulo;
    private Pagina abierta;
    private boolean terminado;
    private String datos;

    static final class Imagen {
        final int objeto;
        final int ancho;
        final int alto;
        final String nombre;

        Imagen(int objeto, int ancho, int alto) {
            this.objeto = objeto;
            this.ancho = ancho;
            this.alto = alto;
            this.nombre = "Im" + objeto;
        }
    }

    PdfWriter(OutputStream destino, String titulo) throws IOException {
        this.out = new Contador(new BufferedOutputStream(destino, 64 * 1024));
        this.titulo = titulo == null ? "" : titulo;
        posiciones.add(0L);
        escribir("%PDF-1.4\n");
        out.write(new byte[]{'%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});
        objPaginas = reservar();
        objFuenteNormal = objeto("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");
        objFuenteNegrita = objeto("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>");
        objVelo = objeto("<< /Type /ExtGState /ca 0.62 /CA 0.62 >>");
    }

    // ───────────────────────── Objetos ─────────────────────────

    private void escribir(String s) throws IOException {
        out.write(s.getBytes(StandardCharsets.ISO_8859_1));
    }

    private int reservar() {
        posiciones.add(-1L);
        return posiciones.size() - 1;
    }

    private void empezar(int n) throws IOException {
        posiciones.set(n, out.cuenta);
        escribir(n + " 0 obj\n");
    }

    private int objeto(String cuerpo) throws IOException {
        int n = reservar();
        empezar(n);
        escribir(cuerpo);
        escribir("\nendobj\n");
        return n;
    }

    private void flujo(int n, String dic, byte[] datos) throws IOException {
        empezar(n);
        escribir("<< " + dic + " /Length " + datos.length + " >>\nstream\n");
        out.write(datos);
        escribir("\nendstream\nendobj\n");
    }

    // ───────────────────────── Fotos ─────────────────────────

    /** Agrega una foto JPEG (una sola vez por archivo). */
    Imagen imagen(File jpeg) throws IOException {
        String clave = jpeg.getAbsolutePath();
        Imagen ya = imagenes.get(clave);
        if (ya != null) return ya;
        int[] info = infoJpeg(jpeg);
        long largo = jpeg.length();
        String espacio = info[2] == 1 ? "/DeviceGray" : info[2] == 4 ? "/DeviceCMYK" : "/DeviceRGB";
        String invertir = (info[2] == 4 && info[3] == 1) ? " /Decode [1 0 1 0 1 0 1 0]" : "";
        int n = reservar();
        empezar(n);
        escribir("<< /Type /XObject /Subtype /Image /Width " + info[0] + " /Height " + info[1]
                + " /ColorSpace " + espacio + " /BitsPerComponent 8 /Filter /DCTDecode" + invertir
                + " /Length " + largo + " >>\nstream\n");
        long copiados = 0;
        try (InputStream in = new FileInputStream(jpeg)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
                copiados += r;
            }
        }
        if (copiados != largo) throw new IOException("La foto cambió mientras se armaba el PDF");
        escribir("\nendstream\nendobj\n");
        Imagen im = new Imagen(n, info[0], info[1]);
        imagenes.put(clave, im);
        return im;
    }

    /** {ancho, alto, componentes, 1 si es CMYK de Adobe (invertido)} leyendo solo el encabezado del JPEG. */
    static int[] infoJpeg(File f) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 16 * 1024))) {
            if (in.readUnsignedByte() != 0xFF || in.readUnsignedByte() != 0xD8) throw new IOException("La foto no es JPEG");
            boolean adobe = false;
            while (true) {
                int b = in.readUnsignedByte();
                if (b != 0xFF) throw new IOException("JPEG dañado");
                int marca = in.readUnsignedByte();
                while (marca == 0xFF) marca = in.readUnsignedByte();
                if (marca == 0xD8 || marca == 0x01 || (marca >= 0xD0 && marca <= 0xD7)) continue;
                if (marca == 0xD9 || marca == 0xDA) throw new IOException("JPEG sin tamaño");
                int largo = in.readUnsignedShort();
                if (largo < 2) throw new IOException("JPEG dañado");
                boolean sof = marca >= 0xC0 && marca <= 0xCF && marca != 0xC4 && marca != 0xC8 && marca != 0xCC;
                if (sof) {
                    in.readUnsignedByte();
                    int alto = in.readUnsignedShort();
                    int ancho = in.readUnsignedShort();
                    int comps = in.readUnsignedByte();
                    if (ancho <= 0 || alto <= 0) throw new IOException("JPEG sin tamaño");
                    return new int[]{ancho, alto, comps, adobe ? 1 : 0};
                }
                int resto = largo - 2;
                if (marca == 0xEE && resto >= 5) {
                    byte[] id = new byte[5];
                    in.readFully(id);
                    adobe = "Adobe".equals(new String(id, StandardCharsets.ISO_8859_1));
                    resto -= 5;
                }
                saltar(in, resto);
            }
        } catch (EOFException e) {
            throw new IOException("JPEG incompleto");
        }
    }

    private static void saltar(DataInputStream in, int n) throws IOException {
        while (n > 0) {
            int s = in.skipBytes(n);
            if (s <= 0) {
                in.readUnsignedByte();
                s = 1;
            }
            n -= s;
        }
    }

    // ───────────────────────── Páginas ─────────────────────────

    Pagina nuevaPagina(float ancho, float alto) throws IOException {
        if (abierta != null) abierta.cerrar();
        abierta = new Pagina(ancho, alto);
        return abierta;
    }

    int paginasHechas() {
        return paginas.size() + (abierta != null ? 1 : 0);
    }

    final class Pagina {
        final float ancho;
        final float alto;
        private final StringBuilder cs = new StringBuilder(4096);
        private final Set<Imagen> usadas = new LinkedHashSet<>();
        private final List<String> enlaces = new ArrayList<>();
        private boolean velo;
        private boolean cerrada;

        Pagina(float ancho, float alto) {
            this.ancho = ancho;
            this.alto = alto;
        }

        private float y(float yArriba) {
            return alto - yArriba;
        }

        private void colorRelleno(int rgb) {
            cs.append(c(rgb >> 16)).append(' ').append(c(rgb >> 8)).append(' ').append(c(rgb)).append(" rg\n");
        }

        private void colorTrazo(int rgb) {
            cs.append(c(rgb >> 16)).append(' ').append(c(rgb >> 8)).append(' ').append(c(rgb)).append(" RG\n");
        }

        /** Rectángulo (o rectángulo con esquinas redondas) como trazo, en coordenadas de pantalla. */
        private void ruta(float x, float yArriba, float w, float h, float r) {
            r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
            float x0 = x, x1 = x + w;
            float y1 = y(yArriba), y0 = y1 - h;
            if (r <= 0.01f) {
                cs.append(f(x0)).append(' ').append(f(y0)).append(' ').append(f(w)).append(' ').append(f(h)).append(" re\n");
                return;
            }
            float k = r * 0.5523f;
            mover(x0 + r, y0);
            linea(x1 - r, y0);
            curva(x1 - r + k, y0, x1, y0 + r - k, x1, y0 + r);
            linea(x1, y1 - r);
            curva(x1, y1 - r + k, x1 - r + k, y1, x1 - r, y1);
            linea(x0 + r, y1);
            curva(x0 + r - k, y1, x0, y1 - r + k, x0, y1 - r);
            linea(x0, y0 + r);
            curva(x0, y0 + r - k, x0 + r - k, y0, x0 + r, y0);
            cs.append("h\n");
        }

        private void mover(float x, float y) {
            cs.append(f(x)).append(' ').append(f(y)).append(" m\n");
        }

        private void linea(float x, float y) {
            cs.append(f(x)).append(' ').append(f(y)).append(" l\n");
        }

        private void curva(float a, float b, float c, float d, float e, float g) {
            cs.append(f(a)).append(' ').append(f(b)).append(' ').append(f(c)).append(' ').append(f(d))
                    .append(' ').append(f(e)).append(' ').append(f(g)).append(" c\n");
        }

        void fondo(int rgb) {
            rect(0, 0, ancho, alto, 0, rgb);
        }

        void rect(float x, float yArriba, float w, float h, float radio, int rgb) {
            if (w <= 0 || h <= 0) return;
            colorRelleno(rgb);
            ruta(x, yArriba, w, h, radio);
            cs.append("f\n");
        }

        /** Rectángulo semitransparente (para el "+3" encima de una foto). */
        void velo(float x, float yArriba, float w, float h, float radio, int rgb) {
            velo = true;
            cs.append("q /GS0 gs\n");
            rect(x, yArriba, w, h, radio, rgb);
            cs.append("Q\n");
        }

        void borde(float x, float yArriba, float w, float h, float radio, float grosor, int rgb) {
            if (w <= 0 || h <= 0) return;
            colorTrazo(rgb);
            cs.append(f(grosor)).append(" w\n");
            ruta(x + grosor / 2, yArriba + grosor / 2, w - grosor, h - grosor, Math.max(0, radio - grosor / 2));
            cs.append("S\n");
        }

        void linea(float x1, float y1, float x2, float y2, float grosor, int rgb) {
            colorTrazo(rgb);
            cs.append(f(grosor)).append(" w 1 J\n");
            mover(x1, y(y1));
            linea(x2, y(y2));
            cs.append("S\n");
        }

        /** Avioncito de "mandar" (el mismo ícono de la app), dentro de un cuadro de lado l. */
        void iconoEnviar(float x, float yArriba, float l, float grosor, int rgb) {
            float s = l / 24f;
            colorTrazo(rgb);
            cs.append(f(grosor)).append(" w 1 J 1 j\n");
            mover(x + 21 * s, y(yArriba + 3 * s));
            linea(x + 10 * s, y(yArriba + 14 * s));
            mover(x + 21 * s, y(yArriba + 3 * s));
            linea(x + 14 * s, y(yArriba + 21 * s));
            linea(x + 10 * s, y(yArriba + 14 * s));
            linea(x + 3 * s, y(yArriba + 10 * s));
            cs.append("h S\n");
        }

        /** Escribe texto con la línea base en yBase. espaciado = puntos extra entre letras. */
        void texto(String s, float x, float yBase, int fuente, float tam, int rgb, float espaciado) {
            byte[] b = winAnsi(s);
            if (b.length == 0) return;
            cs.append("BT\n/F").append(fuente).append(' ').append(f(tam)).append(" Tf\n")
                    .append(f(espaciado)).append(" Tc\n");
            colorRelleno(rgb);
            cs.append("1 0 0 1 ").append(f(x)).append(' ').append(f(y(yBase))).append(" Tm\n<");
            for (byte v : b) {
                int u = v & 0xFF;
                cs.append(HEX[u >> 4]).append(HEX[u & 15]);
            }
            cs.append("> Tj\nET\n");
        }

        void textoCentrado(String s, float centroX, float yBase, int fuente, float tam, int rgb, float espaciado) {
            texto(s, centroX - medir(s, fuente, tam, espaciado) / 2, yBase, fuente, tam, rgb, espaciado);
        }

        void textoDerecha(String s, float derechaX, float yBase, int fuente, float tam, int rgb, float espaciado) {
            texto(s, derechaX - medir(s, fuente, tam, espaciado), yBase, fuente, tam, rgb, espaciado);
        }

        /**
         * Dibuja una foto dentro de la caja: cubrir=true la recorta para llenarla;
         * cubrir=false la muestra completa, centrada. Las esquinas se redondean con radio.
         */
        void imagen(Imagen im, float x, float yArriba, float w, float h, float radio, boolean cubrir) {
            if (im == null || w <= 0 || h <= 0) return;
            usadas.add(im);
            float escala = cubrir ? Math.max(w / im.ancho, h / im.alto) : Math.min(w / im.ancho, h / im.alto);
            float dw = im.ancho * escala, dh = im.alto * escala;
            float dx = x + (w - dw) / 2, dy = yArriba + (h - dh) / 2;
            cs.append("q\n");
            if (cubrir || radio > 0) {
                if (cubrir) {
                    ruta(x, yArriba, w, h, radio);
                } else {
                    ruta(dx, dy, dw, dh, radio);
                }
                cs.append("W n\n");
            }
            cs.append(f(dw)).append(" 0 0 ").append(f(dh)).append(' ').append(f(dx)).append(' ')
                    .append(f(y(dy + dh))).append(" cm\n/").append(im.nombre).append(" Do\nQ\n");
        }

        /** Zona que abre un enlace al tocarla (por ejemplo, el botón de WhatsApp). */
        void enlace(float x, float yArriba, float w, float h, String url) {
            if (url == null || url.isEmpty()) return;
            enlaces.add("<< /Type /Annot /Subtype /Link /Rect [" + f(x) + " " + f(y(yArriba + h)) + " " + f(x + w) + " "
                    + f(y(yArriba)) + "] /Border [0 0 0] /F 4 /A << /Type /Action /S /URI /URI " + cadena(url) + " >> >>");
        }

        void cerrar() throws IOException {
            if (cerrada) return;
            cerrada = true;
            if (abierta == this) abierta = null;
            byte[] crudo = cs.toString().getBytes(StandardCharsets.ISO_8859_1);
            ByteArrayOutputStream comprimido = new ByteArrayOutputStream(crudo.length / 3 + 64);
            Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
            try (DeflaterOutputStream dos = new DeflaterOutputStream(comprimido, d)) {
                dos.write(crudo);
            } finally {
                d.end();
            }
            int objContenido = reservar();
            flujo(objContenido, "/Filter /FlateDecode", comprimido.toByteArray());
            List<Integer> anotaciones = new ArrayList<>();
            for (String a : enlaces) anotaciones.add(objeto(a));
            StringBuilder pg = new StringBuilder(256);
            pg.append("<< /Type /Page /Parent ").append(objPaginas).append(" 0 R /MediaBox [0 0 ")
                    .append(f(ancho)).append(' ').append(f(alto)).append("] /Resources << /ProcSet [/PDF /Text /ImageC /ImageB]")
                    .append(" /Font << /F0 ").append(objFuenteNormal).append(" 0 R /F1 ").append(objFuenteNegrita).append(" 0 R >>");
            if (!usadas.isEmpty()) {
                pg.append(" /XObject <<");
                for (Imagen im : usadas) pg.append(" /").append(im.nombre).append(' ').append(im.objeto).append(" 0 R");
                pg.append(" >>");
            }
            if (velo) pg.append(" /ExtGState << /GS0 ").append(objVelo).append(" 0 R >>");
            pg.append(" >> /Contents ").append(objContenido).append(" 0 R");
            if (!anotaciones.isEmpty()) {
                pg.append(" /Annots [");
                for (int a : anotaciones) pg.append(' ').append(a).append(" 0 R");
                pg.append(" ]");
            }
            pg.append(" >>");
            paginas.add(objeto(pg.toString()));
        }
    }

    // ───────────────────────── Final ─────────────────────────

    /**
     * Guarda adentro del PDF los datos exactos de los productos (JSON), para que "Importar de un PDF"
     * los recupere tal cual, con su categoría y descripción completa. No se ve al abrir el PDF.
     */
    void datos(String json) {
        this.datos = json;
    }

    /** Cierra la última hoja y escribe el índice del PDF. */
    void terminar() throws IOException {
        if (terminado) return;
        if (abierta != null) abierta.cerrar();
        if (paginas.isEmpty()) {
            nuevaPagina(A4_ANCHO, A4_ALTO).cerrar();
        }
        terminado = true;
        StringBuilder kids = new StringBuilder();
        for (int p : paginas) kids.append(' ').append(p).append(" 0 R");
        empezar(objPaginas);
        escribir("<< /Type /Pages /Kids [" + kids + " ] /Count " + paginas.size() + " >>\nendobj\n");
        Calendar cal = Calendar.getInstance();
        String fecha = String.format(Locale.US, "D:%04d%02d%02d%02d%02d%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH), cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), cal.get(Calendar.SECOND));
        int info = objeto("<< /Title " + cadenaTexto(titulo) + " /Producer (Catalogo MN) /CreationDate (" + fecha + ") >>");
        String extra = "";
        if (datos != null) {
            byte[] crudo = datos.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream comprimido = new ByteArrayOutputStream(crudo.length / 3 + 64);
            Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
            try (DeflaterOutputStream dos = new DeflaterOutputStream(comprimido, d)) {
                dos.write(crudo);
            } finally {
                d.end();
            }
            int n = reservar();
            flujo(n, "/Type /MNCatalogo /Filter /FlateDecode", comprimido.toByteArray());
            extra = " /MNCatalogo " + n + " 0 R";
        }
        int catalogo = objeto("<< /Type /Catalog /Pages " + objPaginas + " 0 R" + extra + " >>");
        long xref = out.cuenta;
        StringBuilder sb = new StringBuilder();
        sb.append("xref\n0 ").append(posiciones.size()).append("\n0000000000 65535 f\r\n");
        for (int i = 1; i < posiciones.size(); i++) {
            long p = posiciones.get(i);
            if (p < 0) throw new IOException("PDF incompleto (objeto " + i + ")");
            sb.append(String.format(Locale.US, "%010d 00000 n\r\n", p));
        }
        sb.append("trailer\n<< /Size ").append(posiciones.size()).append(" /Root ").append(catalogo)
                .append(" 0 R /Info ").append(info).append(" 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        escribir(sb.toString());
        out.flush();
    }

    @Override
    public void close() throws IOException {
        out.close();
    }

    // ───────────────────────── Texto ─────────────────────────

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    static float medir(String s, int fuente, float tam, float espaciado) {
        byte[] b = winAnsi(s);
        int[] w = fuente == NEGRITA ? Helvetica.NEGRITA : Helvetica.NORMAL;
        long total = 0;
        for (byte x : b) total += w[x & 0xFF];
        return total * tam / 1000f + (b.length > 1 ? espaciado * (b.length - 1) : 0);
    }

    /** Recorta el texto con "…" para que quepa en el ancho. */
    static String recortar(String s, int fuente, float tam, float anchoMax, float espaciado) {
        if (s == null) return "";
        if (medir(s, fuente, tam, espaciado) <= anchoMax) return s;
        String base = s;
        while (!base.isEmpty()) {
            base = base.substring(0, base.length() - 1);
            String prueba = base.trim() + "…";
            if (medir(prueba, fuente, tam, espaciado) <= anchoMax) return prueba;
        }
        return "";
    }

    /** Parte el texto en renglones que quepan en el ancho; el último lleva "…" si sobra texto. */
    static List<String> renglones(String s, int fuente, float tam, float anchoMax, int maxRenglones) {
        List<String> r = new ArrayList<>();
        if (s == null) return r;
        String[] palabras = s.trim().replace('\n', ' ').split("\\s+");
        StringBuilder actual = new StringBuilder();
        int i = 0;
        while (i < palabras.length) {
            String p = palabras[i];
            if (p.isEmpty()) {
                i++;
                continue;
            }
            String prueba = actual.length() == 0 ? p : actual + " " + p;
            if (medir(prueba, fuente, tam, 0) <= anchoMax) {
                actual.setLength(0);
                actual.append(prueba);
                i++;
            } else if (actual.length() == 0) {
                // Una sola palabra más larga que el renglón: se corta
                r.add(recortar(p, fuente, tam, anchoMax, 0));
                i++;
            } else {
                r.add(actual.toString());
                actual.setLength(0);
            }
            if (r.size() == maxRenglones) break;
        }
        if (actual.length() > 0 && r.size() < maxRenglones) r.add(actual.toString());
        boolean sobra = i < palabras.length;
        if (sobra && !r.isEmpty()) {
            int u = r.size() - 1;
            r.set(u, recortar(r.get(u) + " …", fuente, tam, anchoMax, 0));
            if (!r.get(u).endsWith("…")) r.set(u, recortar(r.get(u) + "………", fuente, tam, anchoMax, 0));
        }
        return r;
    }

    /** Texto a bytes WinAnsi; lo que no existe en esa codificación se cambia por su letra base o se quita (emojis). */
    static byte[] winAnsi(String s) {
        if (s == null) return new byte[0];
        ByteArrayOutputStream o = new ByteArrayOutputStream(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            int b = byteWinAnsi(cp);
            if (b < 0) {
                String n = Normalizer.normalize(new String(Character.toChars(cp)), Normalizer.Form.NFD);
                if (!n.isEmpty()) {
                    int base = n.codePointAt(0);
                    if (base != cp) b = byteWinAnsi(base);
                }
            }
            if (b >= 0) o.write(b);
        }
        return o.toByteArray();
    }

    private static int byteWinAnsi(int cp) {
        if (cp == '\t' || cp == '\n' || cp == '\r') return 32;
        if (cp >= 32 && cp <= 126) return cp;
        if (cp >= 0xA0 && cp <= 0xFF) return cp;
        switch (cp) {
            case 0x20AC: return 0x80;
            case 0x201A: return 0x82;
            case 0x0192: return 0x83;
            case 0x201E: return 0x84;
            case 0x2026: return 0x85;
            case 0x2020: return 0x86;
            case 0x2021: return 0x87;
            case 0x02C6: return 0x88;
            case 0x2030: return 0x89;
            case 0x0160: return 0x8A;
            case 0x2039: return 0x8B;
            case 0x0152: return 0x8C;
            case 0x017D: return 0x8E;
            case 0x2018: return 0x91;
            case 0x2019: return 0x92;
            case 0x201C: return 0x93;
            case 0x201D: return 0x94;
            case 0x2022: return 0x95;
            case 0x2013: return 0x96;
            case 0x2014: return 0x97;
            case 0x02DC: return 0x98;
            case 0x2122: return 0x99;
            case 0x0161: return 0x9A;
            case 0x203A: return 0x9B;
            case 0x0153: return 0x9C;
            case 0x017E: return 0x9E;
            case 0x0178: return 0x9F;
            case 0x2010: case 0x2011: case 0x2012: case 0x2212: return '-';
            case 0x00A0: case 0x2002: case 0x2003: case 0x2009: case 0x202F: return 32;
            default: return -1;
        }
    }

    /** Cadena PDF solo-ASCII para enlaces (los enlaces ya vienen codificados con %XX). */
    private static String cadena(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2).append('(');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '(' || ch == ')' || ch == '\\') sb.append('\\').append(ch);
            else if (ch >= 32 && ch < 127) sb.append(ch);
            else sb.append('?');
        }
        return sb.append(')').toString();
    }

    /** Cadena de texto para el título del documento (UTF-16 con BOM, así lleva acentos). */
    private static String cadenaTexto(String s) {
        StringBuilder sb = new StringBuilder("<FEFF");
        for (int i = 0; i < s.length(); i++) {
            int ch = s.charAt(i);
            sb.append(HEX[(ch >> 12) & 15]).append(HEX[(ch >> 8) & 15]).append(HEX[(ch >> 4) & 15]).append(HEX[ch & 15]);
        }
        return sb.append('>').toString();
    }

    /** Número con hasta 2 decimales, sin notación científica y sin depender del idioma del celular. */
    static String f(float v) {
        long r = Math.round(v * 100.0);
        if (r == 0) return "0";
        StringBuilder sb = new StringBuilder();
        if (r < 0) {
            sb.append('-');
            r = -r;
        }
        sb.append(r / 100);
        long dec = r % 100;
        if (dec != 0) {
            sb.append('.');
            if (dec < 10) sb.append('0').append(dec);
            else if (dec % 10 == 0) sb.append(dec / 10);
            else sb.append(dec);
        }
        return sb.toString();
    }

    private static String c(int componente) {
        int v = componente & 0xFF;
        if (v == 0) return "0";
        if (v == 255) return "1";
        long m = Math.round(v * 1000.0 / 255.0);
        String s = String.valueOf(m);
        while (s.length() < 3) s = "0" + s;
        s = "." + s;
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** Cuenta los bytes escritos (para el índice xref). */
    private static final class Contador extends FilterOutputStream {
        long cuenta;

        Contador(OutputStream o) {
            super(o);
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
            cuenta++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            cuenta += len;
        }
    }
}
