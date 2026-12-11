package com.mnlatam.catalogosmn;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Log;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * El trabajo de "Importar de un PDF", en su propio hilo (sigue aunque salgas de la pantalla):
 * copia el PDF, saca los artículos y sus fotos, le pide a la IA las hojas raras y los nombres como se
 * venden en internet, y deja todo en una revisión guardada (files/importar) hasta que tocas «Agregar».
 */
final class Importacion {
    private Importacion() {}

    static final int NADA = 0;
    static final int TRABAJANDO = 1;
    static final int LISTO = 2;
    static final int ERROR = 3;
    static final int GUARDANDO = 4;

    static volatile int estado = NADA;
    static volatile String detalle = "";
    static volatile String error = "";
    /** Lo que pasó con la IA (para el letrero): "" si todo bien. */
    static volatile String avisoIa = "";
    static volatile int busquedas;
    static volatile boolean detener;

    private static Thread hilo;
    private static Runnable oyente;
    private static ImportarPdf.Sesion sesion;

    static File carpeta(Context c) {
        return new File(c.getFilesDir(), "importar");
    }

    private static File archivoSesion(Context c) {
        return new File(carpeta(c), "sesion.json");
    }

    static File foto(Context c, ImportarPdf.Foto f) {
        return f == null || f.archivo == null ? null : new File(carpeta(c), f.archivo);
    }

    // ───────────────────────── Para la pantalla ─────────────────────────

    static synchronized void escuchar(Runnable r) {
        oyente = r;
    }

    private static void avisar() {
        Tareas.principal(() -> {
            Runnable r;
            synchronized (Importacion.class) {
                r = oyente;
            }
            if (r != null) r.run();
        });
    }

    private static void paso(String d) {
        detalle = d;
        avisar();
    }

    static synchronized boolean ocupado() {
        return hilo != null && hilo.isAlive();
    }

    /** La revisión en curso (o la que quedó guardada si la app se cerró). */
    static synchronized ImportarPdf.Sesion sesion(Context c) {
        if (sesion == null && !ocupado()) {
            File f = archivoSesion(c);
            if (f.isFile()) {
                try {
                    sesion = ImportarPdf.deJson(leer(f));
                    if (estado == NADA) estado = LISTO;
                } catch (IOException | RuntimeException e) {
                    Log.w(Tareas.TAG, "Revisión de importación dañada", e);
                    borrarTodo(carpeta(c));
                }
            }
        }
        return sesion;
    }

    /** Copia de los artículos para pintarlos (el hilo de fondo puede estar quitando los que ya agregó). */
    static synchronized List<ImportarPdf.Articulo> articulos(Context c) {
        ImportarPdf.Sesion s = sesion(c);
        return s == null ? new ArrayList<>() : new ArrayList<>(s.articulos);
    }

    /**
     * Quita un artículo de la revisión (botón Quitar) y regresa dónde estaba, o -1. Con el candado, igual que el
     * hilo de fondo: antes se cambiaba la lista sin él y podía chocar con el guardado ("ConcurrentModification").
     */
    static synchronized int quitar(Context c, ImportarPdf.Articulo a) {
        ImportarPdf.Sesion s = sesion(c);
        if (s == null) return -1;
        int i = s.articulos.indexOf(a);
        if (i >= 0) s.articulos.remove(i);
        return i;
    }

    /** Deshacer: lo regresa a su lugar. */
    static synchronized void regresar(Context c, ImportarPdf.Articulo a, int en) {
        ImportarPdf.Sesion s = sesion(c);
        if (s == null || a == null || s.articulos.contains(a)) return;
        s.articulos.add(Math.max(0, Math.min(en, s.articulos.size())), a);
    }

    static synchronized void guardar(Context c) {
        if (sesion == null) return;
        try {
            File dir = carpeta(c);
            dir.mkdirs();
            File tmp = new File(dir, "sesion.json.tmp");
            try (OutputStream o = new FileOutputStream(tmp)) {
                o.write(ImportarPdf.aJson(sesion.archivo, sesion.formato, sesion.hojas, sesion.preciosReglas, sesion.articulos)
                        .getBytes(StandardCharsets.UTF_8));
            }
            File f = archivoSesion(c);
            if (f.exists() && !f.delete()) throw new IOException("No se pudo reemplazar la revisión");
            if (!tmp.renameTo(f)) throw new IOException("No se pudo guardar la revisión");
        } catch (IOException e) {
            Log.w(Tareas.TAG, "No se pudo guardar la revisión", e);
        }
    }

