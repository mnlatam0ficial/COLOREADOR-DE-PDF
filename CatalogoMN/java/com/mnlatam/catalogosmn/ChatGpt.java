package com.mnlatam.catalogosmn;

import java.io.IOException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** ChatGPT (OpenAI) para catalogar las fotos: la misma API y el mismo modelo barato que usa Luis Agent. */
final class ChatGpt {
    private ChatGpt() {}

    static final String MODELO = "gpt-6-luna";
    static String base = "https://api.openai.com/v1/";

    static Map<String, String> encabezados(String clave) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Authorization", "Bearer " + clave.trim());
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("Accept", "application/json");
        return h;
    }

    static String textoRespuesta(String json) throws IOException {
        Map<String, Object> r = Json.objeto(Json.leer(json));
        List<Object> opciones = Json.lista(r.get("choices"));
        if (opciones.isEmpty()) throw new Gemini.Falla("La IA no contestó. Intenta otra vez.", 0, false, false);
        Map<String, Object> c0 = Json.objeto(opciones.get(0));
        Map<String, Object> msg = Json.objeto(c0.get("message"));
        if (msg.get("refusal") instanceof String && !((String) msg.get("refusal")).isEmpty()) {
            throw new Gemini.Falla("La IA no quiso revisar estas fotos.", 0, false, false);
        }
        String texto = Json.texto(msg, "content");
        if (texto.trim().isEmpty()) {
            String fin = Json.texto(c0, "finish_reason");
            throw new Gemini.Falla("La IA no contestó" + (fin.isEmpty() ? "" : " (" + fin + ")") + ". Intenta otra vez.", 0, false, false);
        }
        return texto;
    }

    static Gemini.Falla falla(int codigo, String texto) {
        String msg = "", code = "", tipo = "";
        try {
            Map<String, Object> e = Json.objeto(Json.objeto(Json.leer(texto)).get("error"));
            msg = Json.texto(e, "message");
            code = Json.texto(e, "code");
            tipo = Json.texto(e, "type");
        } catch (Exception ignorado) {
            // no era JSON
        }
        String m = msg.toLowerCase(Locale.ROOT);
        if (codigo == 401 || code.equals("invalid_api_key")) {
            return new Gemini.Falla("La clave de ChatGPT no es válida. Revísala en Ajustes.", codigo, true, false);
        }
        if (code.equals("insufficient_quota") || tipo.equals("insufficient_quota") || m.contains("exceeded your current quota")) {
            Gemini.Falla f = new Gemini.Falla("Tu cuenta de OpenAI se quedó sin saldo. Recárgala en platform.openai.com.", codigo, false, false);
            f.sinSaldo = true;
            return f;
        }
        if (codigo == 403) return new Gemini.Falla("Tu clave de ChatGPT no tiene permiso para esto. Revísala en Ajustes.", codigo, true, false);
        if (codigo == 404 || code.equals("model_not_found")) return new Gemini.Falla("Ese modelo de ChatGPT ya no está disponible.", 404, false, false);
        if (codigo == 429) return new Gemini.Falla("Llegaste al límite de ChatGPT por ahora. Intenta en un rato.", codigo, false, false);
        if (codigo >= 500) return new Gemini.Falla("ChatGPT está saturada en este momento. Intenta en unos minutos.", codigo, false, false);
        return new Gemini.Falla("ChatGPT respondió con error " + codigo + (msg.isEmpty() ? "" : ": " + Textos.corto(msg, 160)), codigo, false, false);
    }

    private static String llamar(String clave, String cuerpo) throws IOException {
        Red.Resp r = Red.pedir("POST", base + "chat/completions", encabezados(clave), cuerpo, 150);
        if (r.codigo >= 400) throw falla(r.codigo, r.texto);
        return r.texto;
    }

    // ───────────────────────── Preguntas en general ─────────────────────────

    /** Sin búsqueda: Chat Completions con JSON. */
    static String cuerpoChat(String modelo, String instrucciones, List<Object> partes) {
        StringBuilder sb = new StringBuilder(8192);
        sb.append("{\"model\":");
        Json.cadena(sb, modelo);
        sb.append(",\"messages\":[{\"role\":\"user\",\"content\":[{\"type\":\"text\",\"text\":");
        Json.cadena(sb, instrucciones);
        sb.append('}');
        Base64.Encoder b64 = Base64.getEncoder();
        for (Object p : partes) {
            if (p instanceof byte[]) {
                sb.append(",{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/jpeg;base64,")
                        .append(b64.encodeToString((byte[]) p)).append("\"}}");
            } else {
                sb.append(",{\"type\":\"text\",\"text\":");
                Json.cadena(sb, String.valueOf(p));
                sb.append('}');
            }
        }
        sb.append("]}],\"response_format\":{\"type\":\"json_object\"},\"max_completion_tokens\":12000}");
        return sb.toString();
    }

    /** Con búsqueda: Responses API con la herramienta web_search. */
    static String cuerpoRespuestas(String modelo, String instrucciones, List<Object> partes) {
        StringBuilder sb = new StringBuilder(8192);
        sb.append("{\"model\":");
        Json.cadena(sb, modelo);
        sb.append(",\"input\":[{\"role\":\"user\",\"content\":[{\"type\":\"input_text\",\"text\":");
        Json.cadena(sb, instrucciones);
        sb.append('}');
        Base64.Encoder b64 = Base64.getEncoder();
        for (Object p : partes) {
            if (p instanceof byte[]) {
                sb.append(",{\"type\":\"input_image\",\"image_url\":\"data:image/jpeg;base64,")
                        .append(b64.encodeToString((byte[]) p)).append("\",\"detail\":\"auto\"}");
            } else {
                sb.append(",{\"type\":\"input_text\",\"text\":");
                Json.cadena(sb, String.valueOf(p));
                sb.append('}');
            }
        }
        sb.append("]}],\"tools\":[{\"type\":\"web_search\"");
        String u = IaNube.ubicacion();
        if (u != null) sb.append(",\"user_location\":").append(u);
        sb.append("}],\"max_output_tokens\":12000}");
        return sb.toString();
    }

    /** Texto de una respuesta de la Responses API (los mensajes "output_text"). */
    static String textoRespuestas(String json) throws IOException {
        Map<String, Object> r = Json.objeto(Json.leer(json));
        StringBuilder sb = new StringBuilder();
        boolean rechazo = false;
        for (Object o : Json.lista(r.get("output"))) {
            Map<String, Object> it = Json.objeto(o);
            if (!"message".equals(it.get("type"))) continue;
            for (Object c : Json.lista(it.get("content"))) {
                Map<String, Object> cm = Json.objeto(c);
                if ("output_text".equals(cm.get("type")) && cm.get("text") instanceof String) sb.append((String) cm.get("text"));
                if ("refusal".equals(cm.get("type"))) rechazo = true;
            }
        }
        if (sb.length() == 0) {
            if (rechazo) throw new Gemini.Falla("La IA no quiso revisar esto.", 0, false, false);
            String motivo = Json.texto(Json.objeto(r.get("incomplete_details")), "reason");
            throw new Gemini.Falla("La IA no contestó" + (motivo.isEmpty() ? "" : " (" + motivo + ")") + ". Intenta otra vez.", 0, false, false);
        }
        return sb.toString();
    }

    static int busquedas(String json) {
        try {
            int n = 0;
            for (Object o : Json.lista(Json.objeto(Json.leer(json)).get("output"))) {
                if ("web_search_call".equals(Json.objeto(o).get("type"))) n++;
            }
            return n;
        } catch (IOException e) {
            return 0;
        }
    }

    static IaNube.Texto preguntar(String clave, String modelo, String instrucciones, List<Object> partes, boolean buscar) throws IOException {
        if (Textos.vacio(clave)) throw new Gemini.Falla("Falta tu clave de ChatGPT (Ajustes → IA).", 0, true, false);
        String usado = Textos.vacio(modelo) ? MODELO : modelo.trim();
        try {
            return conBusqueda(clave, usado, instrucciones, partes, buscar);
        } catch (Gemini.Falla f) {
            if (f.codigo != 404) throw f;
            // El modelo guardado ya no existe: se usa otro que tenga tu clave, otra vez con búsqueda si estaba pedida
            // (antes se apagaba la búsqueda para siempre en ese caso)
            String otro = elegirModelo(listar(clave));
            if (otro == null || otro.equals(usado)) throw f;
            return conBusqueda(clave, otro, instrucciones, partes, buscar);
        }
    }

    /** Con búsqueda en internet si se pidió; si el modelo o la cuenta no la dejan usar, se pregunta sin ella. */
    private static IaNube.Texto conBusqueda(String clave, String modelo, String instrucciones, List<Object> partes, boolean buscar) throws IOException {
        if (!buscar) return pregunta(clave, modelo, instrucciones, partes, false);
        try {
            return pregunta(clave, modelo, instrucciones, partes, true);
        } catch (Gemini.Falla f) {
            if (IaNube.errorDeBusqueda(f) || f.codigo == 400) return pregunta(clave, modelo, instrucciones, partes, false);
            throw f;
        }
    }

    private static IaNube.Texto pregunta(String clave, String modelo, String instrucciones, List<Object> partes, boolean buscar) throws IOException {
        if (buscar) {
            final String cuerpo = cuerpoRespuestas(modelo, instrucciones, partes);
            String r = Red.conReintentos(() -> llamarEn(clave, "responses", cuerpo));
            return new IaNube.Texto(textoRespuestas(r), modelo, true, busquedas(r));
        }
        final String cuerpo = cuerpoChat(modelo, instrucciones, partes);
        String r = Red.conReintentos(() -> llamar(clave, cuerpo));
        return new IaNube.Texto(textoRespuesta(r), modelo, false, 0);
    }

    private static String llamarEn(String clave, String ruta, String cuerpo) throws IOException {
        Red.Resp r = Red.pedir("POST", base + ruta, encabezados(clave), cuerpo, 240);
        if (r.codigo >= 400) throw falla(r.codigo, r.texto);
        return r.texto;
    }

    private static String listar(String clave) throws IOException {
        Red.Resp r = Red.pedir("GET", base + "models", encabezados(clave), null, 30);
        if (r.codigo >= 400) throw falla(r.codigo, r.texto);
        return r.texto;
    }

    static String probar(String clave) throws IOException {
        if (Textos.vacio(clave)) throw new Gemini.Falla("Pega tu clave de ChatGPT primero.", 0, true, false);
        String m = elegirModelo(listar(clave));
        return m != null ? m : MODELO;
    }

    /** El de Luis Agent si está; si no, otro gpt-6 o gpt-5 que vea fotos (los "mini/luna" son los baratos). */
    static String elegirModelo(String json) {
        try {
            String barato = null, otro = null;
            for (Object o : Json.lista(Json.objeto(Json.leer(json)).get("data"))) {
                String id = Json.texto(Json.objeto(o), "id");
                if (id.equals(MODELO)) return MODELO;
                if (id.contains("transcribe") || id.contains("tts") || id.contains("audio") || id.contains("realtime")
                        || id.contains("embedding") || id.contains("image") || id.contains("search") || id.contains("codex")
                        || id.contains("-pro") || id.contains("oss")) continue;
                if (id.matches("gpt-[56].*")) {
                    if (barato == null && (id.contains("luna") || id.contains("mini"))) barato = id;
                    if (otro == null) otro = id;
                }
            }
            return barato != null ? barato : otro;
        } catch (Exception e) {
            return null;
        }
    }
}
