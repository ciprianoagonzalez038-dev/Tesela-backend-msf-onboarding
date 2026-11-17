-- ============================================================================
-- Proposito: mover schema_salida del nodo al TIPO de pantalla (wf_tipo_paso)
--            -- es el contrato tecnico entre el backend y un widget Flutter
--            concreto (otp_input siempre exige un codigo de 6 digitos, sea
--            cual sea el flujo), no una decision de negocio editable por
--            nodo. wf_nodo.schema_salida SE CONSERVA (ver mas abajo).
-- Fecha:     2026-08-20
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode).
--
-- wf_nodo.schema_salida no se toca: una wf_flujo_version publicada es
-- inmutable y sus instancias en curso deben seguir validando contra el
-- schema congelado al momento de crearse, aunque el catalogo cambie
-- despues. Lo que cambia es QUIEN lo escribe: el sistema lo copia desde
-- wf_tipo_paso.schema_salida_json al crear un nodo (CRUD de nodos, prompt
-- siguiente) -- nunca lo edita un funcional.
--
-- schema_configurable: reservado para dynamic_form (EN_DESARROLLO, sin
-- widget todavia) -- unico tipo cuya razon de ser es un schema por nodo.
-- Todos los demas tipos (configurable=0) tienen un schema fijo, igual para
-- cualquier nodo que los use.
--
-- CHECK unidireccional, no bidireccional -- decision explicita del usuario:
-- el invariante "configurable=0 implica schema NOT NULL" se rompe a
-- proposito para document_capture/liveness_check (EN_DESARROLLO, sin
-- widget todavia, configurable=0 y schema NULL) -- ver sql/15 y CLAUDE.md,
-- "Invariante conocido, no cubierto por el CHECK" para el hueco que esto
-- deja (un tipo marcado DISPONIBLE sin schema) y donde se resuelve.
-- ============================================================================

ALTER TABLE wf_tipo_paso
  ADD COLUMN schema_salida_json JSON NULL
    COMMENT 'JSON Schema que este tipo de pantalla produce. Copiado por el sistema al crear un wf_nodo, nunca editado por un funcional. NULL solo si schema_configurable=1.'
    AFTER asincrono,
  ADD COLUMN schema_configurable TINYINT(1) NOT NULL DEFAULT 0
    COMMENT '0 = el schema lo define el tipo, fijo para todo nodo que lo use (mayoria). 1 = el nodo define su propio schema por instancia de configuracion -- reservado para dynamic_form, sin implementar todavia.'
    AFTER schema_salida_json,
  ADD CONSTRAINT ck_wf_tipo_paso_schema_configurable_sin_schema_fijo
    CHECK (schema_configurable = 0 OR schema_salida_json IS NULL);
