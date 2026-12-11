package com.mnlatam.catalogosmn;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Importar de un PDF" en Java puro: reconoce los artículos de un catálogo viejo (el de la
 * versión web, el de esta app, una lista de precios o el de otra tienda) y arma lo que se le
 * pide a la IA para leer hojas raras y para ponerles el nombre como se venden en internet.
 */
final class ImportarPdf {
    private ImportarPdf() {}

    static final float MM = 72f / 25.4f;

    // ═════════════════════════ Lo que sale ═════════════════════════

    static final class Foto {
        int pagina;
        int objeto = -1;
        float x0;
        float y0;
        float x1;
        float y1;
        float anchoHoja;
        float altoHoja;
        /** El JPEG ya sacado (nombre de archivo dentro de la carpeta de la importación). */
        String archivo;
    }

    static final class Articulo {
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String nombrePdf = "";
        String nombre = "";
        String categoria = "";
        String descripcion = "";
        Double precio;
        String moneda = "MXN";
        boolean disponible = true;
        int pagina;
        final List<Foto> fotos = new ArrayList<>();
        /** Ya existe en tu catálogo (no se agrega a menos que digas "Agregar igual"). */
        boolean duplicado;
        boolean agregarIgual;
        boolean nombradoIa;
        /** Para que lo revises: la IA no estuvo segura o salió de una hoja difícil. */
        boolean revisar;
        /** Lo que registró la catalogadora (o lo que traía guardado un PDF de esta app). */
        Ficha ficha = new Ficha();
        int nivel;
        /** El precio que traía el PDF (para volver a él si quitas "Mis reglas"). */
        Double precioPdf;
        String monedaPdf = "MXN";
        /** El precio lo pusieron tus reglas. */
        boolean precioAuto;
        /** Lo escribiste tú en la revisión: tus reglas ya no lo tocan. */
        boolean precioManual;

        String nombreFinal() {
            return !Textos.vacio(nombre) ? nombre.trim() : nombrePdf.trim();
        }

        boolean seAgrega() {
            return !duplicado || agregarIgual;
        }
    }

    /** Lo que se sacó del PDF sin la IA. */
    static final class Lectura {
        String formato = "";
        int hojas;
        final List<Articulo> articulos = new ArrayList<>();
        /** Hojas que no se reconocieron (para la IA). */
        final List<PdfLector.Pagina> sinLeer = new ArrayList<>();
        /** Lo que se adivinó en esas hojas sin IA (por si no hay IA). */
        final Map<Integer, List<Articulo>> adivinados = new LinkedHashMap<>();
        int hojasIlegibles;
    }

    interface Avance {
        void hoja(int hecha, int total);
    }

    // ═════════════════════════ Renglones ═════════════════════════

    static final class Linea {
        String texto = "";
        float x0;
        float x1;
        float y;
        float tam;
        boolean negrita;
        final List<PdfLector.Texto> partes = new ArrayList<>();

        @Override
        public String toString() {
            return String.format(Locale.US, "(%.0f,%.0f-%.0f t%.1f) %s", y, x0, x1, tam, texto);
        }
    }

    /** Junta los pedazos de texto en renglones (y los parte en columnas si hay un hueco grande). */
    static List<Linea> lineas(PdfLector.Pagina pg) {
        List<PdfLector.Texto> ts = new ArrayList<>();
        for (PdfLector.Texto t : pg.textos) if (t.horizontal && !t.s.trim().isEmpty()) ts.add(t);
        Collections.sort(ts, (a, b) -> a.y != b.y ? Float.compare(a.y, b.y) : Float.compare(a.x0, b.x0));
        List<List<PdfLector.Texto>> grupos = new ArrayList<>();
        List<Float> ys = new ArrayList<>();
        for (PdfLector.Texto t : ts) {
            int elegido = -1;
            for (int g = grupos.size() - 1; g >= 0 && g >= grupos.size() - 4; g--) {
                float tol = Math.max(1.2f, 0.25f * Math.min(t.tam, grupos.get(g).get(0).tam));
                if (Math.abs(ys.get(g) - t.y) <= tol) {
                    elegido = g;
                    break;
                }
            }
            if (elegido < 0) {
                grupos.add(new ArrayList<>());
                ys.add(t.y);
                elegido = grupos.size() - 1;
            }
            grupos.get(elegido).add(t);
        }
        List<Linea> r = new ArrayList<>();
        for (List<PdfLector.Texto> g : grupos) {
            Collections.sort(g, (a, b) -> Float.compare(a.x0, b.x0));
            Linea actual = null;
            float finAnterior = 0;
            for (PdfLector.Texto t : g) {
                float hueco = actual == null ? 0 : t.x0 - finAnterior;
                if (actual == null || hueco > Math.max(28f, 3.2f * Math.max(t.tam, actual.tam))) {
                    if (actual != null) r.add(cerrar(actual));
                    actual = new Linea();
                    actual.x0 = t.x0;
                    actual.y = t.y;
                }
                actual.partes.add(t);
                actual.tam = Math.max(actual.tam, t.tam);
                finAnterior = Math.max(finAnterior, t.x1);
                actual.x1 = Math.max(actual.x1, t.x1);
            }
            if (actual != null) r.add(cerrar(actual));
        }
        Collections.sort(r, (a, b) -> a.y != b.y ? Float.compare(a.y, b.y) : Float.compare(a.x0, b.x0));
        return r;
    }

    private static Linea cerrar(Linea l) {
        StringBuilder sb = new StringBuilder();
        float fin = -1e9f;
        int negritas = 0;
        float suma = 0;
        for (PdfLector.Texto t : l.partes) {
            if (sb.length() > 0) {
                float hueco = t.x0 - fin;
                boolean pegado = hueco >= -0.5f && hueco < 0.12f * t.tam;
                if (!pegado && sb.charAt(sb.length() - 1) != ' ' && !t.s.startsWith(" ")) sb.append(' ');
            }
            sb.append(t.s);
            fin = Math.max(fin, t.x1);
            if (t.negrita) negritas += t.s.length();
            suma += t.s.length();
        }
        l.texto = sb.toString().replaceAll("\\s+", " ").trim();
        l.negrita = negritas * 2 >= suma;
        return l;
    }

