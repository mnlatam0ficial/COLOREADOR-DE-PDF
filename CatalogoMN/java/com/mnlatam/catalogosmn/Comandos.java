package com.mnlatam.catalogosmn;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Comandos que Luis Agent (u otra app) manda con un enlace, en Java puro (se prueba en la computadora).
 *
 *   https://catalogomn.invalid/cambiar?q=nike&sumar=100      ← el que usa Luis Agent (abrir_enlace + "app")
 *   catalogomn://cambiar?q=nike&sumar=100                     ← lo mismo, para Termux o atajos
 *
 * El dominio .invalid está reservado: nunca existe en internet, así que si el enlace llegara a
 * abrirse en un navegador no sale a ningún lado.
 */
final class Comandos {
    private Comandos() {}

    static final String HOST_WEB = "catalogomn.invalid";
    static final String BASE_WEB = "https://" + HOST_WEB + "/";
    static final String ESQUEMA = "catalogomn";
    static final String PAQUETE = "com.mnlatam.catalogosmn";

    static final class Orden {
        final String comando;
        final Map<String, String> p;

        Orden(String comando, Map<String, String> p) {
            this.comando = comando;
            this.p = p;
        }

        String texto(String... claves) {
            for (String k : claves) {
                String v = p.get(k);
                if (v != null && !v.trim().isEmpty()) return v.trim();
            }
            return "";
        }

        boolean tiene(String... claves) {
            return !texto(claves).isEmpty();
        }
    }

    /** "https://catalogomn.invalid/buscar?q=nike%20air" → buscar {q=nike air}. */
    static Orden leer(String url) {
        String u = url == null ? "" : url.trim();
        String resto;
        String bajo = u.toLowerCase(Locale.ROOT);
        if (bajo.startsWith(ESQUEMA + "://")) {
            resto = u.substring(ESQUEMA.length() + 3);
        } else if (bajo.startsWith(ESQUEMA + ":")) {
            resto = u.substring(ESQUEMA.length() + 1);
        } else {
            int i = bajo.indexOf(HOST_WEB);
            resto = i >= 0 ? u.substring(i + HOST_WEB.length()) : "";
        }
        int frag = resto.indexOf('#');
        if (frag >= 0) resto = resto.substring(0, frag);
        String ruta = resto, consulta = "";
        int q = resto.indexOf('?');
        if (q >= 0) {
            ruta = resto.substring(0, q);
            consulta = resto.substring(q + 1);
        }
        while (ruta.startsWith("/")) ruta = ruta.substring(1);
        while (ruta.endsWith("/")) ruta = ruta.substring(0, ruta.length() - 1);
        int barra = ruta.indexOf('/');
        String comando = Textos.sinAcentos(decodificar(barra >= 0 ? ruta.substring(0, barra) : ruta)).trim();
        Map<String, String> p = new LinkedHashMap<>();
        for (String par : consulta.split("&")) {
            if (par.isEmpty()) continue;
            int eq = par.indexOf('=');
            String k = Textos.sinAcentos(decodificar(eq >= 0 ? par.substring(0, eq) : par)).trim().replace('-', '_');
            String v = eq >= 0 ? decodificar(par.substring(eq + 1)) : "si";
            if (!k.isEmpty() && !p.containsKey(k)) p.put(k, v);
        }
        return new Orden(comando.isEmpty() ? "ayuda" : comando, p);
    }

    private static String decodificar(String s) {
        try {
            // Como en los formularios web: %20 y + son espacio
            return URLDecoder.decode(s, "UTF-8").replace('\u00a0', ' ');
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return s;
        }
    }

    static boolean si(String v) {
        String t = Textos.sinAcentos(v).trim();
        return t.equals("si") || t.equals("true") || t.equals("1") || t.equals("yes") || t.equals("s");
    }

    static boolean no(String v) {
        String t = Textos.sinAcentos(v).trim();
        return t.equals("no") || t.equals("false") || t.equals("0") || t.equals("n");
    }

