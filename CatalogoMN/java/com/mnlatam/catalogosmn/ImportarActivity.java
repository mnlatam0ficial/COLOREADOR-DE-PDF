package com.mnlatam.catalogosmn;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.LruCache;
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
import java.util.List;

/**
 * "Importar de un PDF": eliges un catálogo o lista de precios en PDF (de la versión web, de esta app o de
 * otra tienda), se sacan sus artículos con foto y precio, la IA los cataloga (nombre oficial, ficha técnica y
 * nivel), el precio queda el del PDF o el de tus reglas, tú borras los que no quieras y los agregas al catálogo.
 */
public class ImportarActivity extends Base {
    static final String EXTRA_ELEGIR = "elegir";
    private static final int REQ_PDF = 941;

    private TextView subtitulo;
    private TextView descartar;
    private LinearLayout banner;
    private TextView bannerTexto;
    private TextView bannerAccion;
    private ProgressBar bannerBarra;
    private Icono bannerIcono;
    private LinearLayout tarjetas;
    private View vacio;
    private LinearLayout filaPrecios;
    private TextView chipPdf;
    private TextView chipReglas;
    /** true mientras el precio se escribe solo (por tus reglas): así no cuenta como escrito a mano. */
    private boolean poniendoPrecio;
    private LinearLayout barraDeshacer;
    private TextView textoDeshacer;
    private Ui.Boton agregar;

    private int estadoPintado = -1;
    private String firmaPintada = "";
    private ImportarPdf.Articulo quitado;
    private int quitadoEn;
    private final Runnable ocultarDeshacer = () -> {
        if (barraDeshacer != null) barraDeshacer.setVisibility(View.GONE);
        quitado = null;
    };
    private final Runnable guardarCambios = () -> Tareas.enFondo(() -> {
        Importacion.guardar(getApplicationContext());
        return null;
    }, null);

    private static LruCache<String, Bitmap> minis;

    @Override
    protected void onCreate(Bundle guardado) {
        super.onCreate(guardado);
        setContentView(construir());
        if (guardado == null) {
            Uri pdf = pdfDe(getIntent());
            if (pdf != null) recibir(pdf);
            else if (getIntent().getBooleanExtra(EXTRA_ELEGIR, false) && Importacion.sesion(this) == null && !Importacion.ocupado()) elegirPdf();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        Uri pdf = pdfDe(intent);
        if (pdf != null) recibir(pdf);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Importacion.escuchar(() -> {
            if (vivo()) refrescar(false);
        });
        refrescar(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        Importacion.escuchar(null);
        Tareas.cancelar(guardarCambios);
        if (Importacion.estado == Importacion.LISTO) Importacion.guardar(this);
    }

    // ───────────────────────── Pantalla ─────────────────────────

    private View construir() {
        LinearLayout raiz = ui.columna();
        raiz.setBackgroundColor(Ui.FONDO);

        LinearLayout cab = ui.fila();
        cab.setPadding(ui.dp(12), ui.dp(12), ui.dp(16), ui.dp(4));
        View atras = ui.botonIcono(Icono.ATRAS, false, "Volver");
        atras.setOnClickListener(v -> finish());
        cab.addView(atras);
        LinearLayout titulos = ui.columna();
        TextView titulo = ui.unaLinea("Importar de un PDF", 20, 500, Ui.TEXTO);
        titulo.setLetterSpacing(-0.01f);
        titulos.addView(titulo);
        subtitulo = ui.unaLinea("", 12, 400, Ui.GRIS);
        titulos.addView(subtitulo, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(3), 0, 0));
        cab.addView(titulos, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(4), 0, ui.dp(8), 0));
        descartar = ui.botonTexto("Descartar", Ui.GRIS);
        descartar.setOnClickListener(v -> confirmar("¿Descartar esta revisión?", "No se agrega nada a tu catálogo.", "Descartar", () -> {
            Importacion.descartar(this);
            refrescar(true);
        }));
        cab.addView(descartar);
        raiz.addView(cab);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout cuerpo = ui.columna();
        cuerpo.setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(24));

