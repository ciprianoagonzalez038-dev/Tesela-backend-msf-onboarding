-- ============================================================================
-- Proposito: sembrar en la tabla compartida `listados` (db_ms_products,
--            dueño real: ms-lista) los catalogos que necesita el catalogo de
--            metadatos del motor de workflow (wf_tipo_paso/wf_tipo_accion,
--            ver sql/12_tablas_wf_tipo.sql):
--              - ESTADOS_DISPONIBILIDAD: ciclo de vida DISPONIBLE/
--                EN_DESARROLLO/RETIRADO.
--              - TIPOS_DATO_CONFIG: tipo de dato de un campo de
--                configuracion, para que el wizard elija el control de
--                formulario correcto.
-- Fecha:     2026-08-20
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode).
-- Idempotente: los INSERT usan WHERE NOT EXISTS; re-ejecutar este script no
--              duplica filas.
--
-- Deuda ya documentada, se repite por consistencia: `listados` pertenece a
-- ms-lista; sembrar con SQL directo contra db_ms_products repite la misma
-- deuda que 01_catalogos_listados.sql ya senalo -- no es el mecanismo ideal,
-- se mantiene por consistencia con el resto del motor.
--
-- Nota de nombre -- decision explicita del usuario: ESTADOS_DISPONIBILIDAD,
-- NO "ESTADOS_TIPO_PASO", porque el mismo catalogo gobierna tanto
-- wf_tipo_paso como wf_tipo_accion (ambos comparten CHECK contra este root).
-- Nombrarlo por su primer consumidor hubiera sido enganoso una vez que
-- wf_tipo_accion tambien lo referencia -- renombrar despues, con filas ya
-- apuntando a el, hubiera sido mas caro que decidirlo ahora.
-- ============================================================================

-- ── Raiz ESTADOS_DISPONIBILIDAD ─────────────────────────────────────────────
-- Compartida por wf_tipo_paso.estado_id Y wf_tipo_accion.estado_id (ver
-- sql/12_tablas_wf_tipo.sql) -- los tres estados aplican igual a pantallas y
-- a acciones automaticas, es deliberado, no un catalogo olvidado a medio
-- generalizar.

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT NULL, 'ESTADOS_DISPONIBILIDAD', 'Estados de Disponibilidad', 'Ciclo de vida de disponibilidad frontend de un tipo de pantalla (wf_tipo_paso) o de accion automatica (wf_tipo_accion)', 1, 1, 1, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM listados WHERE id_root IS NULL AND codigo = 'ESTADOS_DISPONIBILIDAD');

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT r.id, v.codigo, v.nombre, v.descripcion, 1, v.orden, 1, NOW(), NOW()
FROM (SELECT id FROM listados WHERE id_root IS NULL AND codigo = 'ESTADOS_DISPONIBILIDAD') r
CROSS JOIN (
    SELECT 'DISPONIBLE' codigo, 'Disponible' nombre, 'Implementado en el frontend, se puede usar hoy' descripcion, 1 orden
    UNION ALL SELECT 'EN_DESARROLLO', 'En desarrollo', 'Anunciado, todavia no se puede seleccionar', 2
    UNION ALL SELECT 'RETIRADO', 'Retirado', 'Ya no se ofrece, pero flujos existentes pueden seguir usandolo', 3
) v
WHERE NOT EXISTS (
    SELECT 1 FROM listados x WHERE x.id_root = r.id AND x.codigo = v.codigo
);

-- ── Raiz TIPOS_DATO_CONFIG ──────────────────────────────────────────────────

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT NULL, 'TIPOS_DATO_CONFIG', 'Tipos de Dato de Configuracion', 'Tipo de dato que acepta un campo de configuracion de wf_tipo_paso/wf_tipo_accion, para que el wizard elija el control de formulario correcto', 1, 1, 1, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM listados WHERE id_root IS NULL AND codigo = 'TIPOS_DATO_CONFIG');

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT r.id, v.codigo, v.nombre, v.descripcion, 1, v.orden, 1, NOW(), NOW()
FROM (SELECT id FROM listados WHERE id_root IS NULL AND codigo = 'TIPOS_DATO_CONFIG') r
CROSS JOIN (
    SELECT 'TEXTO' codigo, 'Texto' nombre, 'Cadena de texto libre' descripcion, 1 orden
    UNION ALL SELECT 'NUMERO', 'Numero', 'Valor numerico entero', 2
    UNION ALL SELECT 'BOOLEANO', 'Booleano', 'Verdadero o falso', 3
    UNION ALL SELECT 'SELECCION', 'Seleccion', 'Una opcion de una lista cerrada (ver opciones_json)', 4
    UNION ALL SELECT 'CLAVE_I18N', 'Clave de traduccion', 'Clave de un texto traducible mostrado al usuario final (ej. onboarding.otp.titulo)', 5
) v
WHERE NOT EXISTS (
    SELECT 1 FROM listados x WHERE x.id_root = r.id AND x.codigo = v.codigo
);
