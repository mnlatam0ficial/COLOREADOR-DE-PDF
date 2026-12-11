package com.mnlatam.catalogosmn;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Colores, letras y piezas de pantalla del diseño (negro profundo, letra delgada, rojo sobrio). */
final class Ui {
    static final int FONDO = 0xFF0A0A0A;
    static final int SUPERFICIE = 0xFF141414;
    static final int SUPERFICIE2 = 0xFF1B1B1B;
    static final int SUPERFICIE3 = 0xFF1F1F1F;
    static final int CAMPO = 0xFF0F0F0F;
    static final int FOTO = 0xFF161616;
    static final int BORDE = 0xFF262626;
    static final int BORDE2 = 0xFF2E2E2E;
    static final int BORDE3 = 0xFF3A3A3A;
    static final int DIVISOR = 0xFF1C1C1C;
    static final int TEXTO = 0xFFF2F2F2;
    static final int TEXTO2 = 0xFFD4D4D4;
    static final int GRIS = 0xFFA3A3A3;
    static final int GRIS2 = 0xFF8C8C8C;
    static final int APAGADO = 0xFF6B6B6B;
    static final int ROJO = 0xFFE8001C;
    static final int ROJO_TEXTO = 0xFFFF3B4E;
    static final int VERDE = 0xFF34C759;
    static final int BLANCO = 0xFFFFFFFF;

    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    /** Diálogos oscuros del sistema (combinan con la app). */
    static final int TEMA_DIALOGO = android.R.style.Theme_Material_Dialog_Alert;

    private static final Typeface[] FUENTES = new Typeface[10];

    final Context c;
    private final float d;

    Ui(Context c) {
        this.c = c;
        this.d = c.getResources().getDisplayMetrics().density;
    }

    int dp(float v) {
        return Math.round(v * d);
    }

    /** Sans-serif con grosor exacto (300 delgada, 400 normal, 500 media, 600 seminegrita). */
    static Typeface fuente(int peso) {
        int i = Math.max(1, Math.min(9, peso / 100));
        Typeface t = FUENTES[i];
        if (t == null) {
            t = Typeface.create(Typeface.SANS_SERIF, i * 100, false);
            FUENTES[i] = t;
        }
        return t;
    }

    // ───────────────────────── Fondos ─────────────────────────

    GradientDrawable forma(int color, float radioDp, int borde, float bordeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(dp(radioDp));
        if (bordeDp > 0) g.setStroke(Math.max(1, dp(bordeDp)), borde);
        return g;
    }

    GradientDrawable circulo(int color, int borde, float bordeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        if (bordeDp > 0) g.setStroke(Math.max(1, dp(bordeDp)), borde);
        return g;
    }

    /** Agrega el efecto de toque (onda) sobre un fondo. */
    Drawable toque(Drawable contenido, float radioDp, boolean claro) {
        GradientDrawable mascara = forma(0xFFFFFFFF, radioDp, 0, 0);
        return new RippleDrawable(ColorStateList.valueOf(claro ? 0x33000000 : 0x26FFFFFF), contenido, mascara);
    }

    // ───────────────────────── Texto ─────────────────────────

