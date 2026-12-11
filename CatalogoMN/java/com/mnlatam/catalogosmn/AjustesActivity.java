package com.mnlatam.catalogosmn;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/** Ajustes: tu negocio, estilo del PDF, respaldo semanal, la IA (Claude, ChatGPT o Gemini), Luis Agent y tus datos. */
public class AjustesActivity extends Base {
    static final String EXTRA_RESTAURAR = "restaurar";
    static final String EXTRA_IA = "ia";
    private static final int REQ_RESTAURAR = 930;
    private static final int REQ_LOGO = 931;
    static final String VERSION = "1.4";

    private Ajustes a;
    private ImageView logo;
    private TextView negocio;
    private TextView whatsapp;
    private TextView rojo;
    private TextView negro;
    private TextView nombreIa;
    private View puntoIa;
    private TextView estadoIa;
    private TextView subLuis;
    private TextView subPrecios;
    private TextView ultimoRespaldo;
    private Switch swRespaldo;
    private Switch swBuscar;
    private Switch swLuis;
    /** true mientras pintar() acomoda los interruptores: así no se disparan sus acciones. */
    private boolean pintando;

    @Override
    protected void onCreate(Bundle guardado) {
        super.onCreate(guardado);
        a = Ajustes.de(this);
        setContentView(construir());
        pintar();
        if (guardado == null) {
            if (getIntent().getBooleanExtra(EXTRA_RESTAURAR, false)) elegirRespaldo();
            else if (getIntent().getBooleanExtra(EXTRA_IA, false)) editarIa();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        pintar();
    }

    private View construir() {
        LinearLayout raiz = ui.columna();
        raiz.setBackgroundColor(Ui.FONDO);
        LinearLayout cab = ui.fila();
        cab.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(4));
        View atras = ui.botonIcono(Icono.ATRAS, false, "Volver");
        atras.setOnClickListener(v -> finish());
        cab.addView(atras);
        cab.addView(ui.texto("Ajustes", 20, 500, Ui.TEXTO), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(4), 0, 0, 0));
        raiz.addView(cab);