    // ───────────────────────── Elegir productos ─────────────────────────

    static boolean haySelector(Orden o) {
        return o.tiene("id", "ids", "nombre", "q", "buscar", "categoria", "todos");
    }

    /**
     * Productos que pide la orden: id=12,15 · nombre=exacto · q=palabras · categoria=Tenis ·
     * disponibles=si · agotados=si. Los pendientes solo entran si se piden por id o con pendientes=si.
     */
    static List<Producto> elegir(List<Producto> todos, Orden o) {
        Set<Long> ids = new LinkedHashSet<>();
        for (String t : o.texto("id", "ids").split("[,;\\s]+")) {
            try {
                if (!t.isEmpty()) ids.add(Long.parseLong(t.replaceAll("[^0-9]", "")));
            } catch (NumberFormatException ignorado) {
                // id raro: se ignora
            }
        }
        String nombre = Textos.sinAcentos(o.texto("nombre")).trim();
        String q = Textos.sinAcentos(o.texto("q", "buscar")).trim();
        String cat = Textos.sinAcentos(o.texto("categoria")).trim();
        boolean conPendientes = si(o.texto("pendientes")) || !ids.isEmpty();
        boolean soloDisp = si(o.texto("disponibles"));
        boolean soloAgot = si(o.texto("agotados"));
        List<Producto> r = new ArrayList<>();
        for (Producto p : todos) {
            if (p.pendiente && !conPendientes) continue;
            if (!ids.isEmpty() && !ids.contains(p.id)) continue;
            if (!nombre.isEmpty() && !Textos.sinAcentos(p.nombre).trim().equals(nombre)) continue;
            if (!cat.isEmpty() && !Textos.sinAcentos(p.categoria).trim().equals(cat)) continue;
            if (soloDisp && !p.disponible) continue;
            if (soloAgot && p.disponible) continue;
            if (!q.isEmpty()) {
                String donde = Textos.sinAcentos(p.nombre + " " + p.categoria + " " + p.descripcion);
                boolean todas = true;
                for (String palabra : q.split("\\s+")) {
                    if (!donde.contains(palabra)) {
                        todas = false;
                        break;
                    }
                }
                if (!todas) continue;
            }
            r.add(p);
        }
        return r;
    }

    // ───────────────────────── Cambios ─────────────────────────

    static final class Cambio {
        final Producto producto;
        final String antes;
        final String despues;
        final Producto nuevo;

        Cambio(Producto producto, Producto nuevo) {
            this.producto = producto;
            this.nuevo = nuevo;
            this.antes = resumen(producto);
            String d = resumen(nuevo);
            // La descripción no sale en el resumen: si cambia, se enseña aparte (y cuenta como cambio)
            String da = producto.descripcion == null ? "" : producto.descripcion.trim();
            String dn = nuevo.descripcion == null ? "" : nuevo.descripcion.trim();
            if (!da.equals(dn)) d += dn.isEmpty() ? " — sin descripción" : " — descripción: «" + Textos.corto(dn.replace('\n', ' '), 90) + "»";
            if (producto.nivel != nuevo.nivel) d += ReglasPrecio.nivelValido(nuevo.nivel) ? " — nivel " + nuevo.nivel : " — sin nivel";
            this.despues = d;
        }
    }

    static final class Plan {
        final List<Cambio> cambios = new ArrayList<>();
        final List<String> notas = new ArrayList<>();
        String error = "";
    }

    private static Producto copia(Producto p) {
        Producto c = new Producto();
        c.id = p.id;
        c.nombre = p.nombre;
        c.categoria = p.categoria;
        c.precio = p.precio;
        c.moneda = p.moneda;
        c.descripcion = p.descripcion;
        c.disponible = p.disponible;
        c.pendiente = p.pendiente;
        c.sugerido = p.sugerido;
        c.creado = p.creado;
        c.actualizado = p.actualizado;
        c.numFotos = p.numFotos;
        c.portada = p.portada;
        c.ficha = p.ficha == null ? new Ficha() : p.ficha.copia();
        c.nivel = p.nivel;
        c.precioAuto = p.precioAuto;
        return c;
    }

