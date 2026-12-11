package com.mnlatam.catalogosmn;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Precios automáticos: la IA no pone precios, solo cataloga cada artículo y le da un nivel del 1 al 5 según en
 * cuánto se consigue en internet. Aquí decides tu precio en MXN por nivel y por categoría (la categoría gana sobre
 * el nivel). También: investigar los productos que ya tenías y usar tus reglas en todo el catálogo.
 */
public class PreciosActivity extends Base {
    private ReglasPrecio reglas;
    private boolean cambiaron;
    private boolean pintando;
    private final Runnable guardarCambios = this::guardarReglas;

    private Switch activo;
    private final EditText[] camposNivel = new EditText[ReglasPrecio.NIVELES + 1];
    private final TextView[] rangos = new TextView[ReglasPrecio.NIVELES + 1];
    private LinearLayout listaCategorias;
    private final List<String> abiertas = new ArrayList<>();
    private TextView subInvestigar;
    private TextView accionInvestigar;
    private TextView subUsar;

    @Override
    protected void onCreate(Bundle guardado) {
        super.onCreate(guardado);
        reglas = Ajustes.de(this).reglasPrecio();
        for (ReglasPrecio.Categoria c : reglas.categorias) if (c.conNiveles()) abiertas.add(Textos.sinAcentos(c.nombre));
        setContentView(construir());
        pintarCategorias();
    }

    @Override
    protected void onResume() {
        super.onResume();
        InvestigarCatalogo.escuchar(this::pintarCatalogo);
        pintarCatalogo();
    }

    @Override
    protected void onPause() {
        super.onPause();
        InvestigarCatalogo.escuchar(null);
        guardarReglas();
        if (cambiaron) {
            cambiaron = false;
            // Los productos con precio automático se ponen al día con tus reglas nuevas
            ReglasPrecio r = Ajustes.de(this).reglasPrecio();
            Context c = getApplicationContext();
            Tareas.enFondo(() -> Db.de(c).aplicarReglas(r, false), null);
        }
    }

    // ───────────────────────── Pantalla ─────────────────────────

