package com.mnlatam.catalogosmn;

import android.content.Context;
import android.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * "Investigar mi catálogo": la IA, como catalogadora, llena la ficha técnica y el nivel de los productos que ya
 * tenías y no los traen (de 6 en 6 si investiga en internet). No cambia nombres ni precios a mano: solo llena lo
 * vacío, y los precios automáticos se ponen al día con tus reglas. Trabaja en su propio hilo; si sales de la
 * pantalla sigue.
 */
final class InvestigarCatalogo {
    private InvestigarCatalogo() {}

    static final int NADA = 0;
    static final int TRABAJANDO = 1;
    static final int LISTO = 2;
    static final int ERROR = 3;

    static volatile int estado = NADA;
    static volatile int hechos;
    static volatile int total;
    static volatile int busquedas;
    static volatile String detalle = "";
    static volatile String error = "";
    static volatile boolean detener;
    private static Thread hilo;
    private static Runnable oyente;

    static synchronized void escuchar(Runnable r) {
        oyente = r;
    }

    private static void avisar() {
        Runnable r;
        synchronized (InvestigarCatalogo.class) {
            r = oyente;
        }
        if (r != null) Tareas.principal(r);
    }

    static boolean ocupado() {
        return estado == TRABAJANDO;
    }

    /** Productos guardados, con foto, que no tienen ficha técnica ni nivel. */
    static List<Producto> faltantes(Context c) {
        List<Producto> r = new ArrayList<>();
        for (Producto p : Db.de(c).listarConFotos(false)) {
            if (!p.fotos.isEmpty() && !p.ficha.conDatos() && !ReglasPrecio.nivelValido(p.nivel)) r.add(p);
        }
        return r;
    }

    static synchronized void empezar(Context ctx) {
        if (ocupado()) return;
        Context c = ctx.getApplicationContext();
        detener = false;
        hechos = 0;
        total = 0;
        busquedas = 0;
        error = "";
        detalle = "Preparando…";
        estado = TRABAJANDO;
        hilo = new Thread(() -> {
            try {
                trabajar(c);
                estado = LISTO;
            } catch (Exception | OutOfMemoryError e) {
                Log.e(Tareas.TAG, "Investigar catálogo", e);
                error = e instanceof OutOfMemoryError ? "Al celular le faltó memoria." : Tareas.mensaje(e instanceof Exception ? (Exception) e : null);
                estado = ERROR;
            }
            avisar();
        }, "investigar-catalogo");
        hilo.start();
        avisar();
    }

    private static void trabajar(Context c) throws IOException {
        Ajustes a = Ajustes.de(c);
        String prov = a.iaProveedor(), clave = a.clave(prov);
        if (clave.isEmpty()) throw new Gemini.Falla("Conecta tu IA en Ajustes → Inteligencia artificial.", 0, true, false);
        String modelo = a.modelo(prov);
        boolean buscar = a.iaBuscar();
        ReglasPrecio reglas = a.reglasPrecio();
        Db db = Db.de(c);
        List<Producto> pend = faltantes(c);
        total = pend.size();
        List<String> categorias = db.categorias();
        int lote = Catalogador.registrosPorLote(buscar);
        for (int ini = 0; ini < pend.size() && !detener; ini += lote) {
            List<Producto> grupo = pend.subList(ini, Math.min(pend.size(), ini + lote));
            detalle = (buscar ? "Investigando en internet… " : "Catalogando… ") + ini + " de " + total;
            avisar();
            List<Object> partes = new ArrayList<>();
            for (int k = 0; k < grupo.size(); k++) {
                Producto p = grupo.get(k);
                byte[] foto = null;
                try {
                    foto = Fotos.paraIA(c, p.fotos.get(0).archivo);
                } catch (IOException e) {
                    Log.w(Tareas.TAG, "Foto para investigar", e);
                }
                partes.add(Catalogador.textoRegistro(k, p.nombre, p.categoria, p.descripcion, foto != null));
                if (foto != null) partes.add(foto);
            }
            Catalogador.Respuesta r;
            try {
                r = IaNube.registrar(prov, clave, modelo, grupo.size(), "el inventario de la colección", partes, categorias, reglas, buscar);
            } catch (Gemini.Falla f) {
                if (f.claveMala) a.iaResultado(false);
                // Sin clave, sin saldo o sin internet no tiene caso seguir; otro error en un lote: se salta ese lote
                if (f.claveMala || f.sinSaldo || f.sinRed || ini == 0) throw f;
                error = "Algunos no se pudieron: " + f.getMessage();
                continue;
            }
            if (!r.modelo.equals(modelo)) {
                modelo = r.modelo;
                a.ponerModelo(prov, modelo);
            }
            busquedas += r.busquedas;
            for (Catalogador.Pieza g : r.piezas) {
                Producto p = db.obtener(grupo.get(g.indice).id);
                if (p == null) continue;
                // Solo se llena lo vacío: tus nombres y tus precios a mano no se tocan
                if (!p.ficha.conDatos()) p.ficha = g.ficha.copia();
                if (!ReglasPrecio.nivelValido(p.nivel)) p.nivel = g.nivel;
                if (Textos.vacio(p.categoria)) p.categoria = g.categoria;
                if (Textos.vacio(p.descripcion)) p.descripcion = g.descripcion;
                if (Textos.vacio(p.nombre)) p.nombre = g.nombre;
                reglas.aplicar(p);
                db.guardar(p);
            }
            hechos = Math.min(total, ini + grupo.size());
            a.iaResultado(true);
            avisar();
        }
        detalle = "";
    }
}
