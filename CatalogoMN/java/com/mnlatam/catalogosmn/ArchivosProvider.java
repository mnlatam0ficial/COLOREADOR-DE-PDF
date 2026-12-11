package com.mnlatam.catalogosmn;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * FileProvider mínimo (sin AndroidX). Solo expone tres carpetas:
 *  - compartir/ (caché): PDF, tarjetas y respaldos para WhatsApp o Abrir — solo lectura
 *  - camara/    (caché): donde la app de Cámara escribe la foto nueva
 *  - fotos/     (datos): las fotos de los productos, para "Mandar con sus N fotos" — solo lectura
 * content://com.mnlatam.catalogosmn.archivos/<carpeta>/<nombre>
 * No es "exported": solo entra quien recibe el permiso en el Intent.
 */
public class ArchivosProvider extends ContentProvider {
    static final String DIR_COMPARTIR = "compartir";
    static final String DIR_CAMARA = "camara";
    static final String DIR_FOTOS = "fotos";
    private static final long DOS_DIAS = 2L * 24 * 60 * 60 * 1000;

    static String autoridad(Context c) {
        return c.getPackageName() + ".archivos";
    }

    static File carpeta(Context c, String dir) {
        File base = DIR_FOTOS.equals(dir) ? c.getFilesDir() : c.getCacheDir();
        File d = new File(base, dir);
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    static Uri uriPara(Context c, File f) {
        return new Uri.Builder()
                .scheme("content")
                .authority(autoridad(c))
                .appendPath(f.getParentFile().getName())
                .appendPath(f.getName())
                .build();
    }

    static String tipoPorNombre(String nombre) {
        String n = nombre == null ? "" : nombre.toLowerCase(Locale.ROOT);
        int punto = n.lastIndexOf('.');
        String ext = punto >= 0 ? n.substring(punto + 1) : "";
        switch (ext) {
            case "pdf": return "application/pdf";
            case "zip": return "application/zip";
            case "json": return "application/json";
            case "jpg": case "jpeg": return "image/jpeg";
            case "png": return "image/png";
            case "txt": return "text/plain";
            default: return "application/octet-stream";
        }
    }

    /** Borra lo que quedó de días anteriores en el caché (copias para compartir y fotos de cámara). */
    static void limpiarViejos(Context c) {
        long limite = System.currentTimeMillis() - DOS_DIAS;
        for (String dir : new String[]{DIR_COMPARTIR, DIR_CAMARA}) {
            File[] archivos = new File(c.getCacheDir(), dir).listFiles();
            if (archivos == null) continue;
            for (File f : archivos) {
                if (f.isFile() && f.lastModified() < limite) f.delete();
            }
        }
    }

    private File archivoDe(Uri uri) throws FileNotFoundException {
        List<String> seg = uri.getPathSegments();
        if (seg == null || seg.size() != 2) throw new FileNotFoundException("Ruta inválida");
        String dir = seg.get(0);
        String nombre = seg.get(1);
        if (!DIR_COMPARTIR.equals(dir) && !DIR_CAMARA.equals(dir) && !DIR_FOTOS.equals(dir)) {
            throw new FileNotFoundException("Carpeta no permitida");
        }
        if (nombre.isEmpty() || nombre.contains("/") || nombre.equals(".") || nombre.equals("..")) {
            throw new FileNotFoundException("Nombre inválido");
        }
        Context c = getContext();
        if (c == null) throw new FileNotFoundException("Sin contexto");
        File base = new File(DIR_FOTOS.equals(dir) ? c.getFilesDir() : c.getCacheDir(), dir);
        File f = new File(base, nombre);
        try {
            if (!f.getCanonicalPath().startsWith(base.getCanonicalPath() + File.separator)) {
                throw new FileNotFoundException("Fuera de la carpeta");
            }
        } catch (IOException e) {
            throw new FileNotFoundException("Ruta inválida");
        }
        return f;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = archivoDe(uri);
        int modo = ParcelFileDescriptor.parseMode(mode);
        boolean escribe = (modo & ParcelFileDescriptor.MODE_WRITE_ONLY) != 0 || (modo & ParcelFileDescriptor.MODE_READ_WRITE) != 0;
        if (escribe) {
            // Solo la cámara puede escribir, y solo en camara/
            if (!DIR_CAMARA.equals(f.getParentFile().getName())) throw new SecurityException("Solo lectura");
            File padre = f.getParentFile();
            if (!padre.isDirectory()) padre.mkdirs();
        }
        return ParcelFileDescriptor.open(f, modo);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f;
        try {
            f = archivoDe(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] pedidas = projection != null ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        List<String> columnas = new ArrayList<>();
        List<Object> valores = new ArrayList<>();
        for (String col : pedidas) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                columnas.add(col);
                valores.add(f.getName());
            } else if (OpenableColumns.SIZE.equals(col)) {
                columnas.add(col);
                valores.add(f.length());
            }
        }
        MatrixCursor cursor = new MatrixCursor(columnas.toArray(new String[0]), 1);
        cursor.addRow(valores.toArray());
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return tipoPorNombre(uri.getLastPathSegment());
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Solo lectura");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
