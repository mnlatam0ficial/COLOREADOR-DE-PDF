package com.mnlatam.catalogosmn;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Claude (Anthropic) para catalogar las fotos: la misma API y el mismo modelo barato que usa Luis Agent. */
final class Claude {
    private Claude() {}

    static final String MODELO = "claude-haiku-5-5";
    static String base = "https://api.anthropic.com/v1/";

    static Map<String, String> encabezados(String clave) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("x-api-key", clave.trim());
        h.put("anthropic-version", "2023-06-01");
        h.put("content-type", "application/json; charset=utf-8");
        h.put("accept", "application/json");
        return h;
    }

    static String textoRespuesta(String json) throws IOException {
        Map<String, Object> r = Json.objeto(Json.leer(json));
        StringBuilder sb = new StringBuilder();
        for (Object o : Json.lista(r.get("content"))) {
            Map<String, Object> b = Json.objeto(o);
            if ("text".equals(b.get("type")) && b.get("text") instanceof String) sb.append((String) b.get("text"));
        }
        String fin = Json.texto(r, "stop_reason");
        if ("refusal".equals(fin)) throw new Gemini.Falla("La IA no quiso revisar estas fotos.", 0, false, false);
        if (sb.length() == 0) {
            throw new Gemini.Falla("La IA no contestó" + (fin.isEmpty() ? "" : " (" + fin + ")") + ". Intenta otra vez.", 0, false, false);
        }
        return sb.toString();
    }

    static Gemini.Falla falla(int codigo, String texto) {
        String msg = "", tipo = "";
        try {
            Map<String, Object> e = Json.objeto(Json.objeto(Json.leer(texto)).get("error"));
            msg = Json.texto(e, "message");
            tipo = Json.texto(e, "type");
        } catch (Exception ignorado) {
            // no era JSON
        }
        String m = msg.toLowerCase(Locale.ROOT);
        if (codigo == 401 || tipo.equals("authentication_error")) {
            return new Gemini.Falla("La clave de Claude no es válida. Revísala en Ajustes.", codigo, true, false);
        }
        if (m.contains("credit balance") || (codigo == 400 && m.contains("billing"))) {
            Gemini.Falla f = new Gemini.Falla("Tu cuenta de Anthropic se quedó sin saldo. Recárgala en console.anthropic.com.", codigo, false, false);
            f.sinSaldo = true;
            return f;
        }
        if ((codigo == 400 || codigo == 403) && (m.contains("web_search") || m.contains("web search") || m.contains("tool"))) {
            // La búsqueda en internet no está permitida para esa cuenta o ese modelo: se reintenta sin ella
            return new Gemini.Falla("Claude no pudo usar la búsqueda en internet: " + Textos.corto(msg, 160), codigo, false, false);
        }
        if (codigo == 403 || tipo.equals("permission_error")) {
            return new Gemini.Falla("Tu clave de Claude no tiene permiso para esto. Revísala en Ajustes.", codigo, true, false);
        }
        if (codigo == 404 || tipo.equals("not_found_error")) return new Gemini.Falla("Ese modelo de Claude ya no está disponible.", 404, false, false);
        if (codigo == 429) return new Gemini.Falla("Llegaste al límite de Claude por ahora. Intenta en un rato.", codigo, false, false);
        if (codigo == 529 || codigo >= 500) return new Gemini.Falla("Claude está saturada en este momento. Intenta en unos minutos.", codigo, false, false);
        return new Gemini.Falla("Claude respondió con error " + codigo + (msg.isEmpty() ? "" : ": " + Textos.corto(msg, 160)), codigo, false, false);
    }

    private static String llamar(String clave, String cuerpo, boolean buscar) throws IOException {
        // Con búsqueda en internet tarda más (varias búsquedas antes de contestar)
        Red.Resp r = Red.pedir("POST", base + "messages", encabezados(clave), cuerpo, buscar ? 240 : 150);
        if (r.codigo >= 400) throw falla(r.codigo, r.texto);
        return r.texto;
    }

    // ───────────────────────── Preguntas en general ─────────────────────────

    static final int MAX_BUSQUEDAS = 6;

    static String bloques(String instrucciones, List<Object> partes) {
        int tam = 1024;
        for (Object p : partes) tam += p instanceof byte[] ? ((byte[]) p).length * 4 / 3 + 128 : String.valueOf(p).length() + 64;
        StringBuilder sb = new StringBuilder(tam + instrucciones.length());
        sb.append("[{\"type\":\"text\",\"text\":");
        Json.cadena(sb, instrucciones);
        sb.append('}');
        Base64.Encoder b64 = Base64.getEncoder();
        for (Object p : partes) {
            if (p instanceof byte[]) {
                sb.append(",{\"type\":\"image\",\"source\":{\"type\":\"base64\",\"media_type\":\"image/jpeg\",\"data\":\"")
                        .append(b64.encodeToString((byte[]) p)).append("\"}}");
            } else {
                sb.append(",{\"type\":\"text\",\"text\":");
                Json.cadena(sb, String.valueOf(p));
                sb.append('}');
            }
        }
        return sb.append(']').toString();
    }

    /**
     * Búsqueda en internet: la versión nueva (filtra los resultados antes de leerlos: más precisa y gasta menos)
     * en Claude 4.6 en adelante; la básica en los modelos anteriores.
     */
    static final String BUSQUEDA_NUEVA = "web_search_20260318";
    static final String BUSQUEDA_BASICA = "web_search_20250305";
    /**
     * Tope de la respuesta. Haiku 5.5 piensa antes de contestar y lo que piensa cuenta aquí: con 8192 el JSON podía
     * salir cortado. Los modelos viejos (claude-3-…) no aceptan más de 8192.
     */
    static final int MAX_TOKENS = 16000;
    static final int MAX_TOKENS_VIEJOS = 8192;
    /** Cuántas veces se deja seguir a Claude cuando pausa una búsqueda larga (pause_turn). */
    static final int MAX_PAUSAS = 4;

    private static final Pattern VERSION = Pattern.compile("^claude-(?:haiku|sonnet|opus|fable|mythos)-(\\d+)(?:-(\\d{1,2}))?(?:-|$)");

    /** claude-haiku-5-5, claude-sonnet-4-6, claude-sonnet-5 → nueva; claude-haiku-4-5, claude-sonnet-4-20250514, claude-3-5-haiku-… → básica. */
    static String herramientaBusqueda(String modelo) {
        Matcher m = VERSION.matcher(modelo == null ? "" : modelo.trim());
        if (!m.find()) return BUSQUEDA_BASICA;
        int mayor = Integer.parseInt(m.group(1));
        int menor = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
        return mayor > 4 || (mayor == 4 && menor >= 6) ? BUSQUEDA_NUEVA : BUSQUEDA_BASICA;
    }

    static int maxTokens(String modelo) {
        return VERSION.matcher(modelo == null ? "" : modelo.trim()).find() ? MAX_TOKENS : MAX_TOKENS_VIEJOS;
    }

    /** herramienta = null: sin buscar. contenedor: el de la búsqueda nueva, para seguir después de una pausa. */
    static String cuerpoPregunta(String modelo, String bloques, List<String> asistente, String herramienta, String contenedor) {
        StringBuilder sb = new StringBuilder(bloques.length() + 1024);
        sb.append("{\"model\":");
        Json.cadena(sb, modelo);
        sb.append(",\"max_tokens\":").append(maxTokens(modelo)).append(",\"messages\":[{\"role\":\"user\",\"content\":").append(bloques).append('}');
        for (String a : asistente) sb.append(",{\"role\":\"assistant\",\"content\":").append(a).append('}');
        sb.append(']');
        if (herramienta != null) {
            sb.append(",\"tools\":[{\"type\":");
            Json.cadena(sb, herramienta);
            sb.append(",\"name\":\"web_search\",\"max_uses\":").append(MAX_BUSQUEDAS);
            String u = IaNube.ubicacion();
            if (u != null) sb.append(",\"user_location\":").append(u);
            sb.append("}]");
        }
        if (!Textos.vacio(contenedor)) {
            sb.append(",\"container\":");
            Json.cadena(sb, contenedor);
        }
        return sb.append('}').toString();
    }

    /** El texto final: lo que escribió después de la última búsqueda (antes suele decir "voy a buscar…"). */
    static String textoFinal(List<Object> contenido, String fin) throws IOException {
        int ultimo = -1;
        for (int i = 0; i < contenido.size(); i++) {
            String t = Json.texto(Json.objeto(contenido.get(i)), "type");
            if (t.equals("server_tool_use") || t.endsWith("_tool_result")) ultimo = i;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = ultimo + 1; i < contenido.size(); i++) {
            Map<String, Object> b = Json.objeto(contenido.get(i));
            if ("text".equals(b.get("type")) && b.get("text") instanceof String) sb.append((String) b.get("text"));
        }
        if (sb.length() == 0) {
            for (Object o : contenido) {
                Map<String, Object> b = Json.objeto(o);
                if ("text".equals(b.get("type")) && b.get("text") instanceof String) sb.append((String) b.get("text"));
            }
        }
        if ("refusal".equals(fin)) throw new Gemini.Falla("La IA no quiso revisar esto.", 0, false, false);
        if (sb.length() == 0) {
            if ("max_tokens".equals(fin)) throw new Gemini.Falla("La respuesta de la IA salió demasiado larga. Intenta con menos fotos a la vez.", 0, false, false);
            throw new Gemini.Falla("La IA no contestó" + (fin.isEmpty() ? "" : " (" + fin + ")") + ". Intenta otra vez.", 0, false, false);
        }
        return sb.toString();
    }

    static IaNube.Texto preguntar(String clave, String modelo, String instrucciones, List<Object> partes, boolean buscar) throws IOException {
        if (Textos.vacio(clave)) throw new Gemini.Falla("Falta tu clave de Claude (Ajustes → IA).", 0, true, false);
        String usado = Textos.vacio(modelo) ? MODELO : modelo.trim();
        String bl = bloques(instrucciones, partes);
        try {
            return intentar(clave, usado, bl, buscar);
        } catch (Gemini.Falla f) {
            if (f.codigo != 404) throw f;
            // El modelo guardado ya no existe: se usa el mejor que tenga tu clave (con la búsqueda que le toca a ese)
            String otro = elegirModelo(listar(clave));
            if (otro == null || otro.equals(usado)) throw f;
            return intentar(clave, otro, bl, buscar);
        }
    }

    /** Con la búsqueda que le toca al modelo; si esa falla, con la básica; y si tampoco, sin buscar. */
    private static IaNube.Texto intentar(String clave, String modelo, String bloques, boolean buscar) throws IOException {
        if (!buscar) return conversar(clave, modelo, bloques, null);
        String herramienta = herramientaBusqueda(modelo);
        try {
            return conversar(clave, modelo, bloques, herramienta);
        } catch (Gemini.Falla f) {
            if (!IaNube.errorDeBusqueda(f)) throw f;
        }
        if (!BUSQUEDA_BASICA.equals(herramienta)) {
            try {
                return conversar(clave, modelo, bloques, BUSQUEDA_BASICA);
            } catch (Gemini.Falla f) {
                if (!IaNube.errorDeBusqueda(f)) throw f;
            }
        }
        return conversar(clave, modelo, bloques, null);
    }

    private static IaNube.Texto conversar(String clave, String modelo, String bloques, String herramienta) throws IOException {
        boolean buscar = herramienta != null;
        List<String> asistente = new ArrayList<>();
        List<Object> todo = new ArrayList<>();
        String contenedor = null;
        int busquedas = 0;
        for (int vuelta = 0; ; vuelta++) {
            final String cuerpo = cuerpoPregunta(modelo, bloques, asistente, herramienta, contenedor);
            String r = Red.conReintentos(() -> llamar(clave, cuerpo, buscar));
            Map<String, Object> m = Json.objeto(Json.leer(r));
            List<Object> contenido = Json.lista(m.get("content"));
            todo.addAll(contenido);
            busquedas += (int) Json.numero(Json.objeto(Json.objeto(m.get("usage")).get("server_tool_use")), "web_search_requests", 0);
            // La búsqueda nueva corre código en un contenedor: al seguir después de una pausa se manda el mismo
            String c = Json.texto(Json.objeto(m.get("container")), "id");
            if (!c.isEmpty()) contenedor = c;
            String fin = Json.texto(m, "stop_reason");
            if ("pause_turn".equals(fin) && vuelta < MAX_PAUSAS) {
                // La búsqueda tardó: se le regresa tal cual lo que lleva (todas las pausas) para que siga
                asistente.add(Json.escribir(contenido));
                continue;
            }
            return new IaNube.Texto(textoFinal(todo, fin), modelo, buscar, busquedas);
        }
    }

    private static String listar(String clave) throws IOException {
        Red.Resp r = Red.pedir("GET", base + "models?limit=100", encabezados(clave), null, 30);
        if (r.codigo >= 400) throw falla(r.codigo, r.texto);
        return r.texto;
    }

    /** Prueba la clave; regresa el modelo que se va a usar. */
    static String probar(String clave) throws IOException {
        if (Textos.vacio(clave)) throw new Gemini.Falla("Pega tu clave de Claude primero.", 0, true, false);
        String m = elegirModelo(listar(clave));
        return m != null ? m : MODELO;
    }

    /** El de Luis Agent si está; si no, el Haiku o Sonnet más nuevo que tenga la clave. */
    static String elegirModelo(String json) {
        try {
            String haiku = null, sonnet = null;
            for (Object o : Json.lista(Json.objeto(Json.leer(json)).get("data"))) {
                String id = Json.texto(Json.objeto(o), "id");
                if (id.equals(MODELO)) return MODELO;
                if (haiku == null && id.startsWith("claude-haiku")) haiku = id;
                if (sonnet == null && id.startsWith("claude-sonnet")) sonnet = id;
            }
            return haiku != null ? haiku : sonnet;
        } catch (Exception e) {
            return null;
        }
    }
}
