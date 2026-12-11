package com.mnlatam.catalogosmn;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Íconos de línea del diseño (los mismos trazos SVG de 24×24), dibujados sin archivos de imagen. */
final class Icono extends View {
    static final int AJUSTES = 1;
    static final int BUSCAR = 2;
    static final int CAMARA = 3;
    static final int ENVIAR = 4;
    static final int ATRAS = 5;
    static final int DUPLICAR = 6;
    static final int BORRAR = 7;
    static final int MAS = 8;
    static final int ABAJO = 9;
    static final int CHISPA = 10;
    static final int FOTOS = 11;
    static final int DERECHA = 12;
    static final int GALERIA = 13;
    static final int RADIO = 14;
    static final int CHECK = 15;
    static final int CERRAR = 16;
    static final int DESCARGA = 17;
    static final int ALERTA = 18;
    /** Una hoja con la esquina doblada y renglones: "PDF". */
    static final int DOCUMENTO = 19;

    private final int tipo;
    private final float grosor;
    private final Paint pincel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path ruta = new Path();
    private final RectF caja = new RectF();
    private int color;
    private boolean activo;

    Icono(Context c, int tipo, int color, float grosor) {
        super(c);
        this.tipo = tipo;
        this.color = color;
        this.grosor = grosor;
        pincel.setStrokeCap(Paint.Cap.ROUND);
        pincel.setStrokeJoin(Paint.Join.ROUND);
    }

    void color(int c) {
        color = c;
        invalidate();
    }

