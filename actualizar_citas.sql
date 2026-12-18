-- Base que YA EXISTE: ejecutar en gestion_citas, sin crear ni borrar tablas.
-- Esta consulta detecta coincidencias anteriores. No se elimina ningún registro.
SELECT cliente_id, fecha, hora, COUNT(*) AS citas_repetidas
FROM public.cita_tecnica
GROUP BY cliente_id, fecha, hora
HAVING COUNT(*) > 1;

-- Si la consulta devuelve filas, corregir esos horarios desde la aplicación
-- antes de ejecutar el bloque. No se borran ni se cambian citas automáticamente.
BEGIN;
ALTER TABLE public.cita_tecnica
    DROP CONSTRAINT IF EXISTS uq_cita_cliente_fecha_hora;
ALTER TABLE public.cita_tecnica
    ADD CONSTRAINT uq_cita_cliente_fecha_hora UNIQUE (cliente_id, fecha, hora);
COMMIT;
-- Si el bloque falla, ejecutar ROLLBACK; y revisar el motivo.
