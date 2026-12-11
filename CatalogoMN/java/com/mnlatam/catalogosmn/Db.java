package com.mnlatam.catalogosmn;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Base de datos del catálogo (SQLite): productos y sus fotos. */
final class Db extends SQLiteOpenHelper {
    private static Db unica;

    static synchronized Db de(Context c) {
        if (unica == null) unica = new Db(c.getApplicationContext());
        return unica;
    }

    private Db(Context c) {
        super(c, "catalogo.db", null, 2);
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE productos ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "nombre TEXT NOT NULL DEFAULT '',"
                + "categoria TEXT NOT NULL DEFAULT '',"
                + "precio REAL,"
                + "moneda TEXT NOT NULL DEFAULT 'MXN',"
                + "descripcion TEXT NOT NULL DEFAULT '',"
                + "disponible INTEGER NOT NULL DEFAULT 1,"
                + "pendiente INTEGER NOT NULL DEFAULT 0,"
                + "sugerido INTEGER NOT NULL DEFAULT 0,"
                + "creado INTEGER NOT NULL DEFAULT 0,"
                + "actualizado INTEGER NOT NULL DEFAULT 0,"
                + "ficha TEXT NOT NULL DEFAULT '',"
                + "nivel INTEGER NOT NULL DEFAULT 0,"
                + "precio_auto INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE fotos ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "producto INTEGER NOT NULL,"
                + "archivo TEXT NOT NULL,"
                + "orden INTEGER NOT NULL DEFAULT 0,"
                + "ancho INTEGER NOT NULL DEFAULT 0,"
                + "alto INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX fotos_producto ON fotos(producto, orden)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int antes, int ahora) {
        if (antes < 2) {
            // 1.3: ficha técnica, nivel y precio automático (los productos que ya tenías quedan con precio a mano)
            db.execSQL("ALTER TABLE productos ADD COLUMN ficha TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE productos ADD COLUMN nivel INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE productos ADD COLUMN precio_auto INTEGER NOT NULL DEFAULT 0");
        }
    }

    private static final String COLUMNAS = "p.id, p.nombre, p.categoria, p.precio, p.moneda, p.descripcion, p.disponible, "
            + "p.pendiente, p.sugerido, p.creado, p.actualizado, "
            + "(SELECT COUNT(*) FROM fotos f WHERE f.producto = p.id), "
            + "(SELECT f.archivo FROM fotos f WHERE f.producto = p.id ORDER BY f.orden, f.id LIMIT 1), "
            + "p.ficha, p.nivel, p.precio_auto";

    private static Producto leer(Cursor c) {
        Producto p = new Producto();
        p.id = c.getLong(0);
        p.nombre = c.getString(1);
        p.categoria = c.getString(2);
        p.precio = c.isNull(3) ? null : c.getDouble(3);
        p.moneda = c.getString(4);
        p.descripcion = c.getString(5);
        p.disponible = c.getInt(6) != 0;
        p.pendiente = c.getInt(7) != 0;
        p.sugerido = c.getLong(8);
        p.creado = c.getLong(9);
        p.actualizado = c.getLong(10);
        p.numFotos = c.getInt(11);
        p.portada = c.isNull(12) ? null : c.getString(12);
        p.ficha = Ficha.de(c.isNull(13) ? "" : c.getString(13));
        p.nivel = c.getInt(14);
        p.precioAuto = c.getInt(15) != 0;
        if (p.nombre == null) p.nombre = "";
        if (p.categoria == null) p.categoria = "";
        if (p.descripcion == null) p.descripcion = "";
        if (p.moneda == null || p.moneda.isEmpty()) p.moneda = "MXN";
        return p;
    }