    /** Calcula los cambios (sin aplicarlos) para mostrarlos y pedir «Aplicar». */
    static Plan planear(List<Producto> elegidos, Orden o) {
        return planear(elegidos, o, new ReglasPrecio());
    }

    /** Con tus reglas de precio: precio=auto y los cambios de nivel o categoría de un precio automático. */
    static Plan planear(List<Producto> elegidos, Orden o, ReglasPrecio reglas) {
        Plan plan = new Plan();
        String precio = o.texto("precio");
        String nivelTxt = o.texto("nivel");
        String sumar = o.texto("sumar", "subir");
        String restar = o.texto("restar", "bajar");
        String porcentaje = o.texto("porcentaje", "por_ciento");
        String agotado = o.texto("agotado");
        String disponible = o.texto("disponible");
        String nombreNuevo = o.texto("nombre_nuevo", "nuevo_nombre", "renombrar");
        String categoriaNueva = o.texto("categoria_nueva", "nueva_categoria");
        boolean cambiaDescripcion = o.p.containsKey("descripcion") || o.p.containsKey("descripcion_nueva");
        String descripcion = o.texto("descripcion", "descripcion_nueva");
        String moneda = o.texto("moneda").toUpperCase(Locale.ROOT);
        boolean guardar = si(o.texto("guardar"));

        int tiposPrecio = (precio.isEmpty() ? 0 : 1) + (sumar.isEmpty() ? 0 : 1) + (restar.isEmpty() ? 0 : 1) + (porcentaje.isEmpty() ? 0 : 1);
        if (tiposPrecio > 1) {
            plan.error = "Usa solo una forma de cambiar el precio: precio, sumar, restar o porcentaje.";
            return plan;
        }
        boolean algo = tiposPrecio > 0 || !agotado.isEmpty() || !disponible.isEmpty() || !nombreNuevo.isEmpty()
                || !categoriaNueva.isEmpty() || cambiaDescripcion || !moneda.isEmpty() || guardar || !nivelTxt.isEmpty();
        if (!algo) {
            plan.error = "No dijiste qué cambiar. Usa precio= (o precio=auto), sumar=, restar=, porcentaje=, agotado=si, disponible=si, "
                    + "nombre_nuevo=, categoria_nueva=, descripcion=, nivel=, moneda=USD o guardar=si.";
            return plan;
        }
        int nivelNuevo = -1;
        if (!nivelTxt.isEmpty()) {
            String t = Textos.sinAcentos(nivelTxt).trim();
            if (t.equals("0") || t.equals("sin") || t.equals("ninguno") || t.equals("no")) {
                nivelNuevo = 0;
            } else if (t.matches("[1-5]")) {
                nivelNuevo = Integer.parseInt(t);
            } else {
                plan.error = "El nivel va del 1 al 5 (nivel=0 lo quita).";
                return plan;
            }
        }
        if (elegidos.isEmpty()) {
            plan.error = "No encontré productos con eso. Busca primero con /buscar?q=… para ver sus id.";
            return plan;
        }
        if (!nombreNuevo.isEmpty() && elegidos.size() > 1) {
            plan.error = "nombre_nuevo es para un solo producto y elegiste " + elegidos.size() + ". Usa id=.";
            return plan;
        }
        if (!moneda.isEmpty() && !moneda.equals("MXN") && !moneda.equals("USD")) {
            plan.error = "La moneda puede ser MXN o USD.";
            return plan;
        }
        Double precioNuevo = null;
        boolean quitarPrecio = false;
        boolean precioAuto = false;
        if (!precio.isEmpty()) {
            String t = Textos.sinAcentos(precio);
            if (t.contains("consult") || t.equals("sin") || t.equals("ninguno")) {
                quitarPrecio = true;
            } else if (t.startsWith("auto") || t.startsWith("regla")) {
                precioAuto = true;
            } else {
                precioNuevo = Precios.leer(precio);
                if (precioNuevo == null) {
                    plan.error = "No entendí el precio «" + precio + "». Ejemplo: precio=1500 (o precio=consultar).";
                    return plan;
                }
            }
        }
        Double monto = null;
        if (!sumar.isEmpty() || !restar.isEmpty()) {
            monto = Precios.leer(sumar.isEmpty() ? restar : sumar);
            if (monto == null) {
                plan.error = "No entendí la cantidad para " + (sumar.isEmpty() ? "restar" : "sumar") + ".";
                return plan;
            }
            if (sumar.isEmpty()) monto = -monto;
        }
        Double pct = null;
        if (!porcentaje.isEmpty()) {
            String t = porcentaje.replace("%", "").replace(',', '.').trim();
            try {
                pct = Double.parseDouble(t);
            } catch (NumberFormatException e) {
                plan.error = "No entendí el porcentaje «" + porcentaje + "». Ejemplo: porcentaje=10 o porcentaje=-15.";
                return plan;
            }
            if (pct <= -100 || pct > 1000) {
                plan.error = "Ese porcentaje no tiene sentido (" + porcentaje + ").";
                return plan;
            }
        }

        for (Producto p : elegidos) {
            Producto n = copia(p);
            // Un precio escrito (o sumado, restado…) deja de seguir tus reglas
            if (tiposPrecio > 0 && !precioAuto) n.precioAuto = false;
            if (quitarPrecio) n.precio = null;
            if (precioNuevo != null) n.precio = precioNuevo;
            if (monto != null || pct != null) {
                if (p.precio == null) {
                    plan.notas.add(p.nombreVisible() + ": no tiene precio, no se le cambió.");
                } else {
                    double v = monto != null ? p.precio + monto : p.precio * (1 + pct / 100.0);
                    boolean entero = Math.abs(p.precio - Math.rint(p.precio)) < 0.001;
                    v = entero ? Math.rint(v) : Math.round(v * 100) / 100.0;
                    if (v <= 0) {
                        plan.notas.add(p.nombreVisible() + ": quedaría en $0 o menos, no se le cambió.");
                    } else {
                        n.precio = v;
                    }
                }
            }
            if (si(agotado) || no(disponible)) n.disponible = false;
            if (no(agotado) || si(disponible)) n.disponible = true;
            if (!nombreNuevo.isEmpty()) n.nombre = Textos.corto(nombreNuevo, 80);
            if (!categoriaNueva.isEmpty()) n.categoria = Textos.vacio(categoriaNueva) || Textos.sinAcentos(categoriaNueva).equals("ninguna") ? "" : Textos.capitalizar(Textos.corto(categoriaNueva, 30));
            if (cambiaDescripcion) n.descripcion = Textos.corto(descripcion, 500);
            if (!moneda.isEmpty() && !moneda.equalsIgnoreCase(n.moneda)) {
                n.moneda = moneda;
                n.precioAuto = false;
            }
            if (nivelNuevo >= 0) n.nivel = nivelNuevo;
            if (precioAuto) {
                ReglasPrecio.Resultado res = reglas.precio(n.categoria, n.nivel);
                if (res == null) {
                    plan.notas.add(n.nombreVisible() + ": ninguna de tus reglas le aplica (ponle nivel o categoría con precio), no se le cambió el precio.");
                } else {
                    n.precioAuto = true;
                }
            }
            // Precio automático: con la categoría o el nivel nuevos toma el de tus reglas
            reglas.aplicar(n);
            if (guardar && n.pendiente) {
                if (Textos.vacio(n.nombre)) plan.notas.add("id " + p.id + ": no se puede guardar sin nombre (pon nombre_nuevo=).");
                else n.pendiente = false;
            }
            Cambio c = new Cambio(p, n);
            if (!c.antes.equals(c.despues) || n.pendiente != p.pendiente || n.precioAuto != p.precioAuto) plan.cambios.add(c);
        }
        if (plan.cambios.isEmpty() && plan.error.isEmpty()) {
            plan.error = plan.notas.isEmpty() ? "Ya estaba así: no hay nada que cambiar." : "No hubo cambios.";
        }
        return plan;
    }

