package com.mnlatam.catalogosmn;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "Agregar con fotos": tomas o eliges fotos y la IA las cataloga (junta las del mismo producto, le pone nombre,
 * ficha técnica y nivel). El precio lo ponen tus reglas (por nivel o categoría) o tú. Lo que está aquí ya quedó
 * guardado como "pendiente": si sales, no se pierde (en Inicio aparece "N fotos esperan su precio").
 */
public class CapturaActivity extends Base {
    static final String EXTRA_ELEGIR = "elegir";
    /** "camara" o "galeria": abre directo (lo usa Luis Agent con /agregar?de=…). */
    static final String EXTRA_DE = "de";

    private static final int NADA = 0;
    private static final int IMPORTANDO = 1;
    private static final int PENSANDO = 2;
    private static final int LISTO = 3;
    private static final int SIN_CLAVE = 4;
    private static final int ERROR = 5;
    private static final int FALTAN_NOMBRES = 6;

    private final List<Producto> pendientes = new ArrayList<>();
    private final Map<Long, Producto> porId = new HashMap<>();
    private final Set<Long> sucios = new LinkedHashSet<>();
    private final Runnable guardarCambios = this::guardarSucios;

    private LinearLayout tarjetas;
    private View vacio;
    private TextView conteo;
    private LinearLayout banner;
    private Icono bannerIcono;
    private ProgressBar bannerBarra;
    private TextView bannerTexto;
    private TextView bannerAccion;
    private Ui.Boton guardar;

    private int estado = NADA;
    private String detalle = "";
    private boolean importando;
    private boolean pensando;
    /** true mientras el precio se escribe solo (por tus reglas): así no cuenta como escrito a mano. */
    private boolean poniendoPrecio;

    @Override
    protected void onCreate(Bundle guardado) {
        super.onCreate(guardado);
        setContentView(construir());
        recargar();
        if (guardado == null) {
            List<Uri> compartidas = desdeOtraApp(getIntent());
            String de = getIntent().getStringExtra(EXTRA_DE);
            if (!compartidas.isEmpty()) {
                fotosElegidas(compartidas);
            } else if ("camara".equals(de)) {
                abrirCamara();
            } else if ("galeria".equals(de)) {
                abrirGaleria();
            } else if (getIntent().getBooleanExtra(EXTRA_ELEGIR, false) && pendientes.isEmpty()) {
                elegirFotos();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        recargar();
    }

    @Override
    protected void onPause() {
        super.onPause();
        guardarSucios();
    }

    // ───────────────────────── Pantalla ─────────────────────────

    private View construir() {
        LinearLayout raiz = ui.columna();
        raiz.setBackgroundColor(Ui.FONDO);

        LinearLayout cab = ui.fila();
        cab.setPadding(ui.dp(12), ui.dp(12), ui.dp(20), ui.dp(8));
        View atras = ui.botonIcono(Icono.ATRAS, false, "Volver");
        atras.setOnClickListener(v -> finish());
        cab.addView(atras);
        TextView titulo = ui.unaLinea("Agregar con fotos", 20, 500, Ui.TEXTO);
        titulo.setLetterSpacing(-0.01f);
        cab.addView(titulo, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(4), 0, ui.dp(8), 0));
        conteo = ui.texto("", 13, 400, Ui.GRIS);
        cab.addView(conteo);
        raiz.addView(cab);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout cuerpo = ui.columna();
        cuerpo.setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(24));

        banner = ui.fila();
        banner.setGravity(Gravity.TOP);
        banner.setBackground(ui.forma(Ui.SUPERFICIE, 14, Ui.BORDE, 1));
        banner.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        FrameLayout icono = new FrameLayout(this);
        bannerIcono = new Icono(this, Icono.CHISPA, Ui.ROJO_TEXTO, 1.6f);
        icono.addView(bannerIcono, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        bannerBarra = new ProgressBar(this);
        bannerBarra.setIndeterminate(true);
        icono.addView(bannerBarra, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        banner.addView(icono, Ui.margen(ui.lpDp(20, 20), 0, ui.dp(1), 0, 0));
        LinearLayout tb = ui.columna();
        bannerTexto = ui.texto("", 13, 400, Ui.TEXTO2);
        bannerTexto.setLineSpacing(0, 1.35f);
        tb.addView(bannerTexto);
        bannerAccion = ui.texto("", 13, 500, Ui.ROJO_TEXTO);
        bannerAccion.setPadding(0, ui.dp(10), ui.dp(12), ui.dp(2));
        bannerAccion.setOnClickListener(v -> accionBanner());
        tb.addView(bannerAccion);
        banner.addView(tb, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(12), 0, 0, 0));
        cuerpo.addView(banner, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 0, 0, ui.dp(14)));

        tarjetas = ui.columna();
        cuerpo.addView(tarjetas);
        vacio = construirVacio();
        cuerpo.addView(vacio);
        sv.addView(cuerpo);
        raiz.addView(sv, Ui.lp(Ui.MATCH, 0, 1));

        raiz.addView(ui.divisor(Ui.DIVISOR));
        LinearLayout barra = ui.barraAbajo();
        View camara = ui.botonCamara();
        camara.setContentDescription("Tomar otra foto");
        camara.setOnClickListener(v -> elegirFotos());
        barra.addView(camara, ui.lpDp(56, 56));
        guardar = ui.botonRojo("Guardar", 0);
        guardar.vista.setOnClickListener(v -> guardarTodo());
        barra.addView(guardar.vista, Ui.margen(Ui.lp(0, ui.dp(56), 1), ui.dp(12), 0, 0, 0));
        raiz.addView(barra);
        return raiz;
    }

