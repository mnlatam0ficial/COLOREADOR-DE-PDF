package com.mnlatam.catalogosmn;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Lo que comparten todas las pantallas: permisos, cámara/galería, avisos y diálogos con el estilo de la app. */
public abstract class Base extends Activity {
    static final int REQ_PERMISO = 901;
    static final int REQ_CAMARA = 902;
    static final int REQ_GALERIA = 903;

    protected Ui ui;
    private Runnable trasPermiso;
    private String rutaCamara;

    @Override
    protected void onCreate(Bundle guardado) {
        super.onCreate(guardado);
        ui = new Ui(this);
        Window w = getWindow();
        w.setStatusBarColor(Ui.FONDO);
        w.setNavigationBarColor(Ui.FONDO);
        if (guardado != null) rutaCamara = guardado.getString("rutaCamara");
    }

    @Override
    protected void onSaveInstanceState(Bundle estado) {
        super.onSaveInstanceState(estado);
        if (rutaCamara != null) estado.putString("rutaCamara", rutaCamara);
    }

    boolean vivo() {
        return !isFinishing() && !isDestroyed();
    }

    void aviso(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    void avisoCorto(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** Copia al portapapeles. Android 13+ ya avisa solo; antes se avisa con un mensajito. */
    void copiar(String texto, String avisoCopiado) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText("Catálogo MN", texto));
        if (Build.VERSION.SDK_INT < 33) avisoCorto(avisoCopiado);
    }