    void activo(boolean a) {
        activo = a;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth() - getPaddingLeft() - getPaddingRight();
        float h = getHeight() - getPaddingTop() - getPaddingBottom();
        float lado = Math.min(w, h);
        if (lado <= 0) return;
        float s = lado / 24f;
        int guardado = c.save();
        c.translate(getPaddingLeft() + (w - lado) / 2f, getPaddingTop() + (h - lado) / 2f);
        c.scale(s, s);
        pincel.setColor(color);
        pincel.setStyle(Paint.Style.STROKE);
        pincel.setStrokeWidth(grosor);
        ruta.reset();
        switch (tipo) {
            case AJUSTES:
                linea(4, 6, 14, 6);
                linea(18, 6, 20, 6);
                linea(4, 12, 8, 12);
                linea(12, 12, 20, 12);
                linea(4, 18, 16, 18);
                ruta.addCircle(16, 6, 2, Path.Direction.CW);
                ruta.addCircle(10, 12, 2, Path.Direction.CW);
                ruta.addCircle(18, 18, 2, Path.Direction.CW);
                break;
            case BUSCAR:
                ruta.addCircle(11, 11, 7, Path.Direction.CW);
                linea(20, 20, 16.5f, 16.5f);
                break;
            case CAMARA:
                ruta.moveTo(4, 8);
                ruta.lineTo(7, 8);
                ruta.lineTo(9, 5);
                ruta.lineTo(15, 5);
                ruta.lineTo(17, 8);
                ruta.lineTo(20, 8);
                ruta.lineTo(20, 19);
                ruta.lineTo(4, 19);
                ruta.close();
                ruta.addCircle(12, 13, 3.5f, Path.Direction.CW);
                break;
            case ENVIAR:
                linea(21, 3, 10, 14);
                ruta.moveTo(21, 3);
                ruta.lineTo(14, 21);
                ruta.lineTo(10, 14);
                ruta.lineTo(3, 10);
                ruta.close();
                break;
            case ATRAS:
                ruta.moveTo(15, 5);
                ruta.lineTo(8, 12);
                ruta.lineTo(15, 19);
                break;
            case DERECHA:
                ruta.moveTo(9, 6);
                ruta.lineTo(15, 12);
                ruta.lineTo(9, 18);
                break;
            case ABAJO:
                ruta.moveTo(6, 9);
                ruta.lineTo(12, 15);
                ruta.lineTo(18, 9);
                break;
            case MAS:
                linea(12, 5, 12, 19);
                linea(5, 12, 19, 12);
                break;
            case CERRAR:
                linea(6, 6, 18, 18);
                linea(18, 6, 6, 18);
                break;
            case CHECK:
                ruta.moveTo(5, 12.5f);
                ruta.lineTo(10, 17);
                ruta.lineTo(19, 7);
                break;
            case DUPLICAR:
                caja.set(8, 8, 20, 20);
                ruta.addRoundRect(caja, 2.5f, 2.5f, Path.Direction.CW);
                ruta.moveTo(16, 8);
                ruta.lineTo(16, 6);
                ruta.quadTo(16, 4, 14, 4);
                ruta.lineTo(6, 4);
                ruta.quadTo(4, 4, 4, 6);
                ruta.lineTo(4, 14);
                ruta.quadTo(4, 16, 6, 16);
                ruta.lineTo(8, 16);
                break;
            case BORRAR:
                linea(4, 7, 20, 7);
                linea(10, 11, 10, 17);
                linea(14, 11, 14, 17);
                ruta.moveTo(6, 7);
                ruta.lineTo(7, 20);
                ruta.lineTo(17, 20);
                ruta.lineTo(18, 7);
                ruta.moveTo(9, 7);
                ruta.lineTo(9, 4);
                ruta.lineTo(15, 4);
                ruta.lineTo(15, 7);
                break;
            case FOTOS:
                caja.set(7, 7, 20, 20);
                ruta.addRoundRect(caja, 2, 2, Path.Direction.CW);
                ruta.moveTo(4, 16);
                ruta.lineTo(4, 5);
                ruta.quadTo(4, 4, 5, 4);
                ruta.lineTo(16, 4);
                break;
            case GALERIA:
                caja.set(3, 5, 21, 19);
                ruta.addRoundRect(caja, 2.5f, 2.5f, Path.Direction.CW);
                ruta.addCircle(8.5f, 9.5f, 1.5f, Path.Direction.CW);
                ruta.moveTo(4, 17);
                ruta.lineTo(9, 12);
                ruta.lineTo(13, 16);
                ruta.lineTo(16, 13);
                ruta.lineTo(20, 17);
                break;
            case CHISPA:
                ruta.moveTo(12, 3);
                ruta.lineTo(13.8f, 7.7f);
                ruta.lineTo(18.5f, 9.5f);
                ruta.lineTo(13.8f, 11.3f);
                ruta.lineTo(12, 16);
                ruta.lineTo(10.2f, 11.3f);
                ruta.lineTo(5.5f, 9.5f);
                ruta.lineTo(10.2f, 7.7f);
                ruta.close();
                ruta.moveTo(18.5f, 15.5f);
                ruta.lineTo(19.3f, 17.5f);
                ruta.lineTo(21.3f, 18.3f);
                ruta.lineTo(19.3f, 19.1f);
                ruta.lineTo(18.5f, 21.1f);
                ruta.lineTo(17.7f, 19.1f);
                ruta.lineTo(15.7f, 18.3f);
                ruta.lineTo(17.7f, 17.5f);
                ruta.close();
                break;
            case DESCARGA:
                linea(12, 4, 12, 15);
                ruta.moveTo(7, 10);
                ruta.lineTo(12, 15);
                ruta.lineTo(17, 10);
                linea(5, 20, 19, 20);
                break;
            case DOCUMENTO:
                ruta.moveTo(14, 3);
                ruta.lineTo(7.5f, 3);
                ruta.quadTo(5.5f, 3, 5.5f, 5);
                ruta.lineTo(5.5f, 19);
                ruta.quadTo(5.5f, 21, 7.5f, 21);
                ruta.lineTo(16.5f, 21);
                ruta.quadTo(18.5f, 21, 18.5f, 19);
                ruta.lineTo(18.5f, 7.5f);
                ruta.close();
                ruta.moveTo(14, 3);
                ruta.lineTo(14, 7.5f);
                ruta.lineTo(18.5f, 7.5f);
                linea(9, 12.5f, 15, 12.5f);
                linea(9, 16, 13, 16);
                break;
            case ALERTA:
                ruta.addCircle(12, 12, 9, Path.Direction.CW);
                linea(12, 7.5f, 12, 13);
                linea(12, 16.5f, 12, 16.6f);
                break;
            case RADIO:
                if (activo) {
                    pincel.setColor(Ui.ROJO);
                    pincel.setStrokeWidth(2);
                    c.drawCircle(12, 12, 10, pincel);
                    pincel.setStyle(Paint.Style.FILL);
                    c.drawCircle(12, 12, 5.5f, pincel);
                } else {
                    pincel.setColor(Ui.APAGADO);
                    pincel.setStrokeWidth(1.6f);
                    c.drawCircle(12, 12, 10, pincel);
                }
                c.restoreToCount(guardado);
                return;
            default:
                break;
        }
        c.drawPath(ruta, pincel);
        c.restoreToCount(guardado);
    }

    private void linea(float x1, float y1, float x2, float y2) {
        ruta.moveTo(x1, y1);
        ruta.lineTo(x2, y2);
    }
}
