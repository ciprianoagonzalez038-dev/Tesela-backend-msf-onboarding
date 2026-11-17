-- ============================================================================
-- Proposito: crear las tablas de EJECUCION del motor de workflow
--            parametrizable (prefijo pr_): pr_instancia, pr_nodo_instancia,
--            pr_instancia_clave, pr_evento_token, pr_consentimiento,
--            pr_consolidacion. Las tablas de DEFINICION (wf_*) no forman
--            parte de este script (ver ./sql/02_tablas_wf.sql).
-- Fecha:     2026-08-12
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode), tras
--                verificar en Paso A que las 5 tablas wf_* existian, que
--                no habia ninguna pr_* previa, y que los IDs de listados
--                referenciados por CHECK (38, 46) y por el catalogo de
--                ESTADOS_ONBOARDING (13) existian con el id_root esperado.
--
-- Principio rector: el motor es AGNOSTICO AL DOMINIO. pr_instancia NO
-- contiene columnas de negocio (correo, telefono, nombre, documento). Los
-- datos capturados viven exclusivamente en
-- pr_nodo_instancia.salida_json.
--
-- Reglas de ON DELETE (sin ambiguedad, especificadas por el usuario):
--   - FK hacia pr_instancia o pr_nodo_instancia => CASCADE.
--   - pr_instancia.instancia_reemplazada_id (auto-referencia) => SET NULL,
--     excepcion explicita sobre la regla anterior.
--   - FK hacia listados, wf_flujo_version o wf_nodo => RESTRICT (nunca
--     borrar definicion con ejecuciones vivas).
--
-- Desviaciones menores respecto al DDL literal del usuario (documentadas
-- y aprobadas en el plan):
--   - ix_pr_instancia_clave_busqueda usa el prefijo clave_valor(191), por
--     consistencia con la convencion ya usada en wf_nodo.ruta(191) (regla
--     de CLAUDE.md sobre indices de VARCHAR largos), aunque en MySQL 8.0
--     con ROW_FORMAT=DYNAMIC (el default) un indice sobre VARCHAR(320)
--     utf8mb4 (1280 bytes) cabria sin prefijo (limite real: 3072 bytes).
--   - Se agregaron indices de soporte para FK que el DDL original no
--     listaba explicitamente pero que InnoDB exige (la columna de FK debe
--     ser prefijo izquierdo de algun indice): ix_pr_instancia_nodo_actual,
--     ix_pr_instancia_reemplazada, ix_pr_nodo_instancia_nodo,
--     ix_pr_nodo_instancia_estado_root, ix_pr_evento_token_instancia,
--     ix_pr_evento_token_nodo_instancia, ix_pr_consentimiento_nodo_instancia,
--     ix_pr_consolidacion_estado.
-- ============================================================================

