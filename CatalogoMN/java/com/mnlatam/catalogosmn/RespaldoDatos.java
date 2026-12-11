package com.mnlatam.catalogosmn;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Formato de los respaldos, en Java puro (se prueba en la computadora):
 *  - catalogo.json dentro del .zip de esta app (las fotos van aparte, en fotos/).
 *  - El .json de la versión web (beta9/beta10), que trae cada foto en base64: se lee de a poco
 *    y cada foto se guarda en cuanto se lee, para no llenar la memoria del celular.
 */
final class RespaldoDatos {
    private RespaldoDatos() {}

    static final String TIPO = "catalogomn_respaldo";
    static final String TIPO_WEB = "mnlatam_catalogo_backup";

    interface Fotero {
        /** Guarda la foto (bytes de imagen) y regresa su registro, o null si no se pudo. */
        Producto.Foto guardar(byte[] datos) throws IOException;
    }

    interface Avance {
        void productos(int leidos);
    }

    static final class Leido {
        String tipo = "";
        final List<Producto> productos = new ArrayList<>();
        Map<String, Object> ajustes = new LinkedHashMap<>();
        int fotosFallidas;
    }

    // ───────────────────────── Respaldo de esta app ─────────────────────────

    static String json(List<Producto> productos, Map<String, Object> ajustes, String fecha) {
        Map<String, Object> raiz = new LinkedHashMap<>();
        raiz.put("tipo", TIPO);
        raiz.put("version", 1);
        raiz.put("fecha", fecha);
        raiz.put("app", "Catalogo MN 1.4");
        raiz.put("ajustes", ajustes);
        List<Object> lista = new ArrayList<>();
        for (Producto p : productos) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("nombre", p.nombre);
            m.put("categoria", p.categoria);
            m.put("precio", p.precio);
            m.put("moneda", p.moneda);
            m.put("descripcion", p.descripcion);
            m.put("disponible", p.disponible);
            m.put("pendiente", p.pendiente);
            m.put("creado", p.creado);
            if (p.ficha != null && !p.ficha.vacia()) m.put("ficha", p.ficha.aMapa());
            if (ReglasPrecio.nivelValido(p.nivel)) m.put("nivel", p.nivel);
            if (p.precioAuto) m.put("precio_auto", true);
            List<Object> fotos = new ArrayList<>();
            for (Producto.Foto f : p.fotos) fotos.add("fotos/" + f.archivo);
            m.put("fotos", fotos);
            lista.add(m);
        }
        raiz.put("productos", lista);
        return Json.escribir(raiz);
    }

    /** Lee catalogo.json; en cada foto, archivo = ruta dentro del zip ("fotos/abc.jpg"). */
    static Leido leerNativo(String json) throws IOException {
        Map<String, Object> raiz = Json.objeto(Json.leer(json));
        Leido l = new Leido();
        l.tipo = Json.texto(raiz, "tipo");
        if (!TIPO.equals(l.tipo)) throw new IOException("Ese archivo no es un respaldo de Catálogo MN.");
        l.ajustes = Json.objeto(raiz.get("ajustes"));
        for (Object o : Json.lista(raiz.get("productos"))) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> m = Json.objeto(o);
            Producto p = new Producto();
            p.nombre = Json.texto(m, "nombre");
            p.categoria = Json.texto(m, "categoria");
            Object pr = m.get("precio");
            p.precio = pr instanceof Number ? Double.valueOf(((Number) pr).doubleValue()) : Precios.leer(Json.texto(m, "precio"));
            if (p.precio != null && p.precio <= 0) p.precio = null;
            String moneda = Json.texto(m, "moneda").trim();
            p.moneda = moneda.isEmpty() ? "MXN" : moneda;
            p.descripcion = Json.texto(m, "descripcion");
            p.disponible = Json.booleano(m, "disponible", true);
            p.pendiente = Json.booleano(m, "pendiente", false);
            p.creado = Json.numero(m, "creado", 0);
            if (m.get("ficha") instanceof Map) p.ficha = Ficha.deMapa(Json.objeto(m.get("ficha")));
            int nivel = (int) Json.numero(m, "nivel", 0);
            p.nivel = ReglasPrecio.nivelValido(nivel) ? nivel : 0;
            p.precioAuto = Json.booleano(m, "precio_auto", false) && p.precio != null;
            for (Object f : Json.lista(m.get("fotos"))) {
                if (f instanceof String && ((String) f).startsWith("fotos/") && !((String) f).contains("..")) {
                    Producto.Foto pf = new Producto.Foto();
                    pf.archivo = (String) f;
                    p.fotos.add(pf);
                }
            }
            l.productos.add(p);
        }
        return l;
    }

    // ───────────────────────── Respaldo de la versión web ─────────────────────────

    static Leido leerWeb(Reader entrada, Fotero fotero, Avance avance) throws IOException {
        Leido l = new Leido();
        List<Object[]> conOrden = new ArrayList<>();
        Map<String, Object> config = null;
        try (Json.Lector j = new Json.Lector(entrada)) {
            if (j.tipo() != '{') throw new IOException("Ese archivo no es un respaldo de Catálogo MN.");
            j.inicioObjeto();
            while (j.hayMas()) {
                String k = j.nombre();
                if ("tipo".equals(k)) {
                    l.tipo = texto(j.valor());
                } else if ("articles".equals(k)) {
                    leerArticulos(j, fotero, avance, l, conOrden);
                } else if ("config".equals(k)) {
                    config = Json.objeto(j.valor());
                } else {
                    j.saltar(); // "photos" (la galería suelta), "fecha", "version"…
                }
            }
            j.finObjeto();
        }
        if (!TIPO_WEB.equals(l.tipo)) throw new IOException("Ese archivo no es un respaldo de Catálogo MN.");
        // Mismo orden que en la web: el primero queda arriba en la lista de la app (más reciente)
        Collections.sort(conOrden, (a, b) -> Double.compare((Double) a[0], (Double) b[0]));
        long base = System.currentTimeMillis();
        for (int i = 0; i < conOrden.size(); i++) {
            Producto p = (Producto) conOrden.get(i)[1];
            p.creado = base - i * 1000L;
            l.productos.add(p);
        }
        l.ajustes = ajustesDesdeWeb(config);
        return l;
    }

    private static void leerArticulos(Json.Lector j, Fotero fotero, Avance avance, Leido l, List<Object[]> conOrden) throws IOException {
        if (j.tipo() != '[') {
            j.saltar();
            return;
        }
        j.inicioArreglo();
        int n = 0;
        while (j.hayMas()) {
            if (j.tipo() != '{') {
                j.saltar();
                continue;
            }
            j.inicioObjeto();
            Producto p = new Producto();
            String precio = "", badge = "", imagen = null;
            double orden = n;
            while (j.hayMas()) {
                String k = j.nombre();
                switch (k) {
                    case "nombre": p.nombre = texto(j.valor()); break;
                    case "precio": precio = texto(j.valor()); break;
                    case "moneda": p.moneda = texto(j.valor()); break;
                    case "badge": badge = texto(j.valor()); break;
                    case "descripcion": p.descripcion = texto(j.valor()); break;
                    case "imgSrc": {
                        Object v = j.valor();
                        imagen = v instanceof String ? (String) v : null;
                        break;
                    }
                    case "orden": {
                        Object v = j.valor();
                        if (v instanceof Number) orden = ((Number) v).doubleValue();
                        break;
                    }
                    default: j.saltar(); break;
                }
            }
            j.finObjeto();

            p.nombre = Textos.limpio(p.nombre);
            p.precio = Precios.leer(precio);
            if (!Textos.vacio(precio) && Precios.traeNotas(precio)) {
                p.descripcion = (Textos.vacio(p.descripcion) ? "" : p.descripcion.trim() + "\n") + "Precio: " + precio.trim();
            }
            p.disponible = !Textos.sinAcentos(badge).contains("agotad");
            p.moneda = Textos.vacio(p.moneda) ? "MXN" : p.moneda.trim().toUpperCase(Locale.ROOT);
            if (imagen != null && imagen.startsWith("data:")) {
                int coma = imagen.indexOf(',');
                if (coma > 0) {
                    try {
                        byte[] datos = Base64.getMimeDecoder().decode(imagen.substring(coma + 1));
                        imagen = null;
                        Producto.Foto f = fotero.guardar(datos);
                        if (f != null) p.fotos.add(f);
                        else l.fotosFallidas++;
                    } catch (IllegalArgumentException | IOException e) {
                        l.fotosFallidas++;
                    }
                }
            }
            conOrden.add(new Object[]{orden, p});
            n++;
            if (avance != null) avance.productos(n);
        }
        j.finArreglo();
    }

    /** cfg-title-red + cfg-title-rest → nombre del negocio; cfg-desc, cfg-wa y la clave de Gemini. */
    static Map<String, Object> ajustesDesdeWeb(Map<String, Object> c) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (c == null) return m;
        String negocio = (texto(c.get("cfg-title-red")).trim() + " " + texto(c.get("cfg-title-rest")).trim()).trim();
        if (!negocio.isEmpty()) m.put("negocio", negocio);
        String desc = texto(c.get("cfg-desc")).trim();
        if (!desc.isEmpty()) m.put("descripcion", desc);
        String wa = texto(c.get("cfg-wa")).trim();
        if (!wa.isEmpty()) m.put("whatsapp", wa);
        String clave = texto(c.get("cfg-gemini-key")).trim();
        if (!clave.isEmpty()) m.put("gemini_clave", clave);
        return m;
    }

    static String texto(Object o) {
        if (o == null) return "";
        if (o instanceof Double) {
            double d = (Double) o;
            if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
        }
        return String.valueOf(o);
    }
}
