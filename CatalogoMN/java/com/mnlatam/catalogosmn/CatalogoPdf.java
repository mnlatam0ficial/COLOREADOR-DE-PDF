package com.mnlatam.catalogosmn;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Arma los dos PDF que se mandan por WhatsApp (Java puro, se prueba en la computadora):
 *  - Catálogo completo: portada + una hoja por producto con su foto principal y las demás chiquitas.
 *  - Lista de precios: hojas blancas y ligeras, solo nombre y precio, agrupado por categoría.
 * Cada hoja trae un botón "Pídelo por WhatsApp" que abre el chat con el mensaje ya escrito.
 */
final class CatalogoPdf {
    private CatalogoPdf() {}

    static final float W = PdfWriter.A4_ANCHO;
    static final float H = PdfWriter.A4_ALTO;
    private static final int N = PdfWriter.NORMAL;
    private static final int B = PdfWriter.NEGRITA;

    interface Progreso {
        void avance(int hechos, int total);
    }

    static final class Item {
        String nombre = "";
        String categoria = "";
        String descripcion = "";
        Double precio;
        String moneda = "MXN";
        boolean disponible = true;
        /** Foto principal (JPEG mediano) o null. */
        File principal;
        /** Las demás fotos, chiquitas (JPEG). */
        final List<File> otras = new ArrayList<>();
        /** Ficha técnica (sale como la cartela de un museo debajo de la descripción). */
        Ficha ficha = new Ficha();
        int nivel;
    }

    static final class Datos {
        String negocio = "";
        String descripcion = "";
        String whatsapp = "";
        String estilo = "negro";
        File logo;
        Calendar fecha = Calendar.getInstance();
        final List<Item> items = new ArrayList<>();
    }

    private static final class Estilo {
        int fondo, superficie, texto, texto2, gris, gris2, borde, acento, acentoTexto;
        int portadaFondo, portadaChip, portadaPrimera, portadaResto, portadaGris, portadaDivisor, portadaNumero;
        boolean banda;
        int listaAcento;
    }

    private static Estilo estilo(String nombre) {
        Estilo e = new Estilo();
        e.acento = 0xE8001C;
        e.acentoTexto = 0xFF3B4E;
        if ("rojo".equals(nombre)) {
            e.fondo = 0x121212;
            e.superficie = 0x1E1E1E;
            e.texto = 0xF2F2F2;
            e.texto2 = 0xD4D4D4;
            e.gris = 0xAAAAAA;
            e.gris2 = 0x8C8C8C;
            e.borde = 0x2A2A2A;
            e.portadaFondo = 0xE8001C;
            e.portadaChip = 0xFFFFFF;
            e.portadaPrimera = 0x0A0A0A;
            e.portadaResto = 0xFFFFFF;
            e.portadaGris = 0xFFE3E6;
            e.portadaDivisor = 0xFF8A96;
            e.portadaNumero = 0xFFFFFF;
            e.banda = true;
            e.listaAcento = 0xE8001C;
        } else {
            e.fondo = 0x0A0A0A;
            e.superficie = 0x161616;
            e.texto = 0xF2F2F2;
            e.texto2 = 0xD4D4D4;
            e.gris = 0xA3A3A3;
            e.gris2 = 0x8C8C8C;
            e.borde = 0x262626;
            e.portadaFondo = 0x0A0A0A;
            e.portadaChip = 0xFF3B4E;
            e.portadaPrimera = 0xFF3B4E;
            e.portadaResto = 0xF2F2F2;
            e.portadaGris = 0xA3A3A3;
            e.portadaDivisor = 0x3A3A3A;
            e.portadaNumero = 0xF2F2F2;
            e.banda = false;
            e.listaAcento = 0x0A0A0A;
        }
        return e;
    }

