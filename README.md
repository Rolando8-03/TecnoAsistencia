# TecnoAsistencia

**Asignatura:** Programación de Aplicaciones de Escritorio

Aplicación JavaFX para registrar clientes y las citas de un servicio técnico. El esquema inicial y el acceso a datos usan PostgreSQL.

## Ejecutar

Requiere JDK 21, PostgreSQL y Maven. Usa `mvnw.cmd` en Windows o `./mvnw` en Linux y macOS.

Ejecuta `sql/00_crear_base.sql` conectado a la base `postgres` y, después, `gestion_citas.sql` conectado a `gestion_citas`. Configura la conexión en `conf/db.properties` y arranca con `./mvnw javafx:run` (en Windows, `mvnw.cmd javafx:run`). La [entrega del curso](docs/entrega_original.md) detalla el flujo y las pruebas originales.

En una base previa de la entrega anterior, revisa `actualizar_citas.sql` antes de ejecutarlo. Las consultas de la interfaz se procesan con `GestorTareas` para mantener disponible la ventana mientras responde PostgreSQL.