    /** Productos guardados (pendientes=false) o los que esperan revisión (pendientes=true), recientes primero. */
    List<Producto> listar(boolean pendientes) {
        List<Producto> r = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLUMNAS + " FROM productos p WHERE p.pendiente = ? "
                + (pendientes ? "ORDER BY p.creado, p.id" : "ORDER BY p.creado DESC, p.id DESC"), new String[]{pendientes ? "1" : "0"})) {
            while (c.moveToNext()) r.add(leer(c));
        }
        return r;
    }

    Producto obtener(long id) {
        Producto p = null;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLUMNAS + " FROM productos p WHERE p.id = ?",
                new String[]{String.valueOf(id)})) {
            if (c.moveToFirst()) p = leer(c);
        }
        if (p != null) p.fotos.addAll(fotos(id));
        return p;
    }

    /** Con todas sus fotos (para Mandar, el respaldo y la IA). */
    List<Producto> listarConFotos(boolean pendientes) {
        List<Producto> r = listar(pendientes);
        Map<Long, List<Producto.Foto>> todas = todasLasFotos();
        for (Producto p : r) {
            List<Producto.Foto> f = todas.get(p.id);
            if (f != null) p.fotos.addAll(f);
        }
        return r;
    }

    int contar(boolean pendientes) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM productos WHERE pendiente = ?",
                new String[]{pendientes ? "1" : "0"})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    List<String> categorias() {
        List<String> r = new ArrayList<>();
        Set<String> vistas = new LinkedHashSet<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT categoria, COUNT(*) n FROM productos WHERE pendiente = 0 AND TRIM(categoria) <> '' GROUP BY categoria ORDER BY n DESC, categoria", null)) {
            while (c.moveToNext()) {
                String cat = c.getString(0).trim();
                if (vistas.add(Textos.sinAcentos(cat))) r.add(cat);
            }
        }
        return r;
    }

    private static ContentValues valores(Producto p) {
        ContentValues v = new ContentValues();
        v.put("nombre", Textos.limpio(p.nombre));
        v.put("categoria", Textos.limpio(p.categoria));
        if (p.precio == null) v.putNull("precio");
        else v.put("precio", p.precio);
        v.put("moneda", Textos.vacio(p.moneda) ? "MXN" : p.moneda.trim());
        v.put("descripcion", Textos.limpio(p.descripcion));
        v.put("disponible", p.disponible ? 1 : 0);
        v.put("pendiente", p.pendiente ? 1 : 0);
        v.put("sugerido", p.sugerido);
        v.put("ficha", p.ficha == null ? "" : p.ficha.aJson());
        v.put("nivel", ReglasPrecio.nivelValido(p.nivel) ? p.nivel : 0);
        v.put("precio_auto", p.precioAuto && p.precio != null ? 1 : 0);
        return v;
    }

    long crear(Producto p) {
        ContentValues v = valores(p);
        long ahora = System.currentTimeMillis();
        v.put("creado", p.creado > 0 ? p.creado : ahora);
        v.put("actualizado", ahora);
        p.id = getWritableDatabase().insertOrThrow("productos", null, v);
        return p.id;
    }

    void guardar(Producto p) {
        ContentValues v = valores(p);
        v.put("actualizado", System.currentTimeMillis());
        getWritableDatabase().update("productos", v, "id = ?", new String[]{String.valueOf(p.id)});
    }

    /** Borra el producto y sus renglones de fotos; regresa los archivos para que quien llama los borre. */
    List<String> borrar(long id) {
        List<String> archivos = new ArrayList<>();
        for (Producto.Foto f : fotos(id)) archivos.add(f.archivo);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("fotos", "producto = ?", new String[]{String.valueOf(id)});
            db.delete("productos", "id = ?", new String[]{String.valueOf(id)});
            db.execSQL("UPDATE productos SET sugerido = 0 WHERE sugerido = ?", new Object[]{id});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return archivos;
    }

    // ───────────────────────── Precios automáticos ─────────────────────────

    /**
     * Pone al día con tus reglas los precios automáticos de todo el catálogo (guardados y pendientes). Con
     * todos=true, además pasa a automático todo producto al que le aplique alguna regla. Regresa cuántos cambiaron.
     */
    int aplicarReglas(ReglasPrecio r, boolean todos) {
        int n = 0;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            List<Producto> lista = listar(false);
            lista.addAll(listar(true));
            for (Producto p : lista) {
                boolean antes = p.precioAuto;
                if (todos && r.precio(p.categoria, p.nivel) != null) p.precioAuto = true;
                boolean cambio = r.aplicar(p);
                if (cambio || antes != p.precioAuto) {
                    guardar(p);
                    n++;
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return n;
    }

    // ───────────────────────── Fotos ─────────────────────────

    private static Producto.Foto leerFoto(Cursor c) {
        Producto.Foto f = new Producto.Foto();
        f.id = c.getLong(0);
        f.producto = c.getLong(1);
        f.archivo = c.getString(2);
        f.orden = c.getInt(3);
        f.ancho = c.getInt(4);
        f.alto = c.getInt(5);
        return f;
    }

    List<Producto.Foto> fotos(long producto) {
        List<Producto.Foto> r = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, producto, archivo, orden, ancho, alto FROM fotos WHERE producto = ? ORDER BY orden, id",
                new String[]{String.valueOf(producto)})) {
            while (c.moveToNext()) r.add(leerFoto(c));
        }
        return r;
    }

    Map<Long, List<Producto.Foto>> todasLasFotos() {
        Map<Long, List<Producto.Foto>> r = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, producto, archivo, orden, ancho, alto FROM fotos ORDER BY producto, orden, id", null)) {
            while (c.moveToNext()) {
                Producto.Foto f = leerFoto(c);
                List<Producto.Foto> l = r.get(f.producto);
                if (l == null) {
                    l = new ArrayList<>();
                    r.put(f.producto, l);
                }
                l.add(f);
            }
        }
        return r;
    }

    /** Todos los archivos de foto que usa la base (para limpiar los que sobran). */
    Set<String> archivosEnUso() {
        Set<String> r = new LinkedHashSet<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT archivo FROM fotos", null)) {
            while (c.moveToNext()) r.add(c.getString(0));
        }
        return r;
    }

    long agregarFoto(long producto, String archivo, int ancho, int alto) {
        SQLiteDatabase db = getWritableDatabase();
        int orden = 0;
        try (Cursor c = db.rawQuery("SELECT COALESCE(MAX(orden), -1) + 1 FROM fotos WHERE producto = ?", new String[]{String.valueOf(producto)})) {
            if (c.moveToFirst()) orden = c.getInt(0);
        }
        ContentValues v = new ContentValues();
        v.put("producto", producto);
        v.put("archivo", archivo);
        v.put("orden", orden);
        v.put("ancho", ancho);
        v.put("alto", alto);
        long id = db.insertOrThrow("fotos", null, v);
        tocar(producto);
        return id;
    }

    void borrarFoto(long fotoId) {
        getWritableDatabase().delete("fotos", "id = ?", new String[]{String.valueOf(fotoId)});
    }

    /** Pasa las fotos de un producto a otro (quedan al final). */
    void moverFotos(long de, long a) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            int base = 0;
            try (Cursor c = db.rawQuery("SELECT COALESCE(MAX(orden), -1) + 1 FROM fotos WHERE producto = ?", new String[]{String.valueOf(a)})) {
                if (c.moveToFirst()) base = c.getInt(0);
            }
            db.execSQL("UPDATE fotos SET producto = ?, orden = orden + ? WHERE producto = ?", new Object[]{a, base, de});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        tocar(a);
    }

    /** Guarda el orden nuevo de las fotos (la primera es la portada). */
    void ordenarFotos(List<Producto.Foto> fotos) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (int i = 0; i < fotos.size(); i++) {
                Producto.Foto f = fotos.get(i);
                f.orden = i;
                db.execSQL("UPDATE fotos SET orden = ? WHERE id = ?", new Object[]{i, f.id});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void tocar(long producto) {
        getWritableDatabase().execSQL("UPDATE productos SET actualizado = ? WHERE id = ?",
                new Object[]{System.currentTimeMillis(), producto});
    }

    /** Restaurar: cambia TODO el catálogo por el del respaldo, en una sola transacción. */
    void reemplazarTodo(List<Producto> nuevos) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("fotos", null, null);
            db.delete("productos", null, null);
            long ahora = System.currentTimeMillis();
            for (Producto p : nuevos) {
                ContentValues v = valores(p);
                v.put("creado", p.creado > 0 ? p.creado : ahora);
                v.put("actualizado", ahora);
                v.put("sugerido", 0);
                long id = db.insertOrThrow("productos", null, v);
                int orden = 0;
                for (Producto.Foto f : p.fotos) {
                    ContentValues fv = new ContentValues();
                    fv.put("producto", id);
                    fv.put("archivo", f.archivo);
                    fv.put("orden", orden++);
                    fv.put("ancho", f.ancho);
                    fv.put("alto", f.alto);
                    db.insertOrThrow("fotos", null, fv);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
