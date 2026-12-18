package ni.edu.uam.citastecnicas.util;

import javafx.application.Platform;
import javafx.concurrent.Task;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/** Ejecuta JDBC fuera de la interfaz y entrega sus resultados en el hilo de JavaFX. */
public final class GestorTareas implements AutoCloseable {
    private final ExecutorService ejecutor = Executors.newSingleThreadExecutor(trabajo -> {
        Thread hilo = new Thread(trabajo, "Hilo-JDBC-Citas");
        hilo.setDaemon(true);
        return hilo;
    });
    // Estos campos se consultan y modifican únicamente desde el hilo de JavaFX.
    private Task<?> tareaActual;
    private boolean cerrado;

    /** Retorna false si hay otra operación o la aplicación ya se cerró. */
    public <T> boolean ejecutar(Callable<T> trabajo, Consumer<T> alCompletar,
                               Consumer<Throwable> alFallar, Runnable alTerminar) {
        exigirHiloFX();
        if (cerrado || tareaActual != null) return false;
        Objects.requireNonNull(trabajo);
        Objects.requireNonNull(alCompletar);
        Objects.requireNonNull(alFallar);
        Objects.requireNonNull(alTerminar);

        Task<T> tarea = new Task<>() {
            @Override protected T call() throws Exception {
                return trabajo.call();
            }
        };
        tarea.setOnSucceeded(evento -> {
            if (!terminar(tarea, alTerminar)) return;
            alCompletar.accept(tarea.getValue());
        });
        tarea.setOnFailed(evento -> {
            if (!terminar(tarea, alTerminar)) return;
            alFallar.accept(tarea.getException());
        });
        tarea.setOnCancelled(evento -> terminar(tarea, alTerminar));
        tareaActual = tarea;
        try {
            ejecutor.execute(tarea);
        } catch (RejectedExecutionException error) {
            if (terminar(tarea, alTerminar)) alFallar.accept(error);
        }
        return true;
    }

    private boolean terminar(Task<?> tarea, Runnable alTerminar) {
        if (cerrado || tareaActual != tarea) return false;
        tareaActual = null;
        // Liberar primero permite que el callback de éxito lance la recarga posterior.
        alTerminar.run();
        return true;
    }

    @Override public void close() {
        exigirHiloFX();
        if (cerrado) return;
        cerrado = true;
        if (tareaActual != null) {
            tareaActual.cancel(true);
            tareaActual = null;
        }
        // No esperar aquí: una espera de JDBC no debe congelar el cierre de la ventana.
        ejecutor.shutdownNow();
    }

    private static void exigirHiloFX() {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("El gestor debe utilizarse desde el hilo de JavaFX.");
        }
    }
}
