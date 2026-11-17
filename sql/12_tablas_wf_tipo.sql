-- ============================================================================
-- Proposito: crear las tablas de METADATOS del catalogo de tipos de paso/
--            accion del motor de workflow (wf_tipo_paso, wf_tipo_paso_campo,
--            wf_tipo_accion, wf_tipo_accion_campo) que sostienen el wizard de
--            configuracion en app_admin_web (otro proyecto, otro prompt).
--            Solo lectura en esta tarea -- sin CRUD de escritura del
--            catalogo ni CRUD de wf_nodo (ver API Java aparte).
-- Fecha:     2026-08-20
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode), DESPUES de
--                sql/11_catalogos_metadatos_wf.sql -- ese script creo
--                ESTADOS_DISPONIBILIDAD (root id=78: DISPONIBLE=79,
--                EN_DESARROLLO=80, RETIRADO=81) y TIPOS_DATO_CONFIG (root
--                id=82: TEXTO=83, NUMERO=84, BOOLEANO=85, SELECCION=86,
--                CLAVE_I18N=87), verificados por consulta antes de escribir
--                los CHECK de mas abajo.
--
-- CHECK con ids literales -- excepcion aceptada de este modelo, no un
-- descuido: el resto del ecosistema resuelve catalogos por codigo
-- (CatalogService.idPorCodigo/codigoPorId, nunca ids en Java), pero un
-- CHECK de MySQL no admite subconsulta -- no hay forma de escribir
-- "CHECK (estado_root_id = (SELECT id FROM listados WHERE codigo=...))".
-- Mismo patron ya usado en sql/02_tablas_wf.sql
-- (ck_wf_nodo_tipo_nodo_root=30, ck_wf_flujo_version_estado_root=34,
-- ck_wf_nodo_accion_momento_root=54) -- se mantiene la consistencia acá.
--
-- Sin columna `activo` -- decision explicita del usuario: se solaparia con
-- estado_id (DISPONIBLE/EN_DESARROLLO/RETIRADO) sin que nada impida que se
-- contradigan (ej. RETIRADO + activo=1) -- mismo problema ya identificado y
-- corregido una vez en parametrizacion.app_id (ver
-- ms-parametrizacion/CLAUDE.md §2.3). RETIRADO ya cubre "no ofrecer en el
-- wizard"; un estado nuevo en el catalogo es donde viviria una necesidad real
-- de ocultamiento temporal, no una columna paralela.
--
-- wf_tipo_paso.estado_id y wf_tipo_accion.estado_id comparten el MISMO root
-- (ESTADOS_DISPONIBILIDAD=78) -- deliberado, ver el header de
-- sql/11_catalogos_metadatos_wf.sql.
--
-- wf_tipo_paso.asincrono es metadata declarativa para el wizard -- el motor
-- de ejecucion sigue consultando UNICAMENTE wf_nodo.asincrono, sin cambios
-- (ver CLAUDE.md). La consistencia entre ambos la exige
-- FlowValidationService (regla R23), no un CHECK de base de datos: comparar
-- una columna de wf_nodo contra una columna de wf_tipo_paso (dos tablas
-- distintas, unidas por render_key, no por FK) esta fuera de lo que un
-- CHECK de MySQL puede expresar.
-- ============================================================================

