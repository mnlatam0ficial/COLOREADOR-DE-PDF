package com.mnlatam.catalogosmn;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Un producto: sus fotos (la primera es la portada), nombre, precio (a mano o por tus reglas), categoría, nivel,
 * disponible, descripción y ficha técnica. Se guarda solo. "Investigar con la IA" llena la ficha y el nivel.
 */
public class ProductoActivity extends Base {
    static final String EXTRA_ID = "id";
    /** Abre y de una vez "Investigar con la IA" (lo usa Luis Agent con /investigar?id=…). */
    static final String EXTRA_INVESTIGAR = "investigar";

    private Producto p;
    private int actual;
    private boolean sucio;
    private boolean cargando;
    private final Runnable guardarCambios = this::guardarAhora;

    private TextView estado;
    private ImageView grande;
    private TextView contador;
    private TextView vacioFoto;
    private TextView fotosTitulo;
    private LinearLayout miniaturas;
    private EditText nombre;
    private EditText precio;
    private TextView mxn;
    private TextView usd;
    private TextView categoria;
    private Switch disponible;
    private EditText descripcion;
    private Ui.Boton mandar;
    private LinearLayout pista;
    private TextView pistaTexto;
    private TextView pistaAccion;
    private TextView nivel;
    private final EditText[] campos = new EditText[Ficha.CLAVES.length];
    private TextView fichaNota;

    @Override
    protected void onCreate(Bundle guardado) {
        super.onCreate(guardado);
        p = Db.de(this).obtener(getIntent().getLongExtra(EXTRA_ID, 0));
        if (p == null) {
            aviso("Ese producto ya no existe");
            finish();
            return;
        }
        setContentView(construir());
        llenar();
        if (guardado == null && getIntent().getBooleanExtra(EXTRA_INVESTIGAR, false)) investigar();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (p == null || nivel == null) return;
        // Si cambiaste tus reglas de precio, el precio automático se pone al día
        if (p.precioAuto && Ajustes.de(this).reglasPrecio().aplicar(p)) {
            ponerPrecioSolo();
            sucio = true;
            guardarAhora();
        }
        pintarNivel();
        pintarPista();
    }

    @Override
    protected void onPause() {
        super.onPause();
        guardarAhora();
    }

    // ───────────────────────── Pantalla ─────────────────────────

    /** Caja que mide de alto una proporción de su ancho (la foto grande es 4:3). */
    static final class Proporcion extends FrameLayout {
        private final float relacion;

        Proporcion(Context c, float relacion) {
            super(c);
            this.relacion = relacion;
        }

        @Override
        protected void onMeasure(int anchoSpec, int altoSpec) {
            int ancho = MeasureSpec.getSize(anchoSpec);
            int alto = Math.round(ancho * relacion);
            super.onMeasure(MeasureSpec.makeMeasureSpec(ancho, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(alto, MeasureSpec.EXACTLY));
        }
    }

    private View construir() {
        LinearLayout raiz = ui.columna();
        raiz.setBackgroundColor(Ui.FONDO);

        LinearLayout cab = ui.fila();
        cab.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(8));
        View atras = ui.botonIcono(Icono.ATRAS, false, "Volver");
        atras.setOnClickListener(v -> finish());
        cab.addView(atras);
        estado = ui.texto("Guardado", 13, 400, Ui.GRIS);
        cab.addView(estado, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(4), 0, 0, 0));
        View dup = ui.botonIcono(Icono.DUPLICAR, false, "Duplicar");
        dup.setOnClickListener(v -> duplicar());
        cab.addView(dup);
        View borrar = ui.botonIcono(Icono.BORRAR, false, "Eliminar");
        borrar.setOnClickListener(v -> eliminar());
        cab.addView(borrar);
        raiz.addView(cab);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout cuerpo = ui.columna();
        cuerpo.setPadding(ui.dp(20), 0, ui.dp(20), ui.dp(28));

