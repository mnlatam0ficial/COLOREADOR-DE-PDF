package com.mnlatam.catalogosmn;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * La puerta para Luis Agent. Recibe enlaces como https://catalogomn.invalid/cambiar?q=nike&sumar=100
 * (Luis Agent los abre con su herramienta abrir_enlace y "app":"com.mnlatam.catalogosmn") y muestra
 * la respuesta en texto grande para que el agente la lea. Los cambios se aplican solo al tocar «Aplicar»,
 * así ninguna otra app ni página puede cambiar tu catálogo a escondidas.
 */
public class AgenteActivity extends Base {
    private TextView titulo;
    private TextView cuerpo;
    private ScrollView desplazable;
    private FrameLayout visor;
    private ImageView foto;
    private TextView pieFoto;
    private LinearLayout barra;
    private Ui.Boton principal;
    private TextView secundario;

    private Producto verProducto;
    private int verIndice;

    @Override
    protected void onCreate(Bundle guardado) {
        super.onCreate(guardado);
        setContentView(construir());
        Intent i = getIntent();
        // Si Android la vuelve a abrir desde Recientes (o tras cerrarla por memoria), no se repite el último comando
        boolean repetida = guardado != null || (i != null && (i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0);
        if (repetida) texto("Catálogo MN para Luis Agent", "Aquí llegan los comandos de Luis Agent.\n\n" + Comandos.ayuda());
        else procesar(i);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        procesar(i);
    }

    private View construir() {
        LinearLayout raiz = ui.columna();
        raiz.setBackgroundColor(Ui.FONDO);

        LinearLayout cab = ui.fila();
        cab.setPadding(ui.dp(20), ui.dp(14), ui.dp(10), ui.dp(4));
        TextView marca = ui.texto("CATÁLOGO MN · PARA LUIS AGENT", 11, 500, Ui.GRIS2);
        marca.setLetterSpacing(0.12f);
        cab.addView(marca, Ui.lp(0, Ui.WRAP, 1));
        View cerrar = ui.botonIcono(Icono.CERRAR, false, "Cerrar");
        cerrar.setOnClickListener(v -> finish());
        cab.addView(cerrar);
        raiz.addView(cab);

        titulo = ui.texto("", 21, 500, Ui.TEXTO);
        titulo.setPadding(ui.dp(20), ui.dp(2), ui.dp(20), ui.dp(10));
        titulo.setLineSpacing(0, 1.15f);
        raiz.addView(titulo);

        desplazable = new ScrollView(this);
        cuerpo = ui.texto("", 14, 400, Ui.TEXTO2);
        cuerpo.setLineSpacing(0, 1.35f);
        cuerpo.setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(24));
        cuerpo.setTextIsSelectable(true);
        desplazable.addView(cuerpo);
        raiz.addView(desplazable, Ui.lp(Ui.MATCH, 0, 1));

        // Visor de fotos: casi sin texto, así Luis Agent la mira con su captura de pantalla
        visor = new FrameLayout(this);
        foto = new ImageView(this);
        foto.setScaleType(ImageView.ScaleType.FIT_CENTER);
        visor.addView(foto, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        LinearLayout zonas = ui.fila();
        View izq = new View(this);
        izq.setOnClickListener(v -> moverFoto(-1));
        izq.setContentDescription("Foto anterior");
        View der = new View(this);
        der.setOnClickListener(v -> moverFoto(1));
        der.setContentDescription("Foto siguiente");
        zonas.addView(izq, Ui.lp(0, Ui.MATCH, 1));
        zonas.addView(der, Ui.lp(0, Ui.MATCH, 2));
        visor.addView(zonas, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        pieFoto = ui.texto("", 13, 400, Ui.TEXTO2);
        pieFoto.setGravity(Gravity.CENTER);
        pieFoto.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));
        pieFoto.setBackground(ui.forma(0xCC0A0A0A, 14, 0, 0));
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        pp.bottomMargin = ui.dp(16);
        visor.addView(pieFoto, pp);
        visor.setVisibility(View.GONE);
        raiz.addView(visor, Ui.lp(Ui.MATCH, 0, 1));

        raiz.addView(ui.divisor(Ui.DIVISOR));
        barra = ui.barraAbajo();
        principal = ui.botonRojo("Aplicar", 0);
        barra.addView(principal.vista, Ui.lp(0, ui.dp(56), 1));
        secundario = ui.botonTexto("Cerrar", Ui.TEXTO2);
        barra.addView(secundario, Ui.margen(Ui.lp(Ui.WRAP, ui.dp(56)), ui.dp(8), 0, 0, 0));
        raiz.addView(barra);
        return raiz;
    }

