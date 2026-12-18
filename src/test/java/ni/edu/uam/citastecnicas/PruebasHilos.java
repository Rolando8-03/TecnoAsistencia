package ni.edu.uam.citastecnicas;

import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.AnchorPane;
import ni.edu.uam.citastecnicas.controller.MainController;
import ni.edu.uam.citastecnicas.util.GestorTareas;
import java.sql.SQLException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

// Ejecutar este main con JavaFX disponible. No necesita PostgreSQL ni JUnit.
public final class PruebasHilos {
    private static int comprobaciones;

    private static void comprobar(boolean condicion, String caso) {
        if (!condicion) throw new AssertionError("FALLÓ: " + caso);
        comprobaciones++;
    }

    private static void esperar(CountDownLatch aviso) throws InterruptedException {
        if (!aviso.await(10, TimeUnit.SECONDS)) throw new AssertionError("La tarea no respondió a tiempo.");
    }

    private static <T> T enFX(Callable<T> accion) throws Exception {
        FutureTask<T> tarea = new FutureTask<>(accion);
        Platform.runLater(tarea);
        return tarea.get(10, TimeUnit.SECONDS);
    }

    public static void main(String[] args) throws Exception {
        CountDownLatch iniciado = new CountDownLatch(1);
        Platform.startup(iniciado::countDown);
        esperar(iniciado);
        Platform.setImplicitExit(false);
        try {
            probarResultadosYErrores();
            probarCierre();
            probarControlador();
            System.out.println("CORRECTO: " + comprobaciones + " comprobaciones de hilos y JavaFX.");
        } finally {
            Platform.exit();
        }
    }

    private static void probarResultadosYErrores() throws Exception {
        GestorTareas gestor = enFX(GestorTareas::new);
        CountDownLatch trabajando = new CountDownLatch(1), continuar = new CountDownLatch(1);
        CompletableFuture<Integer> resultado = new CompletableFuture<>();
        AtomicReference<Thread> hilo = new AtomicReference<>();
        AtomicInteger terminaciones = new AtomicInteger();
        try {
            comprobar(enFX(() -> gestor.ejecutar(() -> {
                hilo.set(Thread.currentThread());
                trabajando.countDown();
                esperar(continuar);
                return 42;
            }, valor -> {
                if (!Platform.isFxApplicationThread() || terminaciones.get() != 1) {
                    resultado.completeExceptionally(new AssertionError("Resultado fuera de JavaFX o sin liberar."));
                } else resultado.complete(valor);
            }, resultado::completeExceptionally, terminaciones::incrementAndGet)), "primera tarea aceptada");
            esperar(trabajando);
            comprobar(enFX(Platform::isFxApplicationThread), "JavaFX responde mientras el trabajo espera");
            comprobar(!hilo.get().getName().contains("JavaFX"), "trabajo fuera del hilo gráfico");
            comprobar(hilo.get().isDaemon(), "hilo no impide terminar la aplicación");
            comprobar(!enFX(() -> gestor.ejecutar(() -> 99, resultado::complete,
                    resultado::completeExceptionally, terminaciones::incrementAndGet)), "doble envío rechazado");
            continuar.countDown();
            comprobar(resultado.get(10, TimeUnit.SECONDS) == 42, "resultado real recibido");

            SQLException fallo = new SQLException("Error controlado", "08001");
            CompletableFuture<Throwable> error = new CompletableFuture<>();
            comprobar(enFX(() -> gestor.ejecutar(() -> { throw fallo; }, valor ->
                    error.completeExceptionally(new AssertionError("No debía tener éxito.")), causa -> {
                if (Platform.isFxApplicationThread() && terminaciones.get() == 2) error.complete(causa);
                else error.completeExceptionally(new AssertionError("Error fuera de JavaFX o sin liberar."));
            }, terminaciones::incrementAndGet)), "operación posterior aceptada");
            comprobar(error.get(10, TimeUnit.SECONDS) == fallo, "SQLException original entregada en JavaFX");

            CompletableFuture<Thread> recuperado = new CompletableFuture<>();
            comprobar(enFX(() -> gestor.ejecutar(Thread::currentThread, recuperado::complete,
                    recuperado::completeExceptionally, terminaciones::incrementAndGet)), "se puede continuar tras un error");
            comprobar(recuperado.get(10, TimeUnit.SECONDS) == hilo.get(), "se reutiliza el mismo hilo");
            comprobar(terminaciones.get() == 3, "cada operación libera su estado una sola vez");
            try {
                gestor.ejecutar(() -> 0, valor -> {}, causa -> {}, () -> {});
                throw new AssertionError("Permitió acceder al gestor fuera de JavaFX.");
            } catch (IllegalStateException esperado) {
                comprobaciones++;
            }
        } finally {
            continuar.countDown();
            enFX(() -> { gestor.close(); return null; });
        }
    }

