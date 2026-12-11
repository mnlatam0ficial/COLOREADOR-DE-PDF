package com.mnlatam.catalogosmn;

import android.content.Context;
import android.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * La IA aplicada al catálogo (Claude, ChatGPT o Gemini, la que elijas en Ajustes), como catalogadora: revisa las
 * fotos recién agregadas (de 6 en 6 si investiga en internet, de 10 en 10 si no), junta las del mismo artículo,
 * lo identifica, le llena la ficha técnica y su nivel, y marca las que se parecen a un producto que ya existe
 * ("¿Es otra foto del mismo?"). El precio no lo pone la IA: lo ponen tus reglas (por nivel o categoría).
 */
final class Ia {
    private Ia() {}

    interface Avance {
        void avance(int hechos, int total);
    }

    static final class Resumen {
        int productos;
        int juntadas;
        int parecidos;
        /** Cuántos quedaron con precio por tus reglas. */
        int conPrecio;
        int busquedas;
    }

    static int lote(Context c) {
        return Catalogador.fotosPorLote(Ajustes.de(c).iaBuscar());
    }

    static Resumen analizar(Context ctx, List<Long> ids, Avance avance) throws IOException {
        Context c = ctx.getApplicationContext();
        Db db = Db.de(c);
        Ajustes a = Ajustes.de(c);
        String prov = a.iaProveedor();
        String clave = a.clave(prov);
        if (clave.isEmpty()) throw new Gemini.Falla("Falta tu clave de " + IaNube.nombre(prov) + " (Ajustes → IA).", 0, true, false);

        List<Producto> objetivo = new ArrayList<>();
        for (long id : ids) {
            Producto p = db.obtener(id);
            if (p != null && p.pendiente && !p.fotos.isEmpty()) objetivo.add(p);
        }
        Resumen res = new Resumen();
        if (objetivo.isEmpty()) return res;

        boolean buscar = a.iaBuscar();
        ReglasPrecio reglas = a.reglasPrecio();
        List<String> categorias = db.categorias();
        int lote = Catalogador.fotosPorLote(buscar);
        for (int inicio = 0; inicio < objetivo.size(); inicio += lote) {
            List<Producto> grupo = objetivo.subList(inicio, Math.min(objetivo.size(), inicio + lote));
            if (avance != null) avance.avance(inicio, objetivo.size());
            List<byte[]> imagenes = new ArrayList<>();
            List<Producto> conFoto = new ArrayList<>();
            for (Producto p : grupo) {
                try {
                    imagenes.add(Fotos.paraIA(c, p.fotos.get(0).archivo));
                    conFoto.add(p);
                } catch (IOException e) {
                    Log.w(Tareas.TAG, "Foto que no se pudo preparar para la IA", e);
                }
            }
            if (imagenes.isEmpty()) continue;
            Catalogador.Respuesta r = IaNube.catalogar(prov, clave, a.modelo(prov), imagenes, conocidos(db, conFoto), categorias, reglas, buscar);
            if (!r.modelo.equals(a.modelo(prov))) a.ponerModelo(prov, r.modelo);
            res.busquedas += r.busquedas;
            aplicar(db, r.piezas, conFoto, res, reglas);
            for (Catalogador.Pieza g : r.piezas) {
                if (!g.categoria.isEmpty() && !contiene(categorias, g.categoria)) categorias.add(g.categoria);
            }
        }
        if (avance != null) avance.avance(objetivo.size(), objetivo.size());
        a.iaResultado(true);
        return res;
    }

    /** Tope de la lista de productos que se le pasa a la IA para comparar (los pendientes más nuevos y luego los guardados). */
    static final int MAX_PENDIENTES = 150;
    static final int MAX_CONOCIDOS = 250;

