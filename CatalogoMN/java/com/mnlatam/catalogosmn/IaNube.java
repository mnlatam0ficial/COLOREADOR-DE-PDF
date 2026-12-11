package com.mnlatam.catalogosmn;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Las tres IAs que ven fotos, las mismas que puede usar Luis Agent: así pegas la misma clave. */
final class IaNube {
    private IaNube() {}

    static final String CLAUDE = "claude";
    static final String CHATGPT = "chatgpt";
    static final String GEMINI = "gemini";
    static final String[] TODAS = {CLAUDE, CHATGPT, GEMINI};

    static String nombre(String p) {
        if (CLAUDE.equals(p)) return "Claude";
        if (CHATGPT.equals(p)) return "ChatGPT";
        return "Gemini";
    }

    static String empresa(String p) {
        if (CLAUDE.equals(p)) return "Anthropic";
        if (CHATGPT.equals(p)) return "OpenAI";
        return "Google";
    }

    static String modeloInicial(String p) {
        if (CLAUDE.equals(p)) return Claude.MODELO;
        if (CHATGPT.equals(p)) return ChatGpt.MODELO;
        return Gemini.MODELO;
    }

    static String paginaClave(String p) {
        if (CLAUDE.equals(p)) return "https://console.anthropic.com/settings/keys";
        if (CHATGPT.equals(p)) return "https://platform.openai.com/api-keys";
        return "https://aistudio.google.com/apikey";
    }

    /** Una línea para Ajustes: qué cuesta cada una. */
    static String nota(String p) {
        if (CLAUDE.equals(p)) return "Claude Haiku, la que recomienda Luis Agent. Cobra por uso en tu cuenta de Anthropic (necesita saldo).";
        if (CHATGPT.equals(p)) return "Cobra por uso en tu cuenta de OpenAI (necesita saldo).";
        return "Tiene uso gratis con límite diario.";
    }

    /** Reconoce la IA por cómo empieza la clave: sk-ant- = Claude, AIza = Gemini, sk- = ChatGPT. null si no se sabe. */
    static String deClave(String clave) {
        String k = clave == null ? "" : clave.trim();
        if (k.startsWith("sk-ant-")) return CLAUDE;
        if (k.startsWith("AIza")) return GEMINI;
        if (k.startsWith("sk-") && k.length() > 20) return CHATGPT;
        return null;
    }

    static String normal(String p) {
        return CLAUDE.equals(p) || CHATGPT.equals(p) ? p : GEMINI;
    }

    /** Prueba la clave y regresa el modelo que se usará. */
    static String probar(String p, String clave) throws IOException {
        if (CLAUDE.equals(p)) return Claude.probar(clave);
        if (CHATGPT.equals(p)) return ChatGpt.probar(clave);
        return Gemini.probar(clave);
    }

    // ───────────────────────── Preguntas en general ─────────────────────────

    /** Lo que contestó la IA, tal cual (texto), y si buscó en internet. */
    static final class Texto {
        final String texto;
        final String modelo;
        final boolean busco;
        final int busquedas;

        Texto(String texto, String modelo, boolean busco, int busquedas) {
            this.texto = texto;
            this.modelo = modelo;
            this.busco = busco;
            this.busquedas = busquedas;
        }
    }

    /**
     * Le manda a la IA unas instrucciones y partes (String = texto, byte[] = foto JPEG). Con buscar=true la IA
     * puede buscar en internet (Claude: web search; ChatGPT: web_search; Gemini: Google Search). Si la cuenta no
     * deja buscar, se pregunta otra vez sin buscar.
     */
    static Texto preguntar(String p, String clave, String modelo, String instrucciones, List<Object> partes, boolean buscar)
            throws IOException {
        if (CLAUDE.equals(p)) return Claude.preguntar(clave, modelo, instrucciones, partes, buscar);
        if (CHATGPT.equals(p)) return ChatGpt.preguntar(clave, modelo, instrucciones, partes, buscar);
        return Gemini.preguntar(clave, modelo, instrucciones, partes, buscar);
    }

    /** Para que la búsqueda dé resultados del país del celular: {"type":"approximate","country":"MX",…} o null. */
    static String ubicacion() {
        String pais = Locale.getDefault().getCountry();
        String zona = TimeZone.getDefault().getID();
        StringBuilder sb = new StringBuilder("{\"type\":\"approximate\"");
        boolean algo = false;
        if (pais != null && pais.matches("[A-Z]{2}")) {
            sb.append(",\"country\":\"").append(pais).append('"');
            algo = true;
        }
        if (zona != null && zona.matches("[A-Za-z]+/[A-Za-z_/+-]+")) {
            sb.append(",\"timezone\":");
            Json.cadena(sb, zona);
            algo = true;
        }
        return algo ? sb.append('}').toString() : null;
    }