    /** Borra la revisión y sus fotos (al terminar o si la descartas). */
    static synchronized void descartar(Context c) {
        if (ocupado()) detener = true;
        sesion = null;
        estado = NADA;
        detalle = "";
        error = "";
        avisoIa = "";
        borrarTodo(carpeta(c));
    }

    // ───────────────────────── Empezar ─────────────────────────

    static synchronized void empezar(Context ctx, Uri uri, String nombre) {
        if (ocupado()) return;
        Context c = ctx.getApplicationContext();
        sesion = null;
        detener = false;
        error = "";
        avisoIa = "";
        busquedas = 0;
        estado = TRABAJANDO;
        detalle = "Abriendo el PDF…";
        hilo = new Thread(() -> {
            try {
                trabajar(c, uri, nombre);
            } catch (Exception | OutOfMemoryError e) {
                Log.e(Tareas.TAG, "Importar PDF", e);
                synchronized (Importacion.class) {
                    error = e instanceof OutOfMemoryError ? "Al celular le faltó memoria con ese PDF." : Tareas.mensaje(e instanceof Exception ? (Exception) e : null);
                    estado = sesion != null && !sesion.articulos.isEmpty() ? LISTO : ERROR;
                }
            }
            avisar();
        }, "importar-pdf");
        hilo.start();
        avisar();
    }

    /** Solo el paso de la IA (cuando no había IA al importar, o se detuvo). */
    static synchronized void nombrar(Context ctx) {
        if (ocupado() || sesion == null) return;
        Context c = ctx.getApplicationContext();
        detener = false;
        avisoIa = "";
        estado = TRABAJANDO;
        detalle = "La IA está viendo tus artículos…";
        hilo = new Thread(() -> {
            try {
                nombrarTodo(c, false);
            } catch (Exception e) {
                avisoIa = "La IA no pudo: " + Tareas.mensaje(e);
            }
            estado = LISTO;
            avisar();
        }, "importar-ia");
        hilo.start();
        avisar();
    }

    private static void trabajar(Context c, Uri uri, String nombre) throws IOException {
        File dir = carpeta(c);
        borrarTodo(dir);
        if (!dir.mkdirs() && !dir.isDirectory()) throw new IOException("No hay espacio para leer el PDF");
        File pdf = new File(dir, "origen.pdf");
        try (InputStream in = c.getContentResolver().openInputStream(uri);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(pdf), 64 * 1024)) {
            if (in == null) throw new IOException("No se pudo abrir el archivo");
            Fotos.copiar(in, out);
        }
        if (pdf.length() < 32) throw new IOException("El archivo está vacío");

