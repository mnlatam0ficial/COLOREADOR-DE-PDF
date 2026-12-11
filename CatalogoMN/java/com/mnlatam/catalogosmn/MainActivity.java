package com.mnlatam.catalogosmn;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Inicio: el catálogo, buscar, filtrar por categoría, y los dos botones de abajo (cámara y Mandar). */
public class MainActivity extends Base {
    private static final String AGOTADOS = "\u0000agotados";

    private final List<Producto> todos = new ArrayList<>();
    private final List<Producto> visibles = new ArrayList<>();
    private String filtro;
    private String busqueda = "";

    private ImageView logo;
    private TextView subtitulo;
    private EditText buscar;
    private LinearLayout chips;
    private LinearLayout aviso;
    private TextView avisoTitulo;
    private TextView avisoTexto;
    private ImageView avisoFoto1;
    private ImageView avisoFoto2;
    private TextView conteo;
    private TextView agotados;
    private ListView lista;
    private View vacio;
    private TextView vacioTitulo;
    private TextView vacioTexto;
    private View vacioRestaurar;
    private Adaptador adaptador;

    @Override
    protected void onCreate(Bundle guardado) {
        super.onCreate(guardado);
        setContentView(construir());
        ArchivosProvider.limpiarViejos(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        recargar();
        cargarLogo();
        Respaldo.revisarSemanal(this);
    }

    // ───────────────────────── Pantalla ─────────────────────────

    /** El aviso de arriba es de un PDF por revisar (no de fotos por completar). */
    private boolean avisoDePdf;

    private View construir() {
        LinearLayout raiz = ui.columna();
        raiz.setBackgroundColor(Ui.FONDO);

        // Encabezado: logo, "Catálogo", nombre del negocio y Ajustes
        LinearLayout cab = ui.fila();
        cab.setPadding(ui.dp(20), ui.dp(18), ui.dp(16), ui.dp(12));
        logo = ui.foto(11, Ui.SUPERFICIE2);
        cab.addView(logo, ui.lpDp(40, 40));
        LinearLayout titulos = ui.columna();
        TextView titulo = ui.texto("Catálogo", 24, 500, Ui.TEXTO);
        titulo.setLetterSpacing(-0.02f);
        titulos.addView(titulo);
        subtitulo = ui.unaLinea("", 12, 400, Ui.GRIS);
        subtitulo.setLetterSpacing(0.08f);
        titulos.addView(subtitulo, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(4), 0, 0));
        cab.addView(titulos, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(12), 0, ui.dp(8), 0));
        View pdf = ui.botonIcono(Icono.DOCUMENTO, true, "Importar artículos de un PDF");
        pdf.setOnClickListener(v -> startActivity(new Intent(this, ImportarActivity.class).putExtra(ImportarActivity.EXTRA_ELEGIR, true)));
        cab.addView(pdf, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, 0, ui.dp(8), 0));
        View ajustes = ui.botonIcono(Icono.AJUSTES, true, "Ajustes");
        ajustes.setOnClickListener(v -> startActivity(new Intent(this, AjustesActivity.class)));
        cab.addView(ajustes);
        raiz.addView(cab);

        LinearLayout arriba = ui.columna();
        arriba.setPadding(ui.dp(20), ui.dp(4), ui.dp(20), 0);

        // Buscador
        LinearLayout caja = ui.fila();
        caja.setBackground(ui.forma(Ui.SUPERFICIE, 14, Ui.BORDE, 1));
        caja.setPadding(ui.dp(14), 0, ui.dp(8), 0);
        caja.addView(new Icono(this, Icono.BUSCAR, Ui.GRIS2, 1.6f), ui.lpDp(18, 18));
        buscar = new EditText(this);
        buscar.setHint("Buscar producto");
        buscar.setHintTextColor(Ui.GRIS2);
        buscar.setTextColor(Ui.TEXTO);
        buscar.setTextSize(15);
        buscar.setTypeface(Ui.fuente(400));
        buscar.setBackground(null);
        buscar.setSingleLine(true);
        buscar.setInputType(InputType.TYPE_CLASS_TEXT);
        buscar.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        buscar.setPadding(ui.dp(10), 0, ui.dp(4), 0);
        buscar.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                busqueda = s.toString();
                filtrar();
            }
        });
        buscar.setOnEditorActionListener((v, accion, ev) -> {
            ocultarTeclado(v);
            return true;
        });
        caja.addView(buscar, Ui.lp(0, ui.dp(46), 1));
        arriba.addView(caja, Ui.lp(Ui.MATCH, ui.dp(46)));

        // Filtros por categoría
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        chips = ui.fila();
        hs.addView(chips);
        arriba.addView(hs, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(14), 0, 0));

        // "3 fotos esperan su precio"
        aviso = ui.fila();
        aviso.setBackground(ui.toque(ui.forma(Ui.SUPERFICIE, 16, Ui.BORDE, 1), 16, false));
        aviso.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        FrameLayout dos = new FrameLayout(this);
        avisoFoto1 = ui.foto(10, 0xFF222222);
        avisoFoto2 = ui.foto(10, 0xFF2A2A2A);
        FrameLayout.LayoutParams p1 = new FrameLayout.LayoutParams(ui.dp(40), ui.dp(40));
        FrameLayout.LayoutParams p2 = new FrameLayout.LayoutParams(ui.dp(40), ui.dp(40));
        p2.leftMargin = ui.dp(26);
        dos.addView(avisoFoto1, p1);
        dos.addView(avisoFoto2, p2);
        aviso.addView(dos, ui.lpDp(66, 40));
        LinearLayout textos = ui.columna();
        avisoTitulo = ui.unaLinea("", 14, 500, Ui.TEXTO);
        avisoTexto = ui.unaLinea("", 12, 400, Ui.GRIS);
        textos.addView(avisoTitulo);
        textos.addView(avisoTexto, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(4), 0, 0));
        aviso.addView(textos, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(12), 0, ui.dp(8), 0));
        aviso.addView(ui.texto("Completar", 13, 500, Ui.ROJO_TEXTO));
        aviso.setOnClickListener(v -> startActivity(new Intent(this, avisoDePdf ? ImportarActivity.class : CapturaActivity.class)));
        aviso.setClickable(true);
        arriba.addView(aviso, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(14), 0, 0));
        raiz.addView(arriba);

        // "4 PRODUCTOS · 1 agotado"
        LinearLayout sec = ui.fila();
        sec.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(4));
        conteo = ui.texto("", 13, 500, Ui.GRIS);
        conteo.setLetterSpacing(0.06f);
        sec.addView(conteo, Ui.lp(0, Ui.WRAP, 1));
        agotados = ui.texto("", 12, 400, Ui.GRIS2);
        sec.addView(agotados);
        raiz.addView(sec);

        // Lista
        FrameLayout zona = new FrameLayout(this);
        lista = new ListView(this);
        lista.setDivider(null);
        lista.setDividerHeight(0);
        lista.setSelector(ui.forma(0x00000000, 0, 0, 0));
        lista.setPadding(ui.dp(20), 0, ui.dp(20), ui.dp(12));
        lista.setClipToPadding(false);
        lista.setVerticalScrollBarEnabled(false);
        adaptador = new Adaptador();
        lista.setAdapter(adaptador);
        lista.setOnItemClickListener((padre, vista, pos, id) -> abrirProducto(visibles.get(pos).id));
        lista.setOnItemLongClickListener((padre, vista, pos, id) -> {
            opciones(visibles.get(pos));
            return true;
        });
        lista.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView v, int estado) {
                if (estado != SCROLL_STATE_IDLE) ocultarTeclado(buscar);
            }

            @Override
            public void onScroll(AbsListView v, int primero, int visiblesN, int total) {
            }
        });
        zona.addView(lista, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        vacio = construirVacio();
        zona.addView(vacio, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        raiz.addView(zona, Ui.lp(Ui.MATCH, 0, 1));

        // Barra de abajo: cámara + "Mandar catálogo"
        raiz.addView(ui.divisor(Ui.DIVISOR));
        LinearLayout barra = ui.barraAbajo();
        View camara = ui.botonCamara();
        camara.setOnClickListener(v -> agregarConFotos());
        barra.addView(camara, ui.lpDp(56, 56));
        Ui.Boton mandar = ui.botonRojo("Mandar catálogo", Icono.ENVIAR);
        mandar.vista.setOnClickListener(v -> new MandarHoja(this).mostrar());
        barra.addView(mandar.vista, Ui.margen(Ui.lp(0, ui.dp(56), 1), ui.dp(12), 0, 0, 0));
        raiz.addView(barra);
        return raiz;
    }

    private View construirVacio() {
        LinearLayout v = ui.columna();
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setPadding(ui.dp(36), ui.dp(36), ui.dp(36), 0);
        Icono ic = new Icono(this, Icono.CAMARA, Ui.GRIS2, 1.4f);
        v.addView(ic, ui.lpDp(44, 44));
        vacioTitulo = ui.texto("Tu catálogo está vacío", 17, 500, Ui.TEXTO);
        vacioTitulo.setGravity(Gravity.CENTER);
        v.addView(vacioTitulo, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(16), 0, 0));
        vacioTexto = ui.texto("Toma fotos de tus productos: la IA les pone nombre y categoría, y tú solo pones el precio.", 14, 400, Ui.GRIS);
        vacioTexto.setGravity(Gravity.CENTER);
        vacioTexto.setLineSpacing(0, 1.3f);
        v.addView(vacioTexto, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(8), 0, 0));
        TextView restaurar = ui.botonTexto("¿Vienes de la versión web? Restaura tu respaldo", Ui.ROJO_TEXTO);
        restaurar.setOnClickListener(x -> startActivity(new Intent(this, AjustesActivity.class).putExtra(AjustesActivity.EXTRA_RESTAURAR, true)));
        v.addView(restaurar, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(18), 0, 0));
        vacioRestaurar = restaurar;
        TextView dePdf = ui.botonTexto("¿Tienes tus catálogos en PDF? Pasa sus artículos", Ui.ROJO_TEXTO);
        dePdf.setOnClickListener(x -> startActivity(new Intent(this, ImportarActivity.class).putExtra(ImportarActivity.EXTRA_ELEGIR, true)));
        v.addView(dePdf, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(6), 0, 0));
        v.setVisibility(View.GONE);
        return v;
    }

    // ───────────────────────── Datos ─────────────────────────

    private void recargar() {
        Ajustes a = Ajustes.de(this);
        subtitulo.setText(a.negocio().toUpperCase(Locale.ROOT));
        Db db = Db.de(this);
        todos.clear();
        todos.addAll(db.listar(false));
        List<Producto> pendientes = db.listar(true);
        ImportarPdf.Sesion importacion = pendientes.isEmpty() ? Importacion.sesion(this) : null;
        avisoDePdf = false;
        if (importacion != null && (!importacion.articulos.isEmpty() || Importacion.ocupado())) {
            // Artículos de un PDF esperando que los revises
            avisoDePdf = true;
            aviso.setVisibility(View.VISIBLE);
            avisoTitulo.setText(Importacion.ocupado() ? "Leyendo tu PDF…" : "Artículos de tu PDF por revisar");
            avisoTexto.setText(ImportarPdf.resumen(importacion.articulos));
            File f1 = importacion.articulos.isEmpty() || importacion.articulos.get(0).fotos.isEmpty() ? null
                    : Importacion.foto(this, importacion.articulos.get(0).fotos.get(0));
            avisoFoto1.setImageBitmap(f1 == null ? null : Fotos.leer(f1, 120));
            avisoFoto2.setVisibility(View.GONE);
        } else if (pendientes.isEmpty()) {
            aviso.setVisibility(View.GONE);
        } else {
            aviso.setVisibility(View.VISIBLE);
            int fotos = 0;
            boolean conNombre = true;
            for (Producto p : pendientes) {
                fotos += Math.max(1, p.numFotos);
                if (Textos.vacio(p.nombre)) conNombre = false;
            }
            avisoTitulo.setText(pendientes.size() == 1 ? "1 producto espera su precio"
                    : (fotos == pendientes.size() ? fotos + " fotos esperan su precio" : pendientes.size() + " productos esperan su precio"));
            avisoTexto.setText(conNombre ? "La IA ya les puso nombre" : "Revisa nombre y precio");
            Fotos.mostrar(this, avisoFoto1, pendientes.get(0).portada, false);
            if (pendientes.size() > 1) {
                avisoFoto2.setVisibility(View.VISIBLE);
                Fotos.mostrar(this, avisoFoto2, pendientes.get(1).portada, false);
            } else {
                avisoFoto2.setVisibility(View.GONE);
            }
        }
        pintarChips(db.categorias());
        filtrar();
    }

    private void pintarChips(List<String> categorias) {
        if (filtro != null && !AGOTADOS.equals(filtro) && !categorias.contains(filtro)) filtro = null;
        chips.removeAllViews();
        agregarChip("Todos", null);
        for (String c : categorias) agregarChip(c, c);
        boolean hayAgotados = false;
        for (Producto p : todos) if (!p.disponible) hayAgotados = true;
        if (hayAgotados || AGOTADOS.equals(filtro)) agregarChip("Agotados", AGOTADOS);
    }

    private void agregarChip(String texto, String valor) {
        boolean activo = valor == null ? filtro == null : valor.equals(filtro);
        TextView t = ui.chip(texto, activo);
        t.setOnClickListener(v -> {
            filtro = valor;
            pintarChips(Db.de(this).categorias());
            filtrar();
        });
        chips.addView(t, Ui.margen(Ui.lp(Ui.WRAP, ui.dp(34)), 0, 0, ui.dp(8), 0));
    }

    private void filtrar() {
        String q = Textos.sinAcentos(busqueda).trim();
        visibles.clear();
        int nAgotados = 0;
        for (Producto p : todos) {
            if (!p.disponible) nAgotados++;
            if (AGOTADOS.equals(filtro)) {
                if (p.disponible) continue;
            } else if (filtro != null && Textos.comparar(filtro, p.categoria) != 0) {
                continue;
            }
            if (!q.isEmpty()) {
                String donde = Textos.sinAcentos(p.nombre + " " + p.categoria + " " + p.descripcion);
                boolean todas = true;
                for (String palabra : q.split("\\s+")) {
                    if (!donde.contains(palabra)) {
                        todas = false;
                        break;
                    }
                }
                if (!todas) continue;
            }
            visibles.add(p);
        }
        conteo.setText(Textos.plural(todos.size(), "PRODUCTO", "PRODUCTOS"));
        agotados.setText(nAgotados == 0 ? "" : Textos.plural(nAgotados, "agotado", "agotados"));
        adaptador.notifyDataSetChanged();

        boolean nada = todos.isEmpty();
        boolean sinResultados = !nada && visibles.isEmpty();
        vacio.setVisibility(nada || sinResultados ? View.VISIBLE : View.GONE);
        if (nada) {
            vacioTitulo.setText(aviso.getVisibility() == View.VISIBLE ? "Ya casi" : "Tu catálogo está vacío");
            vacioTexto.setText(aviso.getVisibility() == View.VISIBLE
                    ? "Toca Completar para revisar el nombre y el precio de tus fotos."
                    : "Toma fotos de tus productos: la IA les pone nombre y categoría, y tú solo pones el precio.");
        } else if (sinResultados) {
            vacioTitulo.setText("Nada por aquí");
            vacioTexto.setText(q.isEmpty() ? "No hay productos en este filtro." : "No encontré \"" + busqueda.trim() + "\".");
        }
        // El enlace para restaurar solo tiene sentido con el catálogo vacío
        vacioRestaurar.setVisibility(nada && aviso.getVisibility() != View.VISIBLE ? View.VISIBLE : View.GONE);
    }

    private void cargarLogo() {
        File f = Fotos.logo(this);
        Tareas.enFondo(() -> {
            if (!f.isFile()) crearLogoInicial(getApplicationContext().getAssets().open("logo_portada.png"), f);
            return Fotos.leer(f, 160);
        }, (b, e) -> {
            if (b != null && vivo()) logo.setImageBitmap(b);
        });
    }

    /** La primera vez, el logo de la portada sale del que viene dentro de la app (assets/logo_portada.png). */
    static void crearLogoInicial(InputStream entrada, File destino) throws IOException {
        try (InputStream in = entrada) {
            Bitmap b = BitmapFactory.decodeStream(in);
            if (b == null) return;
            Bitmap plano = Fotos.sinTransparencia(b);
            Fotos.guardarJpeg(plano, destino, 92);
            if (plano != b) plano.recycle();
            b.recycle();
        }
    }

    // ───────────────────────── Acciones ─────────────────────────

    private void agregarConFotos() {
        Intent i = new Intent(this, CapturaActivity.class);
        if (Db.de(this).contar(true) == 0) i.putExtra(CapturaActivity.EXTRA_ELEGIR, true);
        startActivity(i);
    }

    private void abrirProducto(long id) {
        startActivity(new Intent(this, ProductoActivity.class).putExtra(ProductoActivity.EXTRA_ID, id));
    }

    private void opciones(Producto p) {
        String disp = p.disponible ? "Marcar como agotado" : "Marcar como disponible";
        String mandar = p.numFotos > 1 ? "Mandar con sus " + p.numFotos + " fotos" : "Mandar por WhatsApp";
        dialogo().setTitle(p.nombreVisible())
                .setItems(new CharSequence[]{disp, mandar, "Editar", "Eliminar"}, (d, i) -> {
                    if (i == 0) {
                        Producto completo = Db.de(this).obtener(p.id);
                        if (completo == null) return;
                        completo.disponible = !completo.disponible;
                        Db.de(this).guardar(completo);
                        recargar();
                    } else if (i == 1) {
                        ProductoActivity.mandarProducto(this, p.id);
                    } else if (i == 2) {
                        abrirProducto(p.id);
                    } else {
                        confirmar("¿Eliminar " + p.nombreVisible() + "?", "Se borra con sus fotos. No se puede deshacer.", "Eliminar", () -> {
                            for (String a : Db.de(this).borrar(p.id)) Fotos.borrar(this, a);
                            recargar();
                        });
                    }
                })
                .show();
    }

    // ───────────────────────── Renglones de la lista ─────────────────────────

    private static final class Renglon {
        ImageView foto;
        LinearLayout insignia;
        TextView insigniaTexto;
        TextView nombre;
        TextView categoria;
        TextView precio;
        View punto;
        TextView estado;
        View linea;
    }

    private final class Adaptador extends BaseAdapter {
        @Override
        public int getCount() {
            return visibles.size();
        }

        @Override
        public Object getItem(int i) {
            return visibles.get(i);
        }

        @Override
        public long getItemId(int i) {
            return visibles.get(i).id;
        }

        @Override
        public View getView(int pos, View convertView, ViewGroup padre) {
            Renglon r;
            View v = convertView;
            if (v == null) {
                r = new Renglon();
                LinearLayout col = ui.columna();
                LinearLayout fila = ui.fila();
                fila.setPadding(0, ui.dp(12), 0, ui.dp(12));
                FrameLayout marco = new FrameLayout(MainActivity.this);
                r.foto = ui.foto(14, Ui.SUPERFICIE2);
                marco.addView(r.foto, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
                r.insignia = ui.insigniaFotos(1);
                r.insigniaTexto = (TextView) r.insignia.getChildAt(1);
                FrameLayout.LayoutParams pi = new FrameLayout.LayoutParams(Ui.WRAP, ui.dp(18), Gravity.END | Gravity.BOTTOM);
                pi.rightMargin = ui.dp(4);
                pi.bottomMargin = ui.dp(4);
                marco.addView(r.insignia, pi);
                fila.addView(marco, ui.lpDp(64, 64));

                LinearLayout medio = ui.columna();
                r.nombre = ui.unaLinea("", 15, 500, Ui.TEXTO);
                r.categoria = ui.unaLinea("", 12, 400, Ui.GRIS);
                medio.addView(r.nombre);
                medio.addView(r.categoria, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(5), 0, 0));
                fila.addView(medio, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(14), 0, ui.dp(10), 0));

                LinearLayout der = ui.columna();
                der.setGravity(Gravity.END);
                r.precio = ui.unaLinea("", 15, 600, Ui.TEXTO);
                r.precio.setFontFeatureSettings("tnum");
                der.addView(r.precio);
                LinearLayout est = ui.fila();
                r.punto = ui.punto(Ui.VERDE, 6);
                est.addView(r.punto);
                r.estado = ui.texto("", 11, 400, Ui.GRIS);
                est.addView(r.estado, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(5), 0, 0, 0));
                der.addView(est, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(6), 0, 0));
                fila.addView(der);

                col.addView(fila);
                r.linea = ui.divisor(Ui.DIVISOR);
                col.addView(r.linea);
                v = col;
                v.setTag(r);
            } else {
                r = (Renglon) v.getTag();
            }
            Producto p = visibles.get(pos);
            Fotos.mostrar(MainActivity.this, r.foto, p.portada, false);
            r.foto.setAlpha(p.disponible ? 1f : 0.55f);
            r.insignia.setVisibility(p.numFotos > 1 ? View.VISIBLE : View.GONE);
            r.insigniaTexto.setText(String.valueOf(p.numFotos));
            r.nombre.setText(p.nombreVisible());
            r.nombre.setTextColor(p.disponible ? Ui.TEXTO : Ui.GRIS);
            r.categoria.setText(Textos.vacio(p.categoria) ? "Sin categoría" : p.categoria);
            r.categoria.setTextColor(p.disponible ? Ui.GRIS : Ui.GRIS2);
            if (p.precio == null) {
                r.precio.setText("Consultar");
                r.precio.setTextSize(14);
                r.precio.setTypeface(Ui.fuente(500));
                r.precio.setTextColor(Ui.TEXTO2);
                Ui.tachar(r.precio, false);
            } else {
                r.precio.setText(Precios.formato(p.precio));
                r.precio.setTextSize(15);
                r.precio.setTypeface(Ui.fuente(p.disponible ? 600 : 500));
                r.precio.setTextColor(p.disponible ? Ui.TEXTO : Ui.GRIS2);
                Ui.tachar(r.precio, !p.disponible);
            }
            r.punto.setBackground(ui.circulo(p.disponible ? Ui.VERDE : Ui.APAGADO, 0, 0));
            r.estado.setText(p.disponible ? "Disponible" : "Agotado");
            r.linea.setVisibility(pos == visibles.size() - 1 ? View.INVISIBLE : View.VISIBLE);
            // Una sola frase por producto: así lo lee Luis Agent (y TalkBack) sin juntar pedazos
            v.setContentDescription(Comandos.etiqueta(p));
            return v;
        }
    }
}