    // ───────────────────────── Estados de la pantalla ─────────────────────────

    /** Respuesta de solo lectura (con botón para copiarla). */
    private void texto(String t, String c) {
        visor.setVisibility(View.GONE);
        desplazable.setVisibility(View.VISIBLE);
        titulo.setText(t);
        cuerpo.setText(c);
        desplazable.scrollTo(0, 0);
        principal.texto.setText("Copiar");
        principal.vista.setOnClickListener(v -> copiar(t + "\n\n" + c, "Copiado"));
        principal.vista.setVisibility(View.VISIBLE);
        secundario.setText("Cerrar");
        secundario.setOnClickListener(v -> finish());
    }

    /** Respuesta con una acción que hay que tocar (Aplicar, Eliminar, Abrir…). */
    private void accion(String t, String c, String boton, Runnable r) {
        visor.setVisibility(View.GONE);
        desplazable.setVisibility(View.VISIBLE);
        titulo.setText(t);
        cuerpo.setText(c);
        desplazable.scrollTo(0, 0);
        principal.texto.setText(boton);
        principal.vista.setVisibility(View.VISIBLE);
        principal.vista.setOnClickListener(v -> r.run());
        secundario.setText("Cancelar");
        secundario.setOnClickListener(v -> texto("Cancelado", "No se cambió nada."));
    }

    private void trabajando(String t, String c) {
        visor.setVisibility(View.GONE);
        desplazable.setVisibility(View.VISIBLE);
        titulo.setText(t);
        cuerpo.setText(c);
        principal.vista.setVisibility(View.GONE);
        secundario.setText("Cerrar");
        secundario.setOnClickListener(v -> finish());
    }

    // ───────────────────────── Comandos ─────────────────────────

    private void procesar(Intent i) {
        String url = i == null ? null : i.getDataString();
        Comandos.Orden o = Comandos.leer(url);
        try {
            ejecutar(o);
        } catch (RuntimeException e) {
            texto("No pude hacerlo", "Falló «" + o.comando + "»: " + Tareas.mensaje(e));
        }
    }

    private static List<Producto> todos(Db db) {
        List<Producto> r = new ArrayList<>(db.listar(false));
        r.addAll(db.listar(true));
        return r;
    }

    static final int MAX_BORRAR = 10;

