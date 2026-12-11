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
import java.util.Map;

/** HTTP sin librerías para las IAs (Claude y ChatGPT), con reintentos cuando la red o el servicio fallan un momento. */
final class Red {
    private Red() {}

    static final class Resp {
        final int codigo;
        final String texto;

        Resp(int codigo, String texto) {
            this.codigo = codigo;
            this.texto = texto;
        }
    }

    interface Llamada {
        String hacer() throws IOException;
    }

    /** Hace la petición. Los errores HTTP regresan en Resp; solo la falta de red lanza Falla. */
    static Resp pedir(String metodo, String url, Map<String, String> encabezados, String cuerpo, int segundos) throws IOException {
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(20000);
            con.setReadTimeout(segundos * 1000);
            con.setRequestMethod(metodo);
            for (Map.Entry<String, String> e : encabezados.entrySet()) con.setRequestProperty(e.getKey(), e.getValue());
            if (cuerpo != null) {
                byte[] b = cuerpo.getBytes(StandardCharsets.UTF_8);
                con.setDoOutput(true);
                con.setFixedLengthStreamingMode(b.length);
                try (OutputStream o = con.getOutputStream()) {
                    o.write(b);
                }
            }
            int codigo = con.getResponseCode();
            InputStream in = codigo >= 400 ? con.getErrorStream() : con.getInputStream();
            return new Resp(codigo, in == null ? "" : leerTodo(in));
        } catch (UnknownHostException | ConnectException | SocketTimeoutException e) {
            throw new Gemini.Falla("Sin internet: la IA necesita conexión.", 0, false, true);
        } catch (IOException e) {
            throw new Gemini.Falla("Se cortó la conexión con la IA (" + e.getMessage() + ").", 0, false, true);
        } finally {
            if (con != null) con.disconnect();
        }
    }

    /** Reintenta 3 veces (1.5 s, 3 s, 6 s) si no hay red o el servicio está saturado; no si es la clave o falta saldo. */
    static String conReintentos(Llamada l) throws IOException {
        long espera = 1500;
        for (int intento = 0; ; intento++) {
            try {
                return l.hacer();
            } catch (Gemini.Falla f) {
                boolean temporal = !f.claveMala && !f.sinSaldo
                        && (f.sinRed || f.codigo == 429 || f.codigo == 500 || f.codigo == 502 || f.codigo == 503 || f.codigo == 504 || f.codigo == 529);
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

    static String leerTodo(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = i.read(buf)) > 0) o.write(buf, 0, n);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
