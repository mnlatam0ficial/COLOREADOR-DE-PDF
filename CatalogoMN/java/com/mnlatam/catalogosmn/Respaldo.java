package com.mnlatam.catalogosmn;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Respaldos: un .zip con catalogo.json + las fotos. Restaura ese .zip o el .json de la versión web. */
final class Respaldo {
    private Respaldo() {}

    private static final long SEMANA = 7L * 24 * 60 * 60 * 1000;
    private static volatile boolean semanalCorriendo;

    static final class Resultado {
        int productos;
        int pendientes;
        int fotos;
        int fallidas;
        boolean web;
        String nombre;
        File zip;
    }

    // ───────────────────────── Crear ─────────────────────────

    /** Arma el .zip en el caché (de ahí se copia a Descargas o se comparte). */
    static File crearZip(Context ctx) throws IOException {
        Context c = ctx.getApplicationContext();
        Db db = Db.de(c);
        List<Producto> todos = new ArrayList<>(db.listarConFotos(false));
        todos.addAll(db.listarConFotos(true));
        Calendar cal = Calendar.getInstance();
        String fecha = String.format(Locale.US, "%sT%02d:%02d:%02d", Textos.fechaCorta(cal), cal.get(Calendar.HOUR_OF_DAY),
                cal.get(Calendar.MINUTE), cal.get(Calendar.SECOND));
        String json = RespaldoDatos.json(todos, Ajustes.de(c).exportar(), fecha);
        File dir = ArchivosProvider.carpeta(c, ArchivosProvider.DIR_COMPARTIR);
        String nombre = "CatalogoMN_respaldo_" + Textos.fechaCorta(cal) + ".zip";
        File zip = new File(dir, nombre);
        File tmp = new File(dir, nombre + ".tmp");
        try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp), 128 * 1024))) {
            z.setLevel(Deflater.BEST_COMPRESSION);
            z.putNextEntry(new ZipEntry("catalogo.json"));
            z.write(json.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.setLevel(Deflater.NO_COMPRESSION); // las fotos JPEG ya vienen comprimidas
            Set<String> puestas = new HashSet<>();
            for (Producto p : todos) {
                for (Producto.Foto f : p.fotos) {
                    if (!puestas.add(f.archivo)) continue;
                    File g = Fotos.grande(c, f.archivo);
                    if (!g.isFile()) continue;
                    z.putNextEntry(new ZipEntry("fotos/" + f.archivo));
                    try (InputStream in = new FileInputStream(g)) {
                        Fotos.copiar(in, z);
                    }
                    z.closeEntry();
                }
            }
            File logo = Fotos.logo(c);
            if (logo.isFile()) {
                z.putNextEntry(new ZipEntry("logo.jpg"));
                try (InputStream in = new FileInputStream(logo)) {
                    Fotos.copiar(in, z);
                }
                z.closeEntry();
            }
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            throw e;
        }
        zip.delete();
        if (!tmp.renameTo(zip)) {
            tmp.delete();
            throw new IOException("No se pudo preparar el respaldo (¿falta espacio?)");
        }
        return zip;
    }

    /** Respaldo completo a Descargas. El .zip queda también en el caché por si lo quieres mandar. */
    static Resultado respaldarEnDescargas(Context ctx) throws IOException {
        Context c = ctx.getApplicationContext();
        File zip = crearZip(c);
        Compartir.Guardado g = Compartir.guardarEnDescargas(c, zip, zip.getName());
        Ajustes.de(c).numero(Ajustes.ULTIMO_RESPALDO, System.currentTimeMillis());
        Resultado r = new Resultado();
        r.nombre = g.nombre;
        r.zip = zip;
        r.productos = Db.de(c).contar(false);
        return r;
    }

    /** "Respaldo cada semana": al abrir la app, si ya pasó una semana, deja una copia en Descargas (y borra la anterior automática). */
    static void revisarSemanal(Base a) {
        Context c = a.getApplicationContext();
        Ajustes aj = Ajustes.de(c);
        if (!aj.respaldoSemanal() || semanalCorriendo) return;
        long ahora = System.currentTimeMillis();
        if (ahora - aj.ultimoRespaldo() < SEMANA) return;
        if (Build.VERSION.SDK_INT < 29
                && c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        if (Db.de(c).contar(false) == 0) return;
        semanalCorriendo = true;
        Tareas.enFondo(() -> {
            File zip = crearZip(c);
            try {
                Compartir.Guardado g = Compartir.guardarEnDescargas(c, zip, zip.getName());
                String anterior = aj.ultimoRespaldoAuto();
                if (!anterior.isEmpty() && !anterior.equals(g.donde)) Compartir.borrarDeDescargas(c, anterior);
                aj.texto(Ajustes.ULTIMO_RESPALDO_AUTO, g.donde);
                aj.numero(Ajustes.ULTIMO_RESPALDO, System.currentTimeMillis());
                return g;
            } finally {
                zip.delete();
            }
        }, (g, e) -> {
            semanalCorriendo = false;
            if (g != null && a.vivo()) Toast.makeText(a, "Respaldo semanal guardado en Descargas", Toast.LENGTH_SHORT).show();
        });
    }

    // ───────────────────────── Restaurar ─────────────────────────

    /** Cambia TODO el catálogo por el del respaldo (.zip de esta app o .json de la versión web). */
    static Resultado restaurar(Context ctx, Uri uri, RespaldoDatos.Avance avance) throws IOException {
        Context c = ctx.getApplicationContext();
        File tmp = new File(c.getCacheDir(), "restaurar.tmp");
        try {
            try (InputStream in = c.getContentResolver().openInputStream(uri);
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp), 128 * 1024)) {
                if (in == null) throw new IOException("No se pudo abrir el archivo");
                Fotos.copiar(in, out);
            }
            int primero = primerCaracter(tmp);
            if (primero == 'P') return desdeZip(c, tmp, avance);
            if (primero == '{') return desdeJson(c, tmp, avance);
            throw new IOException("Ese archivo no es un respaldo. Elige el .zip de esta app o el .json de la versión web.");
        } finally {
            tmp.delete();
        }
    }

    private static Resultado desdeZip(Context c, File archivo, RespaldoDatos.Avance avance) throws IOException {
        List<String> creadas = new ArrayList<>();
        File logoNuevo = new File(c.getFilesDir(), "logo_restaurado.tmp");
        try (ZipFile z = new ZipFile(archivo)) {
            ZipEntry ej = z.getEntry("catalogo.json");
            if (ej == null) {
                // ¿Es el .json de la versión web metido en un .zip?
                ZipEntry web = null;
                Enumeration<? extends ZipEntry> e = z.entries();
                while (e.hasMoreElements()) {
                    ZipEntry x = e.nextElement();
                    if (!x.isDirectory() && x.getName().toLowerCase(Locale.ROOT).endsWith(".json")) {
                        web = x;
                        break;
                    }
                }
                if (web == null) throw new IOException("Ese .zip no es un respaldo de Catálogo MN.");
                try (Reader r = new InputStreamReader(new BufferedInputStream(z.getInputStream(web), 256 * 1024), StandardCharsets.UTF_8)) {
                    RespaldoDatos.Leido l = RespaldoDatos.leerWeb(r, fotero(c, creadas), avance);
                    Resultado res = aplicar(c, l, null);
                    res.web = true;
                    return res;
                }
            }
            RespaldoDatos.Leido l;
            try (InputStream in = z.getInputStream(ej)) {
                l = RespaldoDatos.leerNativo(leerTexto(in));
            }
            int hechos = 0;
            File t = new File(c.getCacheDir(), "restaurar_foto.tmp");
            for (Producto p : l.productos) {
                List<Producto.Foto> nuevas = new ArrayList<>();
                for (Producto.Foto f : p.fotos) {
                    ZipEntry fe = z.getEntry(f.archivo);
                    if (fe == null) {
                        l.fotosFallidas++;
                        continue;
                    }
                    try {
                        try (InputStream in = z.getInputStream(fe); OutputStream out = new FileOutputStream(t)) {
                            Fotos.copiar(in, out);
                        }
                        Fotos.Nueva n = Fotos.adoptarJpeg(c, t);
                        creadas.add(n.archivo);
                        Producto.Foto pf = new Producto.Foto();
                        pf.archivo = n.archivo;
                        pf.ancho = n.ancho;
                        pf.alto = n.alto;
                        nuevas.add(pf);
                    } catch (IOException e) {
                        l.fotosFallidas++;
                    } finally {
                        t.delete();
                    }
                }
                p.fotos.clear();
                p.fotos.addAll(nuevas);
                if (avance != null) avance.productos(++hechos);
            }
            ZipEntry le = z.getEntry("logo.jpg");
            if (le != null) {
                try (InputStream in = z.getInputStream(le); OutputStream out = new FileOutputStream(logoNuevo)) {
                    Fotos.copiar(in, out);
                }
            }
            return aplicar(c, l, logoNuevo.isFile() ? logoNuevo : null);
        } catch (IOException | RuntimeException | Error e) {
            for (String a : creadas) Fotos.borrar(c, a);
            throw e;
        } finally {
            logoNuevo.delete();
        }
    }

    private static Resultado desdeJson(Context c, File archivo, RespaldoDatos.Avance avance) throws IOException {
        if (cabeza(archivo, 400).contains(RespaldoDatos.TIPO)) {
            // catalogo.json suelto (sin el .zip): vienen los productos, pero no las fotos
            RespaldoDatos.Leido l;
            try (InputStream in = new FileInputStream(archivo)) {
                l = RespaldoDatos.leerNativo(leerTexto(in));
            }
            for (Producto p : l.productos) {
                l.fotosFallidas += p.fotos.size();
                p.fotos.clear();
            }
            return aplicar(c, l, null);
        }
        List<String> creadas = new ArrayList<>();
        try (Reader r = new InputStreamReader(new BufferedInputStream(new FileInputStream(archivo), 256 * 1024), StandardCharsets.UTF_8)) {
            RespaldoDatos.Leido l = RespaldoDatos.leerWeb(r, fotero(c, creadas), avance);
            Resultado res = aplicar(c, l, null);
            res.web = true;
            return res;
        } catch (IOException | RuntimeException | Error e) {
            for (String a : creadas) Fotos.borrar(c, a);
            throw e;
        }
    }

    private static RespaldoDatos.Fotero fotero(Context c, List<String> creadas) {
        return datos -> {
            Fotos.Nueva n = Fotos.importarBytes(c, datos);
            creadas.add(n.archivo);
            Producto.Foto f = new Producto.Foto();
            f.archivo = n.archivo;
            f.ancho = n.ancho;
            f.alto = n.alto;
            return f;
        };
    }

    private static Resultado aplicar(Context c, RespaldoDatos.Leido l, File logo) throws IOException {
        Db db = Db.de(c);
        db.reemplazarTodo(l.productos);
        Ajustes.de(c).importar(l.ajustes);
        if (logo != null && logo.isFile() && logo.length() > 0) {
            File destino = Fotos.logo(c);
            destino.delete();
            if (!logo.renameTo(destino)) {
                try (InputStream in = new FileInputStream(logo); OutputStream out = new FileOutputStream(destino)) {
                    Fotos.copiar(in, out);
                }
            }
        }
        Fotos.limpiarSobrantes(c, db.archivosEnUso());
        Resultado r = new Resultado();
        for (Producto p : l.productos) {
            if (p.pendiente) r.pendientes++;
            else r.productos++;
            r.fotos += p.fotos.size();
        }
        r.fallidas = l.fotosFallidas;
        return r;
    }

    // ───────────────────────── Utilidades ─────────────────────────

    private static int primerCaracter(File f) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
            int b;
            int i = 0;
            while ((b = in.read()) >= 0) {
                if (i < 3 && (b == 0xEF || b == 0xBB || b == 0xBF)) { // BOM de UTF-8
                    i++;
                    continue;
                }
                if (b != ' ' && b != '\n' && b != '\r' && b != '\t') return b;
                i++;
            }
            return -1;
        }
    }

    private static String cabeza(File f, int n) throws IOException {
        byte[] b = new byte[n];
        int leidos = 0;
        try (InputStream in = new FileInputStream(f)) {
            int r;
            while (leidos < n && (r = in.read(b, leidos, n - leidos)) > 0) leidos += r;
        }
        return new String(b, 0, leidos, StandardCharsets.UTF_8);
    }

    private static String leerTexto(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        return new String(o.toByteArray(), StandardCharsets.UTF_8);
    }
}
