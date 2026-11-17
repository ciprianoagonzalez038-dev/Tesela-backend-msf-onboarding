-- ============================================================================
-- Proposito: crear las tablas de DEFINICION del motor de workflow
--            parametrizable (prefijo wf_): wf_flujo, wf_flujo_version,
--            wf_nodo, wf_nodo_accion, wf_transicion. Las tablas de
--            INSTANCIA (pr_*) no forman parte de este script.
-- Fecha:     2026-08-12
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode), tras
--                verificar en Paso A que uq_listados_id_root existe, que
--                no habia tablas wf_*/pr_* previas, y que los IDs de
--                listados referenciados por CHECK (30, 34, 54) y por
--                catalogo_estados_root_id (13) existen con el id_root
--                esperado.
--
-- Decisiones de ON DELETE confirmadas explicitamente con el usuario
-- (no cubiertas por su especificacion original):
--   - wf_nodo.subflujo_version_id -> wf_flujo_version: RESTRICT (no
--     CASCADE), para evitar que borrar una version referenciada como
--     subflujo por OTRO flujo borre en cascada nodos de ese flujo ajeno.
--   - wf_flujo_version.flujo_id -> wf_flujo: RESTRICT (no se puede borrar
--     un flujo mientras tenga versiones).
--
-- Actualizado 2026-08-12: wf_flujo_version incluye notas_cambio,
-- creado_por y publicado_por, agregadas por
-- ./sql/03_auditoria_flujo_version.sql. Este archivo se mantiene
-- actualizado con la estructura FINAL para poder recrear el esquema
-- completo desde cero; el historial real de cambios queda en los
-- archivos numerados individuales (01_, 02_, 03_, ...).
-- ============================================================================