    TextView texto(CharSequence s, float sp, int peso, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(fuente(peso));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    TextView unaLinea(CharSequence s, float sp, int peso, int color) {
        TextView t = texto(s, sp, peso, color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** Título de sección en mayúsculas con letras separadas ("ESTILO DEL PDF"). */
    TextView seccion(String s) {
        TextView t = texto(s, 12, 500, GRIS);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(2), 0, 0, dp(10));
        return t;
    }

    static void tachar(TextView t, boolean si) {
        int f = t.getPaintFlags();
        t.setPaintFlags(si ? (f | Paint.STRIKE_THRU_TEXT_FLAG) : (f & ~Paint.STRIKE_THRU_TEXT_FLAG));
    }

    // ───────────────────────── Contenedores ─────────────────────────

    LinearLayout fila() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout columna() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams lp(int w, int h, float peso) {
        return new LinearLayout.LayoutParams(w, h, peso);
    }

    LinearLayout.LayoutParams lpDp(float wDp, float hDp) {
        return new LinearLayout.LayoutParams(wDp < 0 ? (int) wDp : dp(wDp), hDp < 0 ? (int) hDp : dp(hDp));
    }

    static <T extends ViewGroup.MarginLayoutParams> T margen(T p, int izq, int arriba, int der, int abajo) {
        p.setMargins(izq, arriba, der, abajo);
        return p;
    }

    View espacio(float dp) {
        View v = new View(c);
        v.setLayoutParams(lp(MATCH, this.dp(dp)));
        return v;
    }

    View relleno() {
        View v = new View(c);
        v.setLayoutParams(lp(0, 0, 1));
        return v;
    }

    View divisor(int color) {
        View v = new View(c);
        v.setBackgroundColor(color);
        v.setLayoutParams(lp(MATCH, Math.max(1, dp(1))));
        return v;
    }

    /** Tarjeta: fondo #141414, borde #262626, esquinas redondas. */
    LinearLayout tarjeta(float radioDp) {
        LinearLayout l = columna();
        l.setBackground(forma(SUPERFICIE, radioDp, BORDE, 1));
        return l;
    }

    // ───────────────────────── Botones ─────────────────────────

    static final class Boton {
        final LinearLayout vista;
        final TextView texto;
        final Icono icono;

        Boton(LinearLayout vista, TextView texto, Icono icono) {
            this.vista = vista;
            this.texto = texto;
            this.icono = icono;
        }

        void activo(boolean si) {
            vista.setEnabled(si);
            vista.setAlpha(si ? 1f : 0.45f);
        }
    }

    /** Botón rojo grande de abajo ("Mandar catálogo"). */
    Boton botonRojo(String s, int icono) {
        LinearLayout l = fila();
        l.setGravity(Gravity.CENTER);
        l.setBackground(toque(forma(ROJO, 18, 0, 0), 18, false));
        l.setMinimumHeight(dp(56));
        l.setPadding(dp(16), 0, dp(16), 0);
        Icono ic = null;
        if (icono != 0) {
            ic = new Icono(c, icono, BLANCO, 1.8f);
            l.addView(ic, margen(lpDp(20, 20), 0, 0, dp(10), 0));
        }
        TextView t = unaLinea(s, 16, 600, BLANCO);
        l.addView(t, lp(WRAP, WRAP));
        l.setClickable(true);
        return new Boton(l, t, ic);
    }

    /** Botón claro (#F2F2F2 con letra negra), como "Sí, agregarla a sus fotos". */
    Boton botonClaro(String s, float altoDp) {
        LinearLayout l = fila();
        l.setGravity(Gravity.CENTER);
        l.setBackground(toque(forma(TEXTO, 12, 0, 0), 12, true));
        l.setMinimumHeight(dp(altoDp));
        l.setPadding(dp(14), 0, dp(14), 0);
        TextView t = unaLinea(s, 13, 500, FONDO);
        l.addView(t, lp(WRAP, WRAP));
        l.setClickable(true);
        return new Boton(l, t, null);
    }

    /** Botón con borde y fondo transparente, como "Es otro". */
    Boton botonBorde(String s, float altoDp, int icono) {
        LinearLayout l = fila();
        l.setGravity(Gravity.CENTER);
        l.setBackground(toque(forma(0x00000000, 12, BORDE2, 1), 12, false));
        l.setMinimumHeight(dp(altoDp));
        l.setPadding(dp(14), 0, dp(14), 0);
        Icono ic = null;
        if (icono != 0) {
            ic = new Icono(c, icono, TEXTO2, 1.6f);
            l.addView(ic, margen(lpDp(18, 18), 0, 0, dp(8), 0));
        }
        TextView t = unaLinea(s, 13, 400, TEXTO2);
        l.addView(t, lp(WRAP, WRAP));
        l.setClickable(true);
        return new Boton(l, t, ic);
    }

    /** Botón de texto sin fondo ("Solo guardar en Descargas"). */
    TextView botonTexto(String s, int color) {
        TextView t = texto(s, 14, 500, color);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(44));
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setBackground(toque(forma(0x00000000, 12, 0, 0), 12, false));
        t.setClickable(true);
        return t;
    }

    /** Botón redondo con ícono (atrás, ajustes, borrar…). */
    FrameLayout botonIcono(int icono, boolean conBorde, String descripcion) {
        FrameLayout f = new FrameLayout(c);
        GradientDrawable g = circulo(0x00000000, BORDE, conBorde ? 1 : 0);
        f.setBackground(toque(g, 22, false));
        Icono ic = new Icono(c, icono, TEXTO2, 1.6f);
        f.addView(ic, new FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER));
        f.setContentDescription(descripcion);
        f.setClickable(true);
        f.setLayoutParams(lpDp(44, 44));
        return f;
    }