        Ajustes a = Ajustes.de(c);
        String prov = a.iaProveedor(), clave = a.clave(prov);
        String modelo = a.modelo(prov);
        boolean hayIa = !clave.isEmpty();
        List<ImportarPdf.Articulo> arts = new ArrayList<>();
        String formato;
        int hojas;
        PaginasPdf dibujo = null;
        try {
            dibujo = new PaginasPdf(pdf);
        } catch (IOException e) {
            Log.w(Tareas.TAG, "Sin PdfRenderer para este PDF", e);
        }
        try (PdfLector l = new PdfLector(pdf)) {
            ImportarPdf.Lectura r = ImportarPdf.leer(l, (h, t) -> {
                if (h == 1 || h == t || h % 4 == 0) paso("Leyendo la hoja " + h + " de " + t + "…");
            });
            formato = r.formato;
            hojas = r.hojas;
            arts.addAll(r.articulos);

            // Hojas que no se reconocieron: las lee la IA (o se adivina sin ella)
            boolean conIa = hayIa && dibujo != null;
            int k = 0;
            for (PdfLector.Pagina pg : r.sinLeer) {
                k++;
                List<ImportarPdf.Articulo> deHoja = null;
                if (conIa && !detener) {
                    paso("La IA está leyendo la hoja " + pg.numero + " (" + k + " de " + r.sinLeer.size() + ")…");
                    try {
                        List<Object> partes = new ArrayList<>();
                        partes.add(dibujo.hojaJpeg(pg.numero - 1, 1568));
                        String instr = ImportarPdf.instruccionesHoja(pg, ImportarPdf.lineas(pg), hojas);
                        IaNube.Texto t = IaNube.preguntar(prov, clave, modelo, instr, partes, false);
                        if (!t.modelo.equals(modelo)) {
                            modelo = t.modelo;
                            a.ponerModelo(prov, modelo);
                        }
                        deHoja = ImportarPdf.leerHoja(t.texto, pg);
                    } catch (Gemini.Falla f) {
                        avisoIa = "La IA no pudo leer " + (r.sinLeer.size() == 1 ? "la hoja" : "algunas hojas") + ": " + f.getMessage();
                        if (f.claveMala) a.iaResultado(false);
                        if (f.claveMala || f.sinSaldo || f.sinRed) conIa = false;
                    } catch (IOException | RuntimeException e) {
                        Log.w(Tareas.TAG, "Hoja " + pg.numero, e);
                    }
                }
                if (deHoja == null) {
                    List<ImportarPdf.Articulo> adiv = r.adivinados.get(pg.numero);
                    deHoja = adiv == null ? new ArrayList<>() : adiv;
                }
                arts.addAll(deHoja);
            }
            Collections.sort(arts, (x, y) -> Integer.compare(x.pagina, y.pagina));

            // Fotos: el JPEG tal cual del PDF, o los pixeles, o un recorte de la hoja
            int i = 0;
            for (ImportarPdf.Articulo art : arts) {
                i++;
                if (i == 1 || i % 4 == 0) paso("Sacando las fotos… " + i + " de " + arts.size());
                int n = 0;
                for (Iterator<ImportarPdf.Foto> it = art.fotos.iterator(); it.hasNext(); ) {
                    ImportarPdf.Foto f = it.next();
                    String nombreFoto = art.id + "_" + (n++) + ".jpg";
                    if (sacarFoto(l, dibujo, f, new File(dir, nombreFoto))) f.archivo = nombreFoto;
                    else it.remove();
                }
            }
        } finally {
            if (dibujo != null) {
                try {
                    dibujo.close();
                } catch (IOException ignorado) {
                    // ya no importa
                }
            }
        }

