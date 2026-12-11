package com.mnlatam.catalogosmn;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.LinkedHashMap;
import java.util.Map;

/** Ajustes del negocio y de la app (se guardan en el celular y viajan en el respaldo). */
final class Ajustes {
    static final String NEGOCIO = "negocio";
    static final String WHATSAPP = "whatsapp";
    static final String DESCRIPCION = "descripcion";
    static final String MONEDA = "moneda";
    static final String ESTILO = "estilo";
    static final String MENSAJE = "mensaje";
    static final String RESPALDO_SEMANAL = "respaldo_semanal";
    static final String PRECIOS_LUIS = "precios_luis";
    /** La IA investiga en internet cada artículo (qué es exactamente y su nivel) al catalogar fotos o PDFs. */
    static final String IA_BUSCAR = "ia_buscar";
    /** Tus reglas de precio por nivel y categoría (JSON de ReglasPrecio). */
    static final String REGLAS_PRECIO = "reglas_precio";
    static final String GEMINI_CLAVE = "gemini_clave";
    static final String GEMINI_MODELO = "gemini_modelo";
    static final String ULTIMO_RESPALDO = "ultimo_respaldo";
    static final String ULTIMO_RESPALDO_AUTO = "ultimo_respaldo_auto";
    static final String IA_PROVEEDOR = "ia_proveedor";
    static final String CLAUDE_CLAVE = "claude_clave";
    static final String CLAUDE_MODELO = "claude_modelo";
    static final String CHATGPT_CLAVE = "chatgpt_clave";
    static final String CHATGPT_MODELO = "chatgpt_modelo";
    static final String MANDAR_QUE = "mandar_que";
    static final String MANDAR_DISPONIBLES = "mandar_disponibles";

    private final SharedPreferences p;