-- ============================================================================
-- wf_tipo_paso
-- ============================================================================
CREATE TABLE wf_tipo_paso (
  id BIGINT NOT NULL AUTO_INCREMENT,
  render_key VARCHAR(80) NOT NULL
    COMMENT 'Identificador del widget de frontend Flutter. Coincide con wf_nodo.render_key.',
  nombre_humano VARCHAR(150) NOT NULL
    COMMENT 'Nombre en lenguaje natural para el wizard.',
  descripcion VARCHAR(500) NOT NULL
    COMMENT 'Que hace esta pantalla, escrito para un funcional sin conocimiento tecnico.',
  icono VARCHAR(60) NULL
    COMMENT 'Nombre de icono (PrimeIcons) sugerido para el wizard.',
  estado_id BIGINT NOT NULL,
  estado_root_id BIGINT NOT NULL,
  asincrono TINYINT(1) NOT NULL DEFAULT 0
    COMMENT 'Metadata declarativa: si este TIPO es inherentemente asincrono. El motor sigue consultando wf_nodo.asincrono, no esta columna -- pero FlowValidationService (regla R23) exige que coincidan.',
  orden INT NOT NULL DEFAULT 0,
  creado_en DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uq_wf_tipo_paso_render_key (render_key),
  KEY ix_wf_tipo_paso_estado (estado_id, estado_root_id),
  CONSTRAINT fk_wf_tipo_paso_estado
    FOREIGN KEY (estado_id, estado_root_id) REFERENCES listados (id, id_root)
    ON DELETE RESTRICT,
  CONSTRAINT ck_wf_tipo_paso_estado_root CHECK (estado_root_id = 78)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Catalogo de tipos de pantalla (render_key) disponibles para el wizard de configuracion de flujos en app_admin_web.';

-- ============================================================================
-- wf_tipo_paso_campo
-- ============================================================================
CREATE TABLE wf_tipo_paso_campo (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tipo_paso_id BIGINT NOT NULL,
  ruta_config VARCHAR(150) NOT NULL
    COMMENT 'Ruta dentro de config_json del nodo, notacion de punto (ej. ui.digitos). El wizard arma el JSON final concatenando estas rutas con los valores capturados.',
  etiqueta VARCHAR(150) NOT NULL
    COMMENT 'Etiqueta del campo en el formulario del wizard.',
  ayuda VARCHAR(500) NULL
    COMMENT 'Texto de ayuda contextual para el funcional.',
  tipo_dato_id BIGINT NOT NULL,
  tipo_dato_root_id BIGINT NOT NULL,
  obligatorio TINYINT(1) NOT NULL DEFAULT 0,
  valor_por_defecto VARCHAR(500) NULL,
  orden INT NOT NULL DEFAULT 0,
  opciones_json JSON NULL
    COMMENT 'Lista de opciones {valor,etiqueta} cuando tipo_dato = SELECCION. NULL en cualquier otro tipo.',
  validacion_json JSON NULL
    COMMENT 'Restricciones adicionales (min, max, patron) que el wizard aplica antes de permitir guardar.',
  PRIMARY KEY (id),
  UNIQUE KEY uq_wf_tipo_paso_campo_ruta (tipo_paso_id, ruta_config),
  KEY ix_wf_tipo_paso_campo_tipo_dato (tipo_dato_id, tipo_dato_root_id),
  CONSTRAINT fk_wf_tipo_paso_campo_tipo_paso
    FOREIGN KEY (tipo_paso_id) REFERENCES wf_tipo_paso (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_wf_tipo_paso_campo_tipo_dato
    FOREIGN KEY (tipo_dato_id, tipo_dato_root_id) REFERENCES listados (id, id_root)
    ON DELETE RESTRICT,
  CONSTRAINT ck_wf_tipo_paso_campo_tipo_dato_root CHECK (tipo_dato_root_id = 82)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Campo de configuracion que acepta un wf_tipo_paso -- define el formulario que el wizard genera en vez de exponer config_json crudo.';

-- ============================================================================
-- wf_tipo_accion
-- ============================================================================
CREATE TABLE wf_tipo_accion (
  id BIGINT NOT NULL AUTO_INCREMENT,
  handler_key VARCHAR(80) NOT NULL
    COMMENT 'Clave que el motor despacha contra StepActionRegistry. Coincide con wf_nodo_accion.handler_key.',
  nombre_humano VARCHAR(150) NOT NULL,
  descripcion VARCHAR(500) NOT NULL
    COMMENT 'Que hace esta accion, escrito para un funcional sin conocimiento tecnico.',
  estado_id BIGINT NOT NULL,
  estado_root_id BIGINT NOT NULL,
  momentos_permitidos JSON NOT NULL
    COMMENT 'Array de codigos de MOMENTOS_ACCION (listados) en que esta accion tiene sentido, ej. ["AL_ENTRAR"]. Informativo para el wizard, no aplica CHECK de base de datos.',
  orden INT NOT NULL DEFAULT 0,
  creado_en DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uq_wf_tipo_accion_handler_key (handler_key),
  KEY ix_wf_tipo_accion_estado (estado_id, estado_root_id),
  CONSTRAINT fk_wf_tipo_accion_estado
    FOREIGN KEY (estado_id, estado_root_id) REFERENCES listados (id, id_root)
    ON DELETE RESTRICT,
  CONSTRAINT ck_wf_tipo_accion_estado_root CHECK (estado_root_id = 78)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Catalogo de acciones automaticas (handler_key) disponibles para el wizard de configuracion de flujos, espejo de wf_tipo_paso.';

-- ============================================================================
-- wf_tipo_accion_campo
-- ============================================================================
CREATE TABLE wf_tipo_accion_campo (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tipo_accion_id BIGINT NOT NULL,
  ruta_config VARCHAR(150) NOT NULL
    COMMENT 'Ruta dentro de config_json de wf_nodo_accion, notacion de punto.',
  etiqueta VARCHAR(150) NOT NULL,
  ayuda VARCHAR(500) NULL,
  tipo_dato_id BIGINT NOT NULL,
  tipo_dato_root_id BIGINT NOT NULL,
  obligatorio TINYINT(1) NOT NULL DEFAULT 0,
  valor_por_defecto VARCHAR(500) NULL,
  orden INT NOT NULL DEFAULT 0,
  opciones_json JSON NULL
    COMMENT 'Lista de opciones {valor,etiqueta} cuando tipo_dato = SELECCION. NULL en cualquier otro tipo.',
  validacion_json JSON NULL
    COMMENT 'Restricciones adicionales (min, max, patron) que el wizard aplica antes de permitir guardar.',
  PRIMARY KEY (id),
  UNIQUE KEY uq_wf_tipo_accion_campo_ruta (tipo_accion_id, ruta_config),
  KEY ix_wf_tipo_accion_campo_tipo_dato (tipo_dato_id, tipo_dato_root_id),
  CONSTRAINT fk_wf_tipo_accion_campo_tipo_accion
    FOREIGN KEY (tipo_accion_id) REFERENCES wf_tipo_accion (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_wf_tipo_accion_campo_tipo_dato
    FOREIGN KEY (tipo_dato_id, tipo_dato_root_id) REFERENCES listados (id, id_root)
    ON DELETE RESTRICT,
  CONSTRAINT ck_wf_tipo_accion_campo_tipo_dato_root CHECK (tipo_dato_root_id = 82)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Campo de configuracion que acepta un wf_tipo_accion.';

-- ============================================================================
-- Reconstruccion en desarrollo (orden inverso de dependencias) -- NO EJECUTAR
-- en un ambiente con datos que deban preservarse.
-- ============================================================================
-- DROP TABLE IF EXISTS wf_tipo_accion_campo;
-- DROP TABLE IF EXISTS wf_tipo_accion;
-- DROP TABLE IF EXISTS wf_tipo_paso_campo;
-- DROP TABLE IF EXISTS wf_tipo_paso;