-- ============================================================================
-- wf_flujo
-- ============================================================================
CREATE TABLE wf_flujo (
  id BIGINT NOT NULL AUTO_INCREMENT,
  codigo VARCHAR(60) NOT NULL,
  nombre VARCHAR(200) NOT NULL,
  descripcion VARCHAR(500) NULL,
  catalogo_estados_root_id BIGINT NOT NULL
    COMMENT 'Id de la fila raiz en listados que contiene los estados de instancia de este proceso (ej. 13 = ESTADOS_ONBOARDING). Cada proceso declara su propio catalogo de estados; esto mantiene el motor generico.',
  activo TINYINT(1) NOT NULL DEFAULT 1,
  creado_en DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uq_wf_flujo_codigo (codigo),
  KEY ix_wf_flujo_catalogo_estados_root (catalogo_estados_root_id),
  CONSTRAINT fk_wf_flujo_catalogo_estados_root
    FOREIGN KEY (catalogo_estados_root_id) REFERENCES listados (id)
    ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Definicion logica de un proceso del motor de workflow (ej. onboarding de usuarios). Raiz del proceso; las versiones ejecutables viven en wf_flujo_version.';

-- ============================================================================
-- wf_flujo_version
-- ============================================================================
CREATE TABLE wf_flujo_version (
  id BIGINT NOT NULL AUTO_INCREMENT,
  flujo_id BIGINT NOT NULL,
  version INT NOT NULL,
  estado_id BIGINT NOT NULL,
  estado_root_id BIGINT NOT NULL,
  notas_cambio VARCHAR(500) NULL
    COMMENT 'Descripcion de que cambio respecto a la version anterior',
  creado_por VARCHAR(100) NULL
    COMMENT 'Usuario que creo la version en BORRADOR',
  publicado_por VARCHAR(100) NULL
    COMMENT 'Usuario que publico la version',
  publicado_en DATETIME(6) NULL
    COMMENT 'Fecha/hora en que la version paso a estado PUBLICADA; NULL mientras esta en BORRADOR.',
  creado_en DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uq_wf_flujo_version (flujo_id, version),
  KEY ix_wf_flujo_version_estado (estado_id, estado_root_id),
  CONSTRAINT fk_wf_flujo_version_flujo
    FOREIGN KEY (flujo_id) REFERENCES wf_flujo (id)
    ON DELETE RESTRICT,
  CONSTRAINT fk_wf_flujo_version_estado
    FOREIGN KEY (estado_id, estado_root_id) REFERENCES listados (id, id_root)
    ON DELETE RESTRICT,
  CONSTRAINT ck_wf_flujo_version_estado_root CHECK (estado_root_id = 34)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Version concreta y publicable de un wf_flujo. version es un entero incremental por flujo_id (1,2,3...). estado_id/estado_root_id referencian ESTADOS_FLUJO_VERSION (listados.id_root=34): BORRADOR/PUBLICADA/RETIRADA.';

-- ============================================================================
-- wf_nodo
-- ============================================================================
CREATE TABLE wf_nodo (
  id BIGINT NOT NULL AUTO_INCREMENT,
  flujo_version_id BIGINT NOT NULL,
  nodo_padre_id BIGINT NULL,
  codigo VARCHAR(60) NOT NULL,
  tipo_nodo_id BIGINT NOT NULL,
  tipo_nodo_root_id BIGINT NOT NULL,
  nombre VARCHAR(200) NOT NULL,
  orden INT NOT NULL,
  ruta VARCHAR(500) NOT NULL
    COMMENT 'Ruta materializada, ej. /contacto/celular. Permite ordenar en profundidad y filtrar subarboles (LIKE ruta%).',
  nivel SMALLINT NOT NULL
    COMMENT 'Profundidad del nodo en el arbol. Raiz = 0.',
  obligatorio TINYINT(1) NOT NULL DEFAULT 1,
  asincrono TINYINT(1) NOT NULL DEFAULT 0
    COMMENT 'Si es 1, el paso no se completa en la misma peticion; espera un evento externo.',
  render_key VARCHAR(80) NULL
    COMMENT 'Identificador del widget de frontend Flutter. Solo aplica a nodos de tipo PASO.',
  estado_entrada_id BIGINT NULL
    COMMENT 'Estado que toma la instancia al entrar al nodo. FK simple a listados(id) SIN check de root: la validacion de que pertenece al catalogo declarado en wf_flujo.catalogo_estados_root_id se hace en Java al publicar la version, no en base de datos.',
  estado_resultante_id BIGINT NULL
    COMMENT 'Estado que toma la instancia al completar el nodo. Misma nota que estado_entrada_id: validado en Java al publicar, no por FK/CHECK de root.',
  subflujo_version_id BIGINT NULL
    COMMENT 'Referencia a otra wf_flujo_version completa cuando tipo_nodo = SUBFLUJO. NULL en cualquier otro tipo de nodo.',
  timeout_segundos INT NULL
    COMMENT 'Tiempo maximo del paso antes de expirar. NULL = sin limite.',
  config_json JSON NOT NULL
    COMMENT 'Configuracion de UI y mapeo de entrada del paso.',
  schema_entrada JSON NULL
    COMMENT 'JSON Schema de validacion de los datos que recibe el paso.',
  schema_salida JSON NULL
    COMMENT 'JSON Schema de validacion de los datos que produce el paso.',
  PRIMARY KEY (id),
  UNIQUE KEY uq_wf_nodo_codigo (flujo_version_id, codigo),
  KEY ix_wf_nodo_arbol (flujo_version_id, ruta(191)),
  KEY ix_wf_nodo_padre (nodo_padre_id, orden),
  KEY ix_wf_nodo_tipo_nodo (tipo_nodo_id, tipo_nodo_root_id),
  KEY ix_wf_nodo_estado_entrada (estado_entrada_id),
  KEY ix_wf_nodo_estado_resultante (estado_resultante_id),
  KEY ix_wf_nodo_subflujo_version (subflujo_version_id),
  CONSTRAINT fk_wf_nodo_flujo_version
    FOREIGN KEY (flujo_version_id) REFERENCES wf_flujo_version (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_wf_nodo_padre
    FOREIGN KEY (nodo_padre_id) REFERENCES wf_nodo (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_wf_nodo_tipo_nodo
    FOREIGN KEY (tipo_nodo_id, tipo_nodo_root_id) REFERENCES listados (id, id_root)
    ON DELETE RESTRICT,
  CONSTRAINT fk_wf_nodo_estado_entrada
    FOREIGN KEY (estado_entrada_id) REFERENCES listados (id)
    ON DELETE RESTRICT,
  CONSTRAINT fk_wf_nodo_estado_resultante
    FOREIGN KEY (estado_resultante_id) REFERENCES listados (id)
    ON DELETE RESTRICT,
  CONSTRAINT fk_wf_nodo_subflujo_version
    FOREIGN KEY (subflujo_version_id) REFERENCES wf_flujo_version (id)
    ON DELETE RESTRICT,
  CONSTRAINT ck_wf_nodo_tipo_nodo_root CHECK (tipo_nodo_root_id = 30)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Nodo del arbol jerarquico de una wf_flujo_version. Los nodos hoja de tipo PASO equivalen a una pantalla del frontend Flutter; GRUPO agrupa nodos sin ejecutar nada; SUBFLUJO referencia otra wf_flujo_version completa via subflujo_version_id.';

-- ============================================================================
-- wf_nodo_accion
-- ============================================================================
CREATE TABLE wf_nodo_accion (
  id BIGINT NOT NULL AUTO_INCREMENT,
  nodo_id BIGINT NOT NULL,
  momento_id BIGINT NOT NULL,
  momento_root_id BIGINT NOT NULL,
  handler_key VARCHAR(80) NOT NULL
    COMMENT 'Identificador de la implementacion Java de StepActionHandler que ejecuta la logica especifica; el motor lo resuelve contra un registro en memoria. La base de datos nunca ejecuta nada.',
  orden INT NOT NULL DEFAULT 0,
  bloqueante TINYINT(1) NOT NULL DEFAULT 1
    COMMENT 'Si es 1, un fallo de este handler impide avanzar el nodo.',
  config_json JSON NULL,
  activo TINYINT(1) NOT NULL DEFAULT 1,
  PRIMARY KEY (id),
  KEY ix_wf_nodo_accion_despacho (nodo_id, momento_id, orden),
  KEY ix_wf_nodo_accion_momento (momento_id, momento_root_id),
  CONSTRAINT fk_wf_nodo_accion_nodo
    FOREIGN KEY (nodo_id) REFERENCES wf_nodo (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_wf_nodo_accion_momento
    FOREIGN KEY (momento_id, momento_root_id) REFERENCES listados (id, id_root)
    ON DELETE RESTRICT,
  CONSTRAINT ck_wf_nodo_accion_momento_root CHECK (momento_root_id = 54)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Accion configurada sobre un wf_nodo, disparada en un momento de su ciclo de vida (ver listados.id_root=54, MOMENTOS_ACCION).';

-- ============================================================================
-- wf_transicion
-- ============================================================================
CREATE TABLE wf_transicion (
  id BIGINT NOT NULL AUTO_INCREMENT,
  flujo_version_id BIGINT NOT NULL,
  nodo_origen_id BIGINT NOT NULL,
  nodo_destino_id BIGINT NOT NULL,
  condicion_expr TEXT NULL
    COMMENT 'Expresion booleana evaluada por el motor para decidir si esta transicion aplica. Formato/lenguaje de evaluacion a definir cuando se implemente bifurcacion condicional.',
  orden_evaluacion INT NOT NULL DEFAULT 0,
  es_default TINYINT(1) NOT NULL DEFAULT 0
    COMMENT 'Marca la transicion a tomar si ninguna otra condicion aplica.',
  PRIMARY KEY (id),
  KEY ix_wf_transicion_origen (nodo_origen_id, orden_evaluacion),
  KEY ix_wf_transicion_flujo_version (flujo_version_id),
  KEY ix_wf_transicion_destino (nodo_destino_id),
  CONSTRAINT fk_wf_transicion_flujo_version
    FOREIGN KEY (flujo_version_id) REFERENCES wf_flujo_version (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_wf_transicion_nodo_origen
    FOREIGN KEY (nodo_origen_id) REFERENCES wf_nodo (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_wf_transicion_nodo_destino
    FOREIGN KEY (nodo_destino_id) REFERENCES wf_nodo (id)
    ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Transicion condicional explicita entre dos wf_nodo de la misma wf_flujo_version. Prevista para bifurcaciones futuras; en la primera fase el recorrido sigue el orden del arbol en profundidad (wf_nodo.orden) y esta tabla permanece vacia.';

-- ============================================================================
-- Reconstruccion en desarrollo (orden inverso de dependencias) — NO EJECUTAR
-- en un ambiente con datos que deban preservarse.
-- ============================================================================
-- DROP TABLE IF EXISTS wf_transicion;
-- DROP TABLE IF EXISTS wf_nodo_accion;
-- DROP TABLE IF EXISTS wf_nodo;
-- DROP TABLE IF EXISTS wf_flujo_version;
-- DROP TABLE IF EXISTS wf_flujo;