    private void ejecutar(Comandos.Orden o) {
        Db db = Db.de(this);
        switch (o.comando) {
            case "ayuda":
            case "comandos":
            case "help":
                texto("Comandos de Catálogo MN", Comandos.ayuda());
                break;
            case "lista":
            case "productos":
            case "precios": {
                List<Producto> ps = Comandos.elegir(db.listar(false), o);
                int pend = db.contar(true);
                String extra = pend > 0 ? "\n\nAdemás hay " + Textos.plural(pend, "producto pendiente", "productos pendientes")
                        + " (fotos sin guardar): " + Comandos.BASE_WEB + "pendientes" : "";
                texto(Textos.plural(ps.size(), "producto", "productos") + (o.tiene("categoria") ? " · " + o.texto("categoria") : ""),
                        Comandos.lista(ps) + extra);
                break;
            }
            case "buscar": {
                if (!Comandos.haySelector(o)) {
                    texto("¿Qué busco?", "Falta q=. Ejemplo: " + Comandos.BASE_WEB + "buscar?q=nike air");
                    break;
                }
                List<Producto> ps = Comandos.elegir(todos(db), o);
                texto(ps.isEmpty() ? "No encontré «" + o.texto("q", "buscar", "nombre", "categoria") + "»"
                        : "Encontré " + Textos.plural(ps.size(), "producto", "productos"), Comandos.lista(ps));
                break;
            }
            case "pendientes": {
                List<Producto> ps = db.listar(true);
                if (ps.isEmpty()) {
                    texto("No hay pendientes", "Todas las fotos ya están guardadas en el catálogo.");
                    break;
                }
                String ayuda = "\n\nPara mirar una: " + Comandos.BASE_WEB + "ver?id=…"
                        + "\nPara completarla: " + Comandos.BASE_WEB + "cambiar?id=…&nombre_nuevo=…&categoria_nueva=…&precio=…&guardar=si";
                accion(Textos.plural(ps.size(), "producto espera", "productos esperan") + " nombre o precio",
                        Comandos.lista(ps) + ayuda, "Abrir Completar", () -> {
                            startActivity(new Intent(this, CapturaActivity.class));
                            finish();
                        });
                break;
            }
            case "ver":
            case "foto":
            case "fotos": {
                List<Producto> ps = Comandos.elegir(todos(db), o);
                if (!Comandos.haySelector(o) || ps.isEmpty()) {
                    texto("¿Cuál foto?", "Dime el producto: " + Comandos.BASE_WEB + "ver?id=12 (búscalo con /buscar?q=…)");
                    break;
                }
                Producto p = db.obtener(ps.get(0).id);
                if (p == null || p.fotos.isEmpty()) {
                    texto(p == null ? "No existe" : p.nombreVisible(), "Ese producto no tiene fotos.");
                    break;
                }
                int n = 0;
                try {
                    n = Math.max(0, Integer.parseInt(o.texto("foto", "n").replaceAll("[^0-9]", "")) - 1);
                } catch (NumberFormatException ignorado) {
                    n = 0;
                }
                verProducto = p;
                verIndice = Math.min(n, p.fotos.size() - 1);
                mostrarFoto();
                break;
            }
            case "investigar":
            case "catalogar":
            case "ficha": {
                List<Producto> ps = Comandos.elegir(todos(db), o);
                if (!Comandos.haySelector(o) || ps.isEmpty()) {
                    texto("¿Qué producto?", "Dime cuál: " + Comandos.BASE_WEB + "investigar?id=12 (búscalo con /buscar?q=…)");
                    break;
                }
                startActivity(new Intent(this, ProductoActivity.class).putExtra(ProductoActivity.EXTRA_ID, ps.get(0).id)
                        .putExtra(ProductoActivity.EXTRA_INVESTIGAR, true));
                finish();
                break;
            }
            case "reglas":
            case "precios_auto":
            case "precios_automaticos": {
                startActivity(new Intent(this, PreciosActivity.class));
                finish();
                break;
            }
            case "producto":
            case "editar":
            case "abrir": {
                List<Producto> ps = Comandos.elegir(todos(db), o);
                if (!Comandos.haySelector(o) || ps.isEmpty()) {
                    texto("¿Qué producto?", "Dime cuál: " + Comandos.BASE_WEB + "producto?id=12");
                    break;
                }
                startActivity(new Intent(this, ProductoActivity.class).putExtra(ProductoActivity.EXTRA_ID, ps.get(0).id));
                finish();
                break;
            }
            case "cambiar":
            case "actualizar":
            case "precio": {
                if (!Comandos.haySelector(o)) {
                    texto("¿Qué productos?", "Dime cuáles con id=, nombre=, q= o categoria= (o todos=si). Ejemplo: "
                            + Comandos.BASE_WEB + "cambiar?q=nike&sumar=100");
                    break;
                }
                Comandos.Plan plan = Comandos.planear(Comandos.elegir(todos(db), o), o, Ajustes.de(this).reglasPrecio());
                if (!plan.error.isEmpty()) {
                    texto("No hice cambios", plan.error + notas(plan));
                    break;
                }
                StringBuilder sb = new StringBuilder();
                for (Comandos.Cambio c : plan.cambios) {
                    sb.append("• ").append(c.antes).append("\n   → ").append(c.despues);
                    if (c.nuevo.pendiente != c.producto.pendiente) sb.append(" (se guarda en el catálogo)");
                    sb.append("\n");
                }
                int n = plan.cambios.size();
                accion("Revisa " + Textos.plural(n, "cambio", "cambios"), sb.toString().trim() + notas(plan),
                        n == 1 ? "Aplicar" : "Aplicar " + n + " cambios", () -> {
                            StringBuilder hecho = new StringBuilder();
                            for (Comandos.Cambio c : plan.cambios) {
                                Comandos.aplicar(c);
                                db.guardar(c.producto);
                                hecho.append(Comandos.linea(c.producto)).append('\n');
                            }
                            texto("Listo: " + Textos.plural(n, "producto cambiado", "productos cambiados"), hecho.toString().trim());
                        });
                break;
            }
            case "borrar":
            case "eliminar": {
                // Para borrar solo por id o nombre exacto, y máximo 10: un enlace raro no puede vaciar el catálogo
                if (!o.tiene("id", "ids", "nombre")) {
                    texto("¿Qué borro?", "Dime cuáles con id= o ids= (búscalos con " + Comandos.BASE_WEB + "buscar?q=…). "
                            + "Por seguridad no se borra por categoría ni todo junto. Ejemplo: " + Comandos.BASE_WEB + "borrar?id=12");
                    break;
                }
                List<Producto> ps = Comandos.elegir(todos(db), o);
                if (ps.isEmpty()) {
                    texto("No encontré productos con eso", "No se borró nada.");
                    break;
                }
                int n = ps.size();
                if (n > MAX_BORRAR) {
                    texto("Son demasiados", "Desde aquí se borran máximo " + MAX_BORRAR + " a la vez. No se borró nada.");
                    break;
                }
                accion("¿Eliminar " + Textos.plural(n, "producto", "productos") + "?",
                        Comandos.lista(ps) + "\n\nSe borran con sus fotos. No se puede deshacer.",
                        n == 1 ? "Eliminar" : "Eliminar " + n, () -> {
                            for (Producto p : ps) {
                                for (String a : db.borrar(p.id)) Fotos.borrar(this, a);
                            }
                            texto("Listo: " + Textos.plural(n, "producto eliminado", "productos eliminados"), Comandos.lista(ps));
                        });
                break;
            }
            case "mandar":
            case "enviar":
            case "compartir":
                mandar(o, db);
                break;
            case "importar":
            case "pdf":
            case "importar_pdf": {
                // Abre "Importar de un PDF": si hay una revisión pendiente la muestra; si no, abre el selector de archivos
                startActivity(new Intent(this, ImportarActivity.class).putExtra(ImportarActivity.EXTRA_ELEGIR, true));
                finish();
                break;
            }
            case "agregar":
            case "nuevo":
            case "fotos_nuevas": {
                String de = Textos.sinAcentos(o.texto("de"));
                if (de.equals("pdf")) {
                    startActivity(new Intent(this, ImportarActivity.class).putExtra(ImportarActivity.EXTRA_ELEGIR, true));
                    finish();
                    break;
                }
                Intent i = new Intent(this, CapturaActivity.class);
                if (de.startsWith("cam")) i.putExtra(CapturaActivity.EXTRA_DE, "camara");
                else if (de.startsWith("gal")) i.putExtra(CapturaActivity.EXTRA_DE, "galeria");
                else i.putExtra(CapturaActivity.EXTRA_ELEGIR, true);
                startActivity(i);
                finish();
                break;
            }
            case "sincronizar":
            case "pasar_precios":
                if (!LuisAgent.instalado(this)) {
                    texto("Luis Agent no está instalado", "No encontré com.luis.agent en este teléfono.");
                } else if (LuisAgent.pasarPrecios(this)) {
                    finish();
                } else {
                    texto("No se pudo", "No pude abrir la Lista de precios de Luis Agent.");
                }
                break;
            case "respaldo":
                // Cualquier app o página puede abrir este comando y el .zip lleva tus claves de IA:
                // por eso se pregunta antes de dejarlo en Descargas (igual que con los demás cambios)
                accion("¿Hacer un respaldo?",
                        "Se guarda en Descargas un .zip con tus productos, fotos, ajustes y claves de IA.\n\n"
                                + "Guárdalo en un lugar seguro y no lo compartas: con él se puede usar tu cuenta de IA.",
                        "Respaldar", () -> conDescargas(() -> {
                            trabajando("Respaldando…", "Armando el .zip con tus productos y fotos.");
                            Context c = getApplicationContext();
                            Tareas.enFondo(() -> Respaldo.respaldarEnDescargas(c), (r, e) -> {
                                if (!vivo()) return;
                                if (e != null) texto("No se pudo respaldar", Tareas.mensaje(e));
                                else texto("Respaldo listo", "Quedó en Descargas: " + r.nombre);
                            });
                        }));
                break;
            default:
                texto("No conozco «" + o.comando + "»", Comandos.ayuda());
                break;
        }
    }

