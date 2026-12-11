package com.mnlatam.catalogosmn;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Hoja de abajo "Mandar por WhatsApp": catálogo completo, lista de precios o tarjetas. */
final class MandarHoja {
    static final int CATALOGO = 0;
    static final int LISTA = 1;
    static final int TARJETAS = 2;

    private final Base a;
    private final Ui ui;
    private final Ajustes ajustes;
    private final Dialog d;
    private final LinearLayout[] opciones = new LinearLayout[3];
    private final Icono[] radios = new Icono[3];
    private final Set<String> categorias = new LinkedHashSet<>();
    private int que;
    private boolean soloDisponibles;
    private TextView valorCategorias;

    MandarHoja(Base a) {
        this.a = a;
        this.ui = new Ui(a);
        this.ajustes = Ajustes.de(a);
        this.que = Math.max(0, Math.min(2, ajustes.mandarQue()));
        this.soloDisponibles = ajustes.mandarDisponibles();
        d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
    }

    void mostrar() {
        if (Db.de(a).contar(false) == 0) {
            a.aviso("Todavía no hay productos guardados para mandar");
            return;
        }
        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(construir());
        d.setContentView(sv);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
            w.setDimAmount(0.6f);
        }
        d.show();
    }

    private View construir() {
        LinearLayout hoja = ui.columna();
        float r = ui.dp(28);
        android.graphics.drawable.GradientDrawable fondo = new android.graphics.drawable.GradientDrawable();
        fondo.setColor(Ui.SUPERFICIE);
        fondo.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        fondo.setStroke(Math.max(1, ui.dp(1)), Ui.BORDE);
        hoja.setBackground(fondo);
        hoja.setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(20));

        View agarre = new View(a);
        agarre.setBackground(ui.forma(Ui.BORDE3, 2, 0, 0));
        LinearLayout.LayoutParams pa = ui.lpDp(40, 4);
        pa.gravity = Gravity.CENTER_HORIZONTAL;
        hoja.addView(agarre, pa);

        TextView titulo = ui.texto("Mandar por WhatsApp", 22, 500, Ui.TEXTO);
        titulo.setLetterSpacing(-0.01f);
        hoja.addView(titulo, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(16), 0, 0));
        hoja.addView(ui.texto("Se arma con lo último de tu catálogo", 13, 400, Ui.GRIS), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(6), 0, 0));

        LinearLayout lista = ui.columna();
        lista.addView(opcion(CATALOGO, "Catálogo completo", "PDF · una hoja por producto"));
        lista.addView(opcion(LISTA, "Lista de precios", "PDF ligero · solo nombre y precio"), Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(10), 0, 0));
        lista.addView(opcion(TARJETAS, "Tarjetas de producto", "Una imagen por producto, para chats y estados"),
                Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(10), 0, 0));
        hoja.addView(lista, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(16), 0, 0));
        marcar();

        // Filtros
        LinearLayout filtros = ui.columna();
        filtros.setBackground(ui.forma(0x00000000, 16, Ui.BORDE, 1));
        LinearLayout f1 = ui.fila();
        f1.setPadding(ui.dp(14), 0, ui.dp(8), 0);
        f1.setMinimumHeight(ui.dp(52));
        f1.addView(ui.texto("Solo productos disponibles", 14, 400, Ui.TEXTO), Ui.lp(0, Ui.WRAP, 1));
        Switch sw = ui.interruptor(soloDisponibles);
        sw.setOnCheckedChangeListener((b, si) -> {
            soloDisponibles = si;
            ajustes.si(Ajustes.MANDAR_DISPONIBLES, si);
        });
        f1.addView(sw);
        filtros.addView(f1);
        filtros.addView(ui.divisor(Ui.BORDE));
        LinearLayout f2 = ui.fila();
        f2.setPadding(ui.dp(14), 0, ui.dp(12), 0);
        f2.setMinimumHeight(ui.dp(52));
        f2.setBackground(ui.toque(ui.forma(0x00000000, 16, 0, 0), 16, false));
        f2.addView(ui.texto("Categorías", 14, 400, Ui.TEXTO), Ui.lp(0, Ui.WRAP, 1));
        valorCategorias = ui.unaLinea("Todas", 14, 400, Ui.GRIS);
        f2.addView(valorCategorias, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(12), 0, ui.dp(6), 0));
        f2.addView(new Icono(a, Icono.ABAJO, Ui.GRIS, 1.8f), ui.lpDp(16, 16));
        f2.setOnClickListener(v -> elegirCategorias());
        filtros.addView(f2);
        hoja.addView(filtros, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(16), 0, 0));

        Ui.Boton abrir = ui.botonRojo("Abrir WhatsApp", Icono.ENVIAR);
        abrir.vista.setOnClickListener(v -> generar(false));
        hoja.addView(abrir.vista, Ui.margen(Ui.lp(Ui.MATCH, ui.dp(56)), 0, ui.dp(18), 0, 0));
        TextView guardar = ui.botonTexto("Solo guardar en Descargas", Ui.TEXTO2);
        guardar.setOnClickListener(v -> generar(true));
        hoja.addView(guardar, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(6), 0, 0));
        return hoja;
    }

    private View opcion(int cual, String titulo, String sub) {
        LinearLayout l = ui.fila();
        l.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        l.addView(miniatura(cual), ui.lpDp(40, 52));
        LinearLayout t = ui.columna();
        t.addView(ui.texto(titulo, 15, 500, Ui.TEXTO));
        TextView s = ui.texto(sub, 12, 400, Ui.GRIS);
        s.setLineSpacing(0, 1.15f);
        t.addView(s, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(4), 0, 0));
        l.addView(t, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(14), 0, ui.dp(10), 0));
        Icono radio = new Icono(a, Icono.RADIO, Ui.GRIS2, 1.6f);
        l.addView(radio, ui.lpDp(22, 22));
        l.setClickable(true);
        l.setOnClickListener(v -> {
            que = cual;
            ajustes.entero(Ajustes.MANDAR_QUE, cual);
            marcar();
        });
        opciones[cual] = l;
        radios[cual] = radio;
        return l;
    }

    /** Dibujitos de la izquierda: hoja negra con logo, hoja blanca con renglones, cuadrícula de tarjetas. */
    private View miniatura(int cual) {
        if (cual == CATALOGO) {
            FrameLayout f = new FrameLayout(a);
            f.setBackground(ui.forma(Ui.FONDO, 6, Ui.BORDE2, 1));
            ImageView logo = ui.foto(4, Ui.FONDO);
            f.addView(logo, new FrameLayout.LayoutParams(ui.dp(26), ui.dp(26), Gravity.CENTER));
            Tareas.enFondo(() -> Fotos.leer(Fotos.logo(a), 96), (b, e) -> {
                if (b != null) logo.setImageBitmap(b);
            });
            return f;
        }
        if (cual == LISTA) {
            LinearLayout l = ui.columna();
            l.setGravity(Gravity.CENTER_VERTICAL);
            l.setBackground(ui.forma(Ui.TEXTO, 6, 0, 0));
            l.setPadding(ui.dp(7), 0, ui.dp(7), 0);
            for (int i = 0; i < 4; i++) {
                View r = new View(a);
                r.setBackgroundColor(0xFF9A9A9A);
                LinearLayout.LayoutParams p = Ui.lp(i == 3 ? ui.dp(16) : Ui.MATCH, ui.dp(2));
                p.topMargin = i == 0 ? 0 : ui.dp(5);
                l.addView(r, p);
            }
            return l;
        }
        LinearLayout g = ui.columna();
        for (int fila = 0; fila < 2; fila++) {
            LinearLayout f = ui.fila();
            for (int col = 0; col < 2; col++) {
                View cuadro = new View(a);
                cuadro.setBackground(ui.forma((fila + col) % 2 == 0 ? Ui.BORDE2 : Ui.BORDE3, 4, 0, 0));
                f.addView(cuadro, Ui.margen(Ui.lp(0, Ui.MATCH, 1), col == 0 ? 0 : ui.dp(3), 0, 0, 0));
            }
            g.addView(f, Ui.margen(Ui.lp(Ui.MATCH, 0, 1), 0, fila == 0 ? 0 : ui.dp(3), 0, 0));
        }
        return g;
    }

    private void marcar() {
        for (int i = 0; i < 3; i++) {
            if (opciones[i] == null) continue;
            boolean si = i == que;
            opciones[i].setBackground(ui.toque(ui.forma(Ui.SUPERFICIE2, 16, si ? Ui.TEXTO : Ui.BORDE2, 1), 16, false));
            radios[i].activo(si);
        }
    }

    private void elegirCategorias() {
        List<String> todas = Db.de(a).categorias();
        if (todas.isEmpty()) {
            a.avisoCorto("Tus productos todavía no tienen categoría");
            return;
        }
        boolean[] marcadas = new boolean[todas.size()];
        for (int i = 0; i < todas.size(); i++) marcadas[i] = categorias.contains(todas.get(i));
        a.dialogo().setTitle("¿Qué categorías?")
                .setMultiChoiceItems(todas.toArray(new CharSequence[0]), marcadas, (x, i, si) -> marcadas[i] = si)
                .setPositiveButton("Listo", (x, i) -> {
                    categorias.clear();
                    for (int k = 0; k < todas.size(); k++) if (marcadas[k]) categorias.add(todas.get(k));
                    if (categorias.size() == todas.size()) categorias.clear();
                    valorCategorias.setText(categorias.isEmpty() ? "Todas" : categorias.size() == 1 ? categorias.iterator().next()
                            : categorias.size() + " elegidas");
                })
                .setNeutralButton("Todas", (x, i) -> {
                    categorias.clear();
                    valorCategorias.setText("Todas");
                })
                .show();
    }

    private List<Producto> elegidos() {
        List<Producto> r = new ArrayList<>();
        for (Producto p : Db.de(a).listarConFotos(false)) {
            if (soloDisponibles && !p.disponible) continue;
            if (!categorias.isEmpty()) {
                boolean esta = false;
                for (String c : categorias) if (Textos.comparar(c, p.categoria) == 0) esta = true;
                if (!esta) continue;
            }
            r.add(p);
        }
        return r;
    }

    // ───────────────────────── Armar y mandar ─────────────────────────

    private void generar(boolean soloGuardar) {
        List<Producto> productos = elegidos();
        if (productos.isEmpty()) {
            a.aviso(soloDisponibles ? "No hay productos disponibles con esos filtros" : "No hay productos con esos filtros");
            return;
        }
        int cual = que;
        if (cual == TARJETAS && !soloGuardar && productos.size() > Compartir.MAX_FOTOS) {
            final List<Producto> todos = productos;
            a.confirmar("Son " + productos.size() + " tarjetas",
                    "WhatsApp deja mandar hasta " + Compartir.MAX_FOTOS + " imágenes a la vez. ¿Mando las primeras "
                            + Compartir.MAX_FOTOS + "? (Con \"Solo guardar en Descargas\" se guardan todas.)",
                    "Mandar " + Compartir.MAX_FOTOS, () -> correr(new ArrayList<>(todos.subList(0, Compartir.MAX_FOTOS)), cual, false));
            return;
        }
        if (soloGuardar) a.conDescargas(() -> correr(productos, cual, true));
        else correr(productos, cual, false);
    }

    private void correr(List<Producto> productos, int cual, boolean soloGuardar) {
        d.dismiss();
        Base.Espera espera = a.espera(cual == TARJETAS ? "Haciendo las tarjetas…" : "Armando tu PDF…");
        Context c = a.getApplicationContext();
        Tareas.enFondo(() -> {
            List<File> archivos = armar(c, productos, cual, (h, t) -> Tareas.principal(() -> espera.texto(
                    (cual == TARJETAS ? "Haciendo las tarjetas… " : "Armando tu PDF… ") + h + " de " + t)));
            List<String> guardados = new ArrayList<>();
            if (soloGuardar) {
                for (File f : archivos) guardados.add(Compartir.guardarEnDescargas(c, f, f.getName()).nombre);
            }
            return new Object[]{archivos, guardados};
        }, (res, e) -> {
            espera.cerrar();
            if (!a.vivo()) return;
            if (e != null) {
                a.aviso("No se pudo armar: " + Tareas.mensaje(e));
                return;
            }
            @SuppressWarnings("unchecked") List<File> archivos = (List<File>) res[0];
            @SuppressWarnings("unchecked") List<String> guardados = (List<String>) res[1];
            String mime = cual == TARJETAS ? "image/jpeg" : "application/pdf";
            if (!soloGuardar) {
                Compartir.mandar(a, archivos, mime, cual == TARJETAS ? null : ajustes.mensaje());
                return;
            }
            String mensaje = archivos.size() == 1 ? "Quedó en tu carpeta Descargas:\n" + guardados.get(0)
                    : "Quedaron " + archivos.size() + " imágenes en tu carpeta Descargas.";
            a.avisoConAcciones("Listo", mensaje,
                    "Mandar", () -> Compartir.mandar(a, archivos.size() > Compartir.MAX_FOTOS
                            ? archivos.subList(0, Compartir.MAX_FOTOS) : archivos, mime, null),
                    archivos.size() == 1 ? "Abrir" : null, () -> Compartir.abrir(a, archivos.get(0)));
        });
    }

    /** Hace los archivos en la carpeta para compartir (caché). */
    static List<File> armar(Context c, List<Producto> productos, int cual, CatalogoPdf.Progreso progreso) throws IOException {
        Ajustes aj = Ajustes.de(c);
        // Antes de armar: los precios automáticos se ponen al día con tus reglas (por nivel o categoría)
        ReglasPrecio reglas = aj.reglasPrecio();
        Db db = Db.de(c);
        for (Producto p : productos) if (reglas.aplicar(p)) db.guardar(p);
        File carpeta = ArchivosProvider.carpeta(c, ArchivosProvider.DIR_COMPARTIR);
        List<File> r = new ArrayList<>();
        if (cual == TARJETAS) {
            for (int i = 0; i < productos.size(); i++) {
                r.add(Tarjetas.crear(c, productos.get(i), aj, carpeta, i + 1));
                if (progreso != null) progreso.avance(i + 1, productos.size());
            }
            return r;
        }
        CatalogoPdf.Datos d = new CatalogoPdf.Datos();
        d.negocio = aj.negocio();
        d.descripcion = aj.descripcion();
        d.whatsapp = aj.whatsapp();
        d.estilo = aj.estilo();
        File logo = Fotos.logo(c);
        d.logo = logo.isFile() ? logo : null;
        for (int i = 0; i < productos.size(); i++) {
            Producto p = productos.get(i);
            CatalogoPdf.Item it = new CatalogoPdf.Item();
            it.nombre = p.nombreVisible();
            it.categoria = p.categoria;
            it.descripcion = p.descripcion;
            it.precio = p.precio;
            it.moneda = p.moneda;
            it.disponible = p.disponible;
            it.ficha = p.ficha == null ? new Ficha() : p.ficha;
            it.nivel = p.nivel;
            if (cual == CATALOGO) {
                for (int k = 0; k < p.fotos.size(); k++) {
                    String archivo = p.fotos.get(k).archivo;
                    try {
                        if (k == 0) it.principal = Fotos.paraPdf(c, archivo);
                        else {
                            File m = Fotos.paraMini(c, archivo);
                            if (m != null) it.otras.add(m);
                        }
                    } catch (IOException | RuntimeException | OutOfMemoryError e) {
                        // Una foto dañada o que no se pudo achicar: ese recuadro sale vacío y el PDF sí se arma
                        Log.w(Tareas.TAG, "Foto omitida en el PDF: " + archivo, e);
                    }
                }
                if (progreso != null) progreso.avance(i + 1, productos.size() * 2);
            }
            d.items.add(it);
        }
        String base = cual == CATALOGO ? "Catalogo " : "Lista de precios ";
        File pdf = new File(carpeta, Textos.nombreArchivo(base + aj.negocio()) + ".pdf");
        File tmp = new File(carpeta, pdf.getName() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            if (cual == CATALOGO) {
                CatalogoPdf.catalogo(d, out, (h, t) -> {
                    if (progreso != null) progreso.avance(t + h, t * 2);
                });
            } else {
                CatalogoPdf.listaPrecios(d, out);
            }
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            throw e;
        }
        pdf.delete();
        if (!tmp.renameTo(pdf)) {
            tmp.delete();
            throw new IOException("No se pudo guardar el PDF (¿falta espacio?)");
        }
        r.add(pdf);
        return r;
    }
}
