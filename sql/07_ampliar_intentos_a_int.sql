-- ============================================================================
-- Proposito: ampliar pr_nodo_instancia.intentos y pr_consolidacion.intentos de
--            SMALLINT a INT. Un incidente real (cliente en loop reenviando
--            VALIDACION_CORREO) llevo pr_nodo_instancia.intentos a 38516
--            envios reales, desbordando el rango de SMALLINT (hasta 32767) y
--            dejando la fila con un valor negativo (-27228) — un contador que
--            se desborda deja de ser un limite. pr_consolidacion.intentos
--            comparte el mismo defecto estructural (sin filas en riesgo a la
--            fecha de este cambio). Ver CLAUDE.md, "Desborde del contador de
--            intentos".
-- Fecha:     2026-08-16
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode), tras mostrar
--                el ALTER y esperar confirmacion en un turno posterior al
--                diagnostico. Verificado con ddl-auto=validate tras aplicar
--                (la entidad JPA se cambio de Short a Integer en el mismo
--                cambio) y con la suite completa de tests en verde.
--
-- Nota: en el momento de aplicar este script, pr_nodo_instancia tenia 6 filas
-- y pr_consolidacion 0 filas — ALTER instantaneo, sin riesgo de bloqueo
-- prolongado. La fila con el valor corrupto (-27228) se sanea por separado en
-- sql/08_sanear_intentos_desbordados.sql, DESPUES de este script (el valor
-- real, 38516, no cabe en SMALLINT).
-- ============================================================================

ALTER TABLE pr_nodo_instancia MODIFY COLUMN intentos INT NOT NULL DEFAULT 0;
ALTER TABLE pr_consolidacion MODIFY COLUMN intentos INT NOT NULL DEFAULT 0;

-- ============================================================================
-- Reconstruccion en desarrollo — NO EJECUTAR en un ambiente con datos que
-- deban preservarse. sql/04_tablas_pr.sql ya crea ambas columnas como INT
-- directamente; este rollback solo aplica si se corrio este script sobre un
-- esquema creado ANTES de que 04_tablas_pr.sql se actualizara.
-- ============================================================================
-- ALTER TABLE pr_nodo_instancia MODIFY COLUMN intentos SMALLINT NOT NULL DEFAULT 0;
-- ALTER TABLE pr_consolidacion MODIFY COLUMN intentos SMALLINT NOT NULL DEFAULT 0;