    private Ajustes(Context c) {
        p = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE);
    }

    static Ajustes de(Context c) {
        return new Ajustes(c.getApplicationContext());
    }

    String negocio() {
        String n = p.getString(NEGOCIO, "MN LATAM");
        return Textos.vacio(n) ? "MN LATAM" : n.trim();
    }

    String whatsapp() {
        return p.getString(WHATSAPP, "");
    }

    String descripcion() {
        return p.getString(DESCRIPCION, "");
    }

    String moneda() {
        String m = p.getString(MONEDA, "MXN");
        return Textos.vacio(m) ? "MXN" : m;
    }

    String estilo() {
        return "rojo".equals(p.getString(ESTILO, "negro")) ? "rojo" : "negro";
    }

    String mensaje() {
        return p.getString(MENSAJE, "Hola, te comparto nuestro catálogo");
    }

    boolean respaldoSemanal() {
        return p.getBoolean(RESPALDO_SEMANAL, true);
    }

    boolean iaBuscar() {
        return p.getBoolean(IA_BUSCAR, true);
    }

    ReglasPrecio reglasPrecio() {
        return ReglasPrecio.de(p.getString(REGLAS_PRECIO, ""));
    }

    void ponerReglas(ReglasPrecio r) {
        p.edit().putString(REGLAS_PRECIO, r == null ? "" : r.aJson()).apply();
    }

    boolean preciosLuis() {
        return p.getBoolean(PRECIOS_LUIS, true);
    }

    String geminiClave() {
        return p.getString(GEMINI_CLAVE, "").trim();
    }

    String geminiModelo() {
        return p.getString(GEMINI_MODELO, "");
    }


    // ───────────────────────── IA (Claude, ChatGPT o Gemini, como en Luis Agent) ─────────────────────────

    /** La IA elegida. Si no ha elegido: la que ya tenga clave; si ninguna, Claude (la que recomienda Luis Agent). */
    String iaProveedor() {
        String elegido = p.getString(IA_PROVEEDOR, "");
        if (!elegido.isEmpty()) return IaNube.normal(elegido);
        if (!geminiClave().isEmpty()) return IaNube.GEMINI;
        if (!clave(IaNube.CHATGPT).isEmpty()) return IaNube.CHATGPT;
        return IaNube.CLAUDE;
    }

    private static String claveDe(String prov) {
        if (IaNube.CLAUDE.equals(prov)) return CLAUDE_CLAVE;
        if (IaNube.CHATGPT.equals(prov)) return CHATGPT_CLAVE;
        return GEMINI_CLAVE;
    }

    private static String modeloDe(String prov) {
        if (IaNube.CLAUDE.equals(prov)) return CLAUDE_MODELO;
        if (IaNube.CHATGPT.equals(prov)) return CHATGPT_MODELO;
        return GEMINI_MODELO;
    }

    String clave(String prov) {
        return p.getString(claveDe(prov), "").trim();
    }

    String modelo(String prov) {
        return p.getString(modeloDe(prov), "");
    }

    String iaClave() {
        return clave(iaProveedor());
    }

    void ponerIa(String prov, String clave) {
        p.edit().putString(IA_PROVEEDOR, IaNube.normal(prov)).putString(claveDe(prov), clave == null ? "" : clave.trim())
                .remove("ia_ok_" + IaNube.normal(prov)).apply();
    }

    /** Quita la clave de esa IA. Si era la elegida, se usa otra que tenga clave. */
    void quitarIa(String prov) {
        String pr = IaNube.normal(prov);
        SharedPreferences.Editor e = p.edit().putString(claveDe(pr), "").remove("ia_ok_" + pr);
        if (pr.equals(p.getString(IA_PROVEEDOR, ""))) e.remove(IA_PROVEEDOR);
        e.apply();
    }

    void ponerModelo(String prov, String modelo) {
        p.edit().putString(modeloDe(prov), modelo == null ? "" : modelo).apply();
    }

    /** null = sin probar; true/false = resultado de la última prueba de la IA elegida. */
    Boolean iaOk() {
        String k = "ia_ok_" + iaProveedor();
        if (!p.contains(k)) return null;
        return p.getBoolean(k, false);
    }

    void iaResultado(Boolean ok) {
        String k = "ia_ok_" + iaProveedor();
        if (ok == null) p.edit().remove(k).apply();
        else p.edit().putBoolean(k, ok).apply();
    }

    long ultimoRespaldo() {
        return p.getLong(ULTIMO_RESPALDO, 0);
    }

    String ultimoRespaldoAuto() {
        return p.getString(ULTIMO_RESPALDO_AUTO, "");
    }

    int mandarQue() {
        return p.getInt(MANDAR_QUE, 0);
    }

    boolean mandarDisponibles() {
        return p.getBoolean(MANDAR_DISPONIBLES, true);
    }

    void texto(String clave, String valor) {
        p.edit().putString(clave, valor == null ? "" : valor.trim()).apply();
    }

    void si(String clave, boolean valor) {
        p.edit().putBoolean(clave, valor).apply();
    }

    void numero(String clave, long valor) {
        p.edit().putLong(clave, valor).apply();
    }

    void entero(String clave, int valor) {
        p.edit().putInt(clave, valor).apply();
    }


    /**
     * "Volver a los ajustes recomendados": PDF negro premium, respaldo cada semana, investigar en internet,
     * que Luis Agent pueda leer tus precios y mandar solo lo disponible. No toca tu negocio, WhatsApp, logo,
     * mensaje, moneda, claves de IA, reglas de precio ni productos.
     */
    void restablecer() {
        p.edit().remove(ESTILO).remove(RESPALDO_SEMANAL).remove(IA_BUSCAR).remove(PRECIOS_LUIS)
                .remove(MANDAR_QUE).remove(MANDAR_DISPONIBLES).apply();
    }

    /** Lo que viaja en el respaldo. Las claves de IA van incluidas a propósito: no compartas el respaldo. */
    Map<String, Object> exportar() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(NEGOCIO, negocio());
        m.put(WHATSAPP, whatsapp());
        m.put(DESCRIPCION, descripcion());
        m.put(MONEDA, moneda());
        m.put(ESTILO, estilo());
        m.put(MENSAJE, mensaje());
        m.put(GEMINI_CLAVE, geminiClave());
        m.put(CLAUDE_CLAVE, clave(IaNube.CLAUDE));
        m.put(CHATGPT_CLAVE, clave(IaNube.CHATGPT));
        m.put(IA_PROVEEDOR, iaProveedor());
        m.put(IA_BUSCAR, iaBuscar());
        m.put(REGLAS_PRECIO, reglasPrecio().aMapa());
        return m;
    }

    /** Aplica los ajustes de un respaldo. Las claves de IA de este celular no se pisan si ya hay una. */
    void importar(Map<String, Object> m) {
        SharedPreferences.Editor e = p.edit();
        for (String k : new String[]{NEGOCIO, WHATSAPP, DESCRIPCION, MONEDA, MENSAJE}) {
            Object v = m.get(k);
            if (v instanceof String) e.putString(k, ((String) v).trim());
        }
        if (m.get(IA_BUSCAR) instanceof Boolean) e.putBoolean(IA_BUSCAR, (Boolean) m.get(IA_BUSCAR));
        Object reglas = m.get(REGLAS_PRECIO);
        if (reglas instanceof java.util.Map) {
            @SuppressWarnings("unchecked") ReglasPrecio rp = ReglasPrecio.deMapa((Map<String, Object>) reglas);
            if (rp.hayReglas()) e.putString(REGLAS_PRECIO, rp.aJson());
        }
        Object estilo = m.get(ESTILO);
        if (estilo instanceof String) e.putString(ESTILO, "rojo".equals(estilo) ? "rojo" : "negro");
        boolean pusoClave = false;
        for (String prov : IaNube.TODAS) {
            Object clave = m.get(claveDe(prov));
            if (clave instanceof String && !((String) clave).trim().isEmpty() && clave(prov).isEmpty()) {
                e.putString(claveDe(prov), ((String) clave).trim());
                e.remove("ia_ok_" + prov);
                pusoClave = true;
            }
        }
        Object prov = m.get(IA_PROVEEDOR);
        if (prov instanceof String && (pusoClave || !p.contains(IA_PROVEEDOR))) e.putString(IA_PROVEEDOR, IaNube.normal((String) prov));
        e.apply();
    }
}
