-- ============================================================================
-- Proposito: crear la tabla pr_idempotencia, que reemplaza la cache en
--            memoria (ConcurrentHashMap) que hoy usa
--            WorkflowEngine.enviarPaso por persistencia real: sobrevive
--            un reinicio del microservicio y funciona con multiples
--            instancias detras del gateway (la cache en memoria NO se
--            comparte entre replicas).
-- Fecha:     2026-08-13
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode), tras
--                verificar en Paso A que las 11 tablas wf_*/pr_* ya
--                existian y que pr_idempotencia NO existia todavia.
--
-- Nota: instancia_id queda declarada (FK a pr_instancia, ON DELETE
-- CASCADE) pero SIN POBLAR en este prompt: IdempotencyService.ejecutar(...)
-- no recibe un instanciaId en su firma todavia — queda para cuando un
-- llamador futuro decida usarla.
-- ============================================================================

CREATE TABLE pr_idempotencia (
  id BIGINT NOT NULL AUTO_INCREMENT,
  clave VARCHAR(120) NOT NULL
    COMMENT 'Valor del header Idempotency-Key enviado por el cliente.',
  alcance VARCHAR(60) NOT NULL
    COMMENT 'Identifica la operacion (ej. ENVIAR_PASO, CREAR_INSTANCIA, REENVIAR_OTP). Evita que una misma clave colisione entre operaciones distintas.',
  instancia_id CHAR(36) NULL,
  huella_peticion CHAR(64) NOT NULL
    COMMENT 'SHA-256 del cuerpo de la peticion. Si llega la misma clave con un cuerpo distinto, es un error del cliente (422), no se devuelve la respuesta anterior.',
  estado_http SMALLINT NULL,
  respuesta_json JSON NULL
    COMMENT 'Respuesta original almacenada, para devolverla tal cual ante un reintento.',
  creado_en DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  completado_en DATETIME(6) NULL
    COMMENT 'NULL significa que la peticion esta EN CURSO: una peticion concurrente con la misma clave debe recibir 409, no ejecutarse en paralelo.',
  expira_en DATETIME(6) NOT NULL
    COMMENT 'TTL configurable, por defecto 24 horas desde la creacion.',
  PRIMARY KEY (id),
  UNIQUE KEY uq_pr_idempotencia_clave (alcance, clave),
  KEY ix_pr_idempotencia_expiracion (expira_en),
  KEY ix_pr_idempotencia_instancia (instancia_id),
  CONSTRAINT fk_pr_idempotencia_instancia
    FOREIGN KEY (instancia_id) REFERENCES pr_instancia (id)
    ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Registro de peticiones idempotentes: reemplaza la cache en memoria de WorkflowEngine, persistiendo el resultado para que sobreviva reinicios y funcione con multiples instancias del microservicio.';

-- ============================================================================
-- Reconstruccion en desarrollo — NO EJECUTAR en un ambiente con datos que
-- deban preservarse.
-- ============================================================================
-- DROP TABLE IF EXISTS pr_idempotencia;
