package com.mnlatam.catalogosmn;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Mandar a WhatsApp Business (o WhatsApp), guardar en Descargas y abrir archivos. */
final class Compartir {
    private Compartir() {}

    static final String WA_BUSINESS = "com.whatsapp.w4b";
    static final String WA = "com.whatsapp";
    /** WhatsApp no acepta más de este número de fotos en un solo envío. */
    static final int MAX_FOTOS = 30;

    /** WhatsApp Business primero (es el que usas con tus clientes); si no está, WhatsApp normal. */
    static String whatsapp(Context c) {
        PackageManager pm = c.getPackageManager();
        for (String p : new String[]{WA_BUSINESS, WA}) {
            try {
                pm.getPackageInfo(p, 0);
                return p;
            } catch (PackageManager.NameNotFoundException e) {
                // no instalado
            }
        }
        return null;
    }

    /** Manda uno o varios archivos (con texto opcional) directo a WhatsApp; si no hay WhatsApp, deja elegir la app. */
    static void mandar(Activity a, List<File> archivos, String mime, String texto) {
        mandar(a, archivos, mime, texto, null);
    }

    /** Igual, pero si das un número abre el envío directo en ese chat (tú tocas enviar). */
    static void mandar(Activity a, List<File> archivos, String mime, String texto, String numero) {
        if (archivos.isEmpty()) return;
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : archivos) uris.add(ArchivosProvider.uriPara(a, f));
        Intent i;
        if (uris.size() == 1) {
            i = new Intent(Intent.ACTION_SEND);
            i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        i.setType(mime);
        if (!Textos.vacio(texto)) i.putExtra(Intent.EXTRA_TEXT, texto);
        ClipData clip = ClipData.newRawUri(archivos.get(0).getName(), uris.get(0));
        for (int k = 1; k < uris.size(); k++) clip.addItem(new ClipData.Item(uris.get(k)));
        i.setClipData(clip);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        abrirWhatsApp(a, i, "Mandar con…", numero);
    }

    /** Solo texto (un producto sin fotos, o la lista de precios escrita). */
    static void mandarTexto(Activity a, String texto) {
        mandarTexto(a, texto, null);
    }

    static void mandarTexto(Activity a, String texto, String numero) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, texto);
        abrirWhatsApp(a, i, "Mandar con…", numero);
    }

    /** Compartir con la app que elijas (Drive, correo…), sin ir directo a WhatsApp. Para el respaldo. */
    static void compartirArchivo(Activity a, File f, String titulo) {
        Uri uri = ArchivosProvider.uriPara(a, f);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(ArchivosProvider.tipoPorNombre(f.getName()));
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.setClipData(ClipData.newRawUri(f.getName(), uri));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            a.startActivity(Intent.createChooser(i, titulo));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a, "No hay una app para compartir", Toast.LENGTH_LONG).show();
        }
    }

    private static void abrirWhatsApp(Activity a, Intent i, String titulo, String numero) {
        String wa = whatsapp(a);
        if (wa != null) {
            i.setPackage(wa);
            String jid = Comandos.jidWhatsApp(numero);
            if (!jid.isEmpty()) i.putExtra("jid", jid);
            try {
                a.startActivity(i);
                return;
            } catch (ActivityNotFoundException e) {
                i.setPackage(null);
            }
        }
        try {
            a.startActivity(Intent.createChooser(i, titulo));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a, "No hay una app para mandarlo", Toast.LENGTH_LONG).show();
        }
    }

    /** Abre el archivo con la app que corresponda (visor de PDF, galería…). */
    static void abrir(Activity a, File f) {
        Uri uri = ArchivosProvider.uriPara(a, f);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, ArchivosProvider.tipoPorNombre(f.getName()));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            a.startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a, "No hay una app para abrir " + f.getName(), Toast.LENGTH_LONG).show();
        }
    }

    // ───────────────────────── Descargas ─────────────────────────

    static final class Guardado {
        final String nombre;
        /** content:// (Android 10+) o ruta del archivo (Android 9), para poder borrar el respaldo viejo. */
        final String donde;

        Guardado(String nombre, String donde) {
            this.nombre = nombre;
            this.donde = donde;
        }
    }

    /**
     * Copia el archivo a la carpeta Descargas. En Android 9 hace falta el permiso de almacenamiento
     * (lo pide Base.conDescargas antes de llamar aquí).
     */
    static Guardado guardarEnDescargas(Context c, File origen, String nombre) throws IOException {
        String mime = ArchivosProvider.tipoPorNombre(nombre);
        if (Build.VERSION.SDK_INT >= 29) return Descargas29.guardar(c, origen, nombre, mime);
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("No existe la carpeta Descargas");
        File destino = nombreLibre(dir, nombre);
        try (InputStream in = new FileInputStream(origen); OutputStream out = new FileOutputStream(destino)) {
            Fotos.copiar(in, out);
        } catch (IOException e) {
            destino.delete();
            throw new IOException("Sin permiso o sin espacio para guardar en Descargas", e);
        }
        MediaScannerConnection.scanFile(c, new String[]{destino.getAbsolutePath()}, new String[]{mime}, null);
        return new Guardado(destino.getName(), destino.getAbsolutePath());
    }

    /** Borra un archivo que esta app dejó antes en Descargas (el respaldo semanal anterior). */
    static void borrarDeDescargas(Context c, String donde) {
        if (Textos.vacio(donde)) return;
        try {
            if (donde.startsWith("content://")) {
                c.getContentResolver().delete(Uri.parse(donde), null, null);
            } else {
                new File(donde).delete();
            }
        } catch (Exception ignorado) {
            // Si el usuario ya lo movió o borró, no pasa nada
        }
    }

    /** Android 10+: MediaStore, sin pedir permisos. Clase aparte para no tocar estas APIs en Android 9. */
    // Solo se usa cuando Build.VERSION.SDK_INT >= 29 (ver arriba). @RequiresApi sería lo moderno, pero es de AndroidX.
    @android.annotation.TargetApi(29)
    @android.annotation.SuppressLint("UseRequiresApi")
    private static final class Descargas29 {
        static Guardado guardar(Context c, File origen, String nombre, String mime) throws IOException {
            ContentResolver cr = c.getContentResolver();
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, nombre);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new IOException("Android no dejó crear el archivo en Descargas");
            try (OutputStream out = cr.openOutputStream(uri); InputStream in = new FileInputStream(origen)) {
                if (out == null) throw new IOException("No se pudo abrir el archivo en Descargas");
                Fotos.copiar(in, out);
            } catch (IOException e) {
                cr.delete(uri, null, null);
                throw e;
            }
            ContentValues fin = new ContentValues();
            fin.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, fin, null, null);
            String real = nombre;
            try (Cursor cur = cr.query(uri, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
                if (cur != null && cur.moveToFirst()) {
                    String n = cur.getString(0);
                    if (n != null && !n.isEmpty()) real = n;
                }
            }
            return new Guardado(real, uri.toString());
        }
    }

    private static File nombreLibre(File dir, String nombre) {
        File f = new File(dir, nombre);
        if (!f.exists()) return f;
        int punto = nombre.lastIndexOf('.');
        String base = punto > 0 ? nombre.substring(0, punto) : nombre;
        String ext = punto > 0 ? nombre.substring(punto) : "";
        for (int i = 1; i < 1000; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }
}