    /** Pasa los valores nuevos al producto (quien llama lo guarda en la base). */
    static void aplicar(Cambio c) {
        Producto p = c.producto, n = c.nuevo;
        p.nombre = n.nombre;
        p.categoria = n.categoria;
        p.precio = n.precio;
        p.moneda = n.moneda;
        p.descripcion = n.descripcion;
        p.disponible = n.disponible;
        p.pendiente = n.pendiente;
        p.nivel = n.nivel;
        p.precioAuto = n.precioAuto;
    }

    // ───────────────────────── Textos para la pantalla ─────────────────────────

    static String resumen(Producto p) {
        StringBuilder sb = new StringBuilder();
        sb.append(p.nombreVisible()).append(" — ").append(Precios.conMoneda(p.precio, p.moneda));
        if (p.precioAuto && p.precio != null) sb.append(" (por regla)");
        if (!Textos.vacio(p.categoria)) sb.append(" — ").append(p.categoria.trim());
        sb.append(" — ").append(p.disponible ? "disponible" : "AGOTADO");
        return sb.toString();
    }

    /** Para leer en voz alta o por Luis Agent: "Nike Air Max 270, Tenis, $1,500 MXN, disponible, 4 fotos". */
    static String etiqueta(Producto p) {
        StringBuilder sb = new StringBuilder(p.nombreVisible());
        if (!Textos.vacio(p.categoria)) sb.append(", ").append(p.categoria);
        sb.append(", ").append(p.precio == null ? "precio a consultar" : Precios.conMoneda(p.precio, p.moneda));
        sb.append(p.disponible ? ", disponible" : ", agotado");
        int n = Math.max(p.numFotos, p.fotos == null ? 0 : p.fotos.size());
        sb.append(", ").append(Textos.plural(n, "foto", "fotos"));
        return sb.toString();
    }