    private View construir() {
        LinearLayout raiz = ui.columna();
        raiz.setBackgroundColor(Ui.FONDO);
        LinearLayout cab = ui.fila();
        cab.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(4));
        View atras = ui.botonIcono(Icono.ATRAS, false, "Volver");
        atras.setOnClickListener(v -> finish());
        cab.addView(atras);
        cab.addView(ui.texto("Precios automáticos", 20, 500, Ui.TEXTO), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(4), 0, 0, 0));
        raiz.addView(cab);

        ScrollView sv = new ScrollView(this);
        LinearLayout c = ui.columna();
        c.setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(28));

        TextView intro = ui.texto("La IA no pone precios: cataloga cada artículo y le da un nivel del 1 al 5 según en cuánto se consigue en "
                + "internet. Aquí decides tu precio en MXN para cada nivel o categoría.", 13, 400, Ui.GRIS);
        intro.setLineSpacing(0, 1.35f);
        c.addView(intro);

        LinearLayout tarjetaActivo = ui.tarjeta(16);
        LinearLayout fa = ui.fila();
        fa.setPadding(ui.dp(14), ui.dp(10), ui.dp(10), ui.dp(10));
        fa.setMinimumHeight(ui.dp(64));
        LinearLayout ta = ui.columna();
        ta.addView(ui.texto("Poner el precio solo", 15, 400, Ui.TEXTO));
        TextView sa = ui.texto("A tus fotos nuevas, a lo que pases de un PDF y al armar tu PDF. Siempre lo puedes cambiar a mano.", 12, 400, Ui.GRIS);
        sa.setLineSpacing(0, 1.2f);
        ta.addView(sa, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(4), 0, 0));
        fa.addView(ta, Ui.lp(0, Ui.WRAP, 1));
        activo = ui.interruptor(reglas.activo);
        activo.setOnCheckedChangeListener((b, si) -> {
            reglas.activo = si;
            cambio();
        });
        fa.addView(activo, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), ui.dp(12), 0, 0, 0));
        tarjetaActivo.addView(fa);
        c.addView(tarjetaActivo, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(16), 0, 0));

        // Por nivel
        c.addView(ui.seccion("POR NIVEL"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(22), 0, 0));
        LinearLayout niveles = ui.tarjeta(16);
        for (int i = 1; i <= ReglasPrecio.NIVELES; i++) {
            if (i > 1) niveles.addView(ui.divisor(Ui.BORDE));
            LinearLayout f = ui.fila();
            f.setPadding(ui.dp(14), ui.dp(8), ui.dp(10), ui.dp(8));
            LinearLayout t = ui.columna();
            t.addView(ui.texto("Nivel " + i, 15, 400, Ui.TEXTO));
            rangos[i] = ui.texto("", 12, 400, Ui.GRIS);
            t.addView(rangos[i], Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(4), 0, 0));
            f.addView(t, Ui.lp(0, Ui.WRAP, 1));
            final int nivel = i;
            camposNivel[i] = campoPrecio("Precio del nivel " + i, reglas.porNivel[i], v -> reglas.porNivel[nivel] = v);
            f.addView(cajaPrecio(camposNivel[i]), Ui.lp(ui.dp(120), ui.dp(42)));
            niveles.addView(f);
        }
        c.addView(niveles);
        TextView cambiarRangos = ui.botonTexto("Cambiar los rangos de cada nivel", Ui.ROJO_TEXTO);
        cambiarRangos.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        cambiarRangos.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        cambiarRangos.setOnClickListener(v -> editarRangos());
        c.addView(cambiarRangos, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(4), 0, 0));
        TextView sugerir = ui.botonTexto("Llenar los niveles vacíos con precios sugeridos", Ui.ROJO_TEXTO);
        sugerir.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        sugerir.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        sugerir.setOnClickListener(v -> sugerirPrecios());
        c.addView(sugerir, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, 0, 0, 0));
        pintarRangos();

        // Por categoría
        c.addView(ui.seccion("POR CATEGORÍA · GANA SOBRE EL NIVEL"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(18), 0, 0));
        listaCategorias = ui.tarjeta(16);
        c.addView(listaCategorias);

        // Tu catálogo
        c.addView(ui.seccion("TU CATÁLOGO"), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(22), 0, 0));
        LinearLayout cat = ui.tarjeta(16);
        LinearLayout inv = ui.fila();
        inv.setPadding(ui.dp(14), ui.dp(12), ui.dp(12), ui.dp(12));
        inv.setMinimumHeight(ui.dp(60));
        LinearLayout ti = ui.columna();
        ti.addView(ui.texto("Investigar mi catálogo con la IA", 15, 400, Ui.TEXTO));
        subInvestigar = ui.texto("", 12, 400, Ui.GRIS);
        subInvestigar.setLineSpacing(0, 1.2f);
        ti.addView(subInvestigar, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(4), 0, 0));
        inv.addView(ti, Ui.lp(0, Ui.WRAP, 1));
        accionInvestigar = ui.texto("", 13, 500, Ui.ROJO_TEXTO);
        accionInvestigar.setPadding(ui.dp(12), ui.dp(8), ui.dp(4), ui.dp(8));
        inv.addView(accionInvestigar);
        inv.setBackground(ui.toque(ui.forma(0x00000000, 16, 0, 0), 16, false));
        inv.setOnClickListener(v -> tocarInvestigar());
        cat.addView(inv);
        cat.addView(ui.divisor(Ui.BORDE));
        LinearLayout usar = ui.fila();
        usar.setPadding(ui.dp(14), ui.dp(12), ui.dp(12), ui.dp(12));
        usar.setMinimumHeight(ui.dp(60));
        LinearLayout tu = ui.columna();
        tu.addView(ui.texto("Usar mis reglas en todo el catálogo", 15, 400, Ui.TEXTO));
        subUsar = ui.texto("", 12, 400, Ui.GRIS);
        subUsar.setLineSpacing(0, 1.2f);
        tu.addView(subUsar, Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(4), 0, 0));
        usar.addView(tu, Ui.lp(0, Ui.WRAP, 1));
        usar.addView(new Icono(this, Icono.DERECHA, Ui.GRIS, 1.8f), Ui.margen(ui.lpDp(18, 18), ui.dp(10), 0, 0, 0));
        usar.setBackground(ui.toque(ui.forma(0x00000000, 16, 0, 0), 16, false));
        usar.setOnClickListener(v -> usarEnTodo());
        cat.addView(usar);
        c.addView(cat);

        TextView pie = ui.texto("Qué regla gana: categoría y nivel → categoría → nivel. Si ninguna aplica, el precio no se toca. "
                + "Si escribes un precio a mano, ese producto deja de seguir tus reglas (en el producto, «Usar» lo regresa).", 12, 400, Ui.GRIS2);
        pie.setLineSpacing(0, 1.3f);
        c.addView(pie, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), ui.dp(2), ui.dp(18), 0, 0));

        sv.addView(c);
        raiz.addView(sv, Ui.lp(Ui.MATCH, 0, 1));
        return raiz;
    }

    interface AlMonto {
        void monto(Double v);
    }

    private EditText campoPrecio(String descripcion, Double valor, AlMonto alCambiar) {
        EditText e = new EditText(this);
        e.setHint("—");
        e.setHintTextColor(Ui.APAGADO);
        e.setTextColor(Ui.TEXTO);
        e.setTextSize(15);
        e.setTypeface(Ui.fuente(500));
        e.setBackground(null);
        e.setSingleLine(true);
        e.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setPadding(ui.dp(4), 0, 0, 0);
        e.setText(Precios.paraEditar(valor));
        e.setContentDescription(descripcion);
        e.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (pintando) return;
                alCambiar.monto(Precios.leer(s.toString()));
                cambio();
            }
        });
        return e;
    }

    private View cajaPrecio(EditText campo) {
        LinearLayout caja = ui.fila();
        caja.setBackground(ui.forma(Ui.CAMPO, 10, Ui.BORDE2, 1));
        caja.setPadding(ui.dp(10), 0, ui.dp(10), 0);
        caja.addView(ui.texto("$", 14, 400, Ui.GRIS));
        caja.addView(campo, Ui.lp(0, Ui.MATCH, 1));
        return caja;
    }

    private void pintarRangos() {
        for (int i = 1; i <= ReglasPrecio.NIVELES; i++) rangos[i].setText(Textos.capitalizar(reglas.rango(i)) + " en internet");
    }

    // ───────────────────────── Categorías ─────────────────────────

    private void pintarCategorias() {
        pintando = true;
        listaCategorias.removeAllViews();
        List<String> nombres = new ArrayList<>();
        for (String c : Db.de(this).categorias()) if (!contiene(nombres, c)) nombres.add(c);
        for (ReglasPrecio.Categoria c : reglas.categorias) if (!contiene(nombres, c.nombre)) nombres.add(c.nombre);
        boolean primero = true;
        for (String nombre : nombres) {
            if (!primero) listaCategorias.addView(ui.divisor(Ui.BORDE));
            primero = false;
            listaCategorias.addView(filaCategoria(nombre));
        }
        if (!primero) listaCategorias.addView(ui.divisor(Ui.BORDE));
        TextView agregar = ui.botonTexto("+ Agregar categoría", Ui.TEXTO2);
        agregar.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        agregar.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        agregar.setOnClickListener(v -> pedirTexto("Nueva categoría", "Ej. Tenis, Gorras, Perfumes", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, t -> {
                    if (Textos.vacio(t)) return;
                    String nombre = Textos.capitalizar(Textos.corto(t, 30));
                    if (!abiertas.contains(Textos.sinAcentos(nombre))) abiertas.add(Textos.sinAcentos(nombre));
                    reglas.categoriaOCrear(nombre);
                    pintarCategorias();
                }));
        listaCategorias.addView(agregar, Ui.lp(Ui.MATCH, ui.dp(52)));
        pintando = false;
    }

    private View filaCategoria(String nombre) {
        LinearLayout col = ui.columna();
        ReglasPrecio.Categoria actual = reglas.categoria(nombre);
        LinearLayout f = ui.fila();
        f.setPadding(ui.dp(14), ui.dp(8), ui.dp(10), ui.dp(8));
        LinearLayout t = ui.columna();
        t.addView(ui.unaLinea(nombre, 15, 400, Ui.TEXTO));
        boolean abierta = abiertas.contains(Textos.sinAcentos(nombre));
        TextView porNivel = ui.texto(abierta ? "Precio por nivel ▴" : "Precio por nivel ▾", 12, 400, Ui.ROJO_TEXTO);
        porNivel.setPadding(0, ui.dp(6), ui.dp(12), ui.dp(2));
        porNivel.setContentDescription("Precio por nivel para " + nombre + (abierta ? ", ocultar" : ", mostrar"));
        porNivel.setOnClickListener(v -> {
            String k = Textos.sinAcentos(nombre);
            if (abiertas.contains(k)) abiertas.remove(k);
            else abiertas.add(k);
            pintarCategorias();
        });
        t.addView(porNivel);
        f.addView(t, Ui.lp(0, Ui.WRAP, 1));
        EditText todos = campoPrecio("Precio de " + nombre, actual == null ? null : actual.todos, v -> {
            ReglasPrecio.Categoria c = reglas.categoriaOCrear(nombre);
            c.todos = v;
        });
        todos.setHint("Todos");
        f.addView(cajaPrecio(todos), Ui.lp(ui.dp(120), ui.dp(42)));
        col.addView(f);
        if (abierta) {
            LinearLayout sub = ui.columna();
            sub.setPadding(ui.dp(28), 0, ui.dp(10), ui.dp(10));
            for (int i = 1; i <= ReglasPrecio.NIVELES; i++) {
                LinearLayout fn = ui.fila();
                fn.setPadding(0, ui.dp(3), 0, ui.dp(3));
                fn.addView(ui.texto(nombre + " · nivel " + i, 13, 400, Ui.TEXTO2), Ui.lp(0, Ui.WRAP, 1));
                final int nivel = i;
                EditText e = campoPrecio("Precio de " + nombre + " nivel " + i, actual == null ? null : actual.porNivel[i], v -> {
                    ReglasPrecio.Categoria c = reglas.categoriaOCrear(nombre);
                    c.porNivel[nivel] = v;
                });
                fn.addView(cajaPrecio(e), Ui.lp(ui.dp(120), ui.dp(38)));
                sub.addView(fn);
            }
            col.addView(sub);
        }
        return col;
    }

    private static boolean contiene(List<String> l, String s) {
        String b = Textos.sinAcentos(s).trim();
        for (String x : l) if (Textos.sinAcentos(x).trim().equals(b)) return true;
        return false;
    }

    // ───────────────────────── Rangos ─────────────────────────

    private void editarRangos() {
        LinearLayout caja = ui.columna();
        caja.setPadding(ui.dp(22), ui.dp(6), ui.dp(22), 0);
        TextView nota = ui.texto("En cuánto se consigue en internet. La IA usa estos rangos para darle el nivel a cada artículo nuevo.",
                13, 400, Ui.GRIS);
        nota.setLineSpacing(0, 1.3f);
        caja.addView(nota);
        EditText[] campos = new EditText[ReglasPrecio.NIVELES - 1];
        for (int i = 0; i < campos.length; i++) {
            LinearLayout f = ui.fila();
            f.addView(ui.texto("Nivel " + (i + 1) + " hasta", 14, 400, Ui.TEXTO2), Ui.lp(0, Ui.WRAP, 1));
            campos[i] = ui.campo("", 15, 500, 42, 10, Ui.SUPERFICIE);
            campos[i].setInputType(InputType.TYPE_CLASS_NUMBER);
            campos[i].setText(String.valueOf(reglas.rangos[i]));
            campos[i].setContentDescription("Nivel " + (i + 1) + " hasta cuántos pesos");
            f.addView(campos[i], Ui.lp(ui.dp(120), ui.dp(42)));
            caja.addView(f, Ui.margen(Ui.lp(Ui.MATCH, Ui.WRAP), 0, ui.dp(10), 0, 0));
        }
        caja.addView(ui.texto("Nivel 5: más de eso.", 13, 400, Ui.GRIS), Ui.margen(Ui.lp(Ui.WRAP, Ui.WRAP), 0, ui.dp(10), 0, 0));
        dialogo().setTitle("Rangos de cada nivel").setView(caja)
                .setPositiveButton("Guardar", (d, w) -> {
                    long[] nuevos = new long[campos.length];
                    for (int i = 0; i < campos.length; i++) {
                        Double v = Precios.leer(campos[i].getText().toString());
                        nuevos[i] = v == null ? -1 : Math.round(v);
                    }
                    if (!ReglasPrecio.rangosValidos(nuevos)) {
                        aviso("Cada nivel debe terminar más arriba que el anterior (por ejemplo 500, 1500, 3000, 6000).");
                        return;
                    }
                    System.arraycopy(nuevos, 0, reglas.rangos, 0, nuevos.length);
                    pintarRangos();
                    cambio();
                    avisoCorto("Listo. Los artículos que ya tienen nivel no cambian.");
                })
                .setNeutralButton("Como venían", (d, w) -> {
                    System.arraycopy(ReglasPrecio.RANGOS_INICIALES, 0, reglas.rangos, 0, reglas.rangos.length);
                    pintarRangos();
                    cambio();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Pone un precio de arranque (la mitad de cada rango) solo en los niveles que están vacíos, después de preguntar. */
    private void sugerirPrecios() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= ReglasPrecio.NIVELES; i++) {
            if (reglas.porNivel[i] != null) continue;
            sb.append("Nivel ").append(i).append(" (").append(reglas.rango(i)).append("): $")
                    .append(Precios.numero(reglas.sugerido(i))).append('\n');
        }
        if (sb.length() == 0) {
            aviso("Ya tienes precio en todos los niveles.");
            return;
        }
        confirmar("¿Llenar con precios sugeridos?", sb.toString()
                        + "\nEs la mitad de cada rango, para no empezar en blanco: cámbialos a lo que tú cobres. "
                        + "Los niveles que ya tienen precio no se tocan.",
                "Llenar", () -> {
                    pintando = true;
                    try {
                        for (int i = 1; i <= ReglasPrecio.NIVELES; i++) {
                            if (reglas.porNivel[i] != null) continue;
                            reglas.porNivel[i] = reglas.sugerido(i);
                            camposNivel[i].setText(Precios.paraEditar(reglas.porNivel[i]));
                        }
                    } finally {
                        pintando = false;
                    }
                    cambio();
                    avisoCorto("Listo. Revisa que te convengan.");
                });
    }

    // ───────────────────────── Guardar ─────────────────────────

    private void cambio() {
        cambiaron = true;
        Tareas.cancelar(guardarCambios);
        Tareas.despues(guardarCambios, 600);
    }

    private void guardarReglas() {
        Tareas.cancelar(guardarCambios);
        if (!cambiaron) return;
        Ajustes.de(this).ponerReglas(reglas);
        pintarUsar();
    }

    // ───────────────────────── Tu catálogo ─────────────────────────

    private void pintarCatalogo() {
        if (!vivo()) return;
        int est = InvestigarCatalogo.estado;
        if (est == InvestigarCatalogo.TRABAJANDO) {
            subInvestigar.setText(InvestigarCatalogo.detalle.isEmpty() ? "Trabajando…" : InvestigarCatalogo.detalle);
            subInvestigar.setTextColor(Ui.GRIS);
            accionInvestigar.setText("Detener");
        } else {
            accionInvestigar.setText("");
            Context c = getApplicationContext();
            Tareas.enFondo(() -> InvestigarCatalogo.faltantes(c).size(), (n, e) -> {
                if (!vivo() || InvestigarCatalogo.ocupado()) return;
                int faltan = n == null ? 0 : n;
                String antes = "";
                if (est == InvestigarCatalogo.LISTO && InvestigarCatalogo.total > 0) {
                    antes = "Listo: investigó " + Textos.plural(InvestigarCatalogo.hechos, "producto", "productos") + ". ";
                } else if (est == InvestigarCatalogo.ERROR) {
                    antes = "No se pudo: " + InvestigarCatalogo.error + " ";
                }
                subInvestigar.setText(antes + (faltan == 0 ? "Todos tus productos ya tienen ficha técnica y nivel."
                        : Textos.plural(faltan, "producto no tiene", "productos no tienen") + " ficha técnica ni nivel. Los llena sin cambiar tus nombres ni precios."));
                subInvestigar.setTextColor(est == InvestigarCatalogo.ERROR ? Ui.ROJO_TEXTO : Ui.GRIS);
                accionInvestigar.setText(faltan == 0 ? "" : "Empezar");
            });
        }
        pintarUsar();
    }

    private void tocarInvestigar() {
        if (InvestigarCatalogo.ocupado()) {
            InvestigarCatalogo.detener = true;
            subInvestigar.setText("Deteniendo al terminar el lote…");
            return;
        }
        Ajustes a = Ajustes.de(this);
        if (a.iaClave().isEmpty()) {
            startActivity(new Intent(this, AjustesActivity.class).putExtra(AjustesActivity.EXTRA_IA, true));
            return;
        }
        Context c = getApplicationContext();
        Tareas.enFondo(() -> InvestigarCatalogo.faltantes(c).size(), (n, e) -> {
            if (!vivo()) return;
            int faltan = n == null ? 0 : n;
            if (faltan == 0) {
                aviso("Todos tus productos ya tienen ficha técnica y nivel. Para volver a investigar uno, ábrelo y toca «Investigar con la IA».");
                return;
            }
            boolean buscar = a.iaBuscar();
            String costo = !buscar ? "" : IaNube.GEMINI.equals(a.iaProveedor()) ? " Gemini trae búsquedas gratis cada mes."
                    : " " + IaNube.nombre(a.iaProveedor()) + " cobra centavos por cada búsqueda en internet.";
            confirmar("Investigar " + Textos.plural(faltan, "producto", "productos"),
                    "La IA ve la foto de cada uno" + (buscar ? ", lo investiga en internet" : "") + " y llena su ficha técnica y su nivel. "
                            + "No cambia tus nombres ni tus precios escritos a mano." + costo,
                    "Empezar", () -> {
                        InvestigarCatalogo.empezar(this);
                        pintarCatalogo();
                    });
        });
    }

    private void pintarUsar() {
        ReglasPrecio r = reglas;
        Context c = getApplicationContext();
        Tareas.enFondo(() -> {
            int conRegla = 0, cambian = 0;
            List<Producto> todos = Db.de(c).listar(false);
            for (Producto p : todos) {
                ReglasPrecio.Resultado res = r.precio(p.categoria, p.nivel);
                if (res == null) continue;
                conRegla++;
                if (p.precio == null || Math.abs(p.precio - res.precio) > 0.004 || !"MXN".equals(p.moneda)) cambian++;
            }
            return new int[]{conRegla, cambian};
        }, (n, e) -> {
            if (!vivo() || n == null) return;
            if (!r.activo) subUsar.setText("Prende «Poner el precio solo» para usar tus reglas.");
            else if (n[0] == 0) subUsar.setText("Ningún producto tiene regla todavía: ponle precio a un nivel o a una categoría.");
            else subUsar.setText(Textos.plural(n[0], "producto tiene", "productos tienen") + " una regla; "
                    + (n[1] == 0 ? "todos ya tienen ese precio." : Textos.plural(n[1], "cambiaría", "cambiarían") + " de precio."));
        });
    }

    private void usarEnTodo() {
        guardarReglas();
        ReglasPrecio r = Ajustes.de(this).reglasPrecio();
        if (!r.activo || !r.hayReglas()) {
            aviso(!r.activo ? "Prende «Poner el precio solo» primero." : "Primero ponle precio a un nivel o a una categoría.");
            return;
        }
        confirmar("¿Usar tus reglas en todo el catálogo?", "Los productos que tengan una regla toman ese precio en MXN y quedan en automático "
                        + "(si cambias tus reglas, se ponen al día solos). Los que no tienen regla se quedan como están.",
                "Usar mis reglas", () -> {
                    Base.Espera espera = espera("Poniendo precios…");
                    Context c = getApplicationContext();
                    Tareas.enFondo(() -> Db.de(c).aplicarReglas(r, true), (n, e) -> {
                        espera.cerrar();
                        if (!vivo()) return;
                        if (e != null) {
                            aviso("No se pudo: " + Tareas.mensaje(e));
                            return;
                        }
                        avisoCorto(n == null || n == 0 ? "Ya estaban así" : Textos.plural(n, "producto cambió", "productos cambiaron"));
                        pintarUsar();
                    });
                });
    }
}
