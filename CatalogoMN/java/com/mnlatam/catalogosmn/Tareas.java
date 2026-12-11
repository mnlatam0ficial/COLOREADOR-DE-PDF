package com.mnlatam.catalogosmn;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Trabajo pesado fuera de la pantalla (fotos, PDF, IA, respaldos) y regreso a la pantalla.
 * Toda tarea atrapa sus errores: en Android un error sin atrapar en otro hilo cierra la app.
 */
final class Tareas {
    private Tareas() {}

    static final String TAG = "CatalogoMN";
    /** 3 hilos: con 2, un PDF grande y un respaldo al mismo tiempo dejaban esperando lo rápido (guardar, cargar el logo…). */
    private static final ExecutorService FONDO = Executors.newFixedThreadPool(3);
    private static final ExecutorService FOTOS = Executors.newFixedThreadPool(3);
    private static final Handler PRINCIPAL = new Handler(Looper.getMainLooper());

    interface Trabajo<T> {
        T hacer() throws Exception;
    }

    interface Listo<T> {
        void listo(T resultado, Exception error);
    }

    static <T> void enFondo(Trabajo<T> t, Listo<T> l) {
        FONDO.execute(() -> {
            T r = null;
            Exception e = null;
            try {
                r = t.hacer();
            } catch (Exception ex) {
                e = ex;
            } catch (OutOfMemoryError oom) {
                e = new Exception("Al celular le faltó memoria. Intenta con menos fotos a la vez.", oom);
            } catch (Throwable th) {
                e = new Exception(String.valueOf(th), th);
            }
            if (e != null) Log.e(TAG, "Tarea en segundo plano", e);
            final T fr = r;
            final Exception fe = e;
            if (l != null) PRINCIPAL.post(() -> l.listo(fr, fe));
        });
    }

    /** Para miniaturas de la lista (hilos aparte, así no esperan a un PDF). */
    static void foto(Runnable r) {
        FOTOS.execute(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                Log.e(TAG, "Miniatura", t);
            }
        });
    }

    static void principal(Runnable r) {
        PRINCIPAL.post(r);
    }

    static void despues(Runnable r, long ms) {
        PRINCIPAL.postDelayed(r, ms);
    }

    static void cancelar(Runnable r) {
        PRINCIPAL.removeCallbacks(r);
    }

    /** Mensaje entendible para el usuario. */
    static String mensaje(Exception e) {
        if (e == null) return "";
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e.getClass().getSimpleName();
        return m;
    }
}
