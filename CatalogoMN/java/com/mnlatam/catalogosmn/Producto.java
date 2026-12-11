package com.mnlatam.catalogosmn;

import java.util.ArrayList;
import java.util.List;

/** Un producto del catálogo, con sus fotos (la primera es la portada). */
final class Producto {
    long id;
    String nombre = "";
    String categoria = "";
    Double precio;
    String moneda = "MXN";
    String descripcion = "";
    boolean disponible = true;
    /** Recién agregado con fotos: espera que el usuario revise nombre y precio. */
    boolean pendiente;
    /** La IA cree que es otra foto de este producto ya guardado (0 = ninguno). */
    long sugerido;
    /** Ficha técnica (marca, modelo, código, material…) que llenó la IA o tú. */
    Ficha ficha = new Ficha();
    /** 1 a 5 según en cuánto se consigue en internet (0 = sin nivel). Con tus reglas se vuelve precio. */
    int nivel;
    /** El precio lo ponen tus reglas (por nivel o categoría). Si lo escribes a mano, deja de ser automático. */
    boolean precioAuto;
    long creado;
    long actualizado;

    /** Se llenan al listar (sin cargar todas las fotos). */
    int numFotos;
    String portada;

    final List<Foto> fotos = new ArrayList<>();

    static final class Foto {
        long id;
        long producto;
        String archivo;
        int orden;
        int ancho;
        int alto;
    }

    String nombreVisible() {
        return Textos.vacio(nombre) ? "Sin nombre" : nombre.trim();
    }

    String precioTexto() {
        return Precios.formato(precio);
    }

    int totalFotos() {
        return fotos.isEmpty() ? numFotos : fotos.size();
    }

    String primeraFoto() {
        return fotos.isEmpty() ? portada : fotos.get(0).archivo;
    }

    /** Texto para WhatsApp: *nombre*, precio y descripción. */
    String textoWhatsApp() {
        StringBuilder sb = new StringBuilder();
        sb.append('*').append(nombreVisible()).append('*');
        if (precio != null) sb.append('\n').append(Precios.conMoneda(precio, moneda));
        if (!disponible) sb.append("\nAgotado por ahora");
        if (!Textos.vacio(descripcion)) sb.append('\n').append(descripcion.trim());
        return sb.toString();
    }
}