        ImportarPdf.marcarRepetidos(arts, nombresDelCatalogo(c));
        // Se guarda el precio que traía el PDF; los que no traían toman el de tus reglas (si alguna aplica)
        ImportarPdf.recordarPreciosPdf(arts);
        ImportarPdf.ponerPrecios(arts, a.reglasPrecio(), false);
        synchronized (Importacion.class) {
            ImportarPdf.Sesion s = new ImportarPdf.Sesion();
            s.archivo = nombre == null ? "" : nombre;
            s.formato = formato;
            s.hojas = hojas;
            s.articulos.addAll(arts);
            sesion = s;
        }
        // El PDF copiado ya no hace falta: las fotos ya salieron
        pdf.delete();
        guardar(c);
        if (!arts.isEmpty() && hayIa && !detener) nombrarTodo(c, false);
        estado = LISTO;
    }

    private static List<String> nombresDelCatalogo(Context c) {
        List<String> r = new ArrayList<>();
        for (Producto p : Db.de(c).listar(false)) r.add(p.nombre);
        return r;
    }

    private static boolean sacarFoto(PdfLector l, PaginasPdf dibujo, ImportarPdf.Foto f, File destino) {
        try {
            if (f.objeto >= 0) {
                PdfLector.Imagen im = l.imagen(f.objeto);
                byte[] j = l.jpeg(im);
                if (j != null) {
                    try (OutputStream o = new FileOutputStream(destino)) {
                        o.write(j);
                    }
                    BitmapFactory.Options op = new BitmapFactory.Options();
                    op.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(destino.getPath(), op);
                    if (op.outWidth > 0 && op.outHeight > 0) return true;
                    destino.delete();
                }
                PdfLector.Pixeles px = l.pixeles(im);
                if (px != null) {
                    Bitmap b = Bitmap.createBitmap(px.argb, px.ancho, px.alto, Bitmap.Config.ARGB_8888);
                    try {
                        Fotos.guardarJpeg(b, destino, 90);
                        return true;
                    } finally {
                        b.recycle();
                    }
                }
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            Log.w(Tareas.TAG, "Foto del PDF", e);
        }
        if (dibujo != null && f.pagina > 0 && f.x1 - f.x0 > 8 && f.y1 - f.y0 > 8) {
            return dibujo.recorte(f.pagina - 1, f.x0, f.y0, f.x1, f.y1, f.anchoHoja, f.altoHoja, destino);
        }
        return false;
    }

    // ───────────────────────── IA: la catalogadora (nombre oficial, ficha técnica y nivel) ─────────────────────────

    private static void nombrarTodo(Context c, boolean todos) throws IOException {
        Ajustes a = Ajustes.de(c);
        String prov = a.iaProveedor(), clave = a.clave(prov);
        if (clave.isEmpty()) {
            avisoIa = "Conecta tu IA en Ajustes para que catalogue tus artículos (nombre oficial, ficha técnica y nivel).";
            return;
        }
        String modelo = a.modelo(prov);
        boolean buscar = a.iaBuscar();
        List<ImportarPdf.Articulo> pend = new ArrayList<>();
        synchronized (Importacion.class) {
            if (sesion == null) return;
            for (ImportarPdf.Articulo x : sesion.articulos) if (todos || !x.nombradoIa) pend.add(x);
        }
        List<String> categorias = Db.de(c).categorias();
        List<String> existentes = nombresDelCatalogo(c);
        ReglasPrecio reglas = a.reglasPrecio();
        File dir = carpeta(c);
        int lote = Catalogador.registrosPorLote(buscar);
        for (int ini = 0; ini < pend.size() && !detener; ini += lote) {
            List<ImportarPdf.Articulo> grupo = pend.subList(ini, Math.min(pend.size(), ini + lote));
            paso((buscar ? "La IA está investigando tus artículos en internet… " : "La IA está catalogando tus artículos… ")
                    + ini + " de " + pend.size());
            List<Object> partes = new ArrayList<>();
            for (int k = 0; k < grupo.size(); k++) {
                ImportarPdf.Articulo x = grupo.get(k);
                partes.add(ImportarPdf.textoArticulo(k, x));
                byte[] f = paraIa(dir, x);
                if (f != null) partes.add(f);
            }
            try {
                Catalogador.Respuesta r = IaNube.registrar(prov, clave, modelo, grupo.size(), ImportarPdf.ORIGEN_PDF, partes, categorias, reglas, buscar);
                if (!r.modelo.equals(modelo)) {
                    modelo = r.modelo;
                    a.ponerModelo(prov, modelo);
                }
                busquedas += r.busquedas;
                synchronized (Importacion.class) {
                    ImportarPdf.aplicar(r.piezas, grupo, categorias);
                }
                for (ImportarPdf.Articulo x : grupo) {
                    if (!x.categoria.isEmpty() && !contiene(categorias, x.categoria)) categorias.add(x.categoria);
                }
                a.iaResultado(true);
            } catch (Gemini.Falla f) {
                avisoIa = "La IA no pudo catalogarlos: " + f.getMessage();
                if (f.claveMala) a.iaResultado(false);
                if (f.claveMala || f.sinSaldo || f.sinRed) break;
            }
            synchronized (Importacion.class) {
                if (sesion != null) {
                    ImportarPdf.marcarRepetidos(sesion.articulos, existentes);
                    // Con el nivel y la categoría nuevos, los precios automáticos se ponen al día
                    ImportarPdf.ponerPrecios(sesion.articulos, reglas, sesion.preciosReglas);
                }
            }
            guardar(c);
            avisar();
        }
    }

    /** "Precios: del PDF" o "de mis reglas" (en la revisión). */
    static void cambiarPrecios(Context c, boolean deReglas) {
        ReglasPrecio reglas = Ajustes.de(c).reglasPrecio();
        synchronized (Importacion.class) {
            if (sesion == null) return;
            sesion.preciosReglas = deReglas;
            if (!deReglas) ImportarPdf.preciosDelPdf(sesion.articulos);
            ImportarPdf.ponerPrecios(sesion.articulos, reglas, deReglas);
        }
        guardar(c);
        avisar();
    }

    private static boolean contiene(List<String> l, String s) {
        String b = Textos.sinAcentos(s);
        for (String x : l) if (Textos.sinAcentos(x).equals(b)) return true;
        return false;
    }

    private static byte[] paraIa(File dir, ImportarPdf.Articulo x) {
        if (x.fotos.isEmpty() || x.fotos.get(0).archivo == null) return null;
        Bitmap b = Fotos.leer(new File(dir, x.fotos.get(0).archivo), 768);
        if (b == null) return null;
        Bitmap r = Fotos.transformar(b, 768, 0, false);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(120 * 1024);
            if (!r.compress(Bitmap.CompressFormat.JPEG, 75, out)) return null;
            return out.toByteArray();
        } finally {
            if (r != b) r.recycle();
            b.recycle();
        }
    }

    // ───────────────────────── Agregar al catálogo ─────────────────────────

    interface AlTerminar {
        void listo(int agregados, Exception error);
    }

    static synchronized void agregar(Context ctx, AlTerminar fin) {
        if (ocupado() || sesion == null) return;
        Context c = ctx.getApplicationContext();
        estado = GUARDANDO;
        detalle = "Agregando a tu catálogo…";
        hilo = new Thread(() -> {
            int hechos = 0;
            Exception err = null;
            try {
                hechos = agregarTodo(c);
            } catch (Exception e) {
                err = e;
                Log.e(Tareas.TAG, "Agregar importados", e);
            }
            final int h = hechos;
            final Exception er = err;
            synchronized (Importacion.class) {
                if (er == null) {
                    sesion = null;
                    estado = NADA;
                    borrarTodo(carpeta(c));
                } else {
                    estado = LISTO;
                }
            }
            Tareas.principal(() -> fin.listo(h, er));
            avisar();
        }, "importar-guardar");
        hilo.start();
        avisar();
    }

    private static int agregarTodo(Context c) throws IOException {
        Db db = Db.de(c);
        File dir = carpeta(c);
        List<ImportarPdf.Articulo> lista;
        synchronized (Importacion.class) {
            lista = new ArrayList<>(sesion.articulos);
        }
        int total = 0;
        for (ImportarPdf.Articulo x : lista) if (x.seAgrega()) total++;
        int hechos = 0;
        for (ImportarPdf.Articulo x : lista) {
            if (!x.seAgrega()) continue;
            Producto p = new Producto();
            p.nombre = x.nombreFinal();
            p.categoria = x.categoria == null ? "" : x.categoria.trim();
            p.descripcion = x.descripcion == null ? "" : x.descripcion.trim();
            p.precio = x.precio;
            p.moneda = Textos.vacio(x.moneda) ? "MXN" : x.moneda;
            p.disponible = x.disponible;
            p.ficha = x.ficha == null ? new Ficha() : x.ficha.copia();
            p.nivel = x.nivel;
            p.precioAuto = x.precioAuto && x.precio != null;
            db.crear(p);
            for (ImportarPdf.Foto f : x.fotos) {
                if (f.archivo == null) continue;
                File arch = new File(dir, f.archivo);
                if (!arch.isFile()) continue;
                try {
                    Fotos.Nueva n = Fotos.importarArchivo(c, arch);
                    db.agregarFoto(p.id, n.archivo, n.ancho, n.alto);
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    Log.w(Tareas.TAG, "Foto importada", e);
                }
            }
            hechos++;
            // Lo ya agregado sale de la revisión: si algo falla a medias, no se repite
            synchronized (Importacion.class) {
                if (sesion != null) sesion.articulos.remove(x);
            }
            if (hechos % 8 == 0) {
                guardar(c);
                paso("Agregando a tu catálogo… " + hechos + " de " + total);
            }
        }
        return hechos;
    }

    // ───────────────────────── Archivos ─────────────────────────

    private static String leer(File f) throws IOException {
        try (InputStream in = new java.io.FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            Fotos.copiar(in, o);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static void borrarTodo(File f) {
        if (f == null || !f.exists()) return;
        File[] hijos = f.listFiles();
        if (hijos != null) for (File h : hijos) borrarTodo(h);
        f.delete();
    }
}