    static String linea(Producto p) {
        StringBuilder sb = new StringBuilder("• ").append(resumen(p));
        if (ReglasPrecio.nivelValido(p.nivel)) sb.append(" — nivel ").append(p.nivel);
        int f = p.totalFotos();
        sb.append(" — ").append(f == 0 ? "sin fotos" : Textos.plural(f, "foto", "fotos"));
        if (p.pendiente) sb.append(" — PENDIENTE (falta guardar)");
        sb.append(" — id ").append(p.id);
        return sb.toString();
    }

    static String lista(List<Producto> productos) {
        if (productos.isEmpty()) return "No hay productos con eso.";
        StringBuilder sb = new StringBuilder();
        for (Producto p : productos) sb.append(linea(p)).append('\n');
        return sb.toString().trim();
    }

    /** CSV para la «Lista de precios» de Luis Agent (la lee sin IA: columnas nombre y precio). */
    static String csvPrecios(List<Producto> productos) {
        StringBuilder sb = new StringBuilder("nombre,precio,categoria,estado,descripcion\n");
        for (Producto p : productos) {
            if (p.pendiente) continue;
            String nombre = p.nombreVisible() + ("USD".equalsIgnoreCase(p.moneda) ? " (precio en USD)" : "");
            sb.append(campo(nombre)).append(',')
                    .append(p.precio == null ? "" : Precios.paraEditar(p.precio)).append(',')
                    .append(campo(p.categoria)).append(',')
                    .append(p.disponible ? "Disponible" : "Agotado").append(',')
                    .append(campo(Textos.corto(p.descripcion.replace('\n', ' '), 200))).append('\n');
        }
        return sb.toString();
    }

