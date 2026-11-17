-- ============================================================================
-- Proposito: poblar wf_tipo_paso.schema_salida_json/schema_configurable
--            (agregadas en sql/14_alter_wf_tipo_paso_schema.sql) para los 8
--            tipos de pantalla ya sembrados.
-- Fecha:     2026-08-20
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode).
--
-- Copia DIRECTA por JOIN, no retipeo manual -- la unica forma de garantizar
-- que el schema del catalogo "coincide literalmente" con el de los nodos
-- reales de ONBOARDING v1 sin arriesgar un error de escape de \+ /\d dentro
-- de un literal SQL retipeado a mano. El propio motor MySQL copia el valor
-- JSON byte a byte de wf_nodo.schema_salida hacia
-- wf_tipo_paso.schema_salida_json.
--
-- document_capture/liveness_check: schema_configurable=0, schema NULL --
-- explicito aunque ya sean los valores DEFAULT, por claridad del script.
-- Aceptado por el CHECK unidireccional (ver CLAUDE.md, "schema_salida
-- movido al catalogo de tipos"). dynamic_form: schema_configurable=1.
--
-- Idempotente: los UPDATE son naturalmente idempotentes (repetir el mismo
-- valor no cambia el resultado final); no requieren WHERE NOT EXISTS.
-- ============================================================================

-- ── Los 5 tipos DISPONIBLE — copiados desde su nodo real de ONBOARDING v1 ──

UPDATE wf_tipo_paso tp
JOIN wf_nodo wn ON wn.render_key = tp.render_key
JOIN wf_flujo_version fv ON fv.id = wn.flujo_version_id
JOIN wf_flujo f ON f.id = fv.flujo_id
SET tp.schema_salida_json = wn.schema_salida, tp.schema_configurable = 0
WHERE f.codigo = 'ONBOARDING' AND fv.version = 1 AND wn.codigo = 'DATOS_CONTACTO';

UPDATE wf_tipo_paso tp
JOIN wf_nodo wn ON wn.render_key = tp.render_key
JOIN wf_flujo_version fv ON fv.id = wn.flujo_version_id
JOIN wf_flujo f ON f.id = fv.flujo_id
SET tp.schema_salida_json = wn.schema_salida, tp.schema_configurable = 0
WHERE f.codigo = 'ONBOARDING' AND fv.version = 1 AND wn.codigo = 'VALIDACION_CORREO';

UPDATE wf_tipo_paso tp
JOIN wf_nodo wn ON wn.render_key = tp.render_key
JOIN wf_flujo_version fv ON fv.id = wn.flujo_version_id
JOIN wf_flujo f ON f.id = fv.flujo_id
SET tp.schema_salida_json = wn.schema_salida, tp.schema_configurable = 0
WHERE f.codigo = 'ONBOARDING' AND fv.version = 1 AND wn.codigo = 'CODIGO_OTP';

UPDATE wf_tipo_paso tp
JOIN wf_nodo wn ON wn.render_key = tp.render_key
JOIN wf_flujo_version fv ON fv.id = wn.flujo_version_id
JOIN wf_flujo f ON f.id = fv.flujo_id
SET tp.schema_salida_json = wn.schema_salida, tp.schema_configurable = 0
WHERE f.codigo = 'ONBOARDING' AND fv.version = 1 AND wn.codigo = 'CONSENTIMIENTO_BIOMETRICO';

UPDATE wf_tipo_paso tp
JOIN wf_nodo wn ON wn.render_key = tp.render_key
JOIN wf_flujo_version fv ON fv.id = wn.flujo_version_id
JOIN wf_flujo f ON f.id = fv.flujo_id
SET tp.schema_salida_json = wn.schema_salida, tp.schema_configurable = 0
WHERE f.codigo = 'ONBOARDING' AND fv.version = 1 AND wn.codigo = 'BIENVENIDA';

-- ── Los 3 tipos EN_DESARROLLO ────────────────────────────────────────────────

UPDATE wf_tipo_paso
SET schema_configurable = 0, schema_salida_json = NULL
WHERE render_key IN ('document_capture', 'liveness_check');

UPDATE wf_tipo_paso
SET schema_configurable = 1, schema_salida_json = NULL
WHERE render_key = 'dynamic_form';