    private static String notas(Comandos.Plan plan) {
        if (plan.notas.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("\n\nOjo:");
        for (String n : plan.notas) sb.append("\n• ").append(n);
        return sb.toString();
    }

    // ───────────────────────── Ver fotos ─────────────────────────

    private void mostrarFoto() {
        Producto p = verProducto;
        desplazable.setVisibility(View.GONE);
        visor.setVisibility(View.VISIBLE);
        int n = p.fotos.size();
        titulo.setText(p.nombreVisible() + " · id " + p.id);
        String pie = "Foto " + (verIndice + 1) + " de " + n + (n > 1 ? " · toca a la derecha para la siguiente" : "");
        pieFoto.setText(pie);
        foto.setContentDescription("Foto " + (verIndice + 1) + " de " + n + " de " + p.nombreVisible());
        Fotos.mostrar(this, foto, p.fotos.get(verIndice).archivo, true);
        principal.vista.setVisibility(View.GONE);
        secundario.setText("Cerrar");
        secundario.setOnClickListener(v -> finish());
    }

    private void moverFoto(int paso) {
        if (verProducto == null || verProducto.fotos.size() < 2) return;
        int n = verProducto.fotos.size();
        verIndice = (verIndice + paso + n) % n;
        mostrarFoto();
    }

    // ───────────────────────── Mandar a un chat ─────────────────────────

    private void mandar(Comandos.Orden o, Db db) {
        String que = Textos.sinAcentos(o.texto("que", "tipo", "como"));
        if (que.isEmpty()) que = "catalogo";
        String numero = o.texto("a", "chat", "numero", "telefono", "para");
        boolean filtro = Comandos.haySelector(o);
        List<Producto> base = db.listarConFotos(false);
        List<Producto> ps = filtro ? Comandos.elegir(base, o) : base;
        boolean soloDisponibles = !Comandos.no(o.texto("disponibles")) && !que.startsWith("foto");
        if (soloDisponibles && !o.tiene("agotados")) {
            List<Producto> d = new ArrayList<>();
            for (Producto p : ps) if (p.disponible) d.add(p);
            ps = d;
        }
        if (ps.isEmpty()) {
            texto("No hay productos para mandar", filtro ? "Nada coincide con ese filtro." : "Todavía no hay productos guardados.");
            return;
        }
        final List<Producto> elegidos = ps;
        final String destino = numero;
        if (que.startsWith("texto") || que.startsWith("mensaje")) {
            Compartir.mandarTexto(this, PreciosProvider.lista(Ajustes.de(this), elegidos), destino);
            finish();
            return;
        }
        if (que.startsWith("foto")) {
            if (!filtro) {
                texto("¿Fotos de cuál producto?", "Dime cuál con id=. Ejemplo: " + Comandos.BASE_WEB + "mandar?que=fotos&id=12&a=5215512345678");
                return;
            }
            Producto p = elegidos.get(0);
            List<File> fotos = new ArrayList<>();
            for (Producto.Foto f : p.fotos) {
                File g = Fotos.grande(this, f.archivo);
                if (g.isFile()) fotos.add(g);
                if (fotos.size() == Compartir.MAX_FOTOS) break;
            }
            if (fotos.isEmpty()) Compartir.mandarTexto(this, p.textoWhatsApp(), destino);
            else Compartir.mandar(this, fotos, "image/jpeg", p.textoWhatsApp(), destino);
            finish();
            return;
        }
        int cual = que.startsWith("lista") || que.startsWith("precio") ? MandarHoja.LISTA
                : que.startsWith("tarjeta") || que.startsWith("imagen") ? MandarHoja.TARJETAS : MandarHoja.CATALOGO;
        List<Producto> lista = cual == MandarHoja.TARJETAS && elegidos.size() > Compartir.MAX_FOTOS
                ? new ArrayList<>(elegidos.subList(0, Compartir.MAX_FOTOS)) : elegidos;
        trabajando(cual == MandarHoja.TARJETAS ? "Haciendo las tarjetas…" : "Armando el PDF…",
                Textos.plural(lista.size(), "producto", "productos") + ". Luego se abre WhatsApp"
                        + (Textos.vacio(destino) ? " para elegir el chat." : " en ese chat.") + " Nada se envía solo.");
        Context c = getApplicationContext();
        Tareas.enFondo(() -> MandarHoja.armar(c, lista, cual, null), (archivos, e) -> {
            if (!vivo()) return;
            if (e != null) {
                texto("No se pudo armar", Tareas.mensaje(e));
                return;
            }
            String mime = cual == MandarHoja.TARJETAS ? "image/jpeg" : "application/pdf";
            Compartir.mandar(this, archivos, mime, cual == MandarHoja.TARJETAS ? null : Ajustes.de(this).mensaje(), destino);
            finish();
        });
    }
}