        ScrollView sv = new ScrollView(this);
        LinearLayout c = ui.columna();
        c.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(28));

        // Tu negocio
        LinearLayout perfil = ui.fila();
        perfil.setBackground(ui.toque(ui.forma(Ui.SUPERFICIE, 18, Ui.BORDE, 1), 18, false));
        perfil.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        logo = ui.foto(14, Ui.SUPERFICIE2);
        perfil.addView(logo, ui.lpDp(52, 52));
        LinearLayout tp = ui.columna();
        negocio = ui.unaLinea("", 16, 500, Ui.TEXTO);
        whatsapp = ui.unaLinea("", 13, 400, Ui.GRIS);
        tp.addView(negocio);
        tp.addView(whatsapp, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(5), 0, 0));
        perfil.addView(tp, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(14), 0, ui.dp(8), 0));
        perfil.addView(new Icono(this, Icono.DERECHA, Ui.GRIS, 1.8f), ui.lpDp(18, 18));
        perfil.setOnClickListener(v -> editarNegocio());
        c.addView(perfil);

        // Estilo del PDF
        c.addView(ui.seccion("ESTILO DEL PDF"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(22), 0, 0));
        LinearLayout estilos = ui.fila();
        estilos.setBackground(ui.forma(Ui.SUPERFICIE, 14, Ui.BORDE, 1));
        estilos.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        rojo = opcionEstilo("Rojo", Ui.ROJO, 0);
        negro = opcionEstilo("Negro premium", Ui.FONDO, Ui.GRIS2);
        rojo.setOnClickListener(v -> {
            a.texto(Ajustes.ESTILO, "rojo");
            pintar();
        });
        negro.setOnClickListener(v -> {
            a.texto(Ajustes.ESTILO, "negro");
            pintar();
        });
        estilos.addView(rojo, Ui.lp(0, ui.dp(42), 1));
        estilos.addView(negro, Ui.lp(0, ui.dp(42), 1));
        c.addView(estilos);

        // Automático
        c.addView(ui.seccion("AUTOMÁTICO"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(22), 0, 0));
        LinearLayout auto = ui.tarjeta(16);
        View filaRespaldo = filaInterruptor("Respaldo cada semana", "Una copia en Descargas, sin acordarte", a.respaldoSemanal(), si -> {
            a.si(Ajustes.RESPALDO_SEMANAL, si);
            if (si) conDescargas(() -> { });
        });
        swRespaldo = (Switch) filaRespaldo.getTag();
        auto.addView(filaRespaldo);
        c.addView(auto);

        // Inteligencia artificial
        c.addView(ui.seccion("INTELIGENCIA ARTIFICIAL"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(22), 0, 0));
        LinearLayout ia = ui.fila();
        ia.setBackground(ui.toque(ui.forma(Ui.SUPERFICIE, 16, Ui.BORDE, 1), 16, false));
        ia.setPadding(ui.dp(14), 0, ui.dp(12), 0);
        ia.setMinimumHeight(ui.dp(56));
        nombreIa = ui.texto("", 15, 400, Ui.TEXTO);
        ia.addView(nombreIa, Ui.lp(0, Ui.WRAP, 1));
        puntoIa = ui.punto(Ui.VERDE, 7);
        ia.addView(puntoIa);
        estadoIa = ui.texto("", 13, 400, Ui.TEXTO2);
        ia.addView(estadoIa, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(6), 0, ui.dp(8), 0));
        ia.addView(new Icono(this, Icono.DERECHA, Ui.GRIS, 1.8f), ui.lpDp(18, 18));
        ia.setOnClickListener(v -> editarIa());
        c.addView(ia);
        LinearLayout busqueda = ui.tarjeta(16);
        View filaBuscar = filaInterruptor("Investigar en internet",
                "La IA confirma qué es cada artículo (modelo, código, año) y su nivel. Claude y ChatGPT cobran centavos por búsqueda; "
                        + "Gemini trae búsquedas gratis cada mes", a.iaBuscar(), si -> a.si(Ajustes.IA_BUSCAR, si));
        swBuscar = (Switch) filaBuscar.getTag();
        busqueda.addView(filaBuscar);
        c.addView(busqueda, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(10), 0, 0));

        // Precios automáticos
        c.addView(ui.seccion("PRECIOS"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(22), 0, 0));
        LinearLayout precios = ui.tarjeta(16);
        LinearLayout p1 = filaAccion("Precios automáticos", "");
        subPrecios = (TextView) ((LinearLayout) p1.getChildAt(0)).getChildAt(1);
        p1.setOnClickListener(v -> startActivity(new Intent(this, PreciosActivity.class)));
        precios.addView(p1);
        c.addView(precios);

        // Luis Agent
        c.addView(ui.seccion("LUIS AGENT"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(22), 0, 0));
        LinearLayout luis = ui.tarjeta(16);
        LinearLayout l1 = filaAccion("Que Luis Agent use tu catálogo", "");
        subLuis = (TextView) ((LinearLayout) l1.getChildAt(0)).getChildAt(1);
        l1.setOnClickListener(v -> ensenarLuis());
        luis.addView(l1);
        luis.addView(ui.divisor(Ui.BORDE));
        LinearLayout l2 = filaAccion("Pasar mis precios a Luis Agent", "A su Lista de precios, la que usa en tus borradores");
        l2.setOnClickListener(v -> {
            if (luisInstalado()) LuisAgent.pasarPrecios(this);
        });
        luis.addView(l2);
        luis.addView(ui.divisor(Ui.BORDE));
        View filaLuis = filaInterruptor("Leer precios directo", "Deja que apps con tu misma firma, como Luis Agent, lean tus productos y precios",
                a.preciosLuis(), si -> a.si(Ajustes.PRECIOS_LUIS, si));
        swLuis = (Switch) filaLuis.getTag();
        luis.addView(filaLuis);
        c.addView(luis);

        // Tus datos
        c.addView(ui.seccion("TUS DATOS"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(22), 0, 0));
        LinearLayout datos = ui.tarjeta(16);
        LinearLayout r1 = ui.columna();
        r1.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        r1.setMinimumHeight(ui.dp(52));
        r1.addView(ui.texto("Respaldar ahora", 15, 400, Ui.TEXTO));
        ultimoRespaldo = ui.texto("", 12, 400, Ui.GRIS);
        r1.addView(ultimoRespaldo, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(5), 0, 0));
        r1.setBackground(ui.toque(ui.forma(0x00000000, 16, 0, 0), 16, false));
        r1.setOnClickListener(v -> respaldarAhora());
        datos.addView(r1);
        datos.addView(ui.divisor(Ui.BORDE));
        LinearLayout r2 = ui.columna();
        r2.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        r2.addView(ui.texto("Restaurar un respaldo", 15, 400, Ui.TEXTO));
        r2.addView(ui.texto("El .zip de esta app o el .json de la versión web", 12, 400, Ui.GRIS),
                Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(5), 0, 0));
        r2.setBackground(ui.toque(ui.forma(0x00000000, 16, 0, 0), 16, false));
        r2.setOnClickListener(v -> elegirRespaldo());
        datos.addView(r2);
        datos.addView(ui.divisor(Ui.BORDE));
        LinearLayout r3 = ui.columna();
        r3.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        r3.addView(ui.texto("Volver a los ajustes recomendados", 15, 400, Ui.TEXTO));
        r3.addView(ui.texto("Estilo, respaldo semanal, búsqueda en internet y Luis Agent. No borra productos, claves ni precios", 12, 400, Ui.GRIS),
                Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(5), 0, 0));
        r3.setBackground(ui.toque(ui.forma(0x00000000, 16, 0, 0), 16, false));
        r3.setOnClickListener(v -> restablecer());
        datos.addView(r3);
        c.addView(datos);

        TextView pie = ui.texto("Catálogo MN " + VERSION + " · Tus productos y fotos viven solo en este celular.", 12, 400, Ui.GRIS2);
        pie.setLineSpacing(0, 1.3f);
        c.addView(pie, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), ui.dp(2), ui.dp(24), 0, 0));

        sv.addView(c);
        raiz.addView(sv, Ui.lp(Ui.MATCH, 0, 1));
        return raiz;
    }

    private TextView opcionEstilo(String texto, int color, int borde) {
        TextView t = ui.texto(texto, 14, 400, Ui.GRIS);
        t.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable punto = ui.circulo(color, borde, borde == 0 ? 0 : 1);
        punto.setSize(ui.dp(12), ui.dp(12));
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(punto, null, null, null);
        t.setCompoundDrawablePadding(ui.dp(8));
        t.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        return t;
    }

    interface AlCambiar {
        void cambio(boolean si);
    }

    /** Fila que se toca: título + texto chico + flecha. El texto chico es el hijo 1 de la columna (hijo 0). */
    private LinearLayout filaAccion(String titulo, String sub) {
        LinearLayout l = ui.fila();
        l.setPadding(ui.dp(14), ui.dp(12), ui.dp(12), ui.dp(12));
        l.setMinimumHeight(ui.dp(60));
        l.setBackground(ui.toque(ui.forma(0x00000000, 16, 0, 0), 16, false));
        LinearLayout t = ui.columna();
        t.addView(ui.texto(titulo, 15, 400, Ui.TEXTO));
        TextView s = ui.texto(sub, 12, 400, Ui.GRIS);
        s.setLineSpacing(0, 1.2f);
        t.addView(s, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(4), 0, 0));
        l.addView(t, Ui.lp(0, Ui.WRAP, 1));
        l.addView(new Icono(this, Icono.DERECHA, Ui.GRIS, 1.8f), Ui.margen(ui.lpDp(18, 18), ui.dp(10), 0, 0, 0));
        return l;
    }

    private View filaInterruptor(String titulo, String sub, boolean valor, AlCambiar alCambiar) {
        LinearLayout l = ui.fila();
        l.setPadding(ui.dp(14), ui.dp(10), ui.dp(10), ui.dp(10));
        l.setMinimumHeight(ui.dp(64));
        LinearLayout t = ui.columna();
        t.addView(ui.texto(titulo, 15, 400, Ui.TEXTO));
        TextView s = ui.texto(sub, 12, 400, Ui.GRIS);
        s.setLineSpacing(0, 1.2f);
        t.addView(s, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(4), 0, 0));
        l.addView(t, Ui.lp(0, Ui.WRAP, 1));
        Switch sw = ui.interruptor(valor);
        sw.setOnCheckedChangeListener((b, si) -> {
            if (!pintando) alCambiar.cambio(si);
        });
        l.addView(sw, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(12), 0, 0, 0));
        l.setTag(sw);
        return l;
    }

    /** Pone el interruptor como está guardado (después de restaurar un respaldo o de volver a lo recomendado). */
    private void acomodar(Switch sw, boolean valor) {
        if (sw == null || sw.isChecked() == valor) return;
        pintando = true;
        try {
            sw.setChecked(valor);
        } finally {
            pintando = false;
        }
    }

    private void restablecer() {
        confirmar("¿Volver a los ajustes recomendados?",
                "PDF en negro premium, respaldo cada semana, investigar en internet, que Luis Agent lea tus precios "
                        + "y mandar solo lo disponible.\n\nTu negocio, WhatsApp, logo, mensaje, claves de IA, reglas de precio y productos no cambian.",
                "Restablecer", () -> {
                    a.restablecer();
                    pintar();
                    if (a.respaldoSemanal()) conDescargas(() -> { });
                    aviso("Listo: ajustes recomendados");
                });
    }

    private void pintar() {
        negocio.setText(a.negocio());
        String wa = Textos.numeroBonito(a.whatsapp());
        whatsapp.setText(wa.isEmpty() ? "Toca para poner tu WhatsApp" : "WhatsApp " + wa);
        whatsapp.setTextColor(wa.isEmpty() || Textos.faltaLada(a.whatsapp()) ? Ui.ROJO_TEXTO : Ui.GRIS);
        if (Textos.faltaLada(a.whatsapp())) whatsapp.setText("WhatsApp " + wa + " · falta la lada del país");
        boolean esRojo = "rojo".equals(a.estilo());
        estilo(rojo, esRojo);
        estilo(negro, !esRojo);
        acomodar(swRespaldo, a.respaldoSemanal());
        acomodar(swBuscar, a.iaBuscar());
        acomodar(swLuis, a.preciosLuis());
        String prov = a.iaProveedor();
        nombreIa.setText(IaNube.nombre(prov));
        Boolean ok = a.iaOk();
        if (a.iaClave().isEmpty()) {
            estadoIa.setText("Sin conectar");
            puntoIa.setBackground(ui.circulo(Ui.APAGADO, 0, 0));
        } else if (ok == null) {
            estadoIa.setText("Sin probar");
            puntoIa.setBackground(ui.circulo(Ui.GRIS, 0, 0));
        } else if (!ok) {
            estadoIa.setText("Revisa la clave");
            puntoIa.setBackground(ui.circulo(Ui.ROJO, 0, 0));
        } else {
            estadoIa.setText("Conectada");
            puntoIa.setBackground(ui.circulo(Ui.VERDE, 0, 0));
        }
        estadoIa.setContentDescription(IaNube.nombre(prov) + ": " + estadoIa.getText());
        boolean hayLuis = LuisAgent.instalado(this);
        subLuis.setText(hayLuis ? "Le enseña a buscar, ver fotos, nombrarlas, cambiar precios y mandar"
                : "Luis Agent no está instalado en este celular");
        subLuis.setTextColor(hayLuis ? Ui.GRIS : Ui.ROJO_TEXTO);
        ultimoRespaldo.setText("Último respaldo: " + Textos.hace(a.ultimoRespaldo(), System.currentTimeMillis()));
        ReglasPrecio rp = a.reglasPrecio();
        int nNivel = 0, nCat = 0;
        for (int i = 1; i <= ReglasPrecio.NIVELES; i++) if (rp.porNivel[i] != null) nNivel++;
        for (ReglasPrecio.Categoria k : rp.categorias) if (!k.vacia()) nCat++;
        if (!rp.hayReglas()) subPrecios.setText("Tu precio en MXN por nivel o categoría: la IA dice el nivel y tus reglas ponen el precio");
        else if (!rp.activo) subPrecios.setText("Apagados · " + Textos.plural(nNivel + nCat, "regla guardada", "reglas guardadas"));
        else subPrecios.setText(Textos.plural(nNivel, "nivel", "niveles") + " y " + Textos.plural(nCat, "categoría", "categorías") + " con precio");
        Tareas.enFondo(() -> Fotos.leer(Fotos.logo(this), 160), (b, e) -> {
            if (b != null && vivo()) logo.setImageBitmap(b);
        });
    }

    private void estilo(TextView t, boolean activo) {
        t.setBackground(activo ? ui.forma(Ui.BORDE, 10, 0, 0) : null);
        t.setTextColor(activo ? Ui.TEXTO : Ui.GRIS);
        t.setTypeface(Ui.fuente(activo ? 500 : 400));
    }

    // ───────────────────────── Tu negocio ─────────────────────────

    private void editarNegocio() {
        CharSequence[] ops = {
                "Nombre del negocio: " + a.negocio(),
                "WhatsApp: " + (a.whatsapp().isEmpty() ? "sin poner" : Textos.numeroBonito(a.whatsapp())),
                "Descripción de la portada" + (a.descripcion().isEmpty() ? ": sin poner" : ""),
                "Cambiar logo",
                "Moneda de los productos nuevos: " + a.moneda(),
                "Mensaje al mandar el PDF"};
        dialogo().setTitle("Tu negocio").setItems(ops, (d, i) -> {
            switch (i) {
                case 0:
                    pedirTexto("Nombre del negocio", "Ej. MN LATAM (la primera palabra sale en rojo)", a.negocio(),
                            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, t -> {
                                a.texto(Ajustes.NEGOCIO, t);
                                pintar();
                            });
                    break;
                case 1:
                    pedirTexto("WhatsApp con lada del país", "Ej. 52 55 1234 5678", a.whatsapp(), InputType.TYPE_CLASS_PHONE, t -> {
                        a.texto(Ajustes.WHATSAPP, Textos.soloDigitos(t));
                        pintar();
                        if (Textos.faltaLada(t)) {
                            aviso("Agrega la lada de tu país al principio (52 para México): sin ella el botón de WhatsApp del PDF no abre el chat.");
                        }
                    });
                    break;
                case 2:
                    pedirTexto("Descripción de la portada", "Ej. Tenis y ropa originales. Envíos a todo México.", a.descripcion(),
                            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE, t -> {
                                a.texto(Ajustes.DESCRIPCION, t);
                                pintar();
                            });
                    break;
                case 3:
                    Intent li = new Intent(Intent.ACTION_GET_CONTENT);
                    li.setType("image/*");
                    li.addCategory(Intent.CATEGORY_OPENABLE);
                    try {
                        startActivityForResult(li, REQ_LOGO);
                    } catch (ActivityNotFoundException e) {
                        aviso("No hay galería para elegir el logo");
                    }
                    break;
                case 4:
                    dialogo().setTitle("Moneda").setItems(new CharSequence[]{"MXN (peso mexicano)", "USD (dólar)"}, (x, k) -> {
                        a.texto(Ajustes.MONEDA, k == 0 ? "MXN" : "USD");
                        avisoCorto("Los productos nuevos saldrán en " + (k == 0 ? "MXN" : "USD"));
                    }).show();
                    break;
                default:
                    pedirTexto("Mensaje al mandar el PDF", "Hola, te comparto nuestro catálogo", a.mensaje(),
                            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, t -> a.texto(Ajustes.MENSAJE, t));
                    break;
            }
        }).setNegativeButton("Cerrar", null).show();
    }

    private void cambiarLogo(Uri uri) {
        Base.Espera espera = espera("Poniendo tu logo…");
        Context c = getApplicationContext();
        Tareas.enFondo(() -> {
            // Se copia primero y se lee reducida: una foto de 12 MP completa no cabe en memoria
            File tmp = new File(c.getCacheDir(), "logo_" + System.nanoTime() + ".tmp");
            Bitmap b;
            try {
                try (InputStream in = c.getContentResolver().openInputStream(uri);
                     java.io.OutputStream out = new java.io.FileOutputStream(tmp)) {
                    if (in == null) throw new IOException("No se pudo abrir la imagen");
                    Fotos.copiar(in, out);
                }
                b = Fotos.leer(tmp, 900);
            } finally {
                tmp.delete();
            }
            if (b == null) throw new IOException("Esa imagen no se pudo leer");
            // Cuadrado, con el color de la esquina de fondo, para que en la portada no se corte
            int lado = Math.max(b.getWidth(), b.getHeight());
            int fondo = b.getPixel(0, 0);
            if (Color.alpha(fondo) < 250) fondo = Ui.FONDO;
            Bitmap cuadro = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(cuadro);
            cv.drawColor(fondo);
            cv.drawBitmap(b, (lado - b.getWidth()) / 2f, (lado - b.getHeight()) / 2f, new Paint(Paint.FILTER_BITMAP_FLAG));
            b.recycle();
            Bitmap listo = Fotos.transformar(cuadro, 800, 0, false);
            Fotos.guardarJpeg(listo, Fotos.logo(c), 92);
            if (listo != cuadro) listo.recycle();
            cuadro.recycle();
            return Boolean.TRUE;
        }, (r, e) -> {
            espera.cerrar();
            if (!vivo()) return;
            if (e != null) aviso("No se pudo poner el logo: " + Tareas.mensaje(e));
            pintar();
        });
    }

    // ───────────────────────── Inteligencia artificial ─────────────────────────

    /** Elegir Claude, ChatGPT o Gemini (las mismas de Luis Agent) y pegar la clave. Si pegas una clave, se reconoce sola. */
    private void editarIa() {
        final String[] elegido = {a.iaProveedor()};
        LinearLayout caja = ui.columna();
        caja.setPadding(ui.dp(22), ui.dp(6), ui.dp(22), 0);
        TextView info = ui.texto("La IA pone nombre, categoría y descripción a tus fotos y junta las del mismo producto. "
                + "Puedes pegar la misma clave que usas en Luis Agent (DeepSeek no sirve aquí: no ve fotos).", 13, 400, Ui.GRIS);
        info.setLineSpacing(0, 1.3f);
        caja.addView(info);
        LinearLayout chips = ui.fila();
        caja.addView(chips, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(14), 0, 0));
        TextView nota = ui.texto("", 12, 400, Ui.GRIS);
        nota.setLineSpacing(0, 1.25f);
        caja.addView(nota, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(10), 0, 0));
        TextView abrir = ui.texto("", 14, 500, Ui.ROJO_TEXTO);
        abrir.setPadding(0, ui.dp(10), 0, ui.dp(12));
        abrir.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(IaNube.paginaClave(elegido[0]))));
            } catch (ActivityNotFoundException e) {
                aviso("No hay navegador para abrir la página");
            }
        });
        caja.addView(abrir);
        EditText clave = ui.campo("Pega tu clave aquí", 15, 400, 48, 12, Ui.SUPERFICIE);
        clave.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        caja.addView(clave, Ui.lp(Ui.MATCH, ui.dp(48)));

        AlertDialog d = dialogo().setTitle("Inteligencia artificial").setView(caja)
                .setPositiveButton("Guardar y probar", (x, i) -> probarIa(elegido[0], clave.getText().toString().trim()))
                .setNegativeButton("Cancelar", null)
                .setNeutralButton("Quitar", (x, i) -> {
                    a.quitarIa(elegido[0]);
                    avisoCorto("Clave de " + IaNube.nombre(elegido[0]) + " quitada");
                    pintar();
                })
                .create();
        final Runnable[] repintar = new Runnable[1];
        repintar[0] = () -> {
            String p = elegido[0];
            chips.removeAllViews();
            for (String q : IaNube.TODAS) {
                TextView ch = ui.chip(IaNube.nombre(q), q.equals(p));
                ch.setContentDescription(IaNube.nombre(q) + (q.equals(p) ? ", elegida" : ""));
                ch.setOnClickListener(v -> {
                    if (q.equals(elegido[0])) return;
                    elegido[0] = q;
                    clave.setText(a.clave(q));
                    repintar[0].run();
                });
                chips.addView(ch, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, 0, ui.dp(8), 0));
            }
            nota.setText(IaNube.nota(p));
            abrir.setText("Sacar mi clave de " + IaNube.empresa(p));
            android.widget.Button quitar = d.getButton(DialogInterface.BUTTON_NEUTRAL);
            if (quitar != null) quitar.setVisibility(a.clave(p).isEmpty() ? View.GONE : View.VISIBLE);
        };
        clave.setText(a.clave(elegido[0]));
        // Al pegar una clave se elige sola su IA (sk-ant- = Claude, sk- = ChatGPT, AIza = Gemini)
        clave.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence t, int i, int n, int m) {
            }

            @Override
            public void onTextChanged(CharSequence t, int i, int n, int m) {
            }

            @Override
            public void afterTextChanged(Editable t) {
                String de = IaNube.deClave(t.toString());
                if (de != null && !de.equals(elegido[0])) {
                    elegido[0] = de;
                    repintar[0].run();
                }
            }
        });
        d.setOnShowListener(x -> repintar[0].run());
        repintar[0].run();
        d.show();
    }

    private void probarIa(String elegida, String clave) {
        if (clave.isEmpty()) {
            aviso("Pega tu clave primero");
            return;
        }
        String deClave = IaNube.deClave(clave);
        final String prov = deClave != null ? deClave : elegida;
        a.ponerIa(prov, clave);
        pintar();
        String nombre = IaNube.nombre(prov);
        Base.Espera espera = espera("Probando la clave de " + nombre + "…");
        Tareas.enFondo(() -> IaNube.probar(prov, clave), (modelo, e) -> {
            espera.cerrar();
            Gemini.Falla f = e instanceof Gemini.Falla ? (Gemini.Falla) e : null;
            if (e == null) {
                a.ponerModelo(prov, modelo);
                a.iaResultado(true);
                if (vivo()) avisoCorto(nombre + " conectada");
            } else if (f != null && f.claveMala) {
                a.iaResultado(false);
                if (vivo()) aviso(Tareas.mensaje(e));
            } else if (vivo()) {
                aviso((f != null && f.sinSaldo ? "" : "La clave quedó guardada, pero no pude probarla ahora: ") + Tareas.mensaje(e));
            }
            if (vivo()) pintar();
        });
    }

    // ───────────────────────── Luis Agent ─────────────────────────

    private boolean luisInstalado() {
        if (LuisAgent.instalado(this)) return true;
        aviso("Luis Agent no está instalado en este celular");
        return false;
    }

    /** La frase «Recuerda que…» que le enseña a Luis Agent los comandos de Catálogo MN. */
    private void ensenarLuis() {
        String frase = LuisAgent.recuerda();
        LinearLayout caja = ui.columna();
        caja.setPadding(ui.dp(22), ui.dp(6), ui.dp(22), 0);
        TextView info = ui.texto("Mándale esta frase a Luis Agent una sola vez. Con eso aprende a usar tu catálogo: busca productos, "
                + "ve las fotos, les pone nombre y precio, cambia precios, marca agotados y manda el catálogo o las fotos a un chat.\n\n"
                + "Tú siempre tienes la última palabra: los cambios se aplican tocando «Aplicar» y en WhatsApp tú tocas enviar.",
                13, 400, Ui.GRIS);
        info.setLineSpacing(0, 1.3f);
        caja.addView(info);
        TextView t = ui.texto(frase, 13, 400, Ui.TEXTO2);
        t.setLineSpacing(0, 1.3f);
        t.setTextIsSelectable(true);
        t.setBackground(ui.forma(Ui.SUPERFICIE, 12, Ui.BORDE, 1));
        t.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        caja.addView(t, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(12), 0, 0));
        ScrollView sv = new ScrollView(this);
        sv.addView(caja);
        boolean hay = LuisAgent.instalado(this);
        dialogo().setTitle("Que Luis Agent use tu catálogo").setView(sv)
                .setPositiveButton(hay ? "Copiar y abrir Luis Agent" : "Copiar", (x, i) -> {
                    copiar(frase, "Frase copiada");
                    if (hay) LuisAgent.abrir(this);
                })
                .setNeutralButton("Ver comandos", (x, i) ->
                        startActivity(new Intent(this, AgenteActivity.class).setData(Uri.parse(Comandos.ESQUEMA + "://ayuda"))))
                .setNegativeButton("Cerrar", null)
                .show();
    }

    // ───────────────────────── Respaldos ─────────────────────────

    private void respaldarAhora() {
        conDescargas(() -> {
            Base.Espera espera = espera("Armando el respaldo con todas tus fotos…");
            Context c = getApplicationContext();
            Tareas.enFondo(() -> Respaldo.respaldarEnDescargas(c), (r, e) -> {
                espera.cerrar();
                if (!vivo()) return;
                pintar();
                if (e != null) {
                    aviso("No se pudo respaldar: " + Tareas.mensaje(e));
                    return;
                }
                File zip = r.zip;
                avisoConAcciones("Respaldo listo", "Quedó en tu carpeta Descargas:\n" + r.nombre
                                + "\n\nPara pasarlo a otro celular o a Drive usa Compartir. No se lo mandes a otras personas: lleva tu clave de la IA.",
                        "Compartir", () -> Compartir.compartirArchivo(this, zip, "Guardar respaldo en…"), null, null);
            });
        });
    }

    private void elegirRespaldo() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_RESTAURAR);
        } catch (ActivityNotFoundException e) {
            Intent g = new Intent(Intent.ACTION_GET_CONTENT);
            g.addCategory(Intent.CATEGORY_OPENABLE);
            g.setType("*/*");
            try {
                startActivityForResult(g, REQ_RESTAURAR);
            } catch (ActivityNotFoundException e2) {
                aviso("No hay app para elegir archivos");
            }
        }
    }

    private void restaurar(Uri uri) {
        int hay = Db.de(this).contar(false) + Db.de(this).contar(true);
        String msg = hay == 0 ? "Se cargan los productos, fotos y ajustes del respaldo."
                : "Tus " + Textos.plural(hay, "producto actual se cambia", "productos actuales se cambian")
                + " por los del respaldo. Antes guardo una copia de lo que tienes ahora en Descargas, por si acaso.";
        confirmar("¿Restaurar este respaldo?", msg, "Restaurar", () -> conDescargas(() -> {
            Base.Espera espera = espera(hay == 0 ? "Restaurando…" : "Guardando una copia de lo que tienes ahora…");
            Context c = getApplicationContext();
            Tareas.enFondo(() -> {
                if (hay > 0) Respaldo.respaldarEnDescargas(c);
                Tareas.principal(() -> espera.texto("Restaurando…"));
                return Respaldo.restaurar(c, uri, n -> Tareas.principal(() -> espera.texto("Restaurando… " + n + " productos")));
            }, (r, e) -> {
                espera.cerrar();
                if (!vivo()) return;
                pintar();
                if (e != null) {
                    aviso("No se pudo restaurar: " + Tareas.mensaje(e));
                    return;
                }
                StringBuilder sb = new StringBuilder();
                sb.append(Textos.plural(r.productos, "producto", "productos")).append(" y ").append(Textos.plural(r.fotos, "foto", "fotos")).append('.');
                if (r.pendientes > 0) sb.append("\n").append(Textos.plural(r.pendientes, "producto espera", "productos esperan")).append(" su precio.");
                if (r.fallidas > 0) sb.append("\n").append(Textos.plural(r.fallidas, "foto no se pudo", "fotos no se pudieron")).append(" recuperar.");
                if (r.web) sb.append("\n\nVenía de la versión web: revisa en Ajustes tu WhatsApp y la descripción de la portada.");
                avisoConAcciones("Respaldo restaurado", sb.toString(), "Ver catálogo", () -> {
                    startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                    finish();
                }, null, null);
            });
        }));
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_RESTAURAR) {
            if (res == RESULT_OK && data != null && data.getData() != null) restaurar(data.getData());
            return;
        }
        if (req == REQ_LOGO) {
            if (res == RESULT_OK && data != null && data.getData() != null) cambiarLogo(data.getData());
            return;
        }
        super.onActivityResult(req, res, data);
    }
}