    /** Orden del catálogo: por categoría (las sin categoría al final) y luego por nombre. */
    static List<Item> ordenados(List<Item> items) {
        List<Item> r = new ArrayList<>(items);
        Collections.sort(r, (a, b) -> {
            boolean va = Textos.vacio(a.categoria), vb = Textos.vacio(b.categoria);
            if (va != vb) return va ? 1 : -1;
            int c = Textos.comparar(a.categoria, b.categoria);
            return c != 0 ? c : Textos.comparar(a.nombre, b.nombre);
        });
        return r;
    }

    static String mensajePedido(Item it) {
        String m = "Hola, me interesa: " + Textos.limpio(it.nombre);
        if (it.precio != null) m += " (" + Precios.conMoneda(it.precio, it.moneda) + ")";
        return m;
    }

    // ═════════════════════════ Catálogo completo ═════════════════════════

    static void catalogo(Datos d, OutputStream out, Progreso progreso) throws IOException {
        Estilo e = estilo(d.estilo);
        List<Item> items = ordenados(d.items);
        try (PdfWriter pdf = new PdfWriter(out, "Catálogo " + Textos.limpio(d.negocio))) {
            portada(pdf, d, e);
            int total = items.size() + 1;
            List<Object> datos = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                List<Integer> fotos = hojaProducto(pdf, d, e, items.get(i), i + 2, total);
                datos.add(datosDe(items.get(i), fotos, i + 2));
                if (progreso != null) progreso.avance(i + 1, items.size());
            }
            pdf.datos(datos(d, "catalogo", datos));
            pdf.terminar();
        }
    }

    /**
     * La foto lista para el PDF, o null si falta o está dañada: una foto mala sale como recuadro vacío
     * en vez de tumbar todo el catálogo. (Se revisa antes de escribir nada, así el PDF no queda a medias.)
     */
    static PdfWriter.Imagen foto(PdfWriter pdf, File f) throws IOException {
        if (f == null || !f.isFile()) return null;
        try {
            PdfWriter.infoJpeg(f);
        } catch (IOException dañada) {
            return null;
        }
        return pdf.imagen(f);
    }

    private static void portada(PdfWriter pdf, Datos d, Estilo e) throws IOException {
        PdfWriter.Pagina pg = pdf.nuevaPagina(W, H);
        pg.fondo(e.portadaFondo);
        float cx = W / 2;
        float y = 66;
        pg.textoCentrado("CATÁLOGO " + d.fecha.get(Calendar.YEAR), cx, y, N, 11, e.portadaChip, 2.6f);
        y += 56;
        PdfWriter.Imagen im = foto(pdf, d.logo);
        if (im != null) {
            float lado = 172;
            pg.imagen(im, cx - lado / 2, y, lado, lado, 30, true);
            y += lado + 56;
        } else {
            y += 70;
        }

        // Nombre del negocio: la primera palabra resaltada ("MN" en rojo, "LATAM" en blanco)
        String[] p = Textos.primeraPalabra(d.negocio);
        String primera = p[0].isEmpty() ? "Catálogo" : p[0];
        String resto = p[1];
        float tam = 60;
        while (tam > 34 && anchoTitulo(primera, resto, tam) > 480) tam -= 2;
        if (anchoTitulo(primera, resto, tam) <= 480) {
            float esp = tam * 0.04f;
            float total = anchoTitulo(primera, resto, tam);
            float x = cx - total / 2;
            float base = y + tam * 0.74f;
            pg.texto(primera, x, base, B, tam, e.portadaPrimera, esp);
            if (!resto.isEmpty()) {
                float x2 = x + PdfWriter.medir(primera + " ", B, tam, esp) + esp;
                pg.texto(resto, x2, base, N, tam, e.portadaResto, esp);
            }
            y = base + 34;
        } else {
            float t1 = ajustar(primera, B, 46, 480);
            float base = y + t1 * 0.74f;
            pg.textoCentrado(PdfWriter.recortar(primera, B, t1, 480, 0), cx, base, B, t1, e.portadaPrimera, 0);
            if (!resto.isEmpty()) {
                List<String> lineas = PdfWriter.renglones(resto, N, 34, 480, 2);
                for (String l : lineas) {
                    base += 40;
                    pg.textoCentrado(l, cx, base, N, 34, e.portadaResto, 0);
                }
            }
            y = base + 34;
        }

        pg.linea(cx - 46, y, cx + 46, y, 1, e.portadaDivisor);
        y += 30;
        if (!Textos.vacio(d.descripcion)) {
            for (String l : PdfWriter.renglones(d.descripcion, N, 14, 397, 5)) {
                y += 14;
                pg.textoCentrado(l, cx, y, N, 14, e.portadaGris, 0);
                y += 8;
            }
        }

        String wa = Textos.numeroBonito(d.whatsapp);
        if (!wa.isEmpty()) {
            pg.textoCentrado("PEDIDOS POR WHATSAPP", cx, H - 78, N, 10.5f, e.portadaGris, 1.9f);
            pg.textoCentrado(wa, cx, H - 50, N, 20, e.portadaNumero, 0.3f);
            float ancho = PdfWriter.medir(wa, N, 20, 0.3f) + 40;
            pg.enlace(cx - ancho / 2, H - 100, ancho, 64,
                    Textos.enlaceWhatsApp(d.whatsapp, "Hola, vi su catálogo y me interesa un producto"));
        }
    }

    private static float anchoTitulo(String primera, String resto, float tam) {
        float esp = tam * 0.04f;
        if (resto.isEmpty()) return PdfWriter.medir(primera, B, tam, esp);
        return PdfWriter.medir(primera + " ", B, tam, esp) + esp + PdfWriter.medir(resto, N, tam, esp);
    }

    private static float ajustar(String s, int fuente, float tam, float ancho) {
        while (tam > 18 && PdfWriter.medir(s, fuente, tam, 0) > ancho) tam -= 1;
        return tam;
    }

    private static void encabezado(PdfWriter.Pagina pg, Datos d, Estilo e, String derecha) {
        float x0 = 33;
        float base;
        int colorPrimera, colorResto, colorDerecha;
        if (e.banda) {
            pg.rect(0, 0, W, 62, 0, e.acento);
            base = 37;
            colorPrimera = 0xFFFFFF;
            colorResto = 0xFFFFFF;
            colorDerecha = 0xFFE3E6;
        } else {
            base = 44;
            colorPrimera = e.acentoTexto;
            colorResto = e.texto;
            colorDerecha = e.gris2;
            pg.linea(x0, 59, W - x0, 59, 0.8f, e.borde);
        }
        String[] p = Textos.primeraPalabra(d.negocio);
        float tam = 10.5f, esp = 2.2f;
        String primera = p[0].toUpperCase(Locale.ROOT);
        float maxIzq = W - 2 * x0 - PdfWriter.medir(derecha, N, 10, 0) - 20;
        if (PdfWriter.medir(primera, B, tam, esp) > maxIzq) primera = PdfWriter.recortar(primera, B, tam, maxIzq, esp);
        pg.texto(primera, x0, base, B, tam, colorPrimera, esp);
        if (!p[1].isEmpty()) {
            float x = x0 + PdfWriter.medir(primera + " ", B, tam, esp) + esp;
            String resto = PdfWriter.recortar(p[1].toUpperCase(Locale.ROOT), N, tam, Math.max(0, maxIzq - (x - x0)), esp);
            pg.texto(resto, x, base, N, tam, colorResto, esp);
        }
        pg.textoDerecha(derecha, W - x0, base, N, 10, colorDerecha, 0);
    }

    /** Lo que va guardado adentro del PDF para "Importar de un PDF" (el producto completo y qué fotos son suyas). */
    static Map<String, Object> datosDe(Item it, List<Integer> fotos, int pagina) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nombre", it.nombre == null ? "" : it.nombre);
        m.put("categoria", it.categoria == null ? "" : it.categoria);
        m.put("descripcion", it.descripcion == null ? "" : it.descripcion);
        m.put("precio", it.precio);
        m.put("moneda", Textos.vacio(it.moneda) ? "MXN" : it.moneda.trim());
        m.put("disponible", it.disponible);
        if (it.ficha != null && !it.ficha.vacia()) m.put("ficha", it.ficha.aMapa());
        if (ReglasPrecio.nivelValido(it.nivel)) m.put("nivel", it.nivel);
        if (pagina > 0) m.put("pagina", pagina);
        if (fotos != null && !fotos.isEmpty()) m.put("fotos", fotos);
        return m;
    }

    static String datos(Datos d, String tipo, List<Object> productos) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("app", "Catalogo MN");
        m.put("v", 1);
        m.put("tipo", tipo);
        m.put("negocio", d.negocio == null ? "" : d.negocio);
        m.put("productos", productos);
        return Json.escribir(m);
    }

    /** Dibuja la hoja de un producto. Regresa los números de las fotos que puso (para los datos de adentro). */
    private static List<Integer> hojaProducto(PdfWriter pdf, Datos d, Estilo e, Item it, int num, int total) throws IOException {
        List<Integer> usadas = new ArrayList<>();
        PdfWriter.Pagina pg = pdf.nuevaPagina(W, H);
        pg.fondo(e.fondo);
        encabezado(pg, d, e, num + " / " + total);

        final float x0 = 33, ancho = W - 66, gap = 10, altoMini = 102;
        float y = 82;
        String link = Textos.enlaceWhatsApp(d.whatsapp, mensajePedido(it));
        float hBoton = link.isEmpty() ? 0 : 46;
        float limite = H - 30 - (hBoton > 0 ? hBoton + 20 : 0);

        // Medidas del bloque de texto (para saber cuánto puede crecer la foto principal)
        String estado = it.disponible ? "Disponible" : "Agotado";
        float tamPill = 10.5f;
        float anchoPill = PdfWriter.medir(estado, N, tamPill, 0.3f) + 26;
        float tamNombre = 28;
        List<String> nombre = PdfWriter.renglones(Textos.limpio(it.nombre).isEmpty() ? "Sin nombre" : it.nombre,
                N, tamNombre, ancho - anchoPill - 16, 2);
        int lineasDesc = 3;
        List<String> desc = PdfWriter.renglones(it.descripcion, N, 12.5f, ancho, lineasDesc);
        boolean hayCategoria = !Textos.vacio(it.categoria);
        // Ficha técnica: hasta 6 datos en 3 columnas (sin repetir la marca o el modelo que ya dice el nombre)
        List<String[]> ficha = it.ficha == null ? new ArrayList<>() : it.ficha.filas(it.nombre, 6);
        int filasFicha = (ficha.size() + 2) / 3;

        int extras = it.otras.size();
        int filas = extras == 0 ? 0 : (extras <= 3 ? 1 : 2);
        float altoPrincipal = 0;
        for (int intento = 0; intento < 5; intento++) {
            float hInfo = (hayCategoria ? 24 : 0) + nombre.size() * 34 + 14 + 44 + (desc.isEmpty() ? 0 : 10 + desc.size() * 17)
                    + altoFicha(filasFicha);
            float hMinis = filas == 0 ? 0 : filas * (altoMini + gap);
            altoPrincipal = limite - y - hMinis - 24 - hInfo;
            if (altoPrincipal >= 210) break;
            if (filas == 2) filas = 1;
            else if (desc.size() > 1) desc = PdfWriter.renglones(it.descripcion, N, 12.5f, ancho, 1);
            else if (filasFicha > 1) {
                filasFicha = 1;
                ficha = ficha.subList(0, Math.min(3, ficha.size()));
            }
        }
        altoPrincipal = Math.max(180, Math.min(altoPrincipal, 440));

        // Foto principal
        pg.rect(x0, y, ancho, altoPrincipal, 20, e.superficie);
        PdfWriter.Imagen im = foto(pdf, it.principal);
        if (im != null) {
            usadas.add(im.objeto);
            float rImg = im.ancho / (float) im.alto, rCaja = ancho / altoPrincipal;
            boolean cubrir = Math.max(rImg, rCaja) / Math.min(rImg, rCaja) < 1.22f;
            pg.imagen(im, x0, y, ancho, altoPrincipal, 20, cubrir);
        } else {
            pg.textoCentrado("Sin foto", x0 + ancho / 2, y + altoPrincipal / 2 + 5, N, 13, e.gris2, 0);
        }
        y += altoPrincipal + gap;

        // Las demás fotos, chiquitas (hasta 6; la última dice "+N" si hay más)
        if (filas > 0) {
            float anchoMini = (ancho - 2 * gap) / 3;
            int cupo = Math.min(extras, filas * 3);
            for (int k = 0; k < cupo; k++) {
                float tx = x0 + (k % 3) * (anchoMini + gap);
                float ty = y + (k / 3) * (altoMini + gap);
                pg.rect(tx, ty, anchoMini, altoMini, 13, e.superficie);
                PdfWriter.Imagen mini = foto(pdf, it.otras.get(k));
                if (mini != null) {
                    pg.imagen(mini, tx, ty, anchoMini, altoMini, 13, true);
                    usadas.add(mini.objeto);
                }
                if (k == cupo - 1 && extras > cupo) {
                    pg.velo(tx, ty, anchoMini, altoMini, 13, 0x000000);
                    pg.textoCentrado("+" + (extras - cupo + 1), tx + anchoMini / 2, ty + altoMini / 2 + 9, B, 24, 0xFFFFFF, 0);
                }
            }
            y += filas * (altoMini + gap) - gap;
        }
        y += 24;

        // Categoría, nombre y si está disponible
        if (hayCategoria) {
            pg.texto(it.categoria.trim().toUpperCase(Locale.ROOT), x0, y + 10, N, 10.5f, e.gris, 1.7f);
            y += 24;
        }
        float pillY = y + 3;
        pg.borde(x0 + ancho - anchoPill, pillY, anchoPill, 24, 12, 0.8f, it.disponible ? 0x2E2E2E : e.acento);
        pg.textoCentrado(estado, x0 + ancho - anchoPill / 2, pillY + 15.5f, N, tamPill, it.disponible ? e.texto2 : e.acentoTexto, 0.3f);
        for (String l : nombre) {
            pg.texto(l, x0, y + 24, N, tamNombre, e.texto, -0.2f);
            y += 34;
        }
        y += 14;

        // Precio
        if (it.precio != null) {
            String pr = Precios.formato(it.precio);
            int color = it.disponible ? e.texto : e.gris2;
            pg.texto(pr, x0, y + 32, B, 40, color, 0);
            float w = PdfWriter.medir(pr, B, 40, 0);
            pg.texto(Textos.vacio(it.moneda) ? "MXN" : it.moneda.trim(), x0 + w + 8, y + 32, N, 14, e.gris, 0.5f);
            if (!it.disponible) pg.linea(x0, y + 19, x0 + w, y + 19, 2, e.gris2);
        } else {
            pg.texto("Precio a consultar", x0, y + 28, N, 24, e.texto2, 0);
        }
        y += 44;

        if (!desc.isEmpty()) {
            y += 10;
            for (String l : desc) {
                pg.texto(l, x0, y + 12, N, 12.5f, e.gris, 0);
                y += 17;
            }
        }

        // Ficha técnica, como la cartela de un museo: etiqueta chica y el dato
        if (filasFicha > 0) {
            y += 16;
            pg.linea(x0, y, x0 + ancho, y, 0.6f, e.borde);
            y += 14;
            float gapCol = 14, anchoCol = (ancho - 2 * gapCol) / 3;
            for (int k = 0; k < ficha.size(); k++) {
                float tx = x0 + (k % 3) * (anchoCol + gapCol);
                float ty = y + (k / 3) * FILA_FICHA;
                pg.texto(PdfWriter.renglones(ficha.get(k)[0].toUpperCase(Locale.ROOT), N, 7.5f, anchoCol, 1).get(0), tx, ty + 8, N, 7.5f, e.gris2, 1.1f);
                List<String> valor = PdfWriter.renglones(ficha.get(k)[1], N, 11, anchoCol, 1);
                if (!valor.isEmpty()) pg.texto(valor.get(0), tx, ty + 23, N, 11, e.texto2, 0);
            }
            y += filasFicha * FILA_FICHA;
        }

        // Botón para pedir por WhatsApp
        if (hBoton > 0) {
            float by = H - 30 - hBoton;
            pg.rect(x0, by, ancho, hBoton, 16.5f, e.acento);
            pg.texto(it.disponible ? "Pídelo por WhatsApp" : "Pregunta por WhatsApp", x0 + 20, by + 28.5f, B, 15, 0xFFFFFF, 0);
            pg.iconoEnviar(x0 + ancho - 42, by + 12, 22, 1.7f, 0xFFFFFF);
            pg.enlace(x0, by, ancho, hBoton, link);
        }
        return usadas;
    }

    private static final float FILA_FICHA = 34;

    /** Lo que ocupa la ficha técnica (línea, espacio y renglones). */
    private static float altoFicha(int filas) {
        return filas == 0 ? 0 : 16 + 14 + filas * FILA_FICHA;
    }

    // ═════════════════════════ Lista de precios ═════════════════════════

    private static final float LM = 48;
    private static final float FILA = 25;
    private static final float TITULO = 38;

    private static final class Fila {
        final String titulo;
        final Item item;

        Fila(String titulo, Item item) {
            this.titulo = titulo;
            this.item = item;
        }
    }

    static void listaPrecios(Datos d, OutputStream out) throws IOException {
        Estilo e = estilo(d.estilo);
        List<Item> items = ordenados(d.items);

        // 1) Repartir en hojas (para saber el total y numerarlas "1 / 3")
        List<Fila> filas = new ArrayList<>();
        String actual = null;
        for (Item it : items) {
            String cat = Textos.vacio(it.categoria) ? "Otros" : it.categoria.trim();
            if (actual == null || Textos.comparar(actual, cat) != 0) {
                filas.add(new Fila(cat, null));
                actual = cat;
            }
            filas.add(new Fila(null, it));
        }
        List<List<Fila>> hojas = new ArrayList<>();
        List<Fila> hoja = new ArrayList<>();
        float y = 132;
        float fin = H - 64;
        for (int i = 0; i < filas.size(); i++) {
            Fila f = filas.get(i);
            float alto = f.titulo != null ? TITULO : FILA;
            float necesita = f.titulo != null ? TITULO + FILA : FILA;
            if (y + necesita > fin && !hoja.isEmpty()) {
                hojas.add(hoja);
                hoja = new ArrayList<>();
                y = 92;
            }
            hoja.add(f);
            y += alto;
        }
        if (!hoja.isEmpty() || hojas.isEmpty()) hojas.add(hoja);

        // 2) Dibujar
        String wa = Textos.numeroBonito(d.whatsapp);
        String linkGeneral = Textos.enlaceWhatsApp(d.whatsapp, "Hola, vi su lista de precios y me interesa");
        try (PdfWriter pdf = new PdfWriter(out, "Lista de precios " + Textos.limpio(d.negocio))) {
            for (int h = 0; h < hojas.size(); h++) {
                PdfWriter.Pagina pg = pdf.nuevaPagina(W, H);
                String[] p = Textos.primeraPalabra(d.negocio);
                if (h == 0) {
                    float tam = ajustar(p[0] + " " + p[1], B, 22, 330);
                    pg.texto(p[0], LM, 70, B, tam, e.listaAcento == 0x0A0A0A ? 0xE8001C : e.listaAcento, 0);
                    if (!p[1].isEmpty()) {
                        pg.texto(p[1], LM + PdfWriter.medir(p[0] + " ", B, tam, 0), 70, N, tam, 0x111111, 0);
                    }
                    pg.textoDerecha("LISTA DE PRECIOS", W - LM, 66, N, 9, 0x8A8A8A, 1.8f);
                    pg.texto("Precios al " + Textos.fechaLarga(d.fecha), LM, 92, N, 10, 0x7A7A7A, 0);
                    if (!wa.isEmpty()) {
                        pg.textoDerecha("WhatsApp " + wa, W - LM, 92, N, 10, 0x111111, 0);
                        float wl = PdfWriter.medir("WhatsApp " + wa, N, 10, 0);
                        pg.enlace(W - LM - wl, 78, wl, 20, linkGeneral);
                    }
                    pg.linea(LM, 108, W - LM, 108, 0.8f, 0x111111);
                    y = 132;
                } else {
                    pg.texto(PdfWriter.recortar(Textos.limpio(d.negocio), B, 10, 300, 0), LM, 52, B, 10, 0x111111, 0);
                    pg.textoDerecha("LISTA DE PRECIOS", W - LM, 52, N, 8.5f, 0x8A8A8A, 1.6f);
                    pg.linea(LM, 64, W - LM, 64, 0.6f, 0xCCCCCC);
                    y = 92;
                }
                for (Fila f : hojas.get(h)) {
                    if (f.titulo != null) {
                        pg.texto(PdfWriter.recortar(f.titulo.toUpperCase(Locale.ROOT), N, 9.5f, W - 2 * LM, 1.6f), LM, y + 22, N, 9.5f, e.listaAcento, 1.6f);
                        y += TITULO;
                        continue;
                    }
                    Item it = f.item;
                    String precio = !it.disponible ? "Agotado" : it.precio == null ? "Consultar" : Precios.conMoneda(it.precio, it.moneda);
                    int colorNombre = it.disponible ? 0x1A1A1A : 0x9A9A9A;
                    int colorPrecio = !it.disponible ? 0x9A9A9A : it.precio == null ? 0x6A6A6A : 0x111111;
                    int fuentePrecio = it.disponible && it.precio != null ? B : N;
                    float wPrecio = PdfWriter.medir(precio, fuentePrecio, 11.5f, 0);
                    String nombre = PdfWriter.recortar(Textos.vacio(it.nombre) ? "Sin nombre" : it.nombre.trim(), N, 11.5f, W - 2 * LM - wPrecio - 24, 0);
                    pg.texto(nombre, LM, y + 15, N, 11.5f, colorNombre, 0);
                    pg.textoDerecha(precio, W - LM, y + 15, fuentePrecio, 11.5f, colorPrecio, 0);
                    pg.linea(LM, y + FILA - 2, W - LM, y + FILA - 2, 0.5f, 0xE6E6E6);
                    pg.enlace(LM, y, W - 2 * LM, FILA - 2, Textos.enlaceWhatsApp(d.whatsapp, mensajePedido(it)));
                    y += FILA;
                }
                if (!wa.isEmpty()) {
                    pg.texto("Pide por WhatsApp: " + wa, LM, H - 34, N, 9, 0x7A7A7A, 0);
                }
                pg.textoDerecha((h + 1) + " / " + hojas.size(), W - LM, H - 34, N, 9, 0x7A7A7A, 0);
            }
            List<Object> datos = new ArrayList<>();
            for (Item it : items) datos.add(datosDe(it, null, 0));
            pdf.datos(datos(d, "lista", datos));
            pdf.terminar();
        }
    }
}