        // Foto grande con "1 / 4"
        Proporcion caja = new Proporcion(this, 0.75f);
        grande = ui.foto(22, Ui.FOTO);
        grande.setScaleType(ImageView.ScaleType.FIT_CENTER);
        caja.addView(grande, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        vacioFoto = ui.texto("Sin fotos todavía.\nToca Agregar para ponerle una.", 13, 400, Ui.GRIS2);
        vacioFoto.setGravity(Gravity.CENTER);
        vacioFoto.setLineSpacing(0, 1.3f);
        caja.addView(vacioFoto, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER));
        LinearLayout zonas = ui.fila();
        View izq = new View(this);
        izq.setOnClickListener(v -> mover(-1));
        View der = new View(this);
        der.setOnClickListener(v -> mover(1));
        zonas.addView(izq, Ui.lp(0, Ui.MATCH, 1));
        zonas.addView(der, Ui.lp(0, Ui.MATCH, 2));
        caja.addView(zonas, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        contador = ui.texto("", 12, 400, Ui.TEXTO2);
        contador.setGravity(Gravity.CENTER);
        contador.setPadding(ui.dp(10), 0, ui.dp(10), 0);
        contador.setBackground(ui.forma(Ui.FONDO, 13, 0, 0));
        FrameLayout.LayoutParams pc = new FrameLayout.LayoutParams(Ui.WRAP, ui.dp(26), Gravity.END | Gravity.TOP);
        pc.topMargin = ui.dp(12);
        pc.rightMargin = ui.dp(12);
        caja.addView(contador, pc);
        cuerpo.addView(caja, Ui.lp(Ui.MATCH, Ui.WRAP));

        LinearLayout tf = ui.fila();
        fotosTitulo = ui.texto("", 12, 500, Ui.GRIS);
        fotosTitulo.setLetterSpacing(0.08f);
        tf.addView(fotosTitulo, Ui.lp(0, Ui.WRAP, 1));
        tf.addView(ui.texto("La primera es la portada", 11, 400, Ui.GRIS2));
        cuerpo.addView(tf, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(12), 0, 0));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        miniaturas = ui.fila();
        hs.addView(miniaturas);
        cuerpo.addView(hs, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(10), 0, 0));

        // Campos
        cuerpo.addView(ui.etiqueta("Nombre"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(20), 0, 0));
        nombre = ui.campo("Nombre del producto", 16, 500, 44, 12, Ui.SUPERFICIE);
        nombre.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        cuerpo.addView(nombre, Ui.lp(Ui.MATCH, ui.dp(44)));

        LinearLayout filaPrecio = ui.fila();
        filaPrecio.setGravity(Gravity.BOTTOM);
        LinearLayout colPrecio = ui.columna();
        colPrecio.addView(ui.etiqueta("Precio"));
        LinearLayout cajaPrecio = ui.fila();
        cajaPrecio.setBackground(ui.forma(Ui.SUPERFICIE, 12, Ui.BORDE2, 1));
        cajaPrecio.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        TextView signo = ui.texto("$", 16, 600, Ui.GRIS);
        cajaPrecio.addView(signo);
        precio = new EditText(this);
        precio.setHint("Sin precio = Consultar");
        precio.setHintTextColor(Ui.GRIS2);
        precio.setTextColor(Ui.TEXTO);
        precio.setTextSize(16);
        precio.setTypeface(Ui.fuente(600));
        precio.setBackground(null);
        precio.setSingleLine(true);
        precio.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        precio.setPadding(ui.dp(4), 0, 0, 0);
        cajaPrecio.addView(precio, Ui.lp(0, Ui.MATCH, 1));
        colPrecio.addView(cajaPrecio, Ui.lp(Ui.MATCH, ui.dp(44)));
        filaPrecio.addView(colPrecio, Ui.lp(0, Ui.WRAP, 1));
        LinearLayout moneda = ui.fila();
        moneda.setBackground(ui.forma(Ui.SUPERFICIE, 12, Ui.BORDE2, 1));
        moneda.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        mxn = ui.texto("MXN", 13, 500, Ui.FONDO);
        usd = ui.texto("USD", 13, 400, Ui.GRIS);
        for (TextView t : new TextView[]{mxn, usd}) {
            t.setGravity(Gravity.CENTER);
            t.setPadding(ui.dp(12), 0, ui.dp(12), 0);
            moneda.addView(t, Ui.lp(Ui.WRAP, Ui.MATCH));
        }
        mxn.setOnClickListener(v -> ponerMoneda("MXN"));
        usd.setOnClickListener(v -> ponerMoneda("USD"));
        filaPrecio.addView(moneda, Ui.margen(Ui.lp(Ui.WRAP, ui.dp(44)), ui.dp(10), 0, 0, 0));
        cuerpo.addView(filaPrecio, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(14), 0, 0));

        // "Automático por tus reglas" o "Con tus reglas sería $1,299 · Usar"
        pista = ui.fila();
        pista.setGravity(Gravity.CENTER_VERTICAL);
        pistaTexto = ui.texto("", 12, 400, Ui.GRIS);
        pistaTexto.setLineSpacing(0, 1.25f);
        pista.addView(pistaTexto, Ui.lp(0, Ui.WRAP, 1));
        pistaAccion = ui.texto("", 12, 500, Ui.ROJO_TEXTO);
        pistaAccion.setPadding(ui.dp(12), ui.dp(8), ui.dp(2), ui.dp(8));
        pista.addView(pistaAccion);
        cuerpo.addView(pista, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), ui.dp(2), ui.dp(6), 0, 0));

        LinearLayout filaCat = ui.fila();
        LinearLayout botonCat = ui.fila();
        botonCat.setBackground(ui.toque(ui.forma(Ui.SUPERFICIE, 12, Ui.BORDE2, 1), 12, false));
        botonCat.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        botonCat.addView(ui.texto("Categoría · ", 14, 400, Ui.GRIS));
        categoria = ui.unaLinea("", 14, 400, Ui.TEXTO);
        botonCat.addView(categoria, Ui.lp(0, Ui.WRAP, 1));
        botonCat.addView(new Icono(this, Icono.ABAJO, Ui.GRIS, 1.8f), ui.lpDp(16, 16));
        botonCat.setOnClickListener(v -> elegirCategoria(p.categoria, c -> {
            p.categoria = c;
            categoria.setText(Textos.vacio(c) ? "Ninguna" : c);
            reprecio();
            cambio();
        }));
        filaCat.addView(botonCat, Ui.lp(0, ui.dp(48), 1));
        LinearLayout cajaDisp = ui.fila();
        cajaDisp.setBackground(ui.forma(Ui.SUPERFICIE, 12, Ui.BORDE2, 1));
        cajaDisp.setPadding(ui.dp(12), 0, ui.dp(6), 0);
        cajaDisp.addView(ui.texto("Disponible", 14, 400, Ui.TEXTO));
        disponible = ui.interruptor(true);
        disponible.setOnCheckedChangeListener((b, si) -> {
            p.disponible = si;
            cambio();
        });
        cajaDisp.addView(disponible, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(8), 0, 0, 0));
        filaCat.addView(cajaDisp, Ui.margen(Ui.lp(Ui.WRAP, ui.dp(48)), ui.dp(10), 0, 0, 0));
        cuerpo.addView(filaCat, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(14), 0, 0));

        LinearLayout botonNivel = ui.fila();
        botonNivel.setBackground(ui.toque(ui.forma(Ui.SUPERFICIE, 12, Ui.BORDE2, 1), 12, false));
        botonNivel.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        botonNivel.addView(ui.texto("Nivel · ", 14, 400, Ui.GRIS));
        nivel = ui.unaLinea("", 14, 400, Ui.TEXTO);
        botonNivel.addView(nivel, Ui.lp(0, Ui.WRAP, 1));
        botonNivel.addView(new Icono(this, Icono.ABAJO, Ui.GRIS, 1.8f), ui.lpDp(16, 16));
        botonNivel.setContentDescription("Nivel según en cuánto se consigue en internet, cambiar");
        botonNivel.setOnClickListener(v -> elegirNivel(p.nivel, n -> {
            p.nivel = n;
            pintarNivel();
            reprecio();
            cambio();
        }));
        cuerpo.addView(botonNivel, Ui.margen(Ui.lp(Ui.MATCH, ui.dp(48)), 0, ui.dp(10), 0, 0));

        cuerpo.addView(ui.etiqueta("Descripción (sale en el PDF)"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(14), 0, 0));
        descripcion = ui.campo("Color, material, tallas…", 14, 400, 88, 12, Ui.SUPERFICIE);
        descripcion.setSingleLine(false);
        descripcion.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        descripcion.setGravity(Gravity.TOP);
        descripcion.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        descripcion.setMinLines(3);
        descripcion.setLineSpacing(0, 1.2f);
        cuerpo.addView(descripcion, Ui.lp(Ui.MATCH, Ui.WRAP));

        // Ficha técnica, como la cartela de un museo
        cuerpo.addView(ui.etiqueta("Ficha técnica (sale en el PDF)"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(18), 0, 0));
        LinearLayout ficha = ui.tarjeta(12);
        for (int i = 0; i < Ficha.CLAVES.length; i++) {
            if (i > 0) ficha.addView(ui.divisor(Ui.BORDE));
            LinearLayout fila = ui.fila();
            fila.setPadding(ui.dp(12), 0, ui.dp(8), 0);
            TextView et = ui.texto(Ficha.NOMBRES[i], 13, 400, Ui.GRIS);
            fila.addView(et, Ui.lp(ui.dp(112), Ui.WRAP));
            EditText e = new EditText(this);
            e.setHint(Ficha.PISTAS[i]);
            e.setHintTextColor(Ui.APAGADO);
            e.setTextColor(Ui.TEXTO);
            e.setTextSize(14);
            e.setTypeface(Ui.fuente(400));
            e.setBackground(null);
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | (i == 4 ? InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS : InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));
            e.setPadding(ui.dp(4), 0, 0, 0);
            e.setContentDescription("Ficha técnica: " + Ficha.NOMBRES[i]);
            campos[i] = e;
            fila.addView(e, Ui.lp(0, ui.dp(44), 1));
            ficha.addView(fila);
        }
        cuerpo.addView(ficha, Ui.lp(Ui.MATCH, Ui.WRAP));
        fichaNota = ui.texto("", 12, 400, Ui.GRIS2);
        fichaNota.setLineSpacing(0, 1.3f);
        cuerpo.addView(fichaNota, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), ui.dp(2), ui.dp(8), 0, 0));
        Ui.Boton investigar = ui.botonBorde("Investigar con la IA", 48, Icono.CHISPA);
        investigar.vista.setContentDescription("Investigar con la IA: llena la ficha técnica y el nivel");
        investigar.vista.setOnClickListener(v -> investigar());
        cuerpo.addView(investigar.vista, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(12), 0, 0));

        sv.addView(cuerpo);
        raiz.addView(sv, Ui.lp(Ui.MATCH, 0, 1));

        raiz.addView(ui.divisor(Ui.DIVISOR));
        LinearLayout barra = ui.barraAbajo();
        mandar = ui.botonRojo("Mandar", Icono.ENVIAR);
        mandar.vista.setOnClickListener(v -> {
            guardarAhora();
            mandarProducto(this, p.id);
        });
        barra.addView(mandar.vista, Ui.lp(Ui.MATCH, ui.dp(56)));
        raiz.addView(barra);

        TextWatcher w = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                cambio();
            }
        };
        nombre.addTextChangedListener(w);
        descripcion.addTextChangedListener(w);
        precio.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (cargando) return;
                // Escrito a mano: deja de seguir tus reglas
                p.precioAuto = false;
                p.precio = Precios.leer(s.toString());
                pintarPista();
                cambio();
            }
        });
        TextWatcher wf = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (cargando) return;
                if (!p.ficha.confirmada) {
                    p.ficha.confirmada = true;
                    pintarNotaFicha();
                }
                cambio();
            }
        };
        for (EditText e : campos) e.addTextChangedListener(wf);
        return raiz;
    }

    private void llenar() {
        cargando = true;
        nombre.setText(p.nombre);
        precio.setText(Precios.paraEditar(p.precio));
        categoria.setText(Textos.vacio(p.categoria) ? "Ninguna" : p.categoria);
        disponible.setChecked(p.disponible);
        descripcion.setText(p.descripcion);
        llenarFicha();
        pintarMoneda();
        pintarNivel();
        pintarPista();
        pintarFotos();
        cargando = false;
        estado.setText(p.pendiente ? "Sin guardar en el catálogo" : "Guardado");
    }

    private void ponerMoneda(String m) {
        if (!m.equalsIgnoreCase(p.moneda)) p.precioAuto = false;
        p.moneda = m;
        pintarMoneda();
        pintarPista();
        cambio();
    }

    private void llenarFicha() {
        boolean antes = cargando;
        cargando = true;
        for (int i = 0; i < campos.length; i++) campos[i].setText(p.ficha.get(Ficha.CLAVES[i]));
        cargando = antes;
        pintarNotaFicha();
    }

    private void pintarNotaFicha() {
        StringBuilder sb = new StringBuilder();
        if (!p.ficha.inscripciones.isEmpty()) {
            sb.append("Leído en la pieza: ");
            for (int i = 0; i < p.ficha.inscripciones.size(); i++) sb.append(i == 0 ? "" : " · ").append(p.ficha.inscripciones.get(i));
        }
        if (!p.ficha.confirmada) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("La IA no pudo confirmar qué pieza es: revisa los datos.");
        }
        fichaNota.setText(sb.toString());
        fichaNota.setTextColor(p.ficha.confirmada ? Ui.GRIS2 : Ui.ROJO_TEXTO);
        fichaNota.setVisibility(sb.length() == 0 ? View.GONE : View.VISIBLE);
    }

    private void pintarNivel() {
        ReglasPrecio r = Ajustes.de(this).reglasPrecio();
        nivel.setText(ReglasPrecio.nivelValido(p.nivel) ? p.nivel + " · " + r.rango(p.nivel) + " en internet" : "Sin nivel");
        nivel.setTextColor(ReglasPrecio.nivelValido(p.nivel) ? Ui.TEXTO : Ui.GRIS2);
    }

    /** Precio automático: si cambió la categoría o el nivel, toma el de tus reglas. */
    private void reprecio() {
        ReglasPrecio r = Ajustes.de(this).reglasPrecio();
        if (p.precioAuto && r.aplicar(p)) ponerPrecioSolo();
        pintarPista();
    }

    private void ponerPrecioSolo() {
        boolean antes = cargando;
        cargando = true;
        precio.setText(Precios.paraEditar(p.precio));
        pintarMoneda();
        cargando = antes;
    }

    private void pintarPista() {
        ReglasPrecio r = Ajustes.de(this).reglasPrecio();
        ReglasPrecio.Resultado res = r.precio(p.categoria, p.nivel);
        String texto = "", accion = "";
        Runnable alTocar = null;
        if (p.precioAuto) {
            texto = res != null ? "Automático por tus reglas (" + res.regla + ")." : "Automático, pero ninguna de tus reglas aplica: se queda en este precio.";
            accion = "Mis reglas";
            alTocar = () -> startActivity(new Intent(this, PreciosActivity.class));
        } else if (res != null && (p.precio == null || Math.abs(p.precio - res.precio) > 0.004 || !"MXN".equalsIgnoreCase(p.moneda))) {
            texto = "Con tus reglas (" + res.regla + ") sería " + Precios.conMoneda(res.precio, "MXN") + ".";
            accion = "Usar";
            alTocar = () -> {
                p.precioAuto = true;
                r.aplicar(p);
                ponerPrecioSolo();
                pintarPista();
                cambio();
            };
        }
        pista.setVisibility(texto.isEmpty() ? View.GONE : View.VISIBLE);
        pistaTexto.setText(texto);
        pistaAccion.setText(accion);
        Runnable a = alTocar;
        pistaAccion.setOnClickListener(a == null ? null : v -> a.run());
    }

    private void pintarMoneda() {
        boolean esUsd = "USD".equalsIgnoreCase(p.moneda);
        boolean esMxn = "MXN".equalsIgnoreCase(p.moneda);
        mxn.setBackground(esMxn ? ui.forma(Ui.TEXTO, 9, 0, 0) : null);
        mxn.setTextColor(esMxn ? Ui.FONDO : Ui.GRIS);
        mxn.setTypeface(Ui.fuente(esMxn ? 500 : 400));
        usd.setBackground(esUsd ? ui.forma(Ui.TEXTO, 9, 0, 0) : null);
        usd.setTextColor(esUsd ? Ui.FONDO : Ui.GRIS);
        usd.setTypeface(Ui.fuente(esUsd ? 500 : 400));
    }

    // ───────────────────────── Fotos ─────────────────────────

    private void pintarFotos() {
        int n = p.fotos.size();
        if (actual >= n) actual = Math.max(0, n - 1);
        fotosTitulo.setText("FOTOS · " + n);
        contador.setVisibility(n > 1 ? View.VISIBLE : View.GONE);
        contador.setText((actual + 1) + " / " + n);
        vacioFoto.setVisibility(n == 0 ? View.VISIBLE : View.GONE);
        Fotos.mostrar(this, grande, n == 0 ? null : p.fotos.get(actual).archivo, true);
        grande.setContentDescription(n == 0 ? "Sin fotos" : "Foto " + (actual + 1) + " de " + n + " de " + p.nombreVisible());
        mandar.texto.setText(n > 1 ? "Mandar con sus " + n + " fotos" : n == 1 ? "Mandar con su foto" : "Mandar por WhatsApp");

        miniaturas.removeAllViews();
        for (int i = 0; i < n; i++) {
            final int k = i;
            FrameLayout f = new FrameLayout(this);
            ImageView img = ui.foto(12, Ui.SUPERFICIE2);
            f.addView(img, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
            Fotos.mostrar(this, img, p.fotos.get(i).archivo, false);
            if (i == actual) {
                View borde = new View(this);
                borde.setBackground(ui.forma(0x00000000, 12, Ui.TEXTO, 1.5f));
                f.addView(borde, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
            }
            f.setContentDescription("Foto " + (i + 1) + " de " + n + (i == actual ? ", la que se ve" : ""));
            f.setOnClickListener(v -> {
                actual = k;
                pintarFotos();
            });
            f.setOnLongClickListener(v -> {
                opcionesFoto(k);
                return true;
            });
            miniaturas.addView(f, Ui.margen(ui.lpDp(60, 60), 0, 0, ui.dp(8), 0));
        }
        LinearLayout agregar = ui.columna();
        agregar.setGravity(Gravity.CENTER);
        GradientDrawable punteado = ui.forma(0x00000000, 12, 0, 0);
        punteado.setStroke(Math.max(1, ui.dp(1)), Ui.BORDE3, ui.dp(4), ui.dp(3));
        agregar.setBackground(ui.toque(punteado, 12, false));
        agregar.addView(new Icono(this, Icono.MAS, Ui.GRIS, 1.6f), ui.lpDp(18, 18));
        agregar.addView(ui.texto("Agregar", 10, 400, Ui.GRIS), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(3), 0, 0));
        agregar.setContentDescription("Agregar más fotos");
        agregar.setClickable(true);
        agregar.setOnClickListener(v -> elegirFotos());
        miniaturas.addView(agregar, ui.lpDp(60, 60));
    }

    private void mover(int paso) {
        int n = p.fotos.size();
        if (n < 2) return;
        actual = (actual + paso + n) % n;
        pintarFotos();
    }

    private void opcionesFoto(int i) {
        List<String> ops = new ArrayList<>();
        if (i > 0) {
            ops.add("Usar como portada");
            ops.add("Mover a la izquierda");
        }
        ops.add("Quitar esta foto");
        dialogo().setTitle("Foto " + (i + 1) + " de " + p.fotos.size())
                .setItems(ops.toArray(new CharSequence[0]), (d, x) -> {
                    String op = ops.get(x);
                    Db db = Db.de(this);
                    if (op.startsWith("Usar")) {
                        Producto.Foto f = p.fotos.remove(i);
                        p.fotos.add(0, f);
                        db.ordenarFotos(p.fotos);
                        actual = 0;
                        pintarFotos();
                    } else if (op.startsWith("Mover")) {
                        Producto.Foto f = p.fotos.remove(i);
                        p.fotos.add(i - 1, f);
                        db.ordenarFotos(p.fotos);
                        actual = i - 1;
                        pintarFotos();
                    } else {
                        confirmar("¿Quitar esta foto?", "Se borra del producto.", "Quitar", () -> {
                            Producto.Foto f = p.fotos.remove(i);
                            db.borrarFoto(f.id);
                            Fotos.borrar(this, f.archivo);
                            pintarFotos();
                        });
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    @Override
    protected void fotosElegidas(List<Uri> fotos) {
        guardarAhora();
        Base.Espera espera = espera(fotos.size() == 1 ? "Agregando la foto…" : "Agregando " + fotos.size() + " fotos…");
        Context c = getApplicationContext();
        long id = p.id;
        Tareas.enFondo(() -> {
            int fallidas = 0;
            for (Uri u : fotos) {
                try {
                    Fotos.Nueva n = Fotos.importar(c, u);
                    Db.de(c).agregarFoto(id, n.archivo, n.ancho, n.alto);
                } catch (Exception | OutOfMemoryError e) {
                    fallidas++;
                    Log.w(Tareas.TAG, "No se pudo agregar " + u, e);
                } finally {
                    Base.borrarSiEsDeCamara(c, u);
                }
            }
            return fallidas;
        }, (fallidas, e) -> {
            espera.cerrar();
            if (!vivo()) return;
            int antes = p.fotos.size();
            p.fotos.clear();
            p.fotos.addAll(Db.de(this).fotos(p.id));
            if (p.fotos.size() > antes) actual = antes;
            pintarFotos();
            if (e != null) aviso("No se pudieron agregar: " + Tareas.mensaje(e));
            else if (fallidas != null && fallidas > 0) aviso(fallidas == 1 ? "Una foto no se pudo abrir" : fallidas + " fotos no se pudieron abrir");
        });
    }

    // ───────────────────────── Guardar, duplicar, eliminar ─────────────────────────

    private void cambio() {
        if (cargando) return;
        sucio = true;
        estado.setText("Guardando…");
        Tareas.cancelar(guardarCambios);
        Tareas.despues(guardarCambios, 700);
    }

    private void guardarAhora() {
        Tareas.cancelar(guardarCambios);
        if (!sucio || p == null) return;
        p.nombre = nombre.getText().toString().trim();
        p.precio = Precios.leer(precio.getText().toString());
        p.descripcion = descripcion.getText().toString().trim();
        p.disponible = disponible.isChecked();
        for (int i = 0; i < campos.length; i++) p.ficha.set(Ficha.CLAVES[i], campos[i].getText().toString());
        Db.de(this).guardar(p);
        sucio = false;
        estado.setText(p.pendiente ? "Sin guardar en el catálogo" : "Guardado");
    }

    private void duplicar() {
        guardarAhora();
        Base.Espera espera = espera("Duplicando…");
        Context c = getApplicationContext();
        Producto original = p;
        Tareas.enFondo(() -> {
            Producto copia = new Producto();
            copia.nombre = original.nombreVisible() + " (copia)";
            copia.categoria = original.categoria;
            copia.precio = original.precio;
            copia.moneda = original.moneda;
            copia.descripcion = original.descripcion;
            copia.disponible = original.disponible;
            copia.pendiente = original.pendiente;
            copia.ficha = original.ficha.copia();
            copia.nivel = original.nivel;
            copia.precioAuto = original.precioAuto;
            Db db = Db.de(c);
            db.crear(copia);
            for (Producto.Foto f : original.fotos) {
                String nuevo = Fotos.duplicar(c, f.archivo);
                db.agregarFoto(copia.id, nuevo, f.ancho, f.alto);
            }
            return copia.id;
        }, (id, e) -> {
            espera.cerrar();
            if (!vivo()) return;
            if (e != null) {
                aviso("No se pudo duplicar: " + Tareas.mensaje(e));
                return;
            }
            startActivity(new Intent(this, ProductoActivity.class).putExtra(EXTRA_ID, id.longValue()));
            finish();
        });
    }

    private void eliminar() {
        confirmar("¿Eliminar " + p.nombreVisible() + "?", "Se borra con sus " + Textos.plural(p.fotos.size(), "foto", "fotos") + ". No se puede deshacer.",
                "Eliminar", () -> {
                    Tareas.cancelar(guardarCambios);
                    sucio = false;
                    for (String a : Db.de(this).borrar(p.id)) Fotos.borrar(this, a);
                    finish();
                });
    }

    // ───────────────────────── Investigar con la IA ─────────────────────────

    private void investigar() {
        Ajustes a = Ajustes.de(this);
        if (a.iaClave().isEmpty()) {
            startActivity(new Intent(this, AjustesActivity.class).putExtra(AjustesActivity.EXTRA_IA, true));
            return;
        }
        if (p.fotos.isEmpty()) {
            aviso("Ponle al menos una foto para que la IA lo investigue");
            return;
        }
        guardarAhora();
        boolean buscar = a.iaBuscar();
        Base.Espera espera = espera(buscar ? "La IA está investigando este artículo en internet…" : "La IA está viendo sus fotos…");
        Context c = getApplicationContext();
        Producto actualP = p;
        List<String> archivos = new ArrayList<>();
        for (Producto.Foto f : actualP.fotos) {
            if (archivos.size() >= Catalogador.FOTOS_PIEZA) break;
            archivos.add(f.archivo);
        }
        Tareas.enFondo(() -> {
            List<byte[]> fotos = new ArrayList<>();
            for (String ar : archivos) fotos.add(Fotos.paraIA(c, ar));
            String prov = a.iaProveedor();
            Catalogador.Respuesta r = IaNube.investigar(prov, a.clave(prov), a.modelo(prov), fotos, actualP.nombre, actualP.categoria,
                    actualP.descripcion, Db.de(c).categorias(), a.reglasPrecio(), buscar);
            if (!r.modelo.equals(a.modelo(prov))) a.ponerModelo(prov, r.modelo);
            a.iaResultado(true);
            return r.piezas.get(0);
        }, (pieza, e) -> {
            espera.cerrar();
            if (!vivo()) return;
            if (e != null) {
                if (e instanceof Gemini.Falla && ((Gemini.Falla) e).claveMala) Ajustes.de(c).iaResultado(false);
                aviso("La IA no pudo: " + Tareas.mensaje(e));
                return;
            }
            aplicarInvestigacion(pieza);
        });
    }

    /** La ficha y el nivel se cambian; el nombre, la categoría y la descripción se ofrecen (son tuyos). */
    private void aplicarInvestigacion(Catalogador.Pieza g) {
        if (g.ficha.conDatos() || !g.ficha.inscripciones.isEmpty()) p.ficha = g.ficha.copia();
        if (ReglasPrecio.nivelValido(g.nivel)) p.nivel = g.nivel;
        if (Textos.vacio(p.categoria) && !g.categoria.isEmpty()) {
            p.categoria = g.categoria;
            categoria.setText(p.categoria);
        }
        ReglasPrecio r = Ajustes.de(this).reglasPrecio();
        if (p.precioAuto ? r.aplicar(p) : r.precioInicial(p)) ponerPrecioSolo();
        llenarFicha();
        pintarNivel();
        pintarPista();
        sucio = true;
        guardarAhora();

        String nombreNuevo = g.nombre.equals(p.nombre) ? "" : g.nombre;
        String descNueva = g.descripcion.equals(p.descripcion) ? "" : g.descripcion;
        String resumen = (ReglasPrecio.nivelValido(g.nivel) ? "Nivel " + g.nivel + ". " : "") + (g.seguro ? "Ficha técnica lista." : "Ficha lista, pero no pudo confirmar qué pieza es: revísala.");
        if (nombreNuevo.isEmpty() && descNueva.isEmpty()) {
            aviso(resumen);
            return;
        }
        StringBuilder sb = new StringBuilder(resumen).append("\n\nTambién sugiere:");
        if (!nombreNuevo.isEmpty()) sb.append("\n\nNombre: «").append(nombreNuevo).append("»");
        if (!descNueva.isEmpty()) sb.append("\n\nDescripción: «").append(descNueva).append("»");
        dialogo().setTitle("La IA investigó el artículo").setMessage(sb.toString())
                .setPositiveButton("Usar", (d, i) -> {
                    if (!nombreNuevo.isEmpty()) nombre.setText(nombreNuevo);
                    if (!descNueva.isEmpty()) descripcion.setText(descNueva);
                    guardarAhora();
                })
                .setNegativeButton("Dejar los míos", null)
                .show();
    }

    /** "Mandar con sus 4 fotos": las fotos + nombre y precio, directo a WhatsApp. */
    static void mandarProducto(Base a, long id) {
        Producto p = Db.de(a).obtener(id);
        if (p == null) return;
        List<File> fotos = new ArrayList<>();
        for (Producto.Foto f : p.fotos) {
            File g = Fotos.grande(a, f.archivo);
            if (g.isFile()) fotos.add(g);
            if (fotos.size() == Compartir.MAX_FOTOS) break;
        }
        if (fotos.isEmpty()) Compartir.mandarTexto(a, p.textoWhatsApp());
        else Compartir.mandar(a, fotos, "image/jpeg", p.textoWhatsApp());
    }
}
