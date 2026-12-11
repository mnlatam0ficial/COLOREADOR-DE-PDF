package com.mnlatam.catalogosmn;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;

/**
 * Dibuja hojas de un PDF con el lector de Android (PdfRenderer): la hoja completa para que la IA la vea,
 * o un recorte para sacar una foto que no se puede copiar tal cual del PDF (por ejemplo, de una hoja escaneada).
 */
final class PaginasPdf implements Closeable {
    private final ParcelFileDescriptor pfd;
    private final PdfRenderer lector;

    PaginasPdf(File pdf) throws IOException {
        pfd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer r;
        try {
            r = new PdfRenderer(pfd);
        } catch (IOException | RuntimeException e) {
            pfd.close();
            throw new IOException("Android no pudo abrir el PDF para verlo (¿tiene contraseña?)", e);
        }
        lector = r;
    }

    int total() {
        return lector.getPageCount();
    }

    /**
     * Dibuja la zona [x0,y0]-[x1,y1] de la hoja (en puntos, como se ve; anchoPdf/altoPdf = tamaño de la hoja
     * según el lector propio, para ajustar si Android la mide distinto) con la escala dada.
     */
    synchronized Bitmap dibujar(int hoja, float x0, float y0, float x1, float y1, float anchoPdf, float altoPdf, float escala) {
        try (PdfRenderer.Page p = lector.openPage(hoja)) {
            float sx = anchoPdf > 0 ? p.getWidth() / anchoPdf : 1f, sy = altoPdf > 0 ? p.getHeight() / altoPdf : 1f;
            float ax0 = x0 * sx, ay0 = y0 * sy, ax1 = x1 * sx, ay1 = y1 * sy;
            int w = Math.max(1, Math.round((ax1 - ax0) * escala)), h = Math.max(1, Math.round((ay1 - ay0) * escala));
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            Matrix m = new Matrix();
            m.setScale(escala, escala);
            m.postTranslate(-ax0 * escala, -ay0 * escala);
            p.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return b;
        }
    }

    /** La hoja completa en JPEG, con su lado largo de 'lado' pixeles (para que la IA la lea). */
    byte[] hojaJpeg(int hoja, int lado) throws IOException {
        float w, h;
        synchronized (this) {
            try (PdfRenderer.Page p = lector.openPage(hoja)) {
                w = p.getWidth();
                h = p.getHeight();
            }
        }
        float escala = lado / Math.max(w, h);
        Bitmap b = dibujar(hoja, 0, 0, w, h, w, h, escala);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(400 * 1024);
            if (!b.compress(Bitmap.CompressFormat.JPEG, 82, out)) throw new IOException("No se pudo preparar la hoja");
            return out.toByteArray();
        } finally {
            b.recycle();
        }
    }

    /** Recorta la foto de un artículo (zona en puntos) a buena resolución y la guarda en JPEG. */
    boolean recorte(int hoja, float x0, float y0, float x1, float y1, float anchoPdf, float altoPdf, File destino) {
        float lado = Math.max(x1 - x0, y1 - y0);
        if (lado < 8) return false;
        float escala = Math.max(1f, Math.min(4f, 1400f / lado));
        Bitmap b = null;
        try {
            b = dibujar(hoja, x0, y0, x1, y1, anchoPdf, altoPdf, escala);
            Fotos.guardarJpeg(b, destino, 90);
            return true;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return false;
        } finally {
            if (b != null) b.recycle();
        }
    }

    @Override
    public void close() throws IOException {
        try {
            lector.close();
        } finally {
            pfd.close();
        }
    }
}