    void ocultarTeclado(View v) {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && v != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    // ───────────────────────── Permiso de Descargas (solo Android 9) ─────────────────────────

    /** En Android 10+ no hace falta permiso para guardar en Descargas; en Android 9 se pide una vez. */
    void conDescargas(Runnable r) {
        if (Build.VERSION.SDK_INT >= 29
                || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
            r.run();
            return;
        }
        trasPermiso = r;
        requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_PERMISO);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] permisos, int[] resultados) {
        super.onRequestPermissionsResult(req, permisos, resultados);
        if (req != REQ_PERMISO) return;
        Runnable r = trasPermiso;
        trasPermiso = null;
        if (resultados.length > 0 && resultados[0] == PackageManager.PERMISSION_GRANTED) {
            if (r != null) r.run();
        } else {
            aviso("Sin ese permiso no puedo guardar en Descargas");
        }
    }

    // ───────────────────────── Fotos: cámara o galería ─────────────────────────

    /** Pregunta de dónde: "Tomar foto" o "Elegir de la galería" (varias a la vez). */
    void elegirFotos() {
        new AlertDialog.Builder(this, Ui.TEMA_DIALOGO)
                .setTitle("Agregar fotos")
                .setItems(new CharSequence[]{"Tomar foto", "Elegir de la galería (varias)"}, (d, i) -> {
                    if (i == 0) abrirCamara();
                    else abrirGaleria();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    void abrirCamara() {
        try {
            File f = new File(ArchivosProvider.carpeta(this, ArchivosProvider.DIR_CAMARA), "foto_" + System.currentTimeMillis() + ".jpg");
            Uri uri = ArchivosProvider.uriPara(this, f);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            i.setClipData(ClipData.newRawUri("foto", uri));
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            rutaCamara = f.getAbsolutePath();
            startActivityForResult(i, REQ_CAMARA);
        } catch (ActivityNotFoundException e) {
            rutaCamara = null;
            aviso("No encontré la cámara. Elige las fotos de la galería.");
        } catch (SecurityException e) {
            rutaCamara = null;
            aviso("Android no dejó abrir la cámara. Elige las fotos de la galería.");
        }
    }

    void abrirGaleria() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, REQ_GALERIA);
        } catch (ActivityNotFoundException e) {
            aviso("No hay galería para elegir fotos");
        }
    }

    /** Cada pantalla decide qué hacer con las fotos elegidas. */
    protected void fotosElegidas(List<Uri> fotos) {
    }

    /**
     * Después de copiar una foto: si es la que la cámara dejó para esta app (caché/camara), se borra.
     * Cualquier otro archivo (una foto de tu galería o compartida desde otra app) NUNCA se toca.
     * Antes se borraba todo lo que llegara como file://, y en Android 9 eso podía borrar tus fotos originales.
     */
    static void borrarSiEsDeCamara(Context c, Uri u) {
        if (u == null || !"file".equals(u.getScheme()) || u.getPath() == null) return;
        try {
            File f = new File(u.getPath()).getCanonicalFile();
            File dir = ArchivosProvider.carpeta(c, ArchivosProvider.DIR_CAMARA).getCanonicalFile();
            if (dir.equals(f.getParentFile())) f.delete();
        } catch (IOException ignorado) {
            // Si no se puede saber de dónde es, no se borra nada
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_CAMARA) {
            String ruta = rutaCamara;
            rutaCamara = null;
            if (ruta == null) return;
            File f = new File(ruta);
            if (res == RESULT_OK && f.isFile() && f.length() > 0) {
                List<Uri> l = new ArrayList<>();
                l.add(Uri.fromFile(f));
                fotosElegidas(l);
            } else {
                f.delete();
                if (res == RESULT_OK) aviso("La cámara no entregó la foto. Intenta otra vez o elígela de la galería.");
            }
        } else if (req == REQ_GALERIA && res == RESULT_OK && data != null) {
            List<Uri> l = urisDe(data);
            if (!l.isEmpty()) fotosElegidas(l);
        }
    }

    static List<Uri> urisDe(Intent data) {
        List<Uri> l = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int k = 0; k < clip.getItemCount(); k++) {
                Uri u = clip.getItemAt(k).getUri();
                if (u != null && !l.contains(u)) l.add(u);
            }
        }
        Uri u = data.getData();
        if (u != null && !l.contains(u)) l.add(u);
        return l;
    }

    // ───────────────────────── Diálogos ─────────────────────────

    AlertDialog.Builder dialogo() {
        return new AlertDialog.Builder(this, Ui.TEMA_DIALOGO);
    }

    void confirmar(String titulo, String mensaje, String si, Runnable alAceptar) {
        dialogo().setTitle(titulo).setMessage(mensaje)
                .setPositiveButton(si, (d, i) -> alAceptar.run())
                .setNegativeButton("Cancelar", null)
                .show();
    }

    interface AlEscribir {
        void texto(String valor);
    }

    /** Diálogo con un campo de texto. */
    void pedirTexto(String titulo, String pista, String valor, int tipo, AlEscribir alGuardar) {
        EditText e = ui.campo(pista, 16, 400, 48, 12, Ui.SUPERFICIE);
        e.setText(valor == null ? "" : valor);
        if (tipo != 0) e.setInputType(tipo);
        e.setSelection(e.getText().length());
        LinearLayout caja = ui.columna();
        caja.setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0);
        caja.addView(e, Ui.lp(Ui.MATCH, Ui.WRAP));
        AlertDialog d = dialogo().setTitle(titulo).setView(caja)
                .setPositiveButton("Guardar", (x, i) -> alGuardar.texto(e.getText().toString().trim()))
                .setNegativeButton("Cancelar", null)
                .create();
        d.setOnShowListener(x -> {
            e.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT);
        });
        d.show();
    }

    interface AlElegir {
        void elegida(String categoria);
    }

    /** Elegir categoría: las que ya existen + "Nueva categoría…". */
    void elegirCategoria(String actual, AlElegir alElegir) {
        List<String> cats = Db.de(this).categorias();
        List<String> opciones = new ArrayList<>(cats);
        opciones.add("Nueva categoría…");
        if (!Textos.vacio(actual)) opciones.add("Sin categoría");
        dialogo().setTitle("Categoría")
                .setItems(opciones.toArray(new CharSequence[0]), (d, i) -> {
                    String op = opciones.get(i);
                    if (i < cats.size()) {
                        alElegir.elegida(op);
                    } else if (op.equals("Sin categoría")) {
                        alElegir.elegida("");
                    } else {
                        pedirTexto("Nueva categoría", "Ej. Tenis, Gorras, Ropa", "",
                                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS,
                                t -> alElegir.elegida(Textos.capitalizar(t)));
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    interface AlNivel {
        void nivel(int n);
    }

    /** Elegir el nivel (1 a 5 según en cuánto se consigue en internet, con tus rangos) o "Sin nivel". */
    void elegirNivel(int actual, AlNivel alElegir) {
        ReglasPrecio r = Ajustes.de(this).reglasPrecio();
        CharSequence[] ops = new CharSequence[ReglasPrecio.NIVELES + 1];
        for (int i = 1; i <= ReglasPrecio.NIVELES; i++) {
            Double precio = r.porNivel[i];
            ops[i - 1] = "Nivel " + i + " · " + r.rango(i) + (precio != null ? "  →  " + Precios.formato(precio) : "") + (i == actual ? "  ✓" : "");
        }
        ops[ReglasPrecio.NIVELES] = "Sin nivel" + (ReglasPrecio.nivelValido(actual) ? "" : "  ✓");
        dialogo().setTitle("¿En cuánto se consigue en internet?")
                .setItems(ops, (d, i) -> alElegir.nivel(i < ReglasPrecio.NIVELES ? i + 1 : 0))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Ventanita de "trabajando…" con barra de avance. */
    final class Espera {
        final Dialog d;
        final TextView texto;
        final ProgressBar barra;

        Espera(String mensaje) {
            d = new Dialog(Base.this);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout caja = ui.fila();
            caja.setBackground(ui.forma(Ui.SUPERFICIE, 18, Ui.BORDE, 1));
            caja.setPadding(ui.dp(20), ui.dp(20), ui.dp(22), ui.dp(20));
            barra = new ProgressBar(Base.this);
            barra.setIndeterminate(true);
            caja.addView(barra, ui.lpDp(30, 30));
            texto = ui.texto(mensaje, 15, 400, Ui.TEXTO);
            texto.setLineSpacing(0, 1.2f);
            caja.addView(texto, Ui.margen(Ui.lp(0, Ui.WRAP, 1), ui.dp(16), 0, 0, 0));
            d.setContentView(caja);
            d.setCancelable(false);
            Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - ui.dp(48), ui.dp(380)),
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                w.setGravity(Gravity.CENTER);
            }
            d.show();
        }

        void texto(String s) {
            texto.setText(s);
        }

        void cerrar() {
            try {
                if (d.isShowing()) d.dismiss();
            } catch (IllegalArgumentException ignorado) {
                // la pantalla ya se cerró
            }
        }
    }

    Espera espera(String mensaje) {
        return new Espera(mensaje);
    }

    /** Aviso con botones (por ejemplo "Quedó en Descargas" + Abrir / Mandar). */
    void avisoConAcciones(String titulo, String mensaje, String accion1, Runnable r1, String accion2, Runnable r2) {
        AlertDialog.Builder b = dialogo().setTitle(titulo).setMessage(mensaje);
        // Si un botón no trae acción, solo cierra el aviso (antes eso tronaba con NullPointerException)
        if (accion1 != null) b.setPositiveButton(accion1, r1 == null ? null : (d, i) -> r1.run());
        if (accion2 != null) b.setNeutralButton(accion2, r2 == null ? null : (d, i) -> r2.run());
        b.setNegativeButton("Listo", (DialogInterface.OnClickListener) null);
        b.show();
    }
}
