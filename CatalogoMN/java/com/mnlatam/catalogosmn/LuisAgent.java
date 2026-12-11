package com.mnlatam.catalogosmn;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.widget.Toast;

import java.util.List;

/**
 * Lo que Catálogo MN hace con Luis Agent (com.luis.agent, firmado con la misma llave):
 *  - Pasarle tus precios a su «Lista de precios» (la que usan sus borradores) como CSV.
 *  - Abrirlo y darte la frase «Recuerda que…» para que aprenda los comandos de Catálogo MN.
 */
final class LuisAgent {
    private LuisAgent() {}

    static final String PAQUETE = "com.luis.agent";
    static final String LISTA = PAQUETE + ".CatalogActivity";

    static boolean instalado(Context c) {
        try {
            c.getPackageManager().getPackageInfo(PAQUETE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Abre la Lista de precios de Luis Agent con tus productos; él te los muestra para revisar y guardar. */
    static boolean pasarPrecios(Activity a) {
        List<Producto> ps = Db.de(a).listar(false);
        if (ps.isEmpty()) {
            Toast.makeText(a, "Todavía no hay productos guardados", Toast.LENGTH_LONG).show();
            return false;
        }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setClassName(PAQUETE, LISTA);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, Comandos.csvPrecios(ps));
        i.putExtra(Intent.EXTRA_SUBJECT, "Catálogo MN · " + Ajustes.de(a).negocio());
        try {
            a.startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(a, "No pude abrir la Lista de precios de Luis Agent (¿está actualizado?)", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    static void abrir(Activity a) {
        Intent i = a.getPackageManager().getLaunchIntentForPackage(PAQUETE);
        if (i == null) {
            Toast.makeText(a, "Luis Agent no está instalado", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            a.startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a, "No pude abrir Luis Agent", Toast.LENGTH_LONG).show();
        }
    }

    /** Lo que le dices una sola vez a Luis Agent para que sepa usar tu catálogo. */
    static String recuerda() {
        return "Recuerda que mi catálogo de productos está en la app Catálogo MN. Para usarlo abre con abrir_enlace "
                + Comandos.BASE_WEB + "ayuda con \"app\":\"" + Comandos.PAQUETE + "\" y lee la pantalla: ahí vienen los comandos "
                + "para buscar productos y sus id, ver sus fotos, ponerle nombre y precio a las fotos pendientes, cambiar precios, "
                + "marcar agotados, mandar el catálogo, la lista de precios o las fotos a un chat, pasar artículos de un PDF, "
                + "investigar un producto (ficha técnica y nivel), poner precios con mis reglas y pasar mis precios a tu lista de precios. Para nombrar fotos pendientes ve la lista en " + Comandos.BASE_WEB + "pendientes, mira cada una con "
                + Comandos.BASE_WEB + "ver?id=… y si no te dije el precio pregúntamelo. "
                + "Nada cambia hasta tocar «Aplicar» o «Eliminar»: tócalo solo si es justo lo que te pedí y antes de borrar "
                + "pregúntame. En WhatsApp nunca toques enviar sin preguntarme.";
    }
}
