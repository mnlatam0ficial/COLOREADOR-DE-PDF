package com.mnlatam.catalogosmn;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cliente de Gemini en Java puro (HttpURLConnection + JSON propio). Lo que se le pide (catalogar fotos, artículos
 * de un PDF…) lo arma Catalogador; aquí solo va la llamada, los reintentos y los errores. También guarda lo
 * común a las tres IAs: Falla (el error) y Conocido (un producto que ya tienes, para comparar).
 */
final class Gemini {
    private Gemini() {}

    /** Estable vigente a diciembre de 2026. Si Google lo retira (404) se busca otro solo. */
    static final String MODELO = "gemini-3.8-flash";
    static String base = "https://generativelanguage.googleapis.com/v1beta/";

    static final class Falla extends IOException {
        final int codigo;
        final boolean claveMala;
        final boolean sinRed;
        /** La cuenta de la IA no tiene saldo: no sirve reintentar. */
        boolean sinSaldo;

        Falla(String mensaje, int codigo, boolean claveMala, boolean sinRed) {
            super(mensaje);
            this.codigo = codigo;
            this.claveMala = claveMala;
            this.sinRed = sinRed;
        }
    }

    static final class Conocido {
        final long id;
        final String nombre;
        final String categoria;

        Conocido(long id, String nombre, String categoria) {
            this.id = id;
            this.nombre = nombre == null ? "" : nombre;
            this.categoria = categoria == null ? "" : categoria;
        }
    }

    // ───────────────────────── Uso ─────────────────────────

    /** Prueba la clave y elige el mejor modelo "flash" disponible para ella. */
    static String probar(String clave) throws IOException {
        if (Textos.vacio(clave)) throw new Falla("Pega tu clave de Gemini primero.", 0, true, false);
        String m = elegirModelo(pedir("GET", base + "models?pageSize=1000", clave.trim(), null));
        return m != null ? m : MODELO;
    }

    // ───────────────────────── Preguntas en general ─────────────────────────