    // ═════════════════════════ Precios ═════════════════════════

    private static final Pattern PRECIO = Pattern.compile(
            "^(?:(?:MXN|MN|USD|US|DLS)\\s*)?(?:\\$|US\\$)?\\s*(\\d{1,3}(?:[,.]\\d{3})+|\\d+)(?:[.,](\\d{1,2}))?\\s*(?:MXN|M\\.?N\\.?|USD|DLLS?|DLS|PESOS|D[OÓ]LARES)?\\.?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FRACCION = Pattern.compile("^\\d{1,4}\\s*/\\s*\\d{1,4}$");

    /** "$1,500", "1,500.00 MXN", "$ 99.90"… → número; null si no es un precio. */
    static Double precioDe(String s) {
        if (s == null) return null;
        String t = s.trim().replace(' ', ' ');
        Matcher m = PRECIO.matcher(t);
        if (!m.matches()) return null;
        String entero = m.group(1);
        String dec = m.group(2);
        // "1,500" o "1.500": el separador de miles se quita
        String limpio = entero.replace(",", "").replace(".", "");
        try {
            double v = Double.parseDouble(limpio + (dec == null ? "" : "." + dec));
            return v > 0 && v < 1e9 ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** ¿Se ve como precio? (con signo de pesos, moneda o centavos; un número solito no cuenta). */
    static boolean esPrecio(String s) {
        if (precioDe(s) == null) return false;
        String u = s.toUpperCase(Locale.ROOT);
        return u.contains("$") || u.contains("MXN") || u.contains("USD") || u.matches(".*\\d[.,]\\d{2}\\s*$") || u.contains("PESOS")
                || u.contains("DLS") || u.contains("DLL") || u.contains("M.N") || u.matches(".*\\bMN\\b.*");
    }

    static String monedaDe(String s, String porDefecto) {
        String u = s == null ? "" : s.toUpperCase(Locale.ROOT);
        if (u.contains("USD") || u.contains("US$") || u.contains("DLS") || u.contains("DLL") || u.contains("DÓLAR") || u.contains("DOLAR")) return "USD";
        if (u.contains("MXN") || u.contains("PESOS") || u.contains("M.N") || u.matches(".*\\bMN\\b.*")) return "MXN";
        return porDefecto;
    }

    private static boolean dice(String s, String palabra) {
        return Textos.sinAcentos(s).contains(palabra);
    }

    // ═════════════════════════ Formatos conocidos ═════════════════════════

    private static boolean esA4(PdfLector.Pagina pg) {
        return Math.abs(pg.ancho - 595.28f) < 6 && Math.abs(pg.alto - 841.89f) < 6;
    }

    /** Versión web (jsPDF): un artículo por hoja. null si la hoja no es así. */
    static Articulo hojaWeb(PdfLector.Pagina pg, List<Linea> ls) {
        if (!esA4(pg)) return null;
        float pie = pg.alto - 12 * MM;
        boolean cabecera = false;
        for (Linea l : ls) if (l.y < 13 * MM && FRACCION.matcher(l.texto).matches()) cabecera = true;
        // Precio: grande y en negritas (22 pt), o "Consultar precio"
        Linea lp = null;
        PdfLector.Texto parte = null;
        for (Linea l : ls) {
            if (l.y < 22 * MM || l.y > pie) continue;
            for (PdfLector.Texto t : l.partes) {
                if (t.tam >= 18.5f && t.tam <= 26 && esPrecio(t.s)) {
                    lp = l;
                    parte = t;
                    break;
                }
            }
            if (lp != null) break;
            if (l.tam >= 8.5f && l.tam <= 11.5f && Textos.sinAcentos(l.texto).equals("consultar precio")) {
                lp = l;
                break;
            }
        }
        if (lp == null) return null;
        Articulo a = new Articulo();
        StringBuilder nombre = new StringBuilder(), desc = new StringBuilder();
        int lineasNombre = 0;
        for (Linea l : ls) {
            if (l.y > 13 * MM && l.y < 24 * MM) {
                if (dice(l.texto, "agotado")) a.disponible = false;
                continue;
            }
            if (l.y < 24 * MM || l.y >= lp.y - 1) continue;
            if (l.tam >= 15 && l.tam <= 21) {
                if (nombre.length() > 0) nombre.append(' ');
                nombre.append(l.texto);
                lineasNombre++;
            } else if (l.tam >= 7.5f && l.tam < 12.5f && lineasNombre > 0) {
                if (desc.length() > 0) desc.append(' ');
                desc.append(l.texto);
            }
        }
        if (lineasNombre == 0 && !cabecera) return null;
        a.nombrePdf = nombre.toString().trim();
        if (a.nombrePdf.equalsIgnoreCase("Artículo") || a.nombrePdf.equalsIgnoreCase("Articulo")) a.nombrePdf = "";
        a.descripcion = desc.toString().trim();
        if (parte != null) {
            a.precio = precioDe(parte.s);
            a.moneda = monedaDe(lp.texto, "MXN");
        }
        for (PdfLector.Imagen im : pg.imagenes) {
            if (im.y0 >= lp.y - 2 && im.y1 <= pie + 4 && im.area() > 900) a.fotos.add(foto(im));
        }
        ordenarFotos(a.fotos, false);
        return a;
    }

    /** Catálogo de esta misma app (versión 1.0 y 1.1, antes de guardar los datos adentro). */
    static Articulo hojaApp(PdfLector.Pagina pg, List<Linea> ls) {
        if (!esA4(pg)) return null;
        Linea lp = null;
        PdfLector.Texto parte = null;
        for (Linea l : ls) {
            if (l.y < 80 || l.y > pg.alto - 40) continue;
            for (PdfLector.Texto t : l.partes) {
                if (t.tam >= 32 && t.tam <= 48 && esPrecio(t.s)) {
                    lp = l;
                    parte = t;
                    break;
                }
            }
            if (lp != null) break;
            if (l.tam >= 20 && l.tam <= 28 && Textos.sinAcentos(l.texto).equals("precio a consultar")) {
                lp = l;
                break;
            }
        }
        if (lp == null) return null;
        Articulo a = new Articulo();
        List<Linea> nombre = new ArrayList<>();
        for (Linea l : ls) {
            // "+3" es el letrero encima de la última foto chiquita, no parte del nombre
            if (l.y < lp.y - 1 && l.y > 70 && l.tam >= 22 && l.tam <= 34 && !l.texto.matches("^\\+\\d+$")) nombre.add(l);
        }
        if (nombre.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (Linea l : nombre) sb.append(sb.length() == 0 ? "" : " ").append(l.texto);
        a.nombrePdf = sb.toString().trim();
        if (a.nombrePdf.equals("Sin nombre")) a.nombrePdf = "";
        float yNombre = nombre.get(0).y;
        for (Linea l : ls) {
            if (l.y < yNombre - 45 || l.y > yNombre + 2 || l.tam < 9 || l.tam > 12.5f) continue;
            String s = Textos.sinAcentos(l.texto);
            if (l.x0 > pg.ancho * 0.5f && (s.equals("disponible") || s.equals("agotado"))) {
                a.disponible = s.equals("disponible");
            } else if (l.x0 < pg.ancho * 0.5f && l.texto.equals(l.texto.toUpperCase(Locale.ROOT))) {
                a.categoria = Textos.capitalizar(l.texto.toLowerCase(Locale.ROOT));
            }
        }
        StringBuilder desc = new StringBuilder();
        for (Linea l : ls) {
            if (l.y <= lp.y + 2 || l.y > pg.alto - 60 || l.tam < 11 || l.tam > 14) continue;
            String s = Textos.sinAcentos(l.texto);
            if (s.contains("por whatsapp")) continue;
            desc.append(desc.length() == 0 ? "" : " ").append(l.texto);
        }
        a.descripcion = desc.toString().trim();
        if (parte != null) {
            a.precio = precioDe(parte.s);
            a.moneda = monedaDe(lp.texto, "MXN");
        }
        for (PdfLector.Imagen im : pg.imagenes) {
            if (im.y1 <= yNombre && im.y0 > 50 && im.area() > 900) a.fotos.add(foto(im));
        }
        ordenarFotos(a.fotos, true);
        return a;
    }

    private static Foto foto(PdfLector.Imagen im) {
        Foto f = new Foto();
        f.pagina = im.pagina;
        f.objeto = im.objeto();
        f.x0 = im.x0;
        f.y0 = im.y0;
        f.x1 = im.x1;
        f.y1 = im.y1;
        f.anchoHoja = im.anchoHoja;
        f.altoHoja = im.altoHoja;
        return f;
    }

    /** De arriba abajo y de izquierda a derecha; si mayorPrimero, la foto más grande va primero (la principal). */
    static void ordenarFotos(List<Foto> fs, boolean mayorPrimero) {
        Collections.sort(fs, (a, b) -> {
            if (mayorPrimero) {
                float aa = (a.x1 - a.x0) * (a.y1 - a.y0), ab = (b.x1 - b.x0) * (b.y1 - b.y0);
                if (Math.abs(aa - ab) > Math.max(aa, ab) * 0.3f) return Float.compare(ab, aa);
            }
            if (Math.abs(a.y0 - b.y0) > 20) return Float.compare(a.y0, b.y0);
            return Float.compare(a.x0, b.x0);
        });
        // la misma foto dibujada dos veces no se repite
        Set<Integer> vistas = new HashSet<>();
        for (int i = fs.size() - 1; i >= 0; i--) {
            int o = fs.get(i).objeto;
            if (o >= 0 && !vistas.add(o)) fs.remove(i);
        }
    }

    // ── Listas de precios ──

    /** ¿La primera hoja es la lista de precios de la versión web? */
    static boolean esListaWeb(PdfLector.Pagina pg, List<Linea> ls) {
        if (!esA4(pg)) return false;
        for (Linea l : ls) {
            if (l.y < 45 * MM && l.tam >= 9 && l.tam <= 11 && l.texto.equals("LISTA DE PRECIOS") && Math.abs(l.x0 - 16 * MM) < 4) return true;
        }
        return false;
    }

    /** Cada pedazo de texto como renglón aparte (en las listas, el nombre y el precio son pedazos distintos). */
    static List<Linea> piezas(List<Linea> ls) {
        List<Linea> r = new ArrayList<>();
        for (Linea l : ls) {
            for (PdfLector.Texto t : l.partes) {
                Linea p = new Linea();
                p.partes.add(t);
                p.x0 = t.x0;
                p.x1 = t.x1;
                p.y = t.y;
                p.tam = t.tam;
                r.add(cerrar(p));
            }
        }
        return r;
    }

    static List<Articulo> filasWeb(PdfLector.Pagina pg, List<Linea> ls, boolean primera) {
        float izq = 16 * MM, der = pg.ancho - 16 * MM;
        float desde = primera ? 30 * MM : 10 * MM, hasta = pg.alto - 15 * MM;
        List<Linea> nombres = new ArrayList<>(), precios = new ArrayList<>();
        for (Linea l : piezas(ls)) {
            if (l.y < desde || l.y > hasta || l.tam < 9.5f || l.tam > 12.5f) continue;
            if (Math.abs(l.x0 - izq) < 4) nombres.add(l);
            else if (Math.abs(l.x1 - der) < 6) precios.add(l);
        }
        return filas(nombres, precios, true);
    }

    /** ¿La primera hoja es la lista de precios de esta app? */
    static boolean esListaApp(PdfLector.Pagina pg, List<Linea> ls) {
        if (!esA4(pg)) return false;
        for (Linea l : ls) {
            if (l.y < 80 && l.texto.equals("LISTA DE PRECIOS") && l.x1 > pg.ancho - 60) return true;
        }
        return false;
    }

    static List<Articulo> filasApp(PdfLector.Pagina pg, List<Linea> ls, boolean primera, String[] categoria) {
        float izq = 48, der = pg.ancho - 48;
        float desde = primera ? 112 : 70, hasta = pg.alto - 42;
        List<Articulo> r = new ArrayList<>();
        List<Linea> nombres = new ArrayList<>(), precios = new ArrayList<>();
        // Los títulos de categoría van en mayúsculas, más chicos, y cambian la categoría de lo que sigue
        List<Linea> titulos = new ArrayList<>();
        for (Linea l : piezas(ls)) {
            if (l.y < desde || l.y > hasta) continue;
            if (Math.abs(l.x0 - izq) < 4 && l.tam >= 8.5f && l.tam < 10.5f && l.texto.equals(l.texto.toUpperCase(Locale.ROOT))) {
                titulos.add(l);
            } else if (l.tam >= 10.5f && l.tam <= 12.5f) {
                if (Math.abs(l.x0 - izq) < 4) nombres.add(l);
                else if (Math.abs(l.x1 - der) < 6) precios.add(l);
            }
        }
        // Se recorre en orden: cada fila toma la categoría del último título de arriba
        List<Articulo> filas = filas(nombres, precios, false);
        for (Articulo a : filas) {
            String cat = categoria[0];
            float y = a.pagina;
            for (Linea t : titulos) if (t.y < y) cat = Textos.capitalizar(t.texto.toLowerCase(Locale.ROOT));
            a.categoria = cat.equalsIgnoreCase("Otros") ? "" : cat;
            a.pagina = 0;
            r.add(a);
        }
        if (!titulos.isEmpty()) categoria[0] = Textos.capitalizar(titulos.get(titulos.size() - 1).texto.toLowerCase(Locale.ROOT));
        return r;
    }

    /**
     * Junta nombres (a la izquierda) con precios (a la derecha) del mismo renglón. Los renglones de nombre
     * que siguen abajo sin precio son la continuación del nombre. (Truco: a.pagina guarda la "y" un rato.)
     */
    private static List<Articulo> filas(List<Linea> nombres, List<Linea> precios, boolean continuar) {
        List<Articulo> r = new ArrayList<>();
        for (int i = 0; i < precios.size(); i++) {
            Linea p = precios.get(i);
            float siguiente = i + 1 < precios.size() ? precios.get(i + 1).y : Float.MAX_VALUE;
            StringBuilder nombre = new StringBuilder();
            int lineas = 0;
            for (Linea n : nombres) {
                if (Math.abs(n.y - p.y) < 2.5f || (continuar && n.y > p.y && n.y < siguiente - 2 && lineas > 0 && lineas < 4)) {
                    nombre.append(nombre.length() == 0 ? "" : " ").append(n.texto);
                    lineas++;
                }
            }
            if (lineas == 0) continue;
            Articulo a = new Articulo();
            a.nombrePdf = nombre.toString().replaceAll("\\s+", " ").trim();
            if (a.nombrePdf.endsWith("…")) a.revisar = true;
            if (a.nombrePdf.equals("Sin nombre") || a.nombrePdf.equals("Artículo")) a.nombrePdf = "";
            String pr = p.texto.trim();
            String s = Textos.sinAcentos(pr);
            if (s.equals("agotado")) {
                a.disponible = false;
            } else if (!s.startsWith("consultar")) {
                a.precio = precioDe(pr);
                a.moneda = monedaDe(pr, "MXN");
            }
            a.pagina = (int) p.y;
            r.add(a);
        }
        return r;
    }

    // ── Otras tiendas, sin IA (se marcan para revisar) ──

    /** Renglones "nombre ...... $precio" de cualquier lista. */
    static List<Articulo> listaGenerica(PdfLector.Pagina pg, List<Linea> ls) {
        List<Articulo> r = new ArrayList<>();
        // por renglón (misma y): el último pedazo es el precio
        List<List<Linea>> renglones = new ArrayList<>();
        for (Linea l : ls) {
            if (!renglones.isEmpty()) {
                List<Linea> u = renglones.get(renglones.size() - 1);
                if (Math.abs(u.get(0).y - l.y) < 2) {
                    u.add(l);
                    continue;
                }
            }
            List<Linea> n = new ArrayList<>();
            n.add(l);
            renglones.add(n);
        }
        for (List<Linea> rg : renglones) {
            if (rg.size() < 2) continue;
            Linea ultimo = rg.get(rg.size() - 1);
            if (!esPrecio(ultimo.texto)) continue;
            String mejor = "";
            for (int i = 0; i < rg.size() - 1; i++) {
                String t = rg.get(i).texto.trim();
                boolean codigo = !t.contains(" ") && t.matches(".*\\d.*") && t.length() <= 14;
                if (codigo || t.replaceAll("[^\\p{L}]", "").length() < 3) continue;
                if (t.length() > mejor.length()) mejor = t;
            }
            if (mejor.isEmpty()) continue;
            Articulo a = new Articulo();
            a.nombrePdf = mejor;
            a.precio = precioDe(ultimo.texto);
            a.moneda = monedaDe(ultimo.texto, "MXN");
            a.revisar = true;
            r.add(a);
        }
        return r.size() >= 2 ? r : new ArrayList<>();
    }

    /** Catálogos con foto arriba, nombre y precio abajo (rejillas). */
    static List<Articulo> rejillaGenerica(PdfLector.Pagina pg, List<Linea> ls) {
        List<Articulo> r = new ArrayList<>();
        float minArea = pg.ancho * pg.alto * 0.012f;
        List<PdfLector.Imagen> imgs = new ArrayList<>();
        for (PdfLector.Imagen im : pg.imagenes) if (im.area() >= minArea && !im.enLinea) imgs.add(im);
        if (imgs.isEmpty()) return r;
        Set<PdfLector.Imagen> usadas = new HashSet<>();
        for (Linea lp : ls) {
            if (!esPrecio(lp.texto)) continue;
            PdfLector.Imagen mejor = null;
            float dist = Float.MAX_VALUE;
            for (PdfLector.Imagen im : imgs) {
                if (usadas.contains(im)) continue;
                boolean columna = lp.x0 >= im.x0 - 25 && lp.x0 <= im.x1;
                float d = lp.y - im.y1;
                if (columna && d > -4 && d < pg.alto * 0.25f && d < dist) {
                    dist = d;
                    mejor = im;
                }
            }
            if (mejor == null) continue;
            usadas.add(mejor);
            StringBuilder nombre = new StringBuilder();
            for (Linea l : ls) {
                if (l == lp || l.y <= mejor.y1 || l.y >= lp.y - 1) continue;
                if (l.x0 < mejor.x0 - 25 || l.x0 > mejor.x1) continue;
                if (esPrecio(l.texto)) continue;
                nombre.append(nombre.length() == 0 ? "" : " ").append(l.texto);
            }
            if (nombre.length() == 0) continue;
            Articulo a = new Articulo();
            a.nombrePdf = nombre.toString().trim();
            a.precio = precioDe(lp.texto);
            a.moneda = monedaDe(lp.texto, "MXN");
            a.fotos.add(foto(mejor));
            a.revisar = true;
            r.add(a);
        }
        return r;
    }

    // ═════════════════════════ Datos guardados dentro del PDF (1.2+) ═════════════════════════

    static List<Articulo> desdeDatos(String json) throws IOException {
        Map<String, Object> d = Json.objeto(Json.leer(json));
        List<Articulo> r = new ArrayList<>();
        for (Object o : Json.lista(d.get("productos"))) {
            Map<String, Object> p = Json.objeto(o);
            Articulo a = new Articulo();
            a.nombrePdf = Textos.limpio(Json.texto(p, "nombre"));
            a.categoria = Textos.limpio(Json.texto(p, "categoria"));
            a.descripcion = Json.texto(p, "descripcion").trim();
            Object pr = p.get("precio");
            a.precio = pr instanceof Number && ((Number) pr).doubleValue() > 0 ? ((Number) pr).doubleValue() : null;
            a.moneda = "USD".equalsIgnoreCase(Json.texto(p, "moneda")) ? "USD" : "MXN";
            a.disponible = Json.booleano(p, "disponible", true);
            a.pagina = (int) Json.numero(p, "pagina", 0);
            if (p.get("ficha") instanceof Map) a.ficha = Ficha.deMapa(Json.objeto(p.get("ficha")));
            int nivel = (int) Json.numero(p, "nivel", 0);
            a.nivel = ReglasPrecio.nivelValido(nivel) ? nivel : 0;
            // Ya viene catalogado (PDF de la 1.3 o más nueva): no hace falta pedírselo otra vez a la IA
            if (a.ficha.conDatos() && ReglasPrecio.nivelValido(a.nivel)) a.nombradoIa = true;
            for (Object f : Json.lista(p.get("fotos"))) {
                if (!(f instanceof Number)) continue;
                Foto ft = new Foto();
                ft.objeto = ((Number) f).intValue();
                ft.pagina = a.pagina;
                a.fotos.add(ft);
            }
            r.add(a);
        }
        return r;
    }

    /**
     * Si el catálogo lo volvió a guardar otra app (para comprimirlo, firmarlo, unirlo…), los números de las fotos
     * cambian y los que traen los datos ya apuntan a otra cosa: salían fotos equivocadas o faltaban. Aquí se revisa
     * cada producto con fotos; si sus números no son exactamente las fotos de su hoja, se toman las que de verdad
     * están dibujadas en esa hoja, en el mismo orden (primero la principal).
     */
    static void revisarFotos(PdfLector l, List<Articulo> arts) {
        int hojas = l.totalPaginas();
        for (Articulo a : arts) {
            if (a.fotos.isEmpty() || a.pagina < 1 || a.pagina > hojas) continue;
            try {
                Set<Integer> guardadas = new HashSet<>();
                for (Foto f : a.fotos) guardadas.add(f.objeto);
                if (l.fotosDeHoja(a.pagina - 1).equals(guardadas)) continue;
                PdfLector.Pagina pg = l.pagina(a.pagina - 1);
                List<Foto> deHoja = new ArrayList<>();
                Set<Integer> vistas = new HashSet<>();
                for (PdfLector.Imagen im : pg.imagenes) {
                    if (im.area() <= 900) continue;
                    int o = im.objeto();
                    if (o >= 0 && !vistas.add(o)) continue;
                    deHoja.add(foto(im));
                }
                a.fotos.clear();
                a.fotos.addAll(deHoja);
            } catch (IOException | RuntimeException e) {
                // Si la hoja no se puede leer, se quedan los números que traía
            }
        }
    }

    // ═════════════════════════ Todo el PDF ═════════════════════════

    static final String FORMATO_DATOS = "Catálogo de esta app";
    static final String FORMATO_WEB = "Catálogo de la versión web";
    static final String FORMATO_LISTA_WEB = "Lista de precios de la versión web";
    static final String FORMATO_APP = "Catálogo de esta app";
    static final String FORMATO_LISTA_APP = "Lista de precios de esta app";
    static final String FORMATO_OTRO = "PDF de otra tienda";

    static Lectura leer(PdfLector l, Avance avance) throws IOException {
        Lectura r = new Lectura();
        r.hojas = l.totalPaginas();
        String datos = l.datosCatalogoMN();
        if (datos != null) {
            try {
                r.articulos.addAll(desdeDatos(datos));
                revisarFotos(l, r.articulos);
                r.formato = "lista".equals(Json.texto(Json.objeto(Json.leer(datos)), "tipo")) ? FORMATO_LISTA_APP : FORMATO_DATOS;
                if (avance != null) avance.hoja(r.hojas, r.hojas);
                return r;
            } catch (IOException e) {
                r.articulos.clear();
            }
        }
        PdfLector.Pagina p0 = l.pagina(0);
        List<Linea> l0 = lineas(p0);
        boolean listaWeb = esListaWeb(p0, l0);
        boolean listaApp = !listaWeb && esListaApp(p0, l0);
        String[] categoria = {""};
        int web = 0, app = 0;
        for (int i = 0; i < r.hojas; i++) {
            PdfLector.Pagina pg = i == 0 ? p0 : l.pagina(i);
            List<Linea> ls = i == 0 ? l0 : lineas(pg);
            List<Articulo> deHoja = new ArrayList<>();
            if (listaWeb) {
                deHoja.addAll(filasWeb(pg, ls, i == 0));
            } else if (listaApp) {
                deHoja.addAll(filasApp(pg, ls, i == 0, categoria));
            } else {
                Articulo a = hojaWeb(pg, ls);
                if (a != null) {
                    web++;
                } else {
                    a = hojaApp(pg, ls);
                    if (a != null) app++;
                }
                if (a != null) deHoja.add(a);
            }
            for (Articulo a : deHoja) {
                a.pagina = pg.numero;
                for (Foto f : a.fotos) f.pagina = pg.numero;
            }
            r.articulos.addAll(deHoja);
            if (deHoja.isEmpty()) {
                if (pg.ilegible) r.hojasIlegibles++;
                boolean conAlgo = !pg.textos.isEmpty() || !pg.imagenes.isEmpty() || pg.ilegible;
                if (conAlgo) {
                    r.sinLeer.add(pg);
                    List<Articulo> adiv = new ArrayList<>(rejillaGenerica(pg, ls));
                    if (adiv.isEmpty()) adiv.addAll(listaGenerica(pg, ls));
                    for (Articulo a : adiv) {
                        a.pagina = pg.numero;
                        for (Foto f : a.fotos) f.pagina = pg.numero;
                    }
                    r.adivinados.put(pg.numero, adiv);
                }
            }
            if (avance != null) avance.hoja(i + 1, r.hojas);
        }
        if (listaWeb) r.formato = FORMATO_LISTA_WEB;
        else if (listaApp) r.formato = FORMATO_LISTA_APP;
        else if (web > 0 && web >= app) r.formato = FORMATO_WEB;
        else if (app > 0) r.formato = FORMATO_APP;
        else r.formato = FORMATO_OTRO;
        // En los formatos conocidos, las hojas sin artículos son la portada o el final: no se le pasan a la IA
        if (!r.formato.equals(FORMATO_OTRO)) {
            for (int i = r.sinLeer.size() - 1; i >= 0; i--) {
                PdfLector.Pagina pg = r.sinLeer.get(i);
                boolean conPrecio = false;
                for (PdfLector.Texto t : pg.textos) if (esPrecio(t.s.trim())) conPrecio = true;
                if (!conPrecio || pg.numero == 1) {
                    r.adivinados.remove(pg.numero);
                    r.sinLeer.remove(i);
                }
            }
        }
        return r;
    }

    // ═════════════════════════ IA: leer una hoja ═════════════════════════

    /** Lo que se le pide a la IA para una hoja que no se reconoció (va con la imagen de la hoja). */
    static String instruccionesHoja(PdfLector.Pagina pg, List<Linea> ls, int totalHojas) {
        StringBuilder s = new StringBuilder(4096);
        s.append("Te mando la hoja ").append(pg.numero).append(" de ").append(totalHojas)
                .append(" de un catálogo o lista de precios en PDF. Un vendedor quiere pasar sus artículos a su catálogo nuevo.\n")
                .append("Lista SOLO los artículos que se venden en esta hoja. No cuentes portadas, logotipos, encabezados, ")
                .append("datos de contacto, formas de pago ni avisos.\n")
                .append("Para cada artículo:\n")
                .append("- nombre: tal cual lo dice la hoja (no lo cambies).\n")
                .append("- precio: número sin signos (1500, 99.9) o null si no trae precio. Si hay precio normal y de oferta, el de oferta.\n")
                .append("- moneda: \"MXN\" o \"USD\".\n")
                .append("- descripcion: lo que diga la hoja de ese artículo (corto), o \"\".\n")
                .append("- categoria: si la hoja la dice, o \"\".\n")
                .append("- disponible: false si dice agotado.\n")
                .append("- imagenes: los números de la lista IMÁGENES que son fotos de ese artículo ([] si no tiene).\n")
                .append("- caja: si su foto NO está en la lista IMÁGENES (por ejemplo, la hoja es una foto escaneada), ")
                .append("dónde está la foto en la hoja en milésimas [izquierda, arriba, derecha, abajo]; si no, null.\n");
        s.append("\nIMÁGENES (caja en milésimas de la hoja: [izquierda, arriba, derecha, abajo]):\n");
        int n = 0;
        for (PdfLector.Imagen im : pg.imagenes) {
            if (n >= 60) break;
            s.append(n++).append(": ").append(caja(im.x0, im.y0, im.x1, im.y1, pg)).append('\n');
        }
        if (n == 0) s.append("(ninguna)\n");
        if (!ls.isEmpty()) {
            s.append("\nTEXTO DE LA HOJA (renglón por renglón, con su altura en milésimas):\n");
            int k = 0;
            for (Linea l : ls) {
                if (k++ >= 160) break;
                s.append('[').append(Math.round(l.y / pg.alto * 1000)).append("] ").append(Textos.corto(l.texto, 160)).append('\n');
            }
        }
        s.append("\nResponde SOLO con este JSON, sin markdown:\n")
                .append("{\"articulos\":[{\"nombre\":\"…\",\"precio\":1500,\"moneda\":\"MXN\",\"descripcion\":\"\",\"categoria\":\"\",")
                .append("\"disponible\":true,\"imagenes\":[0],\"caja\":null}]}\n")
                .append("Si la hoja no tiene artículos: {\"articulos\":[]}\n");
        return s.toString();
    }

    private static String caja(float x0, float y0, float x1, float y1, PdfLector.Pagina pg) {
        return "[" + Math.round(x0 / pg.ancho * 1000) + ", " + Math.round(y0 / pg.alto * 1000) + ", "
                + Math.round(x1 / pg.ancho * 1000) + ", " + Math.round(y1 / pg.alto * 1000) + "]";
    }

    /** Los artículos que la IA encontró en la hoja (con sus fotos: de la lista o recortadas de la hoja). */
    static List<Articulo> leerHoja(String textoModelo, PdfLector.Pagina pg) throws IOException {
        Object o = Gemini.jsonDeTexto(textoModelo);
        if (o == null) throw new Gemini.Falla("La IA contestó algo que no se entiende.", 0, false, false);
        List<PdfLector.Imagen> imgs = pg.imagenes.size() > 60 ? pg.imagenes.subList(0, 60) : pg.imagenes;
        List<Articulo> r = new ArrayList<>();
        for (Object x : Json.lista(Json.objeto(o).get("articulos"))) {
            Map<String, Object> m = Json.objeto(x);
            Articulo a = new Articulo();
            a.nombrePdf = Textos.corto(Json.texto(m, "nombre").replace('\n', ' ').trim(), 120);
            if (a.nombrePdf.isEmpty()) continue;
            a.precio = numero(m.get("precio"));
            a.moneda = monedaDe(Json.texto(m, "moneda"), "MXN");
            a.descripcion = Textos.corto(Json.texto(m, "descripcion").trim(), 300);
            a.categoria = Textos.capitalizar(Textos.corto(Json.texto(m, "categoria").trim(), 30));
            a.disponible = Json.booleano(m, "disponible", true);
            a.pagina = pg.numero;
            for (Object i : Json.lista(m.get("imagenes"))) {
                int k = i instanceof Number ? ((Number) i).intValue() : -1;
                if (k >= 0 && k < imgs.size()) a.fotos.add(foto(imgs.get(k)));
            }
            List<Object> c = Json.lista(m.get("caja"));
            if (a.fotos.isEmpty() && c.size() == 4) {
                float[] v = new float[4];
                boolean bien = true;
                for (int k = 0; k < 4; k++) {
                    Double d = numero(c.get(k));
                    if (d == null) bien = false;
                    else v[k] = d.floatValue() / 1000f;
                }
                if (bien && v[2] > v[0] + 0.03f && v[3] > v[1] + 0.03f) {
                    Foto f = new Foto();
                    f.pagina = pg.numero;
                    f.x0 = Math.max(0, v[0]) * pg.ancho;
                    f.y0 = Math.max(0, v[1]) * pg.alto;
                    f.x1 = Math.min(1, v[2]) * pg.ancho;
                    f.y1 = Math.min(1, v[3]) * pg.alto;
                    f.anchoHoja = pg.ancho;
                    f.altoHoja = pg.alto;
                    a.fotos.add(f);
                }
            }
            ordenarFotos(a.fotos, false);
            r.add(a);
        }
        return r;
    }

    private static Double numero(Object o) {
        if (o instanceof Number) {
            double v = ((Number) o).doubleValue();
            return v > 0 ? v : null;
        }
        if (o instanceof String) {
            Double v = precioDe((String) o);
            if (v != null) return v;
            return Precios.leer((String) o);
        }
        return null;
    }

    // ═════════════════════════ IA: la catalogadora (nombre oficial, ficha técnica y nivel) ═════════════════════════

    static final String ORIGEN_PDF = "un catálogo anterior en PDF";

    /** El texto que acompaña a la foto de cada artículo (sin precios: la catalogadora no los necesita). */
    static String textoArticulo(int i, Articulo a) {
        return Catalogador.textoRegistro(i, a.nombrePdf.isEmpty() ? a.nombre : a.nombrePdf, a.categoria, a.descripcion,
                !a.fotos.isEmpty() && a.fotos.get(0).archivo != null);
    }

    /** Aplica lo que registró la IA a cada artículo del lote. Regresa cuántos cambió. */
    static int aplicar(List<Catalogador.Pieza> piezas, List<Articulo> lote, List<String> categorias) {
        int n = 0;
        for (Catalogador.Pieza p : piezas) {
            if (p.indice < 0 || p.indice >= lote.size()) continue;
            Articulo a = lote.get(p.indice);
            if (!p.nombre.isEmpty()) a.nombre = p.nombre;
            if (!p.categoria.isEmpty()) a.categoria = deLista(p.categoria, categorias);
            if (!p.descripcion.isEmpty()) a.descripcion = p.descripcion;
            if (p.ficha.conDatos() || !p.ficha.inscripciones.isEmpty() || a.ficha.vacia()) a.ficha = p.ficha.copia();
            if (ReglasPrecio.nivelValido(p.nivel)) a.nivel = p.nivel;
            a.revisar = !p.seguro || (a.revisar && p.nombre.isEmpty());
            a.nombradoIa = true;
            n++;
        }
        return n;
    }

    // ═════════════════════════ Precios: los del PDF o los de tus reglas ═════════════════════════

    /** Guarda el precio original del PDF (una sola vez, al leerlo). */
    static void recordarPreciosPdf(List<Articulo> arts) {
        for (Articulo a : arts) {
            a.precioPdf = a.precio;
            a.monedaPdf = Textos.vacio(a.moneda) ? "MXN" : a.moneda;
        }
    }

    /**
     * Pone el precio de tus reglas: con todas=true a todo artículo al que le aplique una regla ("Mis reglas");
     * si no, solo a los que no traían precio en el PDF (o que ya estaban en automático). Lo que escribiste tú no se toca.
     */
    static int ponerPrecios(List<Articulo> arts, ReglasPrecio r, boolean todas) {
        int n = 0;
        for (Articulo a : arts) {
            if (a.precioManual || !(todas || a.precioAuto || a.precioPdf == null)) continue;
            ReglasPrecio.Resultado res = r.precio(a.categoria, a.nivel);
            if (res == null) continue;
            a.precio = res.precio;
            a.moneda = "MXN";
            a.precioAuto = true;
            n++;
        }
        return n;
    }

    /** Regresa al precio que traía el PDF los que estaban en automático. */
    static void preciosDelPdf(List<Articulo> arts) {
        for (Articulo a : arts) {
            if (a.precioManual || !a.precioAuto || a.precioPdf == null) continue;
            a.precio = a.precioPdf;
            a.moneda = a.monedaPdf;
            a.precioAuto = false;
        }
    }

    /** "tenis" → "Tenis" si ya existe esa categoría (para no repetirlas con otra forma). */
    static String deLista(String cat, List<String> categorias) {
        if (categorias != null) {
            String b = Textos.sinAcentos(cat);
            for (String c : categorias) if (Textos.sinAcentos(c).equals(b)) return c;
        }
        return cat;
    }

    // ═════════════════════════ Repetidos ═════════════════════════

    static String clave(String nombre) {
        String s = Textos.sinAcentos(nombre == null ? "" : nombre).replaceAll("[^a-z0-9]+", " ").trim();
        return s.replaceAll("\\s+", " ");
    }

    /** Marca los que ya están en tu catálogo (por nombre) y los repetidos dentro del mismo PDF. */
    static int marcarRepetidos(List<Articulo> arts, List<String> nombresExistentes) {
        Set<String> ya = new HashSet<>();
        for (String n : nombresExistentes) {
            String k = clave(n);
            if (!k.isEmpty()) ya.add(k);
        }
        Set<String> enPdf = new HashSet<>();
        int n = 0;
        for (Articulo a : arts) {
            String k1 = clave(a.nombrePdf), k2 = clave(a.nombre);
            boolean dup = (!k1.isEmpty() && ya.contains(k1)) || (!k2.isEmpty() && ya.contains(k2));
            String kp = k1 + "|" + (a.precio == null ? "" : a.precio);
            if (!dup && !k1.isEmpty() && !enPdf.add(kp)) dup = true;
            a.duplicado = dup;
            if (dup) n++;
        }
        return n;
    }

    // ═════════════════════════ Guardar la revisión (para seguir después) ═════════════════════════

    static String aJson(String archivoPdf, String formato, int hojas, List<Articulo> arts) {
        return aJson(archivoPdf, formato, hojas, false, arts);
    }

    static String aJson(String archivoPdf, String formato, int hojas, boolean preciosReglas, List<Articulo> arts) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("v", 2);
        d.put("archivo", archivoPdf);
        d.put("formato", formato);
        d.put("hojas", hojas);
        d.put("preciosReglas", preciosReglas);
        List<Object> l = new ArrayList<>();
        for (Articulo a : arts) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.id);
            m.put("nombrePdf", a.nombrePdf);
            m.put("nombre", a.nombre);
            m.put("categoria", a.categoria);
            m.put("descripcion", a.descripcion);
            m.put("precio", a.precio);
            m.put("moneda", a.moneda);
            m.put("disponible", a.disponible);
            m.put("pagina", a.pagina);
            m.put("duplicado", a.duplicado);
            m.put("agregarIgual", a.agregarIgual);
            m.put("nombradoIa", a.nombradoIa);
            m.put("revisar", a.revisar);
            if (!a.ficha.vacia() || !a.ficha.confirmada) m.put("ficha", a.ficha.aMapa());
            m.put("nivel", a.nivel);
            m.put("precioPdf", a.precioPdf);
            m.put("monedaPdf", a.monedaPdf);
            m.put("precioAuto", a.precioAuto);
            m.put("precioManual", a.precioManual);
            List<Object> fs = new ArrayList<>();
            for (Foto f : a.fotos) if (f.archivo != null) fs.add(f.archivo);
            m.put("fotos", fs);
            l.add(m);
        }
        d.put("articulos", l);
        return Json.escribir(d);
    }

    static final class Sesion {
        String archivo = "";
        String formato = "";
        int hojas;
        /** "Mis reglas": todos los artículos con regla toman ese precio (si no, se respetan los del PDF). */
        boolean preciosReglas;
        final List<Articulo> articulos = new ArrayList<>();
    }

    static Sesion deJson(String json) throws IOException {
        Map<String, Object> d = Json.objeto(Json.leer(json));
        Sesion s = new Sesion();
        s.archivo = Json.texto(d, "archivo");
        s.formato = Json.texto(d, "formato");
        s.hojas = (int) Json.numero(d, "hojas", 0);
        s.preciosReglas = Json.booleano(d, "preciosReglas", false);
        boolean v1 = Json.numero(d, "v", 1) < 2;
        for (Object o : Json.lista(d.get("articulos"))) {
            Map<String, Object> m = Json.objeto(o);
            Articulo a = new Articulo();
            String id = Json.texto(m, "id");
            if (!id.isEmpty()) a.id = id;
            a.nombrePdf = Json.texto(m, "nombrePdf");
            a.nombre = Json.texto(m, "nombre");
            a.categoria = Json.texto(m, "categoria");
            a.descripcion = Json.texto(m, "descripcion");
            Object p = m.get("precio");
            a.precio = p instanceof Number ? ((Number) p).doubleValue() : null;
            a.moneda = Json.texto(m, "moneda").isEmpty() ? "MXN" : Json.texto(m, "moneda");
            a.disponible = Json.booleano(m, "disponible", true);
            a.pagina = (int) Json.numero(m, "pagina", 0);
            a.duplicado = Json.booleano(m, "duplicado", false);
            a.agregarIgual = Json.booleano(m, "agregarIgual", false);
            a.nombradoIa = Json.booleano(m, "nombradoIa", false);
            a.revisar = Json.booleano(m, "revisar", false);
            if (m.get("ficha") instanceof Map) a.ficha = Ficha.deMapa(Json.objeto(m.get("ficha")));
            int nivel = (int) Json.numero(m, "nivel", 0);
            a.nivel = ReglasPrecio.nivelValido(nivel) ? nivel : 0;
            Object pp = m.get("precioPdf");
            // Revisiones de la 1.2 no guardaban el precio del PDF: es el que tienen
            a.precioPdf = v1 ? a.precio : pp instanceof Number ? ((Number) pp).doubleValue() : null;
            a.monedaPdf = v1 || Json.texto(m, "monedaPdf").isEmpty() ? a.moneda : Json.texto(m, "monedaPdf");
            a.precioAuto = Json.booleano(m, "precioAuto", false) && a.precio != null;
            a.precioManual = Json.booleano(m, "precioManual", false);
            for (Object f : Json.lista(m.get("fotos"))) {
                if (!(f instanceof String) || ((String) f).isEmpty()) continue;
                Foto ft = new Foto();
                ft.archivo = (String) f;
                ft.pagina = a.pagina;
                a.fotos.add(ft);
            }
            s.articulos.add(a);
        }
        return s;
    }

    /** Resumen corto para la pantalla: "24 artículos · 22 con foto · 3 ya los tienes". */
    static String resumen(List<Articulo> arts) {
        int conFoto = 0, dup = 0;
        for (Articulo a : arts) {
            if (!a.fotos.isEmpty()) conFoto++;
            if (a.duplicado && !a.agregarIgual) dup++;
        }
        StringBuilder s = new StringBuilder(Textos.plural(arts.size(), "artículo", "artículos"));
        if (!arts.isEmpty()) s.append(" · ").append(conFoto == arts.size() ? "todos con foto" : conFoto + " con foto");
        if (dup > 0) s.append(" · ").append(dup == 1 ? "1 ya lo tienes" : dup + " ya los tienes");
        return s.toString();
    }

    static Map<String, Articulo> porId(List<Articulo> arts) {
        Map<String, Articulo> m = new HashMap<>();
        for (Articulo a : arts) m.put(a.id, a);
        return m;
    }
}
