package com.mnlatam.catalogosmn;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** "Tarjetas de producto": una imagen 1080×1350 por producto, para chats y estados de WhatsApp. */
final class Tarjetas {
    private Tarjetas() {}

    static final int ANCHO = 1080;
    static final int ALTO = 1350;

    static File crear(Context c, Producto p, Ajustes a, File carpeta, int numero) throws IOException {
        boolean rojo = "rojo".equals(a.estilo());
        int fondo = rojo ? 0xFF121212 : 0xFF0A0A0A;
        Bitmap b = Bitmap.createBitmap(ANCHO, ALTO, Bitmap.Config.ARGB_8888);
        try {
            Canvas cv = new Canvas(b);
            cv.drawColor(fondo);
            Paint pf = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

            // Foto (con esquinas redondas)
            RectF caja = new RectF(48, 48, ANCHO - 48, 48 + 800);
            pf.setColor(0xFF161616);
            cv.drawRoundRect(caja, 40, 40, pf);
            String archivo = p.primeraFoto();
            Bitmap foto = archivo == null ? null : Fotos.leer(Fotos.grande(c, archivo), 1100);
            if (foto != null) {
                try {
                    float rImg = foto.getWidth() / (float) foto.getHeight();
                    float rCaja = caja.width() / caja.height();
                    boolean cubrir = Math.max(rImg, rCaja) / Math.min(rImg, rCaja) < 1.22f;
                    int guardado = cv.save();
                    Path recorte = new Path();
                    recorte.addRoundRect(caja, 40, 40, Path.Direction.CW);
                    cv.clipPath(recorte);
                    if (cubrir) {
                        Rect src;
                        if (rImg > rCaja) {
                            int w = Math.round(foto.getHeight() * rCaja);
                            int x = (foto.getWidth() - w) / 2;
                            src = new Rect(x, 0, x + w, foto.getHeight());
                        } else {
                            int h = Math.round(foto.getWidth() / rCaja);
                            int y = (foto.getHeight() - h) / 2;
                            src = new Rect(0, y, foto.getWidth(), y + h);
                        }
                        cv.drawBitmap(foto, src, caja, pf);
                    } else {
                        float esc = Math.min(caja.width() / foto.getWidth(), caja.height() / foto.getHeight());
                        float w = foto.getWidth() * esc, h = foto.getHeight() * esc;
                        RectF dst = new RectF(caja.centerX() - w / 2, caja.centerY() - h / 2, caja.centerX() + w / 2, caja.centerY() + h / 2);
                        cv.drawBitmap(foto, null, dst, pf);
                    }
                    cv.restoreToCount(guardado);
                } finally {
                    foto.recycle();
                }
            }
            if (p.totalFotos() > 1) {
                // "+3 fotos" para que sepan que hay más fotos del producto
                String t = "+" + (p.totalFotos() - 1) + " fotos";
                Paint pi = texto(30, 500, 0xFFF2F2F2, 0);
                float w = pi.measureText(t) + 44;
                RectF pill = new RectF(caja.right - 28 - w, caja.top + 28, caja.right - 28, caja.top + 28 + 58);
                Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
                pp.setColor(0xCC0A0A0A);
                cv.drawRoundRect(pill, 29, 29, pp);
                cv.drawText(t, pill.left + 22, pill.top + 39, pi);
            }

            // Textos (líneas base calculadas para que nada se encime con el pie)
            float x = 64;
            float anchoTexto = ANCHO - 128;
            float y;
            if (!Textos.vacio(p.categoria)) {
                Paint pc = texto(28, 400, 0xFFA3A3A3, 0.16f);
                cv.drawText(recortar(p.categoria.trim().toUpperCase(Locale.ROOT), pc, anchoTexto), x, caja.bottom + 66, pc);
                y = caja.bottom + 134;
            } else {
                y = caja.bottom + 80;
            }
            Paint pn = texto(58, 500, 0xFFF2F2F2, -0.01f);
            List<String> lineas = renglones(p.nombreVisible(), pn, anchoTexto, 2);
            for (int k = 0; k < lineas.size(); k++) {
                cv.drawText(lineas.get(k), x, y, pn);
                if (k < lineas.size() - 1) y += 70;
            }
            float base = y + 112;
            float anchoPill = 0;
            if (!p.disponible) {
                Paint pa = texto(30, 500, 0xFFFF3B4E, 0.04f);
                String t = "AGOTADO";
                anchoPill = pa.measureText(t) + 48;
                RectF pill = new RectF(ANCHO - 64 - anchoPill, base - 62, ANCHO - 64, base - 4);
                Paint borde = new Paint(Paint.ANTI_ALIAS_FLAG);
                borde.setStyle(Paint.Style.STROKE);
                borde.setStrokeWidth(3);
                borde.setColor(0xFFE8001C);
                cv.drawRoundRect(pill, 29, 29, borde);
                cv.drawText(t, pill.left + 24, pill.top + 40, pa);
            }
            if (p.precio != null) {
                Paint pp = texto(96, 600, p.disponible ? 0xFFF2F2F2 : 0xFF8C8C8C, 0);
                String pr = Precios.formato(p.precio);
                cv.drawText(pr, x, base, pp);
                float w = pp.measureText(pr);
                Paint pm = texto(34, 400, 0xFFA3A3A3, 0.02f);
                cv.drawText(Textos.vacio(p.moneda) ? "MXN" : p.moneda, x + w + 18, base, pm);
                if (!p.disponible) {
                    Paint pl = new Paint(Paint.ANTI_ALIAS_FLAG);
                    pl.setColor(0xFF8C8C8C);
                    pl.setStrokeWidth(6);
                    cv.drawLine(x, base - 32, x + w, base - 32, pl);
                }
            } else {
                Paint pp = texto(56, 400, 0xFFD4D4D4, 0);
                cv.drawText(recortar("Precio a consultar", pp, anchoTexto - anchoPill - 24), x, base - 12, pp);
            }

            // Pie: nombre del negocio (primera palabra en rojo) y WhatsApp
            float pie = ALTO - 56;
            Paint linea = new Paint();
            linea.setColor(rojo ? 0xFF2A2A2A : 0xFF262626);
            cv.drawRect(64, ALTO - 112, ANCHO - 64, ALTO - 110, linea);
            String[] partes = Textos.primeraPalabra(a.negocio());
            Paint p1 = texto(30, 600, 0xFFFF3B4E, 0.2f);
            Paint p2 = texto(30, 400, 0xFFF2F2F2, 0.2f);
            String primera = partes[0].toUpperCase(Locale.ROOT);
            cv.drawText(primera, x, pie, p1);
            float x2 = x + p1.measureText(primera + " ");
            String wa = Textos.numeroBonito(a.whatsapp());
            Paint pw = texto(30, 400, 0xFFD4D4D4, 0);
            float anchoWa = wa.isEmpty() ? 0 : pw.measureText(wa) + 40;
            cv.drawText(recortar(partes[1].toUpperCase(Locale.ROOT), p2, ANCHO - 64 - x2 - anchoWa), x2, pie, p2);
            if (!wa.isEmpty()) {
                pw.setTextAlign(Paint.Align.RIGHT);
                cv.drawText(wa, ANCHO - 64, pie, pw);
            }

            // El número al principio evita choques entre productos con el mismo nombre
            String nombre = String.format(java.util.Locale.US, "%02d ", numero) + Textos.nombreArchivo(a.negocio() + " " + p.nombreVisible()) + ".jpg";
            File destino = new File(carpeta, nombre);
            Fotos.guardarJpeg(b, destino, 90);
            return destino;
        } finally {
            b.recycle();
        }
    }