    static String cuerpoPregunta(String instrucciones, List<Object> partes, boolean buscar) {
        StringBuilder sb = new StringBuilder(8192);
        sb.append("{\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":");
        Json.cadena(sb, instrucciones);
        sb.append('}');
        Base64.Encoder b64 = Base64.getEncoder();
        for (Object p : partes) {
            if (p instanceof byte[]) {
                sb.append(",{\"inline_data\":{\"mime_type\":\"image/jpeg\",\"data\":\"").append(b64.encodeToString((byte[]) p)).append("\"}}");
            } else {
                sb.append(",{\"text\":");
                Json.cadena(sb, String.valueOf(p));
                sb.append('}');
            }
        }
        sb.append("]}]");
        // Con Google Search no se pide JSON por esquema: se pide en las instrucciones y se lee del texto
        if (buscar) sb.append(",\"tools\":[{\"google_search\":{}}]");
        else sb.append(",\"generationConfig\":{\"responseMimeType\":\"application/json\"}");
        return sb.append('}').toString();
    }

    /** Cuántas búsquedas hizo (groundingMetadata.webSearchQueries). */
    static int busquedas(String json) {
        try {
            List<Object> c = Json.lista(Json.objeto(Json.leer(json)).get("candidates"));
            if (c.isEmpty()) return 0;
            return Json.lista(Json.objeto(Json.objeto(c.get(0)).get("groundingMetadata")).get("webSearchQueries")).size();
        } catch (IOException e) {
            return 0;
        }
    }

    static IaNube.Texto preguntar(String clave, String modelo, String instrucciones, List<Object> partes, boolean buscar) throws IOException {
        if (Textos.vacio(clave)) throw new Falla("Falta tu clave de Gemini (Ajustes → IA).", 0, true, false);
        String usado = Textos.vacio(modelo) ? MODELO : modelo.trim();
        try {
            return pregunta(clave.trim(), usado, instrucciones, partes, buscar);
        } catch (Falla f) {
            if (f.codigo == 404) {
                String otro = elegirModelo(pedir("GET", base + "models?pageSize=1000", clave.trim(), null));
                if (otro == null || otro.equals(usado)) throw f;
                return pregunta(clave.trim(), otro, instrucciones, partes, buscar);
            }
            if (buscar && IaNube.errorDeBusqueda(f)) return pregunta(clave.trim(), usado, instrucciones, partes, false);
            throw f;
        }
    }

    private static IaNube.Texto pregunta(String clave, String modelo, String instrucciones, List<Object> partes, boolean buscar) throws IOException {
        String r = generar(modelo, clave, cuerpoPregunta(instrucciones, partes, buscar));
        return new IaNube.Texto(textoRespuesta(r), modelo, buscar, buscar ? busquedas(r) : 0);
    }

    // ───────────────────────── Respuesta ─────────────────────────

    /** Junta el texto de la respuesta (sin las partes de "pensamiento"). */
    static String textoRespuesta(String json) throws IOException {
        Map<String, Object> r = Json.objeto(Json.leer(json));
        List<Object> candidatos = Json.lista(r.get("candidates"));
        if (candidatos.isEmpty()) {
            String motivo = Json.texto(Json.objeto(r.get("promptFeedback")), "blockReason");
            throw new Falla(motivo.isEmpty() ? "La IA no contestó. Intenta otra vez." : "La IA no quiso revisar estas fotos (" + motivo + ").",
                    0, false, false);
        }
        Map<String, Object> c0 = Json.objeto(candidatos.get(0));
        StringBuilder sb = new StringBuilder();
        for (Object p : Json.lista(Json.objeto(c0.get("content")).get("parts"))) {
            Map<String, Object> pm = Json.objeto(p);
            if (Json.booleano(pm, "thought", false)) continue;
            Object t = pm.get("text");
            if (t instanceof String) sb.append((String) t);
        }
        if (sb.length() == 0) {
            String fin = Json.texto(c0, "finishReason");
            throw new Falla("La IA no contestó" + (fin.isEmpty() ? "" : " (" + fin + ")") + ". Intenta otra vez.", 0, false, false);
        }
        return sb.toString();
    }

    /** El JSON aunque venga envuelto en ```json … ``` o con texto alrededor. */
    static Object jsonDeTexto(String texto) {
        String t = texto == null ? "" : texto.trim();
        try {
            return Json.leer(t);
        } catch (IOException ignorado) {
            // sigue abajo
        }
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a >= 0 && b > a) {
            try {
                return Json.leer(t.substring(a, b + 1));
            } catch (IOException ignorado) {
                // nada
            }
        }
        return null;
    }

    private static final Pattern FLASH = Pattern.compile(
            "^gemini-(\\d+(?:\\.\\d+)?)-flash(-lite)?(?:-(preview|exp|latest)[\\w-]*|-\\d{3})?$", Pattern.CASE_INSENSITIVE);

    /** De la lista de modelos de la clave, el mejor "gemini-X-flash" (estable, normal antes que lite, versión más nueva). */
    static String elegirModelo(String json) {
        try {
            String mejor = null;
            int mejorEstable = -1, mejorCompleto = -1;
            double mejorVersion = -1;
            for (Object mo : Json.lista(Json.objeto(Json.leer(json)).get("models"))) {
                Map<String, Object> m = Json.objeto(mo);
                if (!Json.lista(m.get("supportedGenerationMethods")).contains("generateContent")) continue;
                String nombre = Json.texto(m, "name").replaceFirst("^models/", "");
                Matcher mm = FLASH.matcher(nombre);
                if (!mm.matches()) continue;
                int estable = mm.group(3) == null ? 1 : 0;
                int completo = mm.group(2) == null ? 1 : 0;
                double version = Double.parseDouble(mm.group(1));
                boolean gana = mejor == null || estable > mejorEstable
                        || (estable == mejorEstable && (completo > mejorCompleto
                        || (completo == mejorCompleto && version > mejorVersion)));
                if (gana) {
                    mejor = nombre;
                    mejorEstable = estable;
                    mejorCompleto = completo;
                    mejorVersion = version;
                }
            }
            return mejor;
        } catch (Exception e) {
            return null;
        }
    }

