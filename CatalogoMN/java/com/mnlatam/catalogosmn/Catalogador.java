package com.mnlatam.catalogosmn;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * La IA como catalogadora de una colección (en Java puro, se prueba en la computadora).
 *
 * Registra cada artículo como la ficha técnica de un museo: lee lo que trae grabado o impreso (etiquetas, códigos,
 * caja), lo investiga en internet y regresa un JSON limpio: nombre oficial, ficha técnica, categoría, una
 * descripción técnica y un nivel del 1 al 5 según en cuánto se consigue en internet. Nunca regresa precios ni
 * habla de ventas: el precio lo ponen tus reglas (ReglasPrecio). Si aun así se cuela algo de dinero o de venta,
 * {@link #limpiar} lo quita.
 *
 * Se usa en tres lugares: fotos nuevas (las agrupa por pieza), artículos que vienen de un PDF o de tu catálogo
 * (cada uno con sus datos y su foto) y "Investigar con la IA" en un producto (varias fotos de la misma pieza).
 */
final class Catalogador {
    private Catalogador() {}

    static final int FOTOS_POR_LOTE = 10;
    static final int FOTOS_POR_LOTE_BUSCANDO = 6;
    static final int REGISTROS_POR_LOTE = 8;
    static final int REGISTROS_POR_LOTE_BUSCANDO = 6;
    /** Fotos de un solo producto al investigarlo. */
    static final int FOTOS_PIEZA = 4;

    static int fotosPorLote(boolean buscar) {
        return buscar ? FOTOS_POR_LOTE_BUSCANDO : FOTOS_POR_LOTE;
    }

    static int registrosPorLote(boolean buscar) {
        return buscar ? REGISTROS_POR_LOTE_BUSCANDO : REGISTROS_POR_LOTE;
    }

    /** Lo que la IA registró de una pieza. */
    static final class Pieza {
        /** Fotos de la pieza (solo al agrupar fotos nuevas). */
        final List<Integer> fotos = new ArrayList<>();
        /** Número del registro que mandamos (artículos de un PDF o del catálogo). */
        int indice = -1;
        String nombre = "";
        String categoria = "";
        String descripcion = "";
        final Ficha ficha = new Ficha();
        int nivel;
        boolean seguro = true;
        /** Es la misma pieza que este producto que ya tienes (-1 = ninguno). */
        long registrado = -1;
    }

    static final class Respuesta {
        final List<Pieza> piezas;
        final String modelo;
        final int busquedas;

        Respuesta(List<Pieza> piezas, String modelo, int busquedas) {
            this.piezas = piezas;
            this.modelo = modelo;
            this.busquedas = busquedas;
        }
    }

    // ═════════════════════════ Instrucciones ═════════════════════════

    static final String PAPEL = "Eres catalogador de una colección: registras cada pieza como en la ficha técnica de un museo. "
            + "Identificas qué es exactamente y anotas sus datos técnicos con precisión, sin opiniones ni adjetivos.\n";

    /** La regla del nombre (la misma para fotos nuevas, PDFs y tu catálogo). */
    static final String REGLA_NOMBRE = "el nombre oficial de la pieza tal como aparece en internet (en la página de la marca o en "
            + "tiendas grandes como Amazon, Mercado Libre o Liverpool): marca, modelo y versión o edición, y el color o la variante si se "
            + "distingue, escrito como lo escribe la marca (por ejemplo \"Nike Air Max 270\", \"Adidas Samba OG\", "
            + "\"Apple AirPods Pro (2.ª generación)\" o \"Perfume Dior Sauvage EDT 100 ml\"). Sin tallas, sin emojis y sin adjetivos "
            + "(original, nuevo, calidad AAA). Máximo 10 palabras";

    private static final String SIN_MARCA = "Si no se ve la marca ni el modelo, un nombre corto y claro de lo que es (por ejemplo \"Bolsa de piel café\").";

    private static final String CIERRE = "Es un registro técnico: en ningún campo escribas precios, cantidades de dinero ni monedas, "
            + "ni hables de venta, compradores, ofertas o envíos.\nResponde SOLO con este JSON, sin markdown ni texto extra:\n";

    private static final String CAMPOS_JSON = "\"nombre\":\"…\",\"marca\":\"…\",\"modelo\":\"…\",\"variante\":\"…\",\"medida\":\"…\","
            + "\"codigo\":\"…\",\"material\":\"…\",\"anio\":\"…\",\"origen\":\"…\",\"inscripciones\":[\"…\"],\"categoria\":\"…\","
            + "\"descripcion\":\"…\",\"nivel\":3,\"seguro\":true";

    private static String lista(List<String> l, int max) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < l.size() && i < max; i++) s.append(i == 0 ? "" : ", ").append('"').append(l.get(i).replace('"', '\'')).append('"');
        return s.toString();
    }

    /** Los pasos comunes: inscripciones, investigar, nombre, ficha, categoría, descripción, nivel y seguro. */
    private static int pasos(StringBuilder s, int n, String extraNombre, String extraDescripcion, List<String> categorias,
                             ReglasPrecio reglas, boolean buscar, boolean una) {
        String cual = una ? "la pieza" : "cada pieza";
        s.append(n++).append(". inscripciones: copia tal cual los datos técnicos que se vean grabados, impresos o bordados en la pieza, ")
                .append("sus etiquetas o su caja (código de estilo o SKU, número de modelo o de serie, lote, contenido, materiales, ")
                .append("país de fabricación, año o temporada). No copies etiquetas de precio.\n");
        if (buscar) {
            s.append(n++).append(". Investiga en internet ").append(cual).append(": con el código o el modelo confirma qué es exactamente (marca, modelo, ")
                    .append("versión, color oficial, año de lanzamiento y materiales) y en cuánto se consigue hoy.\n");
        } else {
            s.append(n++).append(". Identifica ").append(cual).append(" con lo que se ve y con lo que sabes de ese modelo.\n");
        }
        s.append(n++).append(". nombre: ").append(REGLA_NOMBRE).append(". ").append(extraNombre).append('\n');
        s.append(n++).append(". Ficha: marca, modelo, variante (color oficial o edición), medida (contenido, capacidad o tamaño; ")
                .append("sin tallas de ropa ni de calzado), codigo (código de estilo, SKU o número de modelo), material, anio ")
                .append("(año de lanzamiento) y origen (país de fabricación). Deja \"\" lo que no se vea ni hayas confirmado: no inventes.\n");
        s.append(n++).append(". categoria: corta y en plural. ");
        if (categorias != null && !categorias.isEmpty()) {
            s.append("Si encaja, usa exactamente una de estas: ").append(lista(categorias, 40))
                    .append(". Si ninguna encaja, pon una nueva (por ejemplo \"Tenis\", \"Gorras\" o \"Perfumes\").\n");
        } else {
            s.append("Por ejemplo \"Tenis\", \"Gorras\" o \"Perfumes\".\n");
        }
        s.append(n++).append(". descripcion: una o dos frases técnicas en presente: qué es, de qué está hecha, cómo está construida ")
                .append("y qué la distingue.").append(extraDescripcion).append('\n');
        ReglasPrecio r = reglas == null ? new ReglasPrecio() : reglas;
        s.append(n++).append(". nivel: del 1 al 5, según en cuánto se consigue hoy en internet en México (pieza nueva; si ya no se ")
                .append("fabrica, lo que piden por ella): ").append(r.paraIa()).append(" (pesos mexicanos). Si no hay forma de saberlo, 0.\n");
        s.append(n++).append(". seguro: true si confirmaste qué pieza es (por un código legible").append(buscar ? " o por la búsqueda" : "")
                .append("); false si es una estimación.\n");
        return n;
    }

    /** Fotos recién tomadas: agrupar por pieza y registrar cada una. */
    static String instruccionesFotos(int nFotos, List<Gemini.Conocido> conocidos, List<String> categorias, ReglasPrecio reglas, boolean buscar) {
        StringBuilder s = new StringBuilder(4096);
        s.append(PAPEL).append("Te mando ").append(nFotos).append(nFotos == 1 ? " foto numerada" : " fotos numeradas")
                .append(" desde 0; antes de cada una va el texto \"FOTO n\". Puede haber varias fotos de la MISMA pieza: ")
                .append("otro ángulo, la suela, la etiqueta o la caja.\n")
                .append("1. Agrupa las fotos de la misma pieza (mismo modelo y mismo color). Cada foto va en un solo grupo; si dudas, sepáralas.\n");
        int n = pasos(s, 2, SIN_MARCA, "", categorias, reglas, buscar, false);
        if (conocidos != null && !conocidos.isEmpty()) {
            s.append(n).append(". registrado: si la pieza es claramente la MISMA que una de PIEZAS YA REGISTRADAS (mismo modelo y color), ")
                    .append("pon su número; si no, -1.\nPIEZAS YA REGISTRADAS:\n");
            for (Gemini.Conocido k : conocidos) {
                s.append(k.id).append(": ").append(k.nombre.replace('\n', ' '));
                if (!k.categoria.isEmpty()) s.append(" (").append(k.categoria).append(')');
                s.append('\n');
            }
        } else {
            s.append(n).append(". registrado: -1.\n");
        }
        s.append(CIERRE).append("{\"articulos\":[{\"fotos\":[0,1],").append(CAMPOS_JSON).append(",\"registrado\":-1}]}\n");
        return s.toString();
    }

    /**
     * Artículos que ya tienen datos (de un PDF viejo o de tu catálogo), cada uno con su texto y, si tiene, su foto.
     * origen: "un catálogo anterior en PDF" o "el inventario de la colección".
     */
    static String instruccionesRegistros(int n, String origen, List<String> categorias, ReglasPrecio reglas, boolean buscar) {
        StringBuilder s = new StringBuilder(4096);
        s.append(PAPEL).append("Te mando ").append(n).append(n == 1 ? " pieza numerada" : " piezas numeradas").append(" desde 0 de ")
                .append(origen).append("; cada una trae los datos que ya tenía y, si tiene, su foto.\nPara cada pieza:\n");
        pasos(s, 1, "Respeta lo que dicen sus datos (modelo, capacidad, color): no la cambies por otra pieza. Si no estás seguro de qué "
                        + "es, deja el nombre que traía bien escrito (mayúsculas correctas, sin abreviaturas ni faltas de ortografía) y pon seguro en false.",
                " Si ya traía descripción, respeta sus datos.", categorias, reglas, buscar, false);
        s.append(CIERRE).append("{\"articulos\":[{\"i\":0,").append(CAMPOS_JSON).append("}]}\n");
        return s.toString();
    }

    /** El texto que acompaña a cada registro (sin precios: no le hacen falta a la catalogadora). */
    static String textoRegistro(int i, String nombre, String categoria, String descripcion, boolean conFoto) {
        StringBuilder s = new StringBuilder();
        s.append("PIEZA ").append(i).append(" — datos que tenía: nombre \"").append(Textos.limpio(nombre).replace('"', '\'')).append('"');
        if (!Textos.vacio(categoria)) s.append("; categoría \"").append(categoria.trim()).append('"');
        if (!Textos.vacio(descripcion)) s.append("; descripción \"").append(Textos.corto(descripcion.replace('\n', ' '), 300).replace('"', '\'')).append('"');
        if (!conFoto) s.append(" (sin foto)");
        return s.toString();
    }

    /** Varias fotos de UN solo producto ("Investigar con la IA"). */
    static String instruccionesPieza(int nFotos, String nombre, String categoria, String descripcion, List<String> categorias,
                                     ReglasPrecio reglas, boolean buscar) {
        StringBuilder s = new StringBuilder(4096);
        s.append(PAPEL).append("Te mando ").append(nFotos == 1 ? "1 foto" : nFotos + " fotos").append(" de UNA sola pieza")
                .append(nFotos > 1 ? " (otros ángulos, la etiqueta o la caja)" : "").append('.');
        if (!Textos.vacio(nombre) || !Textos.vacio(descripcion)) {
            s.append(" Datos que ya tiene: nombre \"").append(Textos.limpio(nombre).replace('"', '\'')).append('"');
            if (!Textos.vacio(categoria)) s.append("; categoría \"").append(categoria.trim()).append('"');
            if (!Textos.vacio(descripcion)) s.append("; descripción \"").append(Textos.corto(descripcion.replace('\n', ' '), 300).replace('"', '\'')).append('"');
            s.append('.');
        }
        s.append('\n');
        pasos(s, 1, SIN_MARCA, "", categorias, reglas, buscar, true);
        s.append(CIERRE).append("{\"articulos\":[{").append(CAMPOS_JSON).append("}]}\n");
        return s.toString();
    }

    // ═════════════════════════ Leer lo que contestó ═════════════════════════

    private static List<Object> articulos(String texto) throws IOException {
        Object o = Gemini.jsonDeTexto(texto);
        if (o == null) throw new Gemini.Falla("La IA contestó algo que no se entiende. Intenta otra vez.", 0, false, false);
        Map<String, Object> m = Json.objeto(o);
        if (m.get("articulos") instanceof List) return Json.lista(m.get("articulos"));
        if (m.get("piezas") instanceof List) return Json.lista(m.get("piezas"));
        if (m.get("grupos") instanceof List) return Json.lista(m.get("grupos"));
        if (o instanceof List) return Json.lista(o);
        if (m.containsKey("nombre")) {
            List<Object> uno = new ArrayList<>();
            uno.add(m);
            return uno;
        }
        throw new Gemini.Falla("La IA contestó algo que no se entiende. Intenta otra vez.", 0, false, false);
    }

    /** 2018.0 → "2018"; texto tal cual. */
    private static String textoDe(Object o) {
        if (o instanceof Number) {
            double d = ((Number) o).doubleValue();
            return d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf((long) d) : String.valueOf(d);
        }
        return o == null ? "" : String.valueOf(o);
    }

    private static int entero(Object o, int porDefecto) {
        if (o instanceof Number) return ((Number) o).intValue();
        if (o instanceof String) {
            String d = Textos.soloDigitos((String) o);
            if (!d.isEmpty() && d.length() < 9) return Integer.parseInt(d);
        }
        return porDefecto;
    }

    /** 1 a 5; 0 si no viene o no tiene sentido (por ejemplo, si la IA puso un monto en lugar del nivel). */
    static int nivelDe(Object o) {
        int n;
        if (o instanceof Number) {
            double d = ((Number) o).doubleValue();
            n = d == Math.rint(d) ? (int) d : -1;
        } else if (o instanceof String) {
            Matcher m = Pattern.compile("^\\D{0,12}([0-5])(?:\\s*(?:/|de)\\s*5)?\\D*$").matcher(((String) o).trim());
            n = m.matches() ? Integer.parseInt(m.group(1)) : -1;
        } else {
            n = 0;
        }
        return n >= 0 && n <= ReglasPrecio.NIVELES ? n : 0;
    }

    private static boolean booleano(Object o, boolean porDefecto) {
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof String) {
            String t = Textos.sinAcentos((String) o).trim();
            if (t.equals("true") || t.equals("si")) return true;
            if (t.equals("false") || t.equals("no")) return false;
        }
        return porDefecto;
    }

    /** Pasa los datos de un artículo del JSON a la pieza, limpios. */
    static void llenar(Pieza p, Map<String, Object> m) {
        p.nombre = limpiarNombre(Json.texto(m, "nombre"));
        p.categoria = Textos.capitalizar(limpiarDato(Json.texto(m, "categoria"), 30));
        p.descripcion = Textos.corto(limpiar(Json.texto(m, "descripcion")), 300);
        Map<String, Object> f = m.get("ficha") instanceof Map ? Json.objeto(m.get("ficha")) : m;
        for (String k : Ficha.CLAVES) {
            Object v = f.get(k);
            if (v == null && k.equals("anio")) v = f.get("año");
            if (v instanceof String || v instanceof Number) p.ficha.set(k, limpiarDato(textoDe(v), 80));
        }
        Object ins = m.containsKey("inscripciones") ? m.get("inscripciones") : f.get("inscripciones");
        for (Object o : Json.lista(ins)) {
            if (p.ficha.inscripciones.size() >= Ficha.MAX_INSCRIPCIONES) break;
            String s = o instanceof String ? limpiarDato((String) o, 60) : "";
            if (!s.isEmpty() && !p.ficha.inscripciones.contains(s)) p.ficha.inscripciones.add(s);
        }
        p.nivel = nivelDe(m.get("nivel"));
        p.seguro = booleano(m.get("seguro"), true);
        p.ficha.confirmada = p.seguro;
        Object reg = m.containsKey("registrado") ? m.get("registrado") : m.get("producto_existente");
        if (reg instanceof Number) p.registrado = ((Number) reg).longValue();
        else if (reg instanceof String && ((String) reg).trim().matches("\\d{1,12}")) p.registrado = Long.parseLong(((String) reg).trim());
    }

    /** Fotos nuevas: cada foto en una sola pieza; las que la IA no mencionó quedan solas (sin nombre). */
    static List<Pieza> piezasDeFotos(String texto, int nFotos) throws IOException {
        List<Object> l = articulos(texto);
        boolean[] usada = new boolean[nFotos];
        List<Pieza> r = new ArrayList<>();
        for (Object o : l) {
            Map<String, Object> m = Json.objeto(o);
            Pieza p = new Pieza();
            for (Object f : Json.lista(m.get("fotos"))) {
                int i = entero(f, -1);
                if (i >= 0 && i < nFotos && !usada[i]) {
                    usada[i] = true;
                    p.fotos.add(i);
                }
            }
            if (p.fotos.isEmpty()) continue;
            llenar(p, m);
            r.add(p);
        }
        for (int i = 0; i < nFotos; i++) {
            if (!usada[i]) {
                Pieza p = new Pieza();
                p.fotos.add(i);
                r.add(p);
            }
        }
        return r;
    }

    /** Registros numerados (PDF o catálogo): uno por número; si la IA no puso "i", cuenta el orden. */
    static List<Pieza> piezasDeRegistros(String texto, int n) throws IOException {
        List<Object> l = articulos(texto);
        boolean[] visto = new boolean[n];
        List<Pieza> r = new ArrayList<>();
        for (int k = 0; k < l.size(); k++) {
            Map<String, Object> m = Json.objeto(l.get(k));
            int i = entero(m.get("i"), entero(m.get("indice"), k));
            if (i < 0 || i >= n || visto[i]) continue;
            visto[i] = true;
            Pieza p = new Pieza();
            p.indice = i;
            llenar(p, m);
            r.add(p);
        }
        return r;
    }

    /** Un solo producto: el primer artículo de la respuesta. */
    static Pieza pieza(String texto) throws IOException {
        List<Object> l = articulos(texto);
        if (l.isEmpty()) throw new Gemini.Falla("La IA no regresó la ficha. Intenta otra vez.", 0, false, false);
        Pieza p = new Pieza();
        llenar(p, Json.objeto(l.get(0)));
        return p;
    }

    // ═════════════════════════ Limpieza: nada de dinero ni de ventas ═════════════════════════

    private static final Pattern DINERO = Pattern.compile(
            "\\$\\s*\\d|\\d[\\d.,]*\\s*(?:mxn|usd|eur|pesos?|dolares?|dlls?|dls|euros?)\\b|\\b(?:mxn|usd)\\s*\\$?\\s*\\d"
                    + "|\\b(?:precio|precios|costo|costos|cuesta|cuestan|valor de mercado|oferta|ofertas|promocion|promociones|descuento"
                    + "|descuentos|rebaja|rebajas|venta|ventas|vende|venden|vendemos|vender|vendido|vendida|vendedor|vendedores|compra"
                    + "|compras|comprar|compralo|comprala|cliente|clientes|comprador|compradores|envio|envios|pago|pagos|meses sin intereses"
                    + "|msi|cotizacion|ganancia|ganancias|dinero|barato|barata|baratos|economico|economica|aprovecha|apartalo|apartala"
                    + "|pedido|pedidos|mayoreo|menudeo|reventa|stock|existencias|garantia|inversion)\\b");

    /** ¿Habla de dinero, precios o ventas? (sin acentos ni mayúsculas). */
    static boolean hablaDeDinero(String s) {
        return s != null && DINERO.matcher(Textos.sinAcentos(s)).find();
    }

    private static final Pattern PRECIO_SUELTO = Pattern.compile(
            "(?i)\\s*(?:\\$\\s*\\d[\\d.,]*(?:\\s*(?:mxn|usd|pesos?|d[oó]lares?|dlls?))?|\\d[\\d.,]*\\s*(?:mxn|usd|pesos|d[oó]lares|dlls?)\\b)");

    /** Quita emojis y caracteres raros, y junta los espacios. */
    static String sinEmojis(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            boolean emoji = (cp >= 0x1F000 && cp <= 0x1FAFF) || (cp >= 0x2600 && cp <= 0x27BF) || (cp >= 0x2B00 && cp <= 0x2BFF)
                    || (cp >= 0x2300 && cp <= 0x23FF) || cp == 0xFE0F || cp == 0x200D || cp == 0x20E3 || (cp >= 0xE0000 && cp <= 0xE007F);
            int tipo = Character.getType(cp);
            boolean control = tipo == Character.CONTROL || tipo == Character.PRIVATE_USE || tipo == Character.UNASSIGNED || tipo == Character.SURROGATE;
            if (cp == '\n' || cp == '\r' || cp == '\t') sb.append(' ');
            else if (!emoji && !control) sb.appendCodePoint(cp);
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    /** Descripción limpia: sin emojis y sin las frases que hablen de dinero, precios o ventas. */
    static String limpiar(String texto) {
        String t = sinEmojis(texto);
        if (t.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String frase : t.split("(?<=[.!?;])\\s+")) {
            if (frase.trim().isEmpty() || hablaDeDinero(frase)) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(frase.trim());
        }
        return sb.toString().trim();
    }

    /** Un dato de la ficha: si habla de dinero o de ventas no sirve. */
    static String limpiarDato(String texto, int max) {
        String t = sinEmojis(texto);
        if (t.equals("…") || t.equals("...") || t.equals("-") || t.equalsIgnoreCase("n/a") || t.equalsIgnoreCase("null")
                || Textos.sinAcentos(t).matches("(no (se ve|visible|aplica|disponible)|desconocido|ninguno|sin dato)\\.?")) return "";
        if (hablaDeDinero(t)) return "";
        return Textos.corto(t, max);
    }

    /** El nombre: sin emojis ni precios pegados ("Gorra NY $350" → "Gorra NY"). */
    static String limpiarNombre(String texto) {
        String t = PRECIO_SUELTO.matcher(sinEmojis(texto)).replaceAll(" ").replaceAll("\\s+", " ").trim();
        t = t.replaceAll("^[\\s\\-–—:·|]+|[\\s\\-–—:·|]+$", "");
        return Textos.corto(t, 80);
    }

    /** Para mostrar el nivel: "Nivel 3 · de $1,500 a $3,000 en internet". */
    static String nivelTexto(int nivel, ReglasPrecio r) {
        if (!ReglasPrecio.nivelValido(nivel)) return "Sin nivel";
        return "Nivel " + nivel + " · " + (r == null ? new ReglasPrecio() : r).rango(nivel) + " en internet";
    }
}