    private static Paint texto(float tam, int peso, int color, float espaciado) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTextSize(tam);
        p.setTypeface(Ui.fuente(peso));
        p.setColor(color);
        p.setLetterSpacing(espaciado);
        return p;
    }

    private static String recortar(String s, Paint p, float ancho) {
        if (ancho <= 0) return "";
        if (p.measureText(s) <= ancho) return s;
        String b = s;
        while (!b.isEmpty() && p.measureText(b.trim() + "…") > ancho) b = b.substring(0, b.length() - 1);
        return b.trim() + "…";
    }

    private static List<String> renglones(String s, Paint p, float ancho, int max) {
        List<String> r = new ArrayList<>();
        StringBuilder actual = new StringBuilder();
        String[] palabras = s.trim().split("\\s+");
        int i = 0;
        while (i < palabras.length && r.size() < max) {
            String prueba = actual.length() == 0 ? palabras[i] : actual + " " + palabras[i];
            if (p.measureText(prueba) <= ancho) {
                actual.setLength(0);
                actual.append(prueba);
                i++;
            } else if (actual.length() == 0) {
                r.add(recortar(palabras[i], p, ancho));
                i++;
            } else {
                r.add(actual.toString());
                actual.setLength(0);
            }
        }
        if (actual.length() > 0 && r.size() < max) r.add(actual.toString());
        if (i < palabras.length && !r.isEmpty()) {
            int u = r.size() - 1;
            r.set(u, recortar(r.get(u) + " " + palabras[i] + "…", p, ancho));
        }
        return r;
    }
}