    // ───────────────────────── HTTP ─────────────────────────

    /** generateContent con reintentos (1.5 s, 3 s, 6 s) cuando Gemini está saturada o se va el internet. */
    private static String generar(String modelo, String clave, String cuerpo) throws IOException {
        long espera = 1500;
        for (int intento = 0; ; intento++) {
            try {
                return pedir("POST", base + "models/" + modelo + ":generateContent", clave, cuerpo);
            } catch (Falla f) {
                boolean temporal = !f.sinSaldo && (f.sinRed || f.codigo == 429 || f.codigo == 500 || f.codigo == 502 || f.codigo == 503 || f.codigo == 504);
                if (!temporal || intento >= 3) throw f;
                try {
                    Thread.sleep(espera + (long) (Math.random() * 400));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw f;
                }
                espera *= 2;
            }
        }
    }

    private static String pedir(String metodo, String url, String clave, String cuerpo) throws IOException {
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(20000);
            con.setReadTimeout(200000);
            con.setRequestMethod(metodo);
            con.setRequestProperty("x-goog-api-key", clave);
            con.setRequestProperty("Accept", "application/json");
            if (cuerpo != null) {
                byte[] b = cuerpo.getBytes(StandardCharsets.UTF_8);
                con.setDoOutput(true);
                con.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                con.setFixedLengthStreamingMode(b.length);
                try (OutputStream o = con.getOutputStream()) {
                    o.write(b);
                }
            }
            int codigo = con.getResponseCode();
            InputStream in = codigo >= 400 ? con.getErrorStream() : con.getInputStream();
            String texto = in == null ? "" : leerTodo(in);
            if (codigo >= 400) throw falla(codigo, texto);
            return texto;
        } catch (Falla f) {
            throw f;
        } catch (UnknownHostException | ConnectException | SocketTimeoutException e) {
            throw new Falla("Sin internet: la IA necesita conexión.", 0, false, true);
        } catch (IOException e) {
            throw new Falla("Se cortó la conexión con la IA (" + e.getMessage() + ").", 0, false, true);
        } finally {
            if (con != null) con.disconnect();
        }
    }

    static Falla falla(int codigo, String texto) {
        String msg = "", estado = "";
        try {
            Map<String, Object> e = Json.objeto(Json.objeto(Json.leer(texto)).get("error"));
            msg = Json.texto(e, "message");
            estado = Json.texto(e, "status");
        } catch (Exception ignorado) {
            // no era JSON
        }
        String m = msg.toLowerCase(Locale.ROOT);
        if (codigo == 400 && (m.contains("api key") || m.contains("api_key"))) {
            return new Falla("La clave de Gemini no es válida. Revísala en Ajustes.", codigo, true, false);
        }
        if (codigo == 401 || codigo == 403) {
            return new Falla("Gemini no aceptó la clave (" + (estado.isEmpty() ? String.valueOf(codigo) : estado) + "). Revísala en Ajustes.",
                    codigo, true, false);
        }
        if (codigo == 404) return new Falla("Ese modelo de Gemini ya no está disponible.", codigo, false, false);
        if (codigo == 429) return new Falla("Llegaste al límite gratis de Gemini por ahora. Intenta en un rato.", codigo, false, false);
        if (codigo >= 500) return new Falla("Gemini está saturada en este momento. Intenta en unos minutos.", codigo, false, false);
        return new Falla("Gemini respondió con error " + codigo + (msg.isEmpty() ? "" : ": " + Textos.corto(msg, 160)), codigo, false, false);
    }

    private static String leerTodo(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = i.read(buf)) > 0) o.write(buf, 0, n);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