    private static String campo(String s) {
        String t = s == null ? "" : s.trim();
        if (t.contains(",") || t.contains("\"") || t.contains("\n")) return "\"" + t.replace("\"", "\"\"") + "\"";
        return t;
    }

    /** Lo que Luis Agent lee al abrir /ayuda. */
    static String ayuda() {
        String b = BASE_WEB;
        return "Ábrelos con abrir_enlace y \"app\":\"" + PAQUETE + "\". Después lee la pantalla (leer_pantalla).\n\n"
                + "VER\n"
                + b + "lista — todos los productos con precio, estado e id (&categoria=Tenis, &disponibles=si, &agotados=si)\n"
                + b + "buscar?q=nike air — busca productos y muestra su id\n"
                + b + "ver?id=12 — muestra la foto grande (para mirarla); &foto=2 para otra foto\n"
                + b + "pendientes — fotos recién agregadas que esperan nombre o precio\n\n"
                + "CAMBIAR (se aplica al tocar «Aplicar»)\n"
                + b + "cambiar?id=12&precio=1600 — precio nuevo (precio=consultar lo quita)\n"
                + b + "cambiar?q=nike&sumar=100 — también restar=50 o porcentaje=10 (o -10)\n"
                + b + "cambiar?categoria=Tenis&agotado=si — agotado=no lo vuelve a poner disponible\n"
                + b + "cambiar?id=12&nombre_nuevo=Nike Air Max 270&categoria_nueva=Tenis&descripcion=Blancos, piel\n"
                + b + "cambiar?id=31&nombre_nuevo=…&precio=950&guardar=si — completa un pendiente y lo guarda\n"
                + b + "cambiar?id=12&nivel=4 — nivel del 1 al 5 (en cuánto se consigue en internet); con precio automático toma el de tus reglas\n"
                + b + "cambiar?id=12&precio=auto — que el precio lo pongan tus reglas (por nivel o categoría)\n"
                + b + "borrar?id=12 — elimina el producto con sus fotos (pide confirmar; solo por id o nombre exacto, máximo 10)\n\n"
                + "MANDAR (nada se envía solo: en WhatsApp tú tocas enviar)\n"
                + b + "mandar?que=catalogo&a=5215512345678 — deja el PDF en el chat de ese número\n"
                + "   que=catalogo (PDF completo), lista (PDF de precios), tarjetas (imágenes), fotos (las fotos de un producto con su precio) o texto (la lista escrita)\n"
                + "   Sin a= se abre WhatsApp para elegir el chat. Filtros: &categoria=, &q=, &id=, &disponibles=no\n\n"
                + "OTROS\n"
                + b + "agregar — agregar productos con fotos (&de=camara o &de=galeria)\n"
                + b + "importar — pasar los artículos de un catálogo o lista de precios en PDF (se revisan antes de agregarlos)\n"
                + b + "producto?id=12 — abre el producto para editarlo a mano\n"
                + b + "investigar?id=12 — la IA investiga el producto y llena su ficha técnica y su nivel\n"
                + b + "reglas — abre tus reglas de precio (precio por nivel y por categoría)\n"
                + b + "sincronizar — pasa los precios a la Lista de precios de Luis Agent\n"
                + b + "respaldo — hace un respaldo en Descargas\n\n"
                + "Para elegir productos: id=12,15 · nombre=Nombre exacto · q=palabras · categoria=Tenis\n"
                + "También sirve catalogomn://… en lugar de " + b + "…";
    }

    /** Número para el "jid" de WhatsApp (abre el envío directo en ese chat). México usa 521 + 10 dígitos. */
    static String jidWhatsApp(String numero) {
        String d = Textos.soloDigitos(numero);
        if (d.length() < 8) return "";
        if (d.length() == 10) return "";
        if (d.length() == 12 && d.startsWith("52")) d = "521" + d.substring(2);
        return d + "@s.whatsapp.net";
    }
}