-- ============================================================================
-- pr_instancia
-- ============================================================================
CREATE TABLE pr_instancia (
  id CHAR(36) NOT NULL COMMENT 'UUID generado en Java (no AUTO_INCREMENT).',
  flujo_version_id BIGINT NOT NULL,
  estado_id BIGINT NOT NULL
    COMMENT 'FK simple a listados(id), SIN CHECK de root: el catalogo valido lo declara wf_flujo.catalogo_estados_root_id y se valida en Java al publicar la version. Mantiene el motor generico.',
  nodo_actual_id BIGINT NULL
    COMMENT 'Nodo en el que quedo posicionada la instancia.',
  instancia_reemplazada_id CHAR(36) NULL
    COMMENT 'Apunta a la instancia previa que esta instancia reemplaza cuando el usuario reinicia el proceso desde cero.',
  referencia_externa VARCHAR(100) NULL,
  device_id VARCHAR(100) NULL,
  ip VARCHAR(45) NULL,
  user_agent VARCHAR(300) NULL,
  creado_en DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  actualizado_en DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  expira_en DATETIME(6) NOT NULL,
  completado_en DATETIME(6) NULL,
  PRIMARY KEY (id),
  KEY ix_pr_instancia_expiracion (estado_id, expira_en),
  KEY ix_pr_instancia_flujo (flujo_version_id, estado_id),
  KEY ix_pr_instancia_nodo_actual (nodo_actual_id),
  KEY ix_pr_instancia_reemplazada (instancia_reemplazada_id),
  CONSTRAINT fk_pr_instancia_flujo_version
    FOREIGN KEY (flujo_version_id) REFERENCES wf_flujo_version (id)
    ON DELETE RESTRICT,
  CONSTRAINT fk_pr_instancia_estado
    FOREIGN KEY (estado_id) REFERENCES listados (id)
    ON DELETE RESTRICT,
  CONSTRAINT fk_pr_instancia_nodo_actual
    FOREIGN KEY (nodo_actual_id) REFERENCES wf_nodo (id)
    ON DELETE RESTRICT,
  CONSTRAINT fk_pr_instancia_reemplazada
    FOREIGN KEY (instancia_reemplazada_id) REFERENCES pr_instancia (id)
    ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Instancia de ejecucion de un wf_flujo_version por un usuario. NO contiene columnas de negocio por diseno: el motor es agnostico al dominio.';

-- ============================================================================
-- pr_nodo_instancia
-- ============================================================================
CREATE TABLE pr_nodo_instancia (
  id BIGINT NOT NULL AUTO_INCREMENT,
  instancia_id CHAR(36) NOT NULL,
  nodo_id BIGINT NOT NULL,
  secuencia SMALLINT NOT NULL DEFAULT 1
    COMMENT 'Numero de intento del paso. Un paso reintentado genera una fila NUEVA con secuencia+1, conservando el historial completo. El estado vigente de un nodo es el de la fila con mayor secuencia.',
  estado_id BIGINT NOT NULL,
  estado_root_id BIGINT NOT NULL,
  intentos INT NOT NULL DEFAULT 0
    COMMENT 'Ampliado de SMALLINT a INT en sql/07_ampliar_intentos_a_int.sql: un incidente real desbordo SMALLINT (rango hasta 32767) tras un reenvio ilimitado — ver CLAUDE.md, "Desborde del contador de intentos".',
  entrada_json JSON NULL
    COMMENT 'Datos que el motor entrego a la pantalla, construidos segun el mapeo declarado en wf_nodo.config_json.',
  salida_json JSON NULL
    COMMENT 'Datos que la pantalla devolvio. ES LA FUENTE DE VERDAD de todo lo capturado en el flujo.',
  iniciado_en DATETIME(6) NULL,
  completado_en DATETIME(6) NULL,
  expira_en DATETIME(6) NULL,
  error_codigo VARCHAR(60) NULL,
  error_detalle VARCHAR(1000) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_pr_nodo_instancia (instancia_id, nodo_id, secuencia),
  KEY ix_pr_nodo_instancia_estado (instancia_id, estado_id),
  KEY ix_pr_nodo_instancia_estado_root (estado_id, estado_root_id),
  KEY ix_pr_nodo_instancia_nodo (nodo_id),
  CONSTRAINT fk_pr_nodo_instancia_instancia
    FOREIGN KEY (instancia_id) REFERENCES pr_instancia (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_pr_nodo_instancia_nodo
    FOREIGN KEY (nodo_id) REFERENCES wf_nodo (id)
    ON DELETE RESTRICT,
  CONSTRAINT fk_pr_nodo_instancia_estado
    FOREIGN KEY (estado_id, estado_root_id) REFERENCES listados (id, id_root)
    ON DELETE RESTRICT,
  CONSTRAINT ck_pr_nodo_instancia_estado_root CHECK (estado_root_id = 38)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Historial de ejecucion de cada wf_nodo dentro de una pr_instancia. Cada intento genera una fila nueva (ver secuencia); nunca se sobrescribe un intento previo.';

-- ============================================================================
-- pr_instancia_clave
-- ============================================================================
CREATE TABLE pr_instancia_clave (
  id BIGINT NOT NULL AUTO_INCREMENT,
  instancia_id CHAR(36) NOT NULL,
  clave_tipo VARCHAR(40) NOT NULL
    COMMENT 'Tipo de clave de identidad declarado por configuracion (ver wf_nodo.config_json.claves_identidad). El motor no conoce su semantica de negocio.',
  clave_valor VARCHAR(320) NOT NULL
    COMMENT 'Valor normalizado en Java antes de indexar (ej. minusculas y trim para correos, solo digitos con indicativo para telefonos).',
  registrado_en DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uq_pr_instancia_clave (instancia_id, clave_tipo),
  KEY ix_pr_instancia_clave_busqueda (clave_tipo, clave_valor(191)),
  CONSTRAINT fk_pr_instancia_clave_instancia
    FOREIGN KEY (instancia_id) REFERENCES pr_instancia (id)
    ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Claves de identidad extraidas de la salida de un paso segun configuracion, para detectar reinicio de proceso, aplicar rate limiting y localizar instancias para supresion de datos (Ley 1581) sin escanear columnas JSON.';

-- ============================================================================
-- pr_evento_token
-- ============================================================================
CREATE TABLE pr_evento_token (
  id CHAR(36) NOT NULL COMMENT 'UUID generado en Java.',
  instancia_id CHAR(36) NOT NULL,
  nodo_instancia_id BIGINT NOT NULL,
  token_hash CHAR(64) NOT NULL
    COMMENT 'SHA-256 en hexadecimal del token. PROHIBIDO almacenar el token en claro; el valor real viaja en la URL enviada al usuario y el servidor compara hashes.',
  proposito VARCHAR(60) NOT NULL,
  expira_en DATETIME(6) NOT NULL,
  consumido_en DATETIME(6) NULL
    COMMENT 'Marca de un solo uso. Un token consumido no se reutiliza.',
  ip_consumo VARCHAR(45) NULL,
  creado_en DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uq_pr_evento_token_hash (token_hash),
  KEY ix_pr_evento_token_vigencia (expira_en, consumido_en),
  KEY ix_pr_evento_token_instancia (instancia_id),
  KEY ix_pr_evento_token_nodo_instancia (nodo_instancia_id),
  CONSTRAINT fk_pr_evento_token_instancia
    FOREIGN KEY (instancia_id) REFERENCES pr_instancia (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_pr_evento_token_nodo_instancia
    FOREIGN KEY (nodo_instancia_id) REFERENCES pr_nodo_instancia (id)
    ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Eventos externos que despiertan un paso asincrono: el link de validacion de correo hoy, webhooks de proveedores despues.';

-- ============================================================================
-- pr_consentimiento
-- ============================================================================
CREATE TABLE pr_consentimiento (
  id BIGINT NOT NULL AUTO_INCREMENT,
  instancia_id CHAR(36) NOT NULL,
  nodo_instancia_id BIGINT NULL,
  finalidad_codigo VARCHAR(60) NOT NULL
    COMMENT 'Cada finalidad se registra por separado; no se admite un consentimiento global unico.',
  otorgado TINYINT(1) NOT NULL,
  texto_version VARCHAR(40) NOT NULL,
  texto_hash CHAR(64) NOT NULL
    COMMENT 'SHA-256 del texto legal exacto que el usuario acepto, para poder demostrar que version vio.',
  ip VARCHAR(45) NULL,
  user_agent VARCHAR(300) NULL,
  registrado_en DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY ix_pr_consentimiento_instancia (instancia_id, finalidad_codigo),
  KEY ix_pr_consentimiento_nodo_instancia (nodo_instancia_id),
  CONSTRAINT fk_pr_consentimiento_instancia
    FOREIGN KEY (instancia_id) REFERENCES pr_instancia (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_pr_consentimiento_nodo_instancia
    FOREIGN KEY (nodo_instancia_id) REFERENCES pr_nodo_instancia (id)
    ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Evidencia de autorizacion bajo Ley 1581 de Colombia. Filas INMUTABLES desde la aplicacion: nunca se actualizan ni se borran; una revocacion se registra como fila nueva con otorgado = 0.';

-- ============================================================================
-- pr_consolidacion
-- ============================================================================
CREATE TABLE pr_consolidacion (
  id BIGINT NOT NULL AUTO_INCREMENT,
  instancia_id CHAR(36) NOT NULL,
  estado_id BIGINT NOT NULL,
  estado_root_id BIGINT NOT NULL,
  intentos INT NOT NULL DEFAULT 0
    COMMENT 'Ampliado de SMALLINT a INT en sql/07_ampliar_intentos_a_int.sql — mismo defecto estructural que pr_nodo_instancia.intentos, sin filas en riesgo a la fecha del cambio.',
  payload_consolidado JSON NULL
    COMMENT 'Ensamblado de las salidas de los pasos segun el target_path declarado en la configuracion de cada nodo.',
  entidades_creadas JSON NULL
    COMMENT 'Mapa de IDs generados en las tablas destino, ej. {"usuario": 4471}. Permite que un reintento tras fallo parcial haga upsert en vez de duplicar registros.',
  ejecutado_en DATETIME(6) NULL,
  error_detalle VARCHAR(2000) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_pr_consolidacion_instancia (instancia_id),
  KEY ix_pr_consolidacion_estado (estado_id, estado_root_id),
  CONSTRAINT fk_pr_consolidacion_instancia
    FOREIGN KEY (instancia_id) REFERENCES pr_instancia (id)
    ON DELETE CASCADE,
  CONSTRAINT fk_pr_consolidacion_estado
    FOREIGN KEY (estado_id, estado_root_id) REFERENCES listados (id, id_root)
    ON DELETE RESTRICT,
  CONSTRAINT ck_pr_consolidacion_estado_root CHECK (estado_root_id = 46)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Resultado del proceso ETL que consolida las salidas de todos los pasos de una pr_instancia y las lleva a las tablas normalizadas del dominio.';

-- ============================================================================
-- Reconstruccion en desarrollo (orden inverso de dependencias) — NO EJECUTAR
-- en un ambiente con datos que deban preservarse.
-- ============================================================================
-- DROP TABLE IF EXISTS pr_consolidacion;
-- DROP TABLE IF EXISTS pr_consentimiento;
-- DROP TABLE IF EXISTS pr_evento_token;
-- DROP TABLE IF EXISTS pr_instancia_clave;
-- DROP TABLE IF EXISTS pr_nodo_instancia;
-- DROP TABLE IF EXISTS pr_instancia;
