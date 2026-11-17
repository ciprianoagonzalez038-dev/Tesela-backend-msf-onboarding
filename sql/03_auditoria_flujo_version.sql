-- ============================================================================
-- Proposito: agregar columnas de auditoria a wf_flujo_version (quien creo
--            la version en BORRADOR, quien la publico, y una descripcion
--            de que cambio respecto a la version anterior).
-- Fecha:     2026-08-12
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario en el mismo turno.
-- Precondicion verificada: wf_flujo_version existia vacia (0 filas) al
--   momento de aplicar este ALTER, por lo que no hubo riesgo de datos
--   existentes incompatibles con las nuevas columnas NULL.
-- ============================================================================

ALTER TABLE wf_flujo_version
  ADD COLUMN notas_cambio VARCHAR(500) NULL
    COMMENT 'Descripcion de que cambio respecto a la version anterior'
    AFTER estado_root_id,
  ADD COLUMN creado_por VARCHAR(100) NULL
    COMMENT 'Usuario que creo la version en BORRADOR'
    AFTER notas_cambio,
  ADD COLUMN publicado_por VARCHAR(100) NULL
    COMMENT 'Usuario que publico la version'
    AFTER creado_por;
