package ni.edu.uam.citastecnicas.controller;

import javafx.fxml.FXML;
import javafx.scene.layout.AnchorPane;
import javafx.scene.control.*;
import javafx.stage.Window;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import java.net.URL;
import ni.edu.uam.citastecnicas.dao.*;
import ni.edu.uam.citastecnicas.db.ConexionDB;
import ni.edu.uam.citastecnicas.model.*;
import ni.edu.uam.citastecnicas.util.Alertas;
import ni.edu.uam.citastecnicas.util.GestorTareas;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public class MainController {
    @FXML private AnchorPane contenido, clientes, citas;
    @FXML private Button btnClientes, btnCitas;
    @FXML private ImageView imgLogo;
    @FXML private ProgressIndicator indicador;
    @FXML private ClienteController clientesController;
    @FXML private CitaController citasController;

    private final ClienteDAO clienteDAO = new ClienteDAO();
    private final CitaTecnicaDAO citaDAO = new CitaTecnicaDAO();
    private final GestorTareas tareas = new GestorTareas();
    private boolean ocupado;
    private boolean cerrado;

    @FXML
    private void initialize() {
        clientesController.configurar(this);
        citasController.configurar(this);
        mostrarClientes();

        URL logo = MainController.class.getResource(
            "/images/logo-tecnoasistencia.png"
        );

        if (logo != null) {
            imgLogo.setImage(new Image(logo.toExternalForm()));
        }
    }

    @FXML
    public void mostrarClientes() {
        clientes.setVisible(true);
        citas.setVisible(false);
        btnClientes.getStyleClass().remove("nav-selected");
        btnClientes.getStyleClass().add("nav-selected");
        btnCitas.getStyleClass().remove("nav-selected");
    }

    @FXML
    public void mostrarCitas() {
        clientes.setVisible(false);
        citas.setVisible(true);
        btnCitas.getStyleClass().remove("nav-selected");
        btnCitas.getStyleClass().add("nav-selected");
        btnClientes.getStyleClass().remove("nav-selected");
    }

    public void iniciar() {
        actualizar();
    }

    @FXML
    public void actualizar() {
        // Capturar los controles antes de entrar al hilo de trabajo.
        String busqueda = clientesController.busqueda();
        String estado = citasController.estadoFiltro();
        LocalDate fecha = citasController.fechaFiltro();

        ejecutarEnSegundoPlano(() -> {
            if (!ConexionDB.comprobar()) {
                throw new SQLException("No se pudo comprobar la conexión.");
            }
            comprobarInterrupcion();
            List<Cliente> todos = clienteDAO.buscar("");
            comprobarInterrupcion();
            List<Cliente> visibles = busqueda.isEmpty() ? todos : clienteDAO.buscar(busqueda);
            comprobarInterrupcion();
            List<CitaTecnica> citas = citaDAO.filtrar(estado, fecha);
            return new DatosPantalla(List.copyOf(visibles), List.copyOf(todos), List.copyOf(citas));
        }, datos -> {
            clientesController.mostrar(datos.visibles());
            citasController.mostrar(datos.citas(), datos.todos());
        });
    }

    private record DatosPantalla(List<Cliente> visibles, List<Cliente> todos, List<CitaTecnica> citas) {}

    private static void comprobarInterrupcion() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Recarga cancelada.");
    }

    public void refrescar() {
        actualizar();
    }

    public <T> void ejecutarEnSegundoPlano(Callable<T> trabajo, Consumer<T> alCompletar) {
        if (ocupado || cerrado) return;
        ocupado = true;
        contenido.setDisable(true);
        btnClientes.setDisable(true);
        btnCitas.setDisable(true);
        indicador.setVisible(true);
        // Task entrega éxito, error y cancelación en JavaFX; call() solo ejecuta JDBC.
        tareas.ejecutar(trabajo, alCompletar, this::operacionFallida, this::liberarControles);
    }

    public void operacionCorrecta(String mensaje, Runnable limpiarFormulario) {
        if (cerrado) return;
        limpiarFormulario.run();
        Alertas.mostrar(ventana(), Alert.AlertType.INFORMATION, "Operación realizada", mensaje);
        // El guardado ya se confirmó: un error de recarga no lo deshace.
        actualizar();
    }

    private void operacionFallida(Throwable error) {
        if (cerrado) return;
        Alert.AlertType tipo = Alert.AlertType.ERROR;
        if (error instanceof IllegalArgumentException) tipo = Alert.AlertType.WARNING;
        if (error instanceof SQLException) {
            String codigo = ((SQLException) error).getSQLState();
            if ("CLIENTE_CON_CITAS".equals(codigo) || "CITA_DUPLICADA".equals(codigo)) {
                tipo = Alert.AlertType.WARNING;
            }
        }
        Alertas.mostrar(ventana(), tipo, "Operación rechazada", Alertas.mensaje(error));
    }

    private void liberarControles() {
        ocupado = false;
        contenido.setDisable(false);
        btnClientes.setDisable(false);
        btnCitas.setDisable(false);
        indicador.setVisible(false);
    }

    public Window ventana() {
        return contenido.getScene().getWindow();
    }

    public void validar(Runnable accion) {
        try {
            accion.run();
        } catch (IllegalArgumentException e) {
            Alertas.mostrar(ventana(), Alert.AlertType.WARNING, "Revisá los datos", e.getMessage());
        }
    }

    public void cerrar() {
        if (cerrado) return;
        cerrado = true;
        tareas.close();
    }
}