        banner = ui.fila();
        banner.setGravity(Gravity.TOP);
        banner.setBackground(ui.forma(Ui.SUPERFICIE, 14, Ui.BORDE, 1));
        banner.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        FrameLayout icono = new FrameLayout(this);
        bannerIcono = new Icono(this, Icono.DOCUMENTO, Ui.ROJO_TEXTO, 1.6f);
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
        tb.addView(bannerAccion);
        banner.addView(tb, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(12), 0, 0, 0));
        cuerpo.addView(banner, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 0, 0, ui.dp(14)));

        filaPrecios = ui.fila();
        filaPrecios.setGravity(Gravity.CENTER_VERTICAL);
        filaPrecios.addView(ui.texto("Precios", 13, 400, Ui.GRIS), Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(2), 0, 0, 0));
        chipPdf = ui.chip("Del PDF", true);
        chipPdf.setContentDescription("Precios del PDF");
        chipPdf.setOnClickListener(v -> {
            Importacion.cambiarPrecios(this, false);
            refrescar(true);
        });
        filaPrecios.addView(chipPdf);
        chipReglas = ui.chip("Mis reglas", false);
        chipReglas.setContentDescription("Precios de mis reglas");
        chipReglas.setOnClickListener(v -> {
            Importacion.cambiarPrecios(this, true);
            refrescar(true);
        });
        filaPrecios.addView(chipReglas, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(8), 0, 0, 0));
        filaPrecios.setVisibility(View.GONE);
        cuerpo.addView(filaPrecios, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 0, 0, ui.dp(14)));

        tarjetas = ui.columna();
        cuerpo.addView(tarjetas);
        vacio = construirVacio();
        cuerpo.addView(vacio);
        sv.addView(cuerpo);
        raiz.addView(sv, Ui.lp(Ui.MATCH, 0, 1));

        // "Quitaste «X» · Deshacer"
        barraDeshacer = ui.fila();
        barraDeshacer.setBackgroundColor(Ui.SUPERFICIE2);
        barraDeshacer.setPadding(ui.dp(20), ui.dp(10), ui.dp(12), ui.dp(10));
        textoDeshacer = ui.unaLinea("", 13, 400, Ui.TEXTO2);
        barraDeshacer.addView(textoDeshacer, Ui.lp(0, Ui.WRAP, 1));
        TextView deshacer = ui.botonTexto("Deshacer", Ui.ROJO_TEXTO);
        deshacer.setOnClickListener(v -> deshacer());
        barraDeshacer.addView(deshacer);
        barraDeshacer.setVisibility(View.GONE);
        raiz.addView(barraDeshacer);

        raiz.addView(ui.divisor(Ui.DIVISOR));
        LinearLayout barra = ui.barraAbajo();
        agregar = ui.botonRojo("Agregar al catálogo", 0);
        agregar.vista.setOnClickListener(v -> agregarTodo());
        barra.addView(agregar.vista, Ui.lp(Ui.MATCH, ui.dp(56)));
        raiz.addView(barra);
        return raiz;
    }

    private View construirVacio() {
        LinearLayout v = ui.columna();
        v.setPadding(0, ui.dp(8), 0, 0);
        TextView t = ui.texto("Elige un catálogo o una lista de precios en PDF: los de tu versión web, los de esta app o los de otra tienda. "
                + "Saco cada artículo con su foto, precio y descripción, la IA los cataloga (nombre oficial, ficha técnica y nivel), "
                + "y tú borras los que no quieras antes de agregarlos.", 14, 400, Ui.GRIS);
        t.setLineSpacing(0, 1.35f);
        v.addView(t);
        Ui.Boton elegir = ui.botonBorde("Elegir el PDF", 52, Icono.DOCUMENTO);
        elegir.vista.setOnClickListener(x -> elegirPdf());
        v.addView(elegir.vista, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(20), 0, 0));
        TextView nota = ui.texto("Los catálogos de la versión web y de esta app se leen sin IA. Los PDFs de otras tiendas los lee la IA.",
                12, 400, Ui.GRIS2);
        nota.setLineSpacing(0, 1.3f);
        v.addView(nota, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(14), 0, 0));
        return v;
    }

    // ───────────────────────── Estado ─────────────────────────

    private void refrescar(boolean forzar) {
        int estado = Importacion.estado;
        ImportarPdf.Sesion s = Importacion.sesion(this);
        if (s == null && estado == Importacion.LISTO) estado = Importacion.NADA;
        boolean trabajando = estado == Importacion.TRABAJANDO || estado == Importacion.GUARDANDO;
        List<ImportarPdf.Articulo> arts = Importacion.articulos(this);

        String sub = "";
        if (s != null && !Textos.vacio(s.archivo)) sub = s.archivo;
        if (s != null && !Textos.vacio(s.formato)) sub += (sub.isEmpty() ? "" : " · ") + s.formato;
        subtitulo.setText(sub);
        subtitulo.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
        descartar.setVisibility(s != null && !trabajando ? View.VISIBLE : View.GONE);

        pintarBanner(estado, s);
        vacio.setVisibility(estado == Importacion.NADA ? View.VISIBLE : View.GONE);
        ReglasPrecio reglas = Ajustes.de(this).reglasPrecio();
        boolean conReglas = reglas.activo && reglas.hayReglas() && s != null && !arts.isEmpty() && estado == Importacion.LISTO;
        filaPrecios.setVisibility(conReglas ? View.VISIBLE : View.GONE);
        if (conReglas) {
            boolean deReglas = s.preciosReglas;
            estiloChip(chipPdf, !deReglas);
            estiloChip(chipReglas, deReglas);
        }

        String firma = firma(arts, trabajando);
        if (forzar || estado != estadoPintado || !firma.equals(firmaPintada)) {
            estadoPintado = estado;
            firmaPintada = firma;
            tarjetas.removeAllViews();
            for (int i = 0; i < arts.size(); i++) {
                tarjetas.addView(tarjeta(arts.get(i), i, trabajando), Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, 0, 0, ui.dp(12)));
            }
        }
        pintarBoton(arts, trabajando || estado != Importacion.LISTO);
    }

    private static String firma(List<ImportarPdf.Articulo> arts, boolean trabajando) {
        StringBuilder sb = new StringBuilder(trabajando ? "T" : "L");
        for (ImportarPdf.Articulo a : arts) {
            sb.append(a.id).append(a.nombradoIa ? '1' : '0').append(a.duplicado ? '1' : '0').append(a.fotos.size())
                    .append(a.nivel).append(a.precioAuto ? 'a' : 'm').append(a.precio).append('|');
        }
        return sb.toString();
    }

    private void estiloChip(TextView t, boolean activo) {
        t.setTextColor(activo ? Ui.FONDO : Ui.TEXTO2);
        t.setTypeface(Ui.fuente(activo ? 500 : 400));
        t.setBackground(ui.toque(activo ? ui.forma(Ui.TEXTO, 17, 0, 0) : ui.forma(0x00000000, 17, Ui.BORDE, 1), 17, activo));
    }

    private void pintarBoton(List<ImportarPdf.Articulo> arts, boolean bloqueado) {
        int n = 0;
        for (ImportarPdf.Articulo a : arts) if (a.seAgrega()) n++;
        agregar.texto.setText(n == 0 ? "Agregar al catálogo" : n == 1 ? "Agregar 1 artículo" : "Agregar " + n + " artículos");
        agregar.activo(n > 0 && !bloqueado);
    }

    private void pintarBanner(int estado, ImportarPdf.Sesion s0) {
        ImportarPdf.Sesion s = s0 == null ? null : new ImportarPdf.Sesion();
        if (s != null) {
            s.archivo = s0.archivo;
            s.formato = s0.formato;
            s.articulos.addAll(Importacion.articulos(this));
        }
        String texto, accion = "";
        Runnable alTocar = null;
        boolean girando = false;
        String ia = Importacion.avisoIa;
        switch (estado) {
            case Importacion.TRABAJANDO:
                texto = Importacion.detalle;
                girando = true;
                accion = Importacion.detener ? "Deteniendo…" : "Detener";
                alTocar = () -> {
                    Importacion.detener = true;
                    refrescar(false);
                };
                break;
            case Importacion.GUARDANDO:
                texto = Importacion.detalle;
                girando = true;
                break;
            case Importacion.ERROR:
                texto = "No se pudo leer ese PDF: " + Importacion.error;
                accion = "Elegir otro PDF";
                alTocar = this::elegirPdf;
                break;
            case Importacion.LISTO: {
                List<ImportarPdf.Articulo> arts = s == null ? new ArrayList<>() : s.articulos;
                if (arts.isEmpty()) {
                    texto = "No encontré artículos en ese PDF."
                            + (Ajustes.de(this).iaClave().isEmpty() ? " Si es de otra tienda, conecta tu IA para que lo lea." : "");
                    accion = "Elegir otro PDF";
                    alTocar = this::elegirPdf;
                    break;
                }
                int sinIa = 0;
                for (ImportarPdf.Articulo a : arts) if (!a.nombradoIa) sinIa++;
                StringBuilder t = new StringBuilder(ImportarPdf.resumen(arts)).append(".\n");
                if (sinIa == 0) {
                    t.append("La IA catalogó cada artículo: nombre oficial, ficha técnica y nivel");
                    if (Importacion.busquedas > 0) t.append(" (buscó ").append(Textos.plural(Importacion.busquedas, "vez", "veces")).append(')');
                    t.append(". Revisa, borra los que no quieras y agrégalos.");
                } else if (Ajustes.de(this).iaClave().isEmpty()) {
                    t.append("Conecta tu IA y los cataloga: nombre oficial, ficha técnica y nivel. Si no, se quedan como venían en el PDF.");
                    accion = "Conectar la IA";
                    alTocar = () -> startActivity(new Intent(this, AjustesActivity.class).putExtra(AjustesActivity.EXTRA_IA, true));
                } else {
                    t.append(sinIa == arts.size() ? "Tienen el nombre como venía en el PDF." : sinIa + " todavía tienen el nombre del PDF.");
                    accion = "Que la IA los catalogue";
                    alTocar = () -> {
                        Importacion.nombrar(this);
                        refrescar(true);
                    };
                }
                if (!ia.isEmpty()) t.append("\n").append(ia);
                if (!Textos.vacio(Importacion.error)) t.append("\n").append(Importacion.error);
                texto = t.toString();
                break;
            }
            default:
                banner.setVisibility(View.GONE);
                return;
        }
        banner.setVisibility(View.VISIBLE);
        bannerTexto.setText(texto);
        bannerAccion.setText(accion);
        bannerAccion.setVisibility(accion.isEmpty() ? View.GONE : View.VISIBLE);
        final Runnable r = alTocar;
        bannerAccion.setOnClickListener(r == null ? null : v -> r.run());
        bannerBarra.setVisibility(girando ? View.VISIBLE : View.GONE);
        bannerIcono.setVisibility(girando ? View.GONE : View.VISIBLE);
        bannerIcono.color(estado == Importacion.ERROR ? Ui.GRIS : Ui.ROJO_TEXTO);
    }

    // ───────────────────────── Tarjeta de cada artículo ─────────────────────────

    private View tarjeta(ImportarPdf.Articulo a, int indice, boolean trabajando) {
        String n = String.valueOf(indice + 1);
        LinearLayout card = ui.columna();
        card.setBackground(ui.forma(Ui.SUPERFICIE, 18, Ui.BORDE, 1));
        card.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));

        LinearLayout fila = ui.fila();
        fila.setGravity(Gravity.TOP);
        FrameLayout marco = new FrameLayout(this);
        ImageView foto = ui.foto(12, Ui.SUPERFICIE3);
        marco.addView(foto, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        mostrar(foto, a.fotos.isEmpty() ? null : Importacion.foto(this, a.fotos.get(0)));
        if (a.fotos.size() > 1) {
            FrameLayout.LayoutParams pi = new FrameLayout.LayoutParams(Ui.WRAP, ui.dp(18), Gravity.END | Gravity.BOTTOM);
            pi.rightMargin = ui.dp(5);
            pi.bottomMargin = ui.dp(5);
            marco.addView(ui.insigniaFotos(a.fotos.size()), pi);
        }
        marco.setContentDescription("Artículo " + n + (a.fotos.isEmpty() ? ", sin foto" : ", " + Textos.plural(a.fotos.size(), "foto", "fotos"))
                + (a.pagina > 0 ? ", de la hoja " + a.pagina : ""));
        fila.addView(marco, ui.lpDp(84, 84));

        LinearLayout col = ui.columna();
        LinearLayout filaNombre = ui.fila();
        EditText nombre = ui.campo(trabajando && !a.nombradoIa ? "La IA está buscando el nombre…" : "Nombre", 14, 500, 36, 10, Ui.CAMPO);
        nombre.setText(a.nombreFinal());
        nombre.setEnabled(!trabajando);
        nombre.setContentDescription("Nombre del artículo " + n);
        nombre.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        filaNombre.addView(nombre, Ui.lp(0, ui.dp(36), 1));
        View quitar = ui.botonIcono(Icono.CERRAR, false, "Quitar el artículo " + n);
        quitar.setOnClickListener(v -> quitar(a));
        quitar.setEnabled(!trabajando);
        filaNombre.addView(quitar, Ui.margen(ui.lpDp(36, 36), ui.dp(4), 0, ui.dp(-6), 0));
        col.addView(filaNombre);

        // "En el PDF: «…»" (toca para regresar a ese nombre)
        TextView antes = ui.texto("", 12, 400, Ui.GRIS2);
        antes.setPadding(ui.dp(2), ui.dp(6), 0, 0);
        Runnable pintarAntes = () -> {
            boolean distinto = !Textos.vacio(a.nombrePdf) && !a.nombrePdf.trim().equals(a.nombreFinal());
            antes.setText(distinto ? "En el PDF: «" + Textos.corto(a.nombrePdf, 80) + "» · usar ese" : "");
            antes.setVisibility(distinto ? View.VISIBLE : View.GONE);
        };
        pintarAntes.run();
        antes.setOnClickListener(v -> {
            if (trabajando) return;
            a.nombre = a.nombrePdf;
            nombre.setText(a.nombrePdf);
            marcar();
        });
        col.addView(antes);
        nombre.addTextChangedListener(cambio(s -> {
            a.nombre = s;
            pintarAntes.run();
            marcar();
        }));

        LinearLayout fila2 = ui.fila();
        TextView cat = ui.unaLinea(Textos.vacio(a.categoria) ? "Categoría" : a.categoria, 12, 400, Textos.vacio(a.categoria) ? Ui.GRIS2 : Ui.TEXTO2);
        cat.setGravity(Gravity.CENTER_VERTICAL);
        cat.setPadding(ui.dp(10), 0, ui.dp(10), 0);
        cat.setMaxWidth(ui.dp(120));
        cat.setBackground(ui.toque(ui.forma(Ui.SUPERFICIE3, 10, 0, 0), 10, false));
        cat.setEnabled(!trabajando);
        cat.setContentDescription("Categoría del artículo " + n + ": " + (Textos.vacio(a.categoria) ? "sin categoría" : a.categoria));
        fila2.addView(cat, Ui.lp(Ui.WRAP, ui.dp(32)));

        LinearLayout precio = ui.fila();
        precio.setPadding(ui.dp(10), 0, ui.dp(6), 0);
        precio.addView(ui.texto("$", 13, 400, Ui.GRIS));
        EditText campoPrecio = new EditText(this);
        campoPrecio.setHint("Consultar");
        campoPrecio.setHintTextColor(Ui.GRIS2);
        campoPrecio.setTextColor(Ui.TEXTO);
        campoPrecio.setTextSize(13);
        campoPrecio.setTypeface(Ui.fuente(500));
        campoPrecio.setBackground(null);
        campoPrecio.setSingleLine(true);
        campoPrecio.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        campoPrecio.setPadding(ui.dp(4), 0, 0, 0);
        campoPrecio.setText(Precios.paraEditar(a.precio));
        campoPrecio.setEnabled(!trabajando);
        campoPrecio.setContentDescription("Precio del artículo " + n);
        precio.addView(campoPrecio, Ui.lp(0, Ui.MATCH, 1));
        TextView auto = ui.texto("auto", 10, 500, Ui.GRIS2);
        auto.setContentDescription("Precio del artículo " + n + " puesto por tus reglas");
        auto.setVisibility(a.precioAuto ? View.VISIBLE : View.GONE);
        precio.addView(auto, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(4), 0, 0, 0));
        TextView moneda = ui.texto("USD".equals(a.moneda) ? "USD" : "MXN", 11, 500, Ui.GRIS);
        moneda.setPadding(ui.dp(6), ui.dp(6), ui.dp(4), ui.dp(6));
        moneda.setContentDescription("Moneda del artículo " + n + ": " + moneda.getText() + ", toca para cambiar");
        moneda.setOnClickListener(v -> {
            if (trabajando) return;
            a.moneda = "USD".equals(a.moneda) ? "MXN" : "USD";
            a.precioManual = true;
            a.precioAuto = false;
            auto.setVisibility(View.GONE);
            moneda.setText(a.moneda);
            marcar();
        });
        precio.addView(moneda);
        campoPrecio.addTextChangedListener(cambio(s -> {
            if (poniendoPrecio) return;
            a.precio = Precios.leer(s);
            // Escrito por ti: tus reglas ya no lo tocan
            a.precioManual = true;
            a.precioAuto = false;
            auto.setVisibility(View.GONE);
            marcar();
        }));
        Runnable reprecio = () -> {
            ImportarPdf.Sesion ses = Importacion.sesion(this);
            List<ImportarPdf.Articulo> uno = new ArrayList<>();
            uno.add(a);
            if (ImportarPdf.ponerPrecios(uno, Ajustes.de(this).reglasPrecio(), ses != null && ses.preciosReglas) > 0) {
                poniendoPrecio = true;
                campoPrecio.setText(Precios.paraEditar(a.precio));
                poniendoPrecio = false;
                moneda.setText(a.moneda);
            }
            auto.setVisibility(a.precioAuto ? View.VISIBLE : View.GONE);
        };
        cat.setOnClickListener(v -> elegirCategoria(a.categoria, c -> {
            a.categoria = c;
            cat.setText(Textos.vacio(c) ? "Categoría" : c);
            cat.setTextColor(Textos.vacio(c) ? Ui.GRIS2 : Ui.TEXTO2);
            reprecio.run();
            marcar();
        }));
        precio.setBackground(ui.forma(Ui.CAMPO, 10, Ui.BORDE2, 1));
        fila2.addView(precio, Ui.margen(Ui.lp(0, ui.dp(32), 1), ui.dp(8), 0, 0, 0));
        col.addView(fila2, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(8), 0, 0));

        if (!a.disponible) {
            TextView agotado = ui.texto("Agotado en el PDF · tocar para ponerlo disponible", 12, 400, Ui.ROJO_TEXTO);
            agotado.setPadding(ui.dp(2), ui.dp(8), 0, 0);
            agotado.setOnClickListener(v -> {
                if (trabajando) return;
                a.disponible = true;
                agotado.setVisibility(View.GONE);
                marcar();
            });
            col.addView(agotado);
        }
        fila.addView(col, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(14), 0, 0, 0));
        card.addView(fila);

        // Lo que registró la catalogadora: nivel y ficha técnica
        if (a.nombradoIa || ReglasPrecio.nivelValido(a.nivel) || a.ficha.conDatos()) {
            LinearLayout filaFicha = ui.fila();
            boolean conNivel = ReglasPrecio.nivelValido(a.nivel);
            TextView chipNivel = ui.unaLinea(conNivel ? "Nivel " + a.nivel : "Sin nivel", 12, 500, conNivel ? Ui.TEXTO2 : Ui.GRIS2);
            chipNivel.setGravity(Gravity.CENTER);
            chipNivel.setPadding(ui.dp(10), 0, ui.dp(10), 0);
            chipNivel.setBackground(ui.toque(ui.forma(0x00000000, 10, Ui.BORDE2, 1), 10, false));
            chipNivel.setContentDescription("Nivel del artículo " + n + ": " + (conNivel ? String.valueOf(a.nivel) : "sin nivel") + ", cambiar");
            chipNivel.setOnClickListener(v -> {
                if (trabajando) return;
                elegirNivel(a.nivel, nuevo -> {
                    a.nivel = nuevo;
                    boolean hay = ReglasPrecio.nivelValido(nuevo);
                    chipNivel.setText(hay ? "Nivel " + nuevo : "Sin nivel");
                    chipNivel.setTextColor(hay ? Ui.TEXTO2 : Ui.GRIS2);
                    reprecio.run();
                    marcar();
                });
            });
            filaFicha.addView(chipNivel, Ui.lp(Ui.WRAP, ui.dp(28)));
            String resumen = a.ficha.resumen(a.nombreFinal());
            TextView ficha = ui.unaLinea(resumen.isEmpty() ? "Sin ficha técnica" : resumen, 12, 400, Ui.GRIS);
            ficha.setContentDescription("Ficha técnica del artículo " + n + ": " + (resumen.isEmpty() ? "vacía" : resumen));
            filaFicha.addView(ficha, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(10), 0, 0, 0));
            card.addView(filaFicha, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(12), 0, 0));
        }

        if (a.revisar && !trabajando) {
            TextView r = ui.texto("Revisa el nombre: este no se reconoció bien.", 12, 400, Ui.GRIS);
            r.setPadding(0, ui.dp(10), 0, 0);
            card.addView(r);
        }
        if (a.duplicado && !a.agregarIgual) {
            fila.setAlpha(0.5f);
            TextView t = ui.texto("Ya lo tienes en tu catálogo: no se agrega otra vez.", 12, 400, Ui.GRIS);
            t.setLineSpacing(0, 1.3f);
            card.addView(t, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(12), 0, 0));
            Ui.Boton igual = ui.botonClaro("Agregarlo igual", 40);
            igual.vista.setOnClickListener(v -> {
                a.agregarIgual = true;
                marcar();
                refrescar(true);
            });
            igual.activo(!trabajando);
            card.addView(igual.vista, Ui.margen(Ui.lp(Ui.WRAP, ui.dp(40)), 0, ui.dp(10), 0, 0));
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

    private void marcar() {
        Tareas.cancelar(guardarCambios);
        Tareas.despues(guardarCambios, 800);
        pintarBoton(Importacion.articulos(this), Importacion.estado != Importacion.LISTO);
    }

    /** Miniaturas en segundo plano (sin trabar la lista). */
    private void mostrar(ImageView v, File f) {
        if (f == null || !f.isFile()) {
            v.setImageDrawable(null);
            return;
        }
        if (minis == null) minis = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
            @Override
            protected int sizeOf(String k, Bitmap b) {
                return b.getByteCount();
            }
        };
        String clave = f.getPath();
        Bitmap ya = minis.get(clave);
        if (ya != null) {
            v.setImageBitmap(ya);
            return;
        }
        v.setTag(clave);
        Tareas.foto(() -> {
            Bitmap b = Fotos.leer(f, 220);
            if (b == null) return;
            Tareas.principal(() -> {
                minis.put(clave, b);
                if (clave.equals(v.getTag())) v.setImageBitmap(b);
            });
        });
    }

    // ───────────────────────── Quitar y deshacer ─────────────────────────

    private void quitar(ImportarPdf.Articulo a) {
        int i = Importacion.quitar(this, a);
        if (i < 0) return;
        quitado = a;
        quitadoEn = i;
        textoDeshacer.setText("Quitaste «" + Textos.corto(a.nombreFinal().isEmpty() ? "Sin nombre" : a.nombreFinal(), 40) + "»");
        barraDeshacer.setVisibility(View.VISIBLE);
        Tareas.cancelar(ocultarDeshacer);
        Tareas.despues(ocultarDeshacer, 6000);
        marcar();
        refrescar(true);
    }

    private void deshacer() {
        if (quitado == null) return;
        Importacion.regresar(this, quitado, quitadoEn);
        quitado = null;
        barraDeshacer.setVisibility(View.GONE);
        marcar();
        refrescar(true);
    }

    // ───────────────────────── Elegir el PDF ─────────────────────────

    private void elegirPdf() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        try {
            startActivityForResult(i, REQ_PDF);
        } catch (ActivityNotFoundException e) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE), REQ_PDF);
            } catch (ActivityNotFoundException e2) {
                aviso("No hay una app para elegir archivos en este celular");
            }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_PDF) {
            if (res == RESULT_OK && data != null && data.getData() != null) recibir(data.getData());
            return;
        }
        super.onActivityResult(req, res, data);
    }

    /** Un PDF compartido ("Compartir → Catálogo MN") o abierto con la app. */
    static Uri pdfDe(Intent i) {
        if (i == null) return null;
        if (Intent.ACTION_VIEW.equals(i.getAction())) return i.getData();
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            try {
                Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
                if (u != null) return u;
            } catch (RuntimeException ignorado) {
                // datos raros
            }
            if (i.getClipData() != null && i.getClipData().getItemCount() > 0) return i.getClipData().getItemAt(0).getUri();
        }
        return null;
    }

    private void recibir(Uri pdf) {
        if (Importacion.ocupado()) {
            aviso("Espera a que termine el PDF que se está leyendo");
            return;
        }
        ImportarPdf.Sesion s = Importacion.sesion(this);
        if (s != null && !s.articulos.isEmpty()) {
            dialogo().setTitle("Tienes una revisión sin terminar")
                    .setMessage((Textos.vacio(s.archivo) ? "" : s.archivo + ": ") + ImportarPdf.resumen(s.articulos)
                            + ". Si empiezas con el nuevo PDF, esa se descarta.")
                    .setPositiveButton("Empezar con el nuevo", (d, w) -> empezar(pdf))
                    .setNegativeButton("Seguir con la otra", null)
                    .show();
            return;
        }
        empezar(pdf);
    }

    private void empezar(Uri pdf) {
        Importacion.descartar(this);
        Importacion.empezar(this, pdf, nombreDe(pdf));
        refrescar(true);
    }

    private String nombreDe(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (!Textos.vacio(n)) return n;
            }
        } catch (RuntimeException ignorado) {
            // sin nombre
        }
        String s = u.getLastPathSegment();
        return s == null ? "" : s.substring(s.lastIndexOf('/') + 1);
    }

    // ───────────────────────── Agregar ─────────────────────────

    private void agregarTodo() {
        ImportarPdf.Sesion s = Importacion.sesion(this);
        if (s == null) return;
        int sinNombre = 0;
        for (ImportarPdf.Articulo a : Importacion.articulos(this)) if (a.seAgrega() && Textos.vacio(a.nombreFinal())) sinNombre++;
        if (sinNombre > 0) {
            aviso(sinNombre == 1 ? "A un artículo le falta el nombre" : "A " + sinNombre + " artículos les falta el nombre");
            return;
        }
        Tareas.cancelar(guardarCambios);
        Importacion.guardar(this);
        Importacion.agregar(this, (n, e) -> {
            if (!vivo()) return;
            if (e != null) {
                aviso("No se pudieron agregar todos: " + Tareas.mensaje(e) + " Lo que falta sigue aquí.");
                refrescar(true);
                return;
            }
            avisoCorto(n == 1 ? "1 artículo agregado a tu catálogo" : n + " artículos agregados a tu catálogo");
            finish();
        });
        refrescar(true);
    }
}