    /** ¿El error es porque la cuenta o el modelo no permiten buscar en internet? */
    static boolean errorDeBusqueda(Gemini.Falla f) {
        if (f.claveMala || f.sinSaldo || f.sinRed) return false;
        if (f.codigo != 400 && f.codigo != 403 && f.codigo != 404) return false;
        String m = String.valueOf(f.getMessage()).toLowerCase(Locale.ROOT);
        return m.contains("web") || m.contains("search") || m.contains("tool") || m.contains("grounding") || m.contains("location");
    }

    // ───────────────────────── La catalogadora ─────────────────────────

    /** Fotos nuevas: las agrupa por pieza y registra cada una (nombre, ficha técnica, nivel…). */
    static Catalogador.Respuesta catalogar(String p, String clave, String modelo, List<byte[]> fotos, List<Gemini.Conocido> conocidos,
                                           List<String> categorias, ReglasPrecio reglas, boolean buscar) throws IOException {
        List<Object> partes = new ArrayList<>();
        for (int i = 0; i < fotos.size(); i++) {
            partes.add("FOTO " + i);
            partes.add(fotos.get(i));
        }
        Texto t = preguntar(p, clave, modelo, Catalogador.instruccionesFotos(fotos.size(), conocidos, categorias, reglas, buscar), partes, buscar);
        try {
            return new Catalogador.Respuesta(Catalogador.piezasDeFotos(t.texto, fotos.size()), t.modelo, t.busquedas);
        } catch (Gemini.Falla raro) {
            if (!t.busco) throw raro;
            // Con búsqueda a veces contesta en texto suelto: se pregunta otra vez sin buscar
            Texto t2 = preguntar(p, clave, t.modelo, Catalogador.instruccionesFotos(fotos.size(), conocidos, categorias, reglas, false), partes, false);
            return new Catalogador.Respuesta(Catalogador.piezasDeFotos(t2.texto, fotos.size()), t2.modelo, t.busquedas);
        }
    }

    /**
     * Artículos que ya traen datos (de un PDF viejo o de tu catálogo). partes: el texto de cada uno
     * (Catalogador.textoRegistro) seguido de su foto, si tiene.
     */
    static Catalogador.Respuesta registrar(String p, String clave, String modelo, int n, String origen, List<Object> partes,
                                           List<String> categorias, ReglasPrecio reglas, boolean buscar) throws IOException {
        Texto t = preguntar(p, clave, modelo, Catalogador.instruccionesRegistros(n, origen, categorias, reglas, buscar), partes, buscar);
        try {
            return new Catalogador.Respuesta(Catalogador.piezasDeRegistros(t.texto, n), t.modelo, t.busquedas);
        } catch (Gemini.Falla raro) {
            if (!t.busco) throw raro;
            Texto t2 = preguntar(p, clave, t.modelo, Catalogador.instruccionesRegistros(n, origen, categorias, reglas, false), partes, false);
            return new Catalogador.Respuesta(Catalogador.piezasDeRegistros(t2.texto, n), t2.modelo, t.busquedas);
        }
    }

    /** Varias fotos de un solo producto ("Investigar con la IA"). */
    static Catalogador.Respuesta investigar(String p, String clave, String modelo, List<byte[]> fotos, String nombre, String categoria,
                                            String descripcion, List<String> categorias, ReglasPrecio reglas, boolean buscar) throws IOException {
        List<Object> partes = new ArrayList<>(fotos);
        Texto t = preguntar(p, clave, modelo, Catalogador.instruccionesPieza(fotos.size(), nombre, categoria, descripcion, categorias, reglas, buscar),
                partes, buscar);
        List<Catalogador.Pieza> una = new ArrayList<>();
        try {
            una.add(Catalogador.pieza(t.texto));
            return new Catalogador.Respuesta(una, t.modelo, t.busquedas);
        } catch (Gemini.Falla raro) {
            if (!t.busco) throw raro;
            Texto t2 = preguntar(p, clave, t.modelo, Catalogador.instruccionesPieza(fotos.size(), nombre, categoria, descripcion, categorias, reglas, false),
                    partes, false);
            una.add(Catalogador.pieza(t2.texto));
            return new Catalogador.Respuesta(una, t2.modelo, t.busquedas);
        }
    }
}
