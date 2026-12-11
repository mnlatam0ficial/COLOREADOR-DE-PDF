package com.mnlatam.catalogosmn;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Productos y precios para Luis Agent (u otra app firmada con tu misma llave).
 *  content://com.mnlatam.catalogosmn.precios/productos    → una fila por producto
 *  content://com.mnlatam.catalogosmn.precios/disponibles  → solo los disponibles
 *  content://com.mnlatam.catalogosmn.precios/texto        → una sola fila con la lista lista para contestar
 * Se apaga con "Precios para Luis Agent" en Ajustes. Solo lectura.
 */
public class PreciosProvider extends ContentProvider {
    static final String[] COLUMNAS = {"_id", "nombre", "categoria", "precio", "moneda", "precio_texto", "disponible", "descripcion", "fotos"};

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] proyeccion, String seleccion, String[] args, String orden) {
        Context c = getContext();
        if (c == null) return null;
        String ruta = uri.getLastPathSegment();
        boolean texto = "texto".equals(ruta);
        if (!Ajustes.de(c).preciosLuis()) return new MatrixCursor(texto ? new String[]{"texto"} : COLUMNAS, 0);
        List<Producto> productos = Db.de(c).listar(false);
        if (texto) {
            MatrixCursor m = new MatrixCursor(new String[]{"texto"}, 1);
            m.addRow(new Object[]{lista(Ajustes.de(c), productos)});
            return m;
        }
        boolean soloDisponibles = "disponibles".equals(ruta);
        MatrixCursor m = new MatrixCursor(COLUMNAS, productos.size());
        for (Producto p : productos) {
            if (soloDisponibles && !p.disponible) continue;
            m.addRow(new Object[]{p.id, p.nombreVisible(), p.categoria, p.precio, p.moneda,
                    Precios.conMoneda(p.precio, p.moneda), p.disponible ? 1 : 0, p.descripcion, p.numFotos});
        }
        return m;
    }

    /** "MN LATAM — productos y precios al 8 de diciembre de 2026" agrupado por categoría. */
    static String lista(Ajustes a, List<Producto> productos) {
        List<CatalogoPdf.Item> items = new ArrayList<>();
        for (Producto p : productos) {
            CatalogoPdf.Item it = new CatalogoPdf.Item();
            it.nombre = p.nombreVisible();
            it.categoria = p.categoria;
            it.precio = p.precio;
            it.moneda = p.moneda;
            it.disponible = p.disponible;
            it.descripcion = p.descripcion;
            items.add(it);
        }
        StringBuilder sb = new StringBuilder();
        sb.append(a.negocio()).append(" — productos y precios al ").append(Textos.fechaLarga(Calendar.getInstance())).append('\n');
        String actual = null;
        for (CatalogoPdf.Item it : CatalogoPdf.ordenados(items)) {
            String cat = Textos.vacio(it.categoria) ? "Otros" : it.categoria.trim();
            if (actual == null || Textos.comparar(actual, cat) != 0) {
                sb.append('\n').append(cat.toUpperCase(Locale.ROOT)).append('\n');
                actual = cat;
            }
            sb.append("- ").append(it.nombre).append(": ");
            sb.append(it.disponible ? Precios.conMoneda(it.precio, it.moneda) : "AGOTADO");
            if (!Textos.vacio(it.descripcion)) sb.append(" (").append(it.descripcion.trim().replace('\n', ' ')).append(')');
            sb.append('\n');
        }
        String wa = Textos.numeroBonito(a.whatsapp());
        if (!wa.isEmpty()) sb.append("\nPedidos por WhatsApp: ").append(wa).append('\n');
        return sb.toString();
    }

    @Override
    public String getType(Uri uri) {
        return "texto".equals(uri.getLastPathSegment()) ? "vnd.android.cursor.item/vnd.com.mnlatam.catalogosmn.texto"
                : "vnd.android.cursor.dir/vnd.com.mnlatam.catalogosmn.producto";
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