    /** Cuadro de cámara de la barra de abajo (#1B1B1B con borde). */
    FrameLayout botonCamara() {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(toque(forma(SUPERFICIE2, 18, BORDE2, 1), 18, false));
        f.addView(new Icono(c, Icono.CAMARA, TEXTO, 1.6f), new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER));
        f.setContentDescription("Agregar con fotos");
        f.setClickable(true);
        return f;
    }

    /** Barra fija de abajo con línea arriba. */
    LinearLayout barraAbajo() {
        LinearLayout l = fila();
        l.setBackgroundColor(FONDO);
        l.setPadding(dp(20), dp(14), dp(20), dp(18));
        return l;
    }

    /** Chip de filtro ("Todos", "Tenis", "Agotados"). */
    TextView chip(String s, boolean activo) {
        TextView t = unaLinea(s, 13, activo ? 500 : 400, activo ? FONDO : TEXTO2);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setMinHeight(dp(34));
        t.setBackground(toque(activo ? forma(TEXTO, 17, 0, 0) : forma(0x00000000, 17, BORDE, 1), 17, activo));
        t.setClickable(true);
        return t;
    }

    // ───────────────────────── Campos ─────────────────────────

    EditText campo(String pista, float sp, int peso, float altoDp, float radioDp, int fondo) {
        EditText e = new EditText(c);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        e.setTypeface(fuente(peso));
        e.setTextColor(TEXTO);
        e.setHintTextColor(GRIS2);
        e.setHint(pista);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setBackground(forma(fondo, radioDp, BORDE2, 1));
        e.setPadding(dp(12), 0, dp(12), 0);
        e.setMinHeight(dp(altoDp));
        e.setGravity(Gravity.CENTER_VERTICAL);
        e.setIncludeFontPadding(false);
        return e;
    }

    static void bordeCampo(Ui ui, View campo, int fondo, float radioDp, int borde) {
        campo.setBackground(ui.forma(fondo, radioDp, borde, 1));
    }

    /** Etiqueta chica encima de un campo ("Nombre", "Precio"). */
    TextView etiqueta(String s) {
        TextView t = texto(s, 12, 400, GRIS);
        t.setPadding(dp(2), 0, 0, dp(6));
        return t;
    }

    Switch interruptor(boolean encendido) {
        Switch s = new Switch(c);
        s.setChecked(encendido);
        s.setShowText(false);
        return s;
    }

    /** Puntito de color (verde disponible, gris agotado). */
    View punto(int color, float ladoDp) {
        View v = new View(c);
        v.setBackground(circulo(color, 0, 0));
        v.setLayoutParams(lpDp(ladoDp, ladoDp));
        return v;
    }

    /** Foto con esquinas redondas y fondo gris mientras carga. */
    ImageView foto(float radioDp, int fondo) {
        ImageView i = new ImageView(c);
        i.setScaleType(ImageView.ScaleType.CENTER_CROP);
        i.setBackground(forma(fondo, radioDp, 0, 0));
        i.setClipToOutline(true);
        return i;
    }

    /** Insignia de "4 fotos" sobre la miniatura. */
    LinearLayout insigniaFotos(int n) {
        LinearLayout l = fila();
        l.setBackground(forma(FONDO, 9, 0, 0));
        l.setPadding(dp(5), 0, dp(6), 0);
        l.setMinimumHeight(dp(18));
        l.addView(new Icono(c, Icono.FOTOS, TEXTO, 2f), margen(lpDp(10, 10), 0, 0, dp(3), 0));
        TextView t = texto(String.valueOf(n), 10, 500, TEXTO);
        l.addView(t, lp(WRAP, WRAP));
        l.setContentDescription(n + " fotos");
        return l;
    }
}
