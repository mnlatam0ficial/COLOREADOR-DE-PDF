package com.mnlatam.catalogosmn;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.ExifInterface;
import android.net.Uri;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Set;
import java.util.UUID;

/**
 * Las fotos de los productos. Cada foto se guarda en tres tamaños:
 *  fotos/       1600 px (la buena, para tarjetas y respaldo)
 *  medianas/    1000 px (para el PDF; se hace la primera vez que se necesita)
 *  miniaturas/  400 px  (para la lista y las fotos chiquitas del PDF)
 */
final class Fotos {
    private Fotos() {}

    static final int LADO = 1600;
    static final int LADO_MEDIANA = 1000;
    static final int LADO_MINI = 400;

    static final class Nueva {
        final String archivo;
        final int ancho;
        final int alto;

        Nueva(String archivo, int ancho, int alto) {
            this.archivo = archivo;
            this.ancho = ancho;
            this.alto = alto;
        }
    }

    private static File carpeta(Context c, String nombre) {
        File d = new File(c.getFilesDir(), nombre);
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    static File grande(Context c, String archivo) {
        return new File(carpeta(c, "fotos"), archivo);
    }

    static File mini(Context c, String archivo) {
        return new File(carpeta(c, "miniaturas"), archivo);
    }

    static File mediana(Context c, String archivo) {
        return new File(carpeta(c, "medianas"), archivo);
    }

    static File logo(Context c) {
        return new File(c.getFilesDir(), "logo.jpg");
    }

    static String nombreNuevo() {
        return UUID.randomUUID().toString().replace("-", "") + ".jpg";
    }

    // ───────────────────────── Importar ─────────────────────────

    /** Foto de la galería, de la cámara (file://) o compartida desde otra app. */
    static Nueva importar(Context c, Uri uri) throws IOException {
        File tmp = new File(c.getCacheDir(), "importar_" + System.nanoTime() + ".tmp");
        try {
            try (InputStream in = c.getContentResolver().openInputStream(uri);
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp), 64 * 1024)) {
                if (in == null) throw new IOException("No se pudo abrir la foto");
                copiar(in, out);
            }
            return importarArchivo(c, tmp);
        } finally {
            tmp.delete();
        }
    }

    static Nueva importarBytes(Context c, byte[] datos) throws IOException {
        File tmp = new File(c.getCacheDir(), "importar_" + System.nanoTime() + ".tmp");
        try {
            try (OutputStream out = new FileOutputStream(tmp)) {
                out.write(datos);
            }
            return importarArchivo(c, tmp);
        } finally {
            tmp.delete();
        }
    }

    /** Endereza (EXIF), reduce a 1600 px, quita la transparencia y guarda foto + miniatura. */
    static Nueva importarArchivo(Context c, File origen) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(origen.getPath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) throw new IOException("Ese archivo no es una foto que Android pueda abrir");

        int grados = 0;
        boolean espejo = false;
        try (InputStream in = new FileInputStream(origen)) {
            ExifInterface exif = new ExifInterface(in);
            switch (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: espejo = true; break;
                case ExifInterface.ORIENTATION_ROTATE_180: grados = 180; break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: grados = 180; espejo = true; break;
                case ExifInterface.ORIENTATION_TRANSPOSE: grados = 90; espejo = true; break;
                case ExifInterface.ORIENTATION_ROTATE_90: grados = 90; break;
                case ExifInterface.ORIENTATION_TRANSVERSE: grados = 270; espejo = true; break;
                case ExifInterface.ORIENTATION_ROTATE_270: grados = 270; break;
                default: break;
            }
        } catch (Exception sinExif) {
            // PNG, WebP o fotos sin datos EXIF: se quedan como vienen
        }

        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = muestra(o.outWidth, o.outHeight, LADO);
        o2.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap leida = BitmapFactory.decodeFile(origen.getPath(), o2);
        if (leida == null) throw new IOException("No se pudo leer la foto");
        Bitmap derecha = transformar(leida, LADO, grados, espejo);
        if (derecha != leida) leida.recycle();
        Bitmap lista = sinTransparencia(derecha);
        if (lista != derecha) derecha.recycle();

        String nombre = nombreNuevo();
        File destino = grande(c, nombre);
        try {
            guardarJpeg(lista, destino, 86);
            Bitmap chica = transformar(lista, LADO_MINI, 0, false);
            try {
                guardarJpeg(chica, mini(c, nombre), 80);
            } finally {
                if (chica != lista) chica.recycle();
            }
            return new Nueva(nombre, lista.getWidth(), lista.getHeight());
        } catch (IOException e) {
            borrar(c, nombre);
            throw e;
        } finally {
            lista.recycle();
        }
    }

    /**
     * Para respaldos de esta misma app: el JPEG ya viene listo, se copia tal cual (sin perder calidad)
     * y solo se hace la miniatura.
     */
    static Nueva adoptarJpeg(Context c, File jpeg) throws IOException {
        int[] info;
        try {
            info = PdfWriter.infoJpeg(jpeg);
        } catch (IOException e) {
            return importarArchivo(c, jpeg);
        }
        if (Math.max(info[0], info[1]) > LADO + 200 || info[2] != 3) return importarArchivo(c, jpeg);
        String nombre = nombreNuevo();
        File destino = grande(c, nombre);
        try {
            try (InputStream in = new FileInputStream(jpeg); OutputStream out = new BufferedOutputStream(new FileOutputStream(destino), 64 * 1024)) {
                copiar(in, out);
            }
            Bitmap chica = leer(destino, LADO_MINI);
            if (chica == null) throw new IOException("Foto dañada en el respaldo");
            try {
                Bitmap ajustada = transformar(chica, LADO_MINI, 0, false);
                guardarJpeg(ajustada, mini(c, nombre), 80);
                if (ajustada != chica) ajustada.recycle();
            } finally {
                chica.recycle();
            }
            return new Nueva(nombre, info[0], info[1]);
        } catch (IOException e) {
            borrar(c, nombre);
            throw e;
        }
    }

    /** Copia los archivos de una foto con otro nombre (para "Duplicar"). */
    static String duplicar(Context c, String archivo) throws IOException {
        String nuevo = nombreNuevo();
        try (InputStream in = new FileInputStream(grande(c, archivo)); OutputStream out = new FileOutputStream(grande(c, nuevo))) {
            copiar(in, out);
        }
        File m = mini(c, archivo);
        if (m.isFile()) {
            try (InputStream in = new FileInputStream(m); OutputStream out = new FileOutputStream(mini(c, nuevo))) {
                copiar(in, out);
            }
        }
        return nuevo;
    }

    static void borrar(Context c, String archivo) {
        if (archivo == null || archivo.isEmpty()) return;
        grande(c, archivo).delete();
        mini(c, archivo).delete();
        mediana(c, archivo).delete();
    }

    /** Borra fotos que ya no usa ningún producto (después de restaurar o si algo quedó a medias). */
    static int limpiarSobrantes(Context c, Set<String> enUso) {
        int n = 0;
        for (String dir : new String[]{"fotos", "miniaturas", "medianas"}) {
            File[] archivos = carpeta(c, dir).listFiles();
            if (archivos == null) continue;
            for (File f : archivos) {
                if (f.isFile() && !enUso.contains(f.getName()) && f.delete() && dir.equals("fotos")) n++;
            }
        }
        return n;
    }

    // ───────────────────────── Tamaños ─────────────────────────

    /** Foto para el PDF (1000 px). Si la original ya es chica, se usa la misma. */
    static File paraPdf(Context c, String archivo) throws IOException {
        File g = grande(c, archivo);
        if (!g.isFile()) return null;
        int[] info = PdfWriter.infoJpeg(g);
        if (Math.max(info[0], info[1]) <= LADO_MEDIANA + 150) return g;
        File m = mediana(c, archivo);
        if (m.isFile() && m.length() > 0) return m;
        Bitmap b = leer(g, LADO_MEDIANA);
        if (b == null) return g;
        try {
            Bitmap r = transformar(b, LADO_MEDIANA, 0, false);
            guardarJpeg(r, m, 82);
            if (r != b) r.recycle();
        } finally {
            b.recycle();
        }
        return m;
    }

    /** Miniatura (la crea si falta). */
    static File paraMini(Context c, String archivo) throws IOException {
        File m = mini(c, archivo);
        if (m.isFile() && m.length() > 0) return m;
        File g = grande(c, archivo);
        if (!g.isFile()) return null;
        Bitmap b = leer(g, LADO_MINI);
        if (b == null) return null;
        try {
            Bitmap r = transformar(b, LADO_MINI, 0, false);
            guardarJpeg(r, m, 80);
            if (r != b) r.recycle();
        } finally {
            b.recycle();
        }
        return m;
    }

    /** JPEG chico (768 px) para mandarle a la IA: rápido y ligero. */
    static byte[] paraIA(Context c, String archivo) throws IOException {
        Bitmap b = leer(grande(c, archivo), 768);
        if (b == null) throw new IOException("No se pudo leer la foto");
        Bitmap r = transformar(b, 768, 0, false);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(120 * 1024);
            if (!r.compress(Bitmap.CompressFormat.JPEG, 75, out)) throw new IOException("No se pudo preparar la foto");
            return out.toByteArray();
        } finally {
            if (r != b) r.recycle();
            b.recycle();
        }
    }

    // ───────────────────────── Mostrar en pantalla ─────────────────────────

    private static LruCache<String, Bitmap> cache;

    private static synchronized LruCache<String, Bitmap> cache() {
        if (cache == null) {
            int kb = (int) Math.min(Integer.MAX_VALUE, Runtime.getRuntime().maxMemory() / 1024 / 6);
            cache = new LruCache<String, Bitmap>(kb) {
                @Override
                protected int sizeOf(String clave, Bitmap b) {
                    return Math.max(1, b.getByteCount() / 1024);
                }
            };
        }
        return cache;
    }

    /** Pone la foto en el ImageView sin trabar la pantalla (se lee en otro hilo y se guarda en memoria). */
    static void mostrar(Context ctx, ImageView v, String archivo, boolean grandeSiNo) {
        if (archivo == null || archivo.isEmpty()) {
            v.setTag(null);
            v.setImageDrawable(null);
            return;
        }
        final Context c = ctx.getApplicationContext();
        final String clave = archivo + (grandeSiNo ? "#g" : "#m");
        v.setTag(clave);
        Bitmap ya = cache().get(clave);
        if (ya != null) {
            v.setImageBitmap(ya);
            return;
        }
        v.setImageDrawable(null);
        Tareas.foto(() -> {
            Bitmap b = null;
            try {
                if (grandeSiNo) {
                    b = leer(grande(c, archivo), 1280);
                } else {
                    File m = paraMini(c, archivo);
                    if (m != null) b = leer(m, LADO_MINI);
                }
            } catch (Throwable t) {
                Log.w(Tareas.TAG, "No se pudo mostrar " + archivo, t);
            }
            final Bitmap lista = b;
            if (lista != null) cache().put(clave, lista);
            Tareas.principal(() -> {
                if (lista != null && clave.equals(v.getTag())) v.setImageBitmap(lista);
            });
        });
    }

    static Bitmap leer(File f, int ladoMax) {
        if (f == null || !f.isFile()) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = muestra(o.outWidth, o.outHeight, ladoMax);
        return BitmapFactory.decodeFile(f.getPath(), o2);
    }

    // ───────────────────────── Utilidades ─────────────────────────

    /** La mayor potencia de 2 que deja la foto todavía con al menos ladoMax píxeles. */
    static int muestra(int ancho, int alto, int ladoMax) {
        int lado = Math.max(ancho, alto);
        int m = 1;
        while (lado / (m * 2) >= ladoMax) m *= 2;
        return m;
    }

    /** Reduce a ladoMax, gira y voltea. Regresa la misma foto si no hay nada que hacer. */
    static Bitmap transformar(Bitmap b, int ladoMax, int grados, boolean espejo) {
        int w = b.getWidth(), h = b.getHeight();
        float escala = Math.min(1f, ladoMax / (float) Math.max(w, h));
        if (escala >= 0.999f && grados == 0 && !espejo) return b;
        Matrix m = new Matrix();
        m.setRotate(grados);
        if (espejo) m.postScale(-1, 1);
        m.postScale(escala, escala);
        return Bitmap.createBitmap(b, 0, 0, w, h, m, true);
    }

    /** Las fotos con fondo transparente (PNG) quedan sobre blanco, como foto de producto. */
    static Bitmap sinTransparencia(Bitmap b) {
        if (!b.hasAlpha()) return b;
        Bitmap r = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(r);
        cv.drawColor(Color.WHITE);
        cv.drawBitmap(b, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
        return r;
    }

    static void guardarJpeg(Bitmap b, File destino, int calidad) throws IOException {
        File tmp = new File(destino.getPath() + ".tmp");
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp), 64 * 1024)) {
            if (!b.compress(Bitmap.CompressFormat.JPEG, calidad, out)) throw new IOException("No se pudo guardar la foto");
        }
        if (destino.exists() && !destino.delete()) {
            tmp.delete();
            throw new IOException("No se pudo reemplazar la foto");
        }
        if (!tmp.renameTo(destino)) {
            tmp.delete();
            throw new IOException("No se pudo guardar la foto (¿falta espacio?)");
        }
    }

    static void copiar(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.flush();
    }
}