    /** Productos con los que la IA puede comparar: otros pendientes con nombre y los ya guardados (hasta 250 en total). */
    private static List<Gemini.Conocido> conocidos(Db db, List<Producto> lote) {
        Set<Long> enLote = new HashSet<>();
        for (Producto p : lote) enLote.add(p.id);
        List<Gemini.Conocido> pend = new ArrayList<>();
        for (Producto p : db.listar(true)) {
            if (!enLote.contains(p.id) && !Textos.vacio(p.nombre)) pend.add(new Gemini.Conocido(p.id, p.nombre, p.categoria));
        }
        // Antes los pendientes iban todos: con cientos, la pregunta a la IA crecía sin fin (más lenta y más cara).
        // Van los más nuevos (la lista viene del más viejo al más nuevo).
        if (pend.size() > MAX_PENDIENTES) pend = pend.subList(pend.size() - MAX_PENDIENTES, pend.size());
        List<Gemini.Conocido> r = new ArrayList<>(pend);
        for (Producto p : db.listar(false)) {
            if (r.size() >= MAX_CONOCIDOS) break;
            if (!Textos.vacio(p.nombre)) r.add(new Gemini.Conocido(p.id, p.nombre, p.categoria));
        }
        return r;
    }

    private static void aplicar(Db db, List<Catalogador.Pieza> piezas, List<Producto> lote, Resumen res, ReglasPrecio reglas) {
        for (Catalogador.Pieza g : piezas) {
            Producto destino = db.obtener(lote.get(g.fotos.get(0)).id);
            if (destino == null || !destino.pendiente) continue;
            for (int k = 1; k < g.fotos.size(); k++) {
                Producto otro = db.obtener(lote.get(g.fotos.get(k)).id);
                if (otro == null || !otro.pendiente || otro.id == destino.id) continue;
                db.moverFotos(otro.id, destino.id);
                heredar(destino, otro);
                db.borrar(otro.id);
                res.juntadas++;
            }
            ponerDatos(destino, g);
            destino.sugerido = 0;
            if (g.registrado > 0 && g.registrado != destino.id) {
                Producto ex = db.obtener(g.registrado);
                if (ex != null && ex.pendiente) {
                    // Otra foto del mismo producto que acabas de tomar: se juntan solas
                    db.moverFotos(destino.id, ex.id);
                    heredar(ex, destino);
                    if (reglas.precioInicial(ex)) res.conPrecio++;
                    db.guardar(ex);
                    db.borrar(destino.id);
                    res.juntadas++;
                    continue;
                } else if (ex != null) {
                    destino.sugerido = ex.id;
                    res.parecidos++;
                }
            }
            if (reglas.precioInicial(destino)) res.conPrecio++;
            else reglas.aplicar(destino);
            db.guardar(destino);
            res.productos++;
        }
    }

    /** Lo que registró la IA, sin pisar lo que ya escribiste tú. */
    static void ponerDatos(Producto p, Catalogador.Pieza g) {
        if (Textos.vacio(p.nombre)) p.nombre = g.nombre;
        if (Textos.vacio(p.categoria)) p.categoria = g.categoria;
        if (Textos.vacio(p.descripcion)) p.descripcion = g.descripcion;
        if (p.ficha == null || !p.ficha.conDatos()) p.ficha = g.ficha.copia();
        else p.ficha.completarCon(g.ficha);
        if (!ReglasPrecio.nivelValido(p.nivel)) p.nivel = g.nivel;
    }

    private static void heredar(Producto destino, Producto otro) {
        if (Textos.vacio(destino.nombre)) destino.nombre = otro.nombre;
        if (Textos.vacio(destino.categoria)) destino.categoria = otro.categoria;
        if (Textos.vacio(destino.descripcion)) destino.descripcion = otro.descripcion;
        if (destino.precio == null) {
            destino.precio = otro.precio;
            destino.moneda = otro.moneda;
            destino.precioAuto = otro.precioAuto;
        }
        if (destino.ficha == null || !destino.ficha.conDatos()) destino.ficha = otro.ficha == null ? new Ficha() : otro.ficha.copia();
        else destino.ficha.completarCon(otro.ficha);
        if (!ReglasPrecio.nivelValido(destino.nivel)) destino.nivel = otro.nivel;
    }

    private static boolean contiene(List<String> l, String s) {
        String b = Textos.sinAcentos(s);
        for (String x : l) if (Textos.sinAcentos(x).equals(b)) return true;
        return false;
    }
}