    private static void probarCierre() throws Exception {
        GestorTareas gestor = enFX(GestorTareas::new);
        CountDownLatch trabajando = new CountDownLatch(1), interrumpido = new CountDownLatch(1);
        CountDownLatch terminar = new CountDownLatch(1);
        AtomicInteger callbacks = new AtomicInteger();
        AtomicReference<Thread> hilo = new AtomicReference<>();
        enFX(() -> gestor.ejecutar(() -> {
            hilo.set(Thread.currentThread());
            trabajando.countDown();
            // Simula un controlador JDBC que no termina inmediatamente al interrumpirse.
            boolean listo = false;
            while (!listo) {
                try { esperar(terminar); listo = true; }
                catch (InterruptedException esperado) { interrumpido.countDown(); }
            }
            return 1;
        }, valor -> callbacks.incrementAndGet(), causa -> callbacks.incrementAndGet(), callbacks::incrementAndGet));
        try {
            esperar(trabajando);
            enFX(() -> { gestor.close(); gestor.close(); return null; });
            esperar(interrumpido);
            comprobar(enFX(Platform::isFxApplicationThread), "cerrar no espera a que termine JDBC");
            comprobar(!enFX(() -> gestor.ejecutar(() -> 2, valor -> {}, causa -> {}, () -> {})),
                    "no se admiten tareas después del cierre");
        } finally {
            terminar.countDown();
            enFX(() -> { gestor.close(); return null; });
        }
        hilo.get().join(10_000);
        comprobar(!hilo.get().isAlive(), "ejecutor termina al finalizar el trabajo cancelado");
        enFX(() -> null); // Procesar eventos pendientes antes de comprobar avisos tardíos.
        comprobar(callbacks.get() == 0, "cancelar al cerrar no actualiza una ventana cerrada");
    }

    private static void probarControlador() throws Exception {
        FXMLLoader loader = new FXMLLoader(MainApp.class.getResource("/fxml/main-view.fxml"));
        MainController principal = enFX(() -> { loader.load(); return loader.getController(); });
        AnchorPane contenido = (AnchorPane) loader.getNamespace().get("contenido");
        ProgressIndicator indicador = (ProgressIndicator) loader.getNamespace().get("indicador");
        CountDownLatch trabajando = new CountDownLatch(1), continuar = new CountDownLatch(1);
        CompletableFuture<Boolean> terminado = new CompletableFuture<>();
        AtomicInteger envios = new AtomicInteger();
        try {
            enFX(() -> {
                principal.ejecutarEnSegundoPlano(() -> {
                    envios.incrementAndGet();
                    trabajando.countDown();
                    esperar(continuar);
                    return "listo";
                }, valor -> terminado.complete(Platform.isFxApplicationThread()
                        && !contenido.isDisable() && !indicador.isVisible() && valor.equals("listo")));
                principal.ejecutarEnSegundoPlano(() -> envios.incrementAndGet(), valor -> {});
                return null;
            });
            esperar(trabajando);
            comprobar(enFX(() -> contenido.isDisable() && indicador.isVisible()), "controles protegidos e indicador activo");
            continuar.countDown();
            comprobar(terminado.get(10, TimeUnit.SECONDS), "controlador restaura la interfaz antes de entregar el resultado");
            comprobar(envios.get() == 1, "controlador evita operaciones duplicadas");
        } finally {
            continuar.countDown();
            enFX(() -> { principal.cerrar(); principal.cerrar(); return null; });
        }
        enFX(() -> {
            principal.ejecutarEnSegundoPlano(() -> envios.incrementAndGet(), valor -> {});
            return null;
        });
        comprobar(envios.get() == 1, "controlador no ejecuta trabajo después de cerrar");
    }
}