    private View construirVacio() {
        LinearLayout v = ui.columna();
        v.setPadding(0, ui.dp(8), 0, 0);
        TextView t = ui.texto("Toma o elige las fotos de tus productos. Puedes elegir varias a la vez: si son del mismo producto, la IA las junta.",
                14, 400, Ui.GRIS);
        t.setLineSpacing(0, 1.35f);
        v.addView(t);
        Ui.Boton foto = ui.botonBorde("Tomar foto", 52, Icono.CAMARA);
        foto.vista.setOnClickListener(x -> abrirCamara());
        v.addView(foto.vista, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(20), 0, 0));
        Ui.Boton galeria = ui.botonBorde("Elegir de la galería", 52, Icono.GALERIA);
        galeria.vista.setOnClickListener(x -> abrirGaleria());
        v.addView(galeria.vista, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(10), 0, 0));
        Ui.Boton pdf = ui.botonBorde("Pasar artículos de un PDF", 52, Icono.DOCUMENTO);
        pdf.vista.setOnClickListener(x -> {
            startActivity(new Intent(this, ImportarActivity.class).putExtra(ImportarActivity.EXTRA_ELEGIR, true));
            finish();
        });
        v.addView(pdf.vista, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(10), 0, 0));
        return v;
    }

    // ───────────────────────── Datos ─────────────────────────

    private void recargar() {
        guardarSucios();
        pendientes.clear();
        porId.clear();
        Db db = Db.de(this);
        pendientes.addAll(db.listar(true));
        ReglasPrecio reglas = Ajustes.de(this).reglasPrecio();
        for (Producto p : pendientes) {
            porId.put(p.id, p);
            // Si cambiaste tus reglas, los pendientes con precio automático (o sin precio) se ponen al día
            if (!pensando && (reglas.precioInicial(p) || reglas.aplicar(p))) db.guardar(p);
        }
        if (!pensando && !importando && (estado == NADA || estado == LISTO || estado == FALTAN_NOMBRES)) {
            boolean faltan = false;
            for (Producto p : pendientes) if (Textos.vacio(p.nombre)) faltan = true;
            if (pendientes.isEmpty()) estado = NADA;
            else if (faltan) estado = Ajustes.de(this).iaClave().isEmpty() ? SIN_CLAVE : FALTAN_NOMBRES;
            else estado = LISTO;
        }
        pintar();
    }

    private void pintar() {
        tarjetas.removeAllViews();
        int fotos = 0;
        for (int i = 0; i < pendientes.size(); i++) {
            Producto p = pendientes.get(i);
            fotos += Math.max(1, p.numFotos);
            tarjetas.addView(tarjeta(p, i), Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 0, 0, ui.dp(12)));
        }
        conteo.setText(pendientes.isEmpty() ? "" : Textos.plural(fotos, "foto", "fotos"));
        int n = pendientes.size();
        guardar.texto.setText(n <= 1 ? "Guardar producto" : "Guardar " + n + " productos");
        guardar.activo(n > 0 && !pensando && !importando);
        vacio.setVisibility(n == 0 && !importando ? View.VISIBLE : View.GONE);
        pintarBanner();
    }

    private void pintarBanner() {
        String texto, accion = "";
        boolean girando = false;
        switch (estado) {
            case IMPORTANDO:
                texto = detalle.isEmpty() ? "Preparando tus fotos…" : detalle;
                girando = true;
                break;
            case PENSANDO:
                texto = detalle.isEmpty() ? "La IA está viendo tus fotos…" : detalle;
                girando = true;
                break;
            case LISTO: {
                int sinPrecio = 0, auto = 0;
                for (Producto p : pendientes) {
                    if (p.precio == null) sinPrecio++;
                    if (p.precioAuto) auto++;
                }
                if (sinPrecio == 0 && auto > 0) {
                    texto = "La IA catalogó tus fotos (nombre, ficha técnica y nivel) y tus reglas les pusieron precio. Revisa y guarda.";
                } else if (!Ajustes.de(this).reglasPrecio().hayReglas()) {
                    texto = "La IA catalogó tus fotos: nombre, ficha técnica y nivel. Pon el precio, o deja que tus reglas lo pongan solo.";
                    accion = "Poner mis reglas de precio";
                } else {
                    texto = "La IA catalogó tus fotos: nombre, ficha técnica y nivel. Pon el precio de los que no tienen regla.";
                    accion = "Mis reglas de precio";
                }
                break;
            }
            case SIN_CLAVE:
                texto = "Conecta tu IA (la misma clave de Luis Agent: Claude, ChatGPT o Gemini) y les pone nombre y categoría sola. Por ahora, escríbelos tú.";
                accion = "Conectar la IA";
                break;
            case FALTAN_NOMBRES:
                texto = "Hay fotos sin nombre todavía.";
                accion = "Que la IA les ponga nombre";
                break;
            case ERROR:
                texto = detalle;
                accion = "Reintentar";
                break;
            default:
                banner.setVisibility(View.GONE);
                return;
        }
        banner.setVisibility(View.VISIBLE);
        bannerTexto.setText(texto);
        bannerAccion.setText(accion);
        bannerAccion.setVisibility(accion.isEmpty() ? View.GONE : View.VISIBLE);
        bannerBarra.setVisibility(girando ? View.VISIBLE : View.GONE);
        bannerIcono.setVisibility(girando ? View.GONE : View.VISIBLE);
        bannerIcono.color(estado == ERROR ? Ui.GRIS : Ui.ROJO_TEXTO);
    }

    private void accionBanner() {
        if (estado == LISTO) {
            guardarSucios();
            startActivity(new Intent(this, PreciosActivity.class));
            return;
        }
        if (estado == SIN_CLAVE || (estado == ERROR && Ajustes.de(this).iaClave().isEmpty())) {
            startActivity(new Intent(this, AjustesActivity.class).putExtra(AjustesActivity.EXTRA_IA, true));
            return;
        }
        List<Long> ids = new ArrayList<>();
        for (Producto p : pendientes) if (Textos.vacio(p.nombre) || estado == ERROR) ids.add(p.id);
        if (ids.isEmpty()) for (Producto p : pendientes) ids.add(p.id);
        analizar(ids);
    }

    // ───────────────────────── Tarjeta de cada producto ─────────────────────────

    private View tarjeta(Producto p, int indice) {
        String n = String.valueOf(indice + 1);
        LinearLayout card = ui.columna();
        card.setBackground(ui.forma(Ui.SUPERFICIE, 18, Ui.BORDE, 1));
        card.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));

        LinearLayout fila = ui.fila();
        fila.setGravity(Gravity.TOP);
        FrameLayout marco = new FrameLayout(this);
        ImageView foto = ui.foto(12, Ui.SUPERFICIE3);
        marco.addView(foto, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        Fotos.mostrar(this, foto, p.portada, false);
        if (p.numFotos > 1) {
            FrameLayout.LayoutParams pi = new FrameLayout.LayoutParams(Ui.WRAP, ui.dp(18), Gravity.END | Gravity.BOTTOM);
            pi.rightMargin = ui.dp(5);
            pi.bottomMargin = ui.dp(5);
            marco.addView(ui.insigniaFotos(p.numFotos), pi);
        }
        marco.setContentDescription("Fotos del producto " + n + " · id " + p.id + " (" + Textos.plural(Math.max(1, p.numFotos), "foto", "fotos") + "), abre el producto");
        marco.setOnClickListener(v -> {
            guardarSucios();
            startActivity(new Intent(this, ProductoActivity.class).putExtra(ProductoActivity.EXTRA_ID, p.id));
        });
        fila.addView(marco, ui.lpDp(92, 92));

        LinearLayout col = ui.columna();
        LinearLayout filaNombre = ui.fila();
        EditText nombre = ui.campo(pensando && Textos.vacio(p.nombre) ? "La IA está viendo la foto…" : "Nombre", 14, 500, 36, 10, Ui.CAMPO);
        nombre.setContentDescription("Nombre del producto " + n);
        nombre.setText(p.nombre);
        nombre.setEnabled(!pensando);
        nombre.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        nombre.addTextChangedListener(cambio(s -> {
            p.nombre = s;
            marcar(p);
        }));
        filaNombre.addView(nombre, Ui.lp(0, ui.dp(36), 1));
        View mas = ui.botonIcono(Icono.CERRAR, false, "Quitar o juntar el producto " + n);
        mas.setOnClickListener(v -> opciones(p, indice));
        filaNombre.addView(mas, Ui.margen(ui.lpDp(36, 36), ui.dp(4), 0, ui.dp(-6), 0));
        col.addView(filaNombre);

        LinearLayout fila2 = ui.fila();
        TextView cat = ui.unaLinea(Textos.vacio(p.categoria) ? "Categoría" : p.categoria, 12, 400, Textos.vacio(p.categoria) ? Ui.GRIS2 : Ui.TEXTO2);
        cat.setGravity(Gravity.CENTER_VERTICAL);
        cat.setPadding(ui.dp(10), 0, ui.dp(10), 0);
        cat.setMaxWidth(ui.dp(130));
        cat.setBackground(ui.toque(ui.forma(Ui.SUPERFICIE3, 10, 0, 0), 10, false));
        cat.setEnabled(!pensando);
        cat.setContentDescription("Categoría del producto " + n + ": " + (Textos.vacio(p.categoria) ? "sin categoría" : p.categoria));
        fila2.addView(cat, Ui.lp(Ui.WRAP, ui.dp(32)));

        LinearLayout precio = ui.fila();
        precio.setPadding(ui.dp(10), 0, ui.dp(6), 0);
        precio.addView(ui.texto("$", 13, 400, Ui.GRIS));
        EditText campoPrecio = new EditText(this);
        campoPrecio.setHint("Precio");
        campoPrecio.setHintTextColor(Ui.GRIS2);
        campoPrecio.setTextColor(Ui.TEXTO);
        campoPrecio.setTextSize(13);
        campoPrecio.setTypeface(Ui.fuente(500));
        campoPrecio.setBackground(null);
        campoPrecio.setSingleLine(true);
        campoPrecio.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        campoPrecio.setPadding(ui.dp(4), 0, 0, 0);
        campoPrecio.setText(Precios.paraEditar(p.precio));
        campoPrecio.setEnabled(!pensando);
        campoPrecio.setContentDescription("Precio del producto " + n);
        precio.addView(campoPrecio, Ui.lp(0, Ui.MATCH, 1));
        TextView auto = ui.texto("auto", 10, 500, Ui.GRIS2);
        auto.setContentDescription("Precio del producto " + n + " puesto por tus reglas");
        auto.setVisibility(p.precioAuto ? View.VISIBLE : View.GONE);
        precio.addView(auto, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(4), 0, ui.dp(2), 0));
        precio.setBackground(ui.forma(Ui.CAMPO, 10, p.precio == null ? Ui.ROJO : Ui.BORDE2, 1));
        campoPrecio.addTextChangedListener(cambio(s -> {
            if (poniendoPrecio) return;
            p.precio = Precios.leer(s);
            p.precioAuto = false;
            auto.setVisibility(View.GONE);
            precio.setBackground(ui.forma(Ui.CAMPO, 10, p.precio == null ? Ui.ROJO : Ui.BORDE2, 1));
            marcar(p);
        }));
        Runnable reprecio = () -> {
            ReglasPrecio reglas = Ajustes.de(this).reglasPrecio();
            if (reglas.precioInicial(p) || reglas.aplicar(p)) {
                poniendoPrecio = true;
                campoPrecio.setText(Precios.paraEditar(p.precio));
                poniendoPrecio = false;
                precio.setBackground(ui.forma(Ui.CAMPO, 10, Ui.BORDE2, 1));
            }
            auto.setVisibility(p.precioAuto ? View.VISIBLE : View.GONE);
        };
        fila2.addView(precio, Ui.margen(Ui.lp(0, ui.dp(32), 1), ui.dp(8), 0, 0, 0));
        col.addView(fila2, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(8), 0, 0));
        fila.addView(col, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(14), 0, 0, 0));
        card.addView(fila);
        cat.setOnClickListener(v -> elegirCategoria(p.categoria, c -> {
            p.categoria = c;
            cat.setText(Textos.vacio(c) ? "Categoría" : c);
            cat.setTextColor(Textos.vacio(c) ? Ui.GRIS2 : Ui.TEXTO2);
            reprecio.run();
            marcar(p);
        }));

        // Lo que registró la catalogadora: nivel y ficha técnica
        if (!pensando && (ReglasPrecio.nivelValido(p.nivel) || p.ficha.conDatos() || !Textos.vacio(p.nombre))) {
            LinearLayout filaFicha = ui.fila();
            boolean conNivel = ReglasPrecio.nivelValido(p.nivel);
            TextView chipNivel = ui.unaLinea(conNivel ? "Nivel " + p.nivel : "Sin nivel", 12, 500, conNivel ? Ui.TEXTO2 : Ui.GRIS2);
            chipNivel.setGravity(Gravity.CENTER);
            chipNivel.setPadding(ui.dp(10), 0, ui.dp(10), 0);
            chipNivel.setBackground(ui.toque(ui.forma(0x00000000, 10, Ui.BORDE2, 1), 10, false));
            chipNivel.setContentDescription("Nivel del producto " + n + ": " + (conNivel ? String.valueOf(p.nivel) : "sin nivel") + ", cambiar");
            chipNivel.setOnClickListener(v -> elegirNivel(p.nivel, nuevo -> {
                p.nivel = nuevo;
                boolean hay = ReglasPrecio.nivelValido(nuevo);
                chipNivel.setText(hay ? "Nivel " + nuevo : "Sin nivel");
                chipNivel.setTextColor(hay ? Ui.TEXTO2 : Ui.GRIS2);
                reprecio.run();
                marcar(p);
            }));
            filaFicha.addView(chipNivel, Ui.lp(Ui.WRAP, ui.dp(28)));
            String resumen = p.ficha.resumen(p.nombre);
            if (!p.ficha.confirmada) resumen = resumen.isEmpty() ? "Sin confirmar: revísalo" : "Sin confirmar · " + resumen;
            TextView ficha = ui.unaLinea(resumen.isEmpty() ? "Ver ficha técnica" : resumen, 12, 400, p.ficha.confirmada ? Ui.GRIS : Ui.ROJO_TEXTO);
            ficha.setContentDescription("Ficha técnica del producto " + n + ": " + (resumen.isEmpty() ? "vacía" : resumen) + ", abre el producto");
            ficha.setOnClickListener(v -> {
                guardarSucios();
                startActivity(new Intent(this, ProductoActivity.class).putExtra(ProductoActivity.EXTRA_ID, p.id));
            });
            filaFicha.addView(ficha, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(10), 0, 0, 0));
            card.addView(filaFicha, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(12), 0, 0));
        }

        // "Se parece a un producto que ya tienes. ¿Es otra foto del mismo?"
        Producto ex = p.sugerido > 0 ? Db.de(this).obtener(p.sugerido) : null;
        if (ex != null && !ex.pendiente) {
            TextView t = ui.texto("Se parece a «" + ex.nombreVisible() + "», que ya tienes. ¿Es otra foto del mismo?", 12, 400, Ui.GRIS);
            t.setLineSpacing(0, 1.3f);
            card.addView(t, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(12), 0, 0));
            LinearLayout botones = ui.fila();
            Ui.Boton si = ui.botonClaro("Sí, agregarla a sus fotos", 40);
            si.vista.setOnClickListener(v -> juntarConExistente(p, ex));
            botones.addView(si.vista, Ui.lp(0, ui.dp(40), 1));
            Ui.Boton no = ui.botonBorde("Es otro", 40, 0);
            no.vista.setOnClickListener(v -> {
                p.sugerido = 0;
                Db.de(this).guardar(p);
                pintar();
            });
            botones.addView(no.vista, Ui.margen(Ui.lp(Ui.WRAP, ui.dp(40)), ui.dp(8), 0, 0, 0));
            card.addView(botones, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(12), 0, 0));
        }
        return card;
    }

    interface AlCambiar {
        void texto(String s);
    }

    private static TextWatcher cambio(AlCambiar f) {
        return new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                f.texto(s.toString());
            }
        };
    }

    private void marcar(Producto p) {
        sucios.add(p.id);
        Tareas.cancelar(guardarCambios);
        Tareas.despues(guardarCambios, 600);
    }

    private void guardarSucios() {
        Tareas.cancelar(guardarCambios);
        if (sucios.isEmpty()) return;
        Db db = Db.de(this);
        for (long id : sucios) {
            Producto p = porId.get(id);
            if (p != null) db.guardar(p);
        }
        sucios.clear();
    }

    private void opciones(Producto p, int indice) {
        List<String> ops = new ArrayList<>();
        if (indice > 0) ops.add("Juntar con el de arriba (es el mismo producto)");
        ops.add("Quitar este producto");
        dialogo().setTitle(p.nombreVisible())
                .setItems(ops.toArray(new CharSequence[0]), (d, i) -> {
                    guardarSucios();
                    String op = ops.get(i);
                    Db db = Db.de(this);
                    if (op.startsWith("Juntar")) {
                        Producto arriba = pendientes.get(indice - 1);
                        db.moverFotos(p.id, arriba.id);
                        if (Textos.vacio(arriba.nombre)) arriba.nombre = p.nombre;
                        if (arriba.precio == null) {
                            arriba.precio = p.precio;
                            arriba.moneda = p.moneda;
                            arriba.precioAuto = p.precioAuto;
                        }
                        if (Textos.vacio(arriba.categoria)) arriba.categoria = p.categoria;
                        if (!arriba.ficha.conDatos()) arriba.ficha = p.ficha.copia();
                        else arriba.ficha.completarCon(p.ficha);
                        if (!ReglasPrecio.nivelValido(arriba.nivel)) arriba.nivel = p.nivel;
                        db.guardar(arriba);
                        db.borrar(p.id);
                    } else {
                        for (String a : db.borrar(p.id)) Fotos.borrar(this, a);
                    }
                    recargar();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void juntarConExistente(Producto p, Producto ex) {
        guardarSucios();
        Db db = Db.de(this);
        db.moverFotos(p.id, ex.id);
        db.borrar(p.id);
        avisoCorto("Se agregó a las fotos de " + ex.nombreVisible());
        recargar();
    }

    // ───────────────────────── Fotos nuevas ─────────────────────────

    /** Fotos compartidas desde la galería, WhatsApp u otra app ("Compartir → Catálogo MN"). */
    static List<Uri> desdeOtraApp(Intent i) {
        List<Uri> l = new ArrayList<>();
        if (i == null) return l;
        String accion = i.getAction();
        boolean uno = Intent.ACTION_SEND.equals(accion), varios = Intent.ACTION_SEND_MULTIPLE.equals(accion);
        if (!uno && !varios) return l;
        try {
            if (uno) {
                Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
                if (u != null) l.add(u);
            } else {
                ArrayList<Uri> us = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (us != null) for (Uri u : us) if (u != null && !l.contains(u)) l.add(u);
            }
        } catch (RuntimeException e) {
            Log.w(Tareas.TAG, "Datos compartidos raros", e);
        }
        ClipData clip = i.getClipData();
        if (l.isEmpty() && clip != null) {
            for (int k = 0; k < clip.getItemCount(); k++) {
                Uri u = clip.getItemAt(k).getUri();
                if (u != null && !l.contains(u)) l.add(u);
            }
        }
        return l;
    }

    @Override
    protected void fotosElegidas(List<Uri> fotos) {
        guardarSucios();
        importando = true;
        estado = IMPORTANDO;
        detalle = fotos.size() == 1 ? "Preparando tu foto…" : "Preparando " + fotos.size() + " fotos…";
        pintar();
        Context c = getApplicationContext();
        String moneda = Ajustes.de(this).moneda();
        Tareas.enFondo(() -> {
            List<Long> nuevos = new ArrayList<>();
            int fallidas = 0;
            Db db = Db.de(c);
            for (int k = 0; k < fotos.size(); k++) {
                Uri u = fotos.get(k);
                try {
                    Fotos.Nueva n = Fotos.importar(c, u);
                    Producto p = new Producto();
                    p.pendiente = true;
                    p.moneda = moneda;
                    db.crear(p);
                    db.agregarFoto(p.id, n.archivo, n.ancho, n.alto);
                    nuevos.add(p.id);
                } catch (Exception | OutOfMemoryError e) {
                    fallidas++;
                    Log.w(Tareas.TAG, "No se pudo importar " + u, e);
                } finally {
                    Base.borrarSiEsDeCamara(c, u);
                }
                final int hechas = k + 1;
                if (fotos.size() > 1) {
                    Tareas.principal(() -> {
                        if (vivo() && importando) {
                            detalle = "Preparando " + hechas + " de " + fotos.size() + " fotos…";
                            pintarBanner();
                        }
                    });
                }
            }
            return new Object[]{nuevos, fallidas};
        }, (res, e) -> {
            importando = false;
            detalle = "";
            if (!vivo()) return;
            estado = NADA;
            if (e != null) {
                aviso("No se pudieron agregar las fotos: " + Tareas.mensaje(e));
                recargar();
                return;
            }
            @SuppressWarnings("unchecked") List<Long> nuevos = (List<Long>) res[0];
            int fallidas = (Integer) res[1];
            if (fallidas > 0) aviso(fallidas == 1 ? "Una foto no se pudo abrir" : fallidas + " fotos no se pudieron abrir");
            recargar();
            if (!nuevos.isEmpty()) analizar(nuevos);
        });
    }

    private void analizar(List<Long> ids) {
        if (Ajustes.de(this).iaClave().isEmpty()) {
            estado = SIN_CLAVE;
            pintar();
            return;
        }
        guardarSucios();
        pensando = true;
        estado = PENSANDO;
        detalle = "";
        pintar();
        Context c = getApplicationContext();
        boolean buscar = Ajustes.de(this).iaBuscar();
        int lote = Ia.lote(this);
        detalle = buscar ? "La IA está viendo tus fotos e investigando cada artículo en internet…" : "La IA está viendo tus fotos…";
        pintarBanner();
        Tareas.enFondo(() -> Ia.analizar(c, ids, (h, t) -> Tareas.principal(() -> {
            if (vivo() && pensando && t > lote && h < t) {
                detalle = (buscar ? "La IA está investigando tus fotos… " : "La IA está viendo tus fotos… ") + h + " de " + t;
                pintarBanner();
            }
        })), (res, e) -> {
            pensando = false;
            detalle = "";
            if (e != null) {
                if (e instanceof Gemini.Falla && ((Gemini.Falla) e).claveMala) Ajustes.de(c).iaResultado(false);
                estado = ERROR;
                detalle = "La IA no pudo esta vez: " + Tareas.mensaje(e) + " Puedes escribir el nombre tú.";
            } else {
                estado = LISTO;
            }
            if (!vivo()) return;
            if (res != null && res.juntadas > 0) {
                avisoCorto(res.juntadas == 1 ? "La IA juntó 2 fotos del mismo producto" : "La IA juntó " + res.juntadas + " fotos repetidas de un mismo producto");
            }
            recargar();
        });
    }

    // ───────────────────────── Guardar ─────────────────────────

    private void guardarTodo() {
        guardarSucios();
        int sinNombre = 0;
        for (Producto p : pendientes) if (Textos.vacio(p.nombre)) sinNombre++;
        if (sinNombre > 0) {
            aviso(sinNombre == 1 ? "Falta el nombre de un producto" : "Falta el nombre de " + sinNombre + " productos");
            return;
        }
        Db db = Db.de(this);
        for (Producto p : pendientes) {
            p.pendiente = false;
            p.sugerido = 0;
            db.guardar(p);
        }
        int n = pendientes.size();
        avisoCorto(n == 1 ? "Producto guardado" : n + " productos guardados");
        pendientes.clear();
        porId.clear();
        finish();
    }
}
