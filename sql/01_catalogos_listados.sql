-- ============================================================================
-- Proposito: sembrar en la tabla compartida `listados` (db_ms_products,
--            dueño real: ms-lista) los catalogos jerarquicos que necesita
--            el motor de workflow parametrizable de ms-onboarding, y agregar
--            un indice UNIQUE (id, id_root) requerido para declarar FK
--            compuestos desde las futuras tablas wf_*.
-- Fecha:     2026-08-12
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario, en dos pasos (ALTER e INSERT).
-- Idempotente: los INSERT usan WHERE NOT EXISTS; re-ejecutar este script no
--              duplica filas. El ALTER solo se ejecuta una vez (falla si el
--              indice ya existe; no se incluye guarda porque no se espera
--              re-ejecucion de esta parte).
-- ============================================================================

-- ── Paso B — Indice UNIQUE sobre listados(id, id_root) ─────────────────────
-- `id` ya es PK, por lo que (id, id_root) es unico por construccion: este
-- indice no puede fallar ni alterar datos existentes. Necesario para poder
-- declarar FK compuestos (id, id_root) desde las tablas wf_* del motor.

ALTER TABLE listados
  ADD CONSTRAINT uq_listados_id_root UNIQUE (id, id_root);

-- ── Paso C — Catalogos del motor de workflow ────────────────────────────────
-- Cada raiz se inserta antes que sus hijos, resolviendo el id de la raiz
-- por subconsulta (no por numero fijo) para que el script sea reproducible
-- sin importar el AUTO_INCREMENT real al momento de ejecutarlo.

-- ── C.1 — Ampliar ESTADOS_ONBOARDING (id=13) — NO se toca la fila INICIAL ──

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT r.id, v.codigo, v.nombre, v.descripcion, 1, v.orden, 1, NOW(), NOW()
FROM (SELECT id FROM listados WHERE id_root IS NULL AND codigo = 'ESTADOS_ONBOARDING') r
CROSS JOIN (
    SELECT 'CONTACTO_REGISTRADO' codigo, 'Contacto registrado' nombre, 'Correo y telefono capturados' descripcion, 2 orden
    UNION ALL SELECT 'CORREO_PENDIENTE_VALIDACION', 'Correo pendiente de validacion', 'Correo enviado, esperando que el usuario abra el link', 3
    UNION ALL SELECT 'CORREO_VALIDADO', 'Correo validado', 'Link de correo confirmado', 4
    UNION ALL SELECT 'OTP_PENDIENTE', 'OTP pendiente', 'OTP enviado, esperando digitacion', 5
    UNION ALL SELECT 'OTP_VERIFICADO', 'OTP verificado', 'OTP confirmado correctamente', 6
    UNION ALL SELECT 'BIOMETRIA_AUTORIZADA', 'Biometria autorizada', 'Usuario autorizo el uso de biometria', 7
    UNION ALL SELECT 'COMPLETADA', 'Completada', 'Flujo finalizado con exito', 8
    UNION ALL SELECT 'EXPIRADA', 'Expirada', 'Instancia vencida por inactividad', 9
    UNION ALL SELECT 'REEMPLAZADA', 'Reemplazada', 'Descartada porque el usuario reinicio el proceso', 10
    UNION ALL SELECT 'FALLIDA', 'Fallida', 'Terminada con error irrecuperable', 11
) v
WHERE NOT EXISTS (
    SELECT 1 FROM listados x WHERE x.id_root = r.id AND x.codigo = v.codigo
);

-- ── C.2 — Raiz TIPOS_NODO ──────────────────────────────────────────────────

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT NULL, 'TIPOS_NODO', 'Tipos de Nodo', 'Tipos de nodo del arbol jerarquico de un flujo', 1, 1, 1, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM listados WHERE id_root IS NULL AND codigo = 'TIPOS_NODO');

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT r.id, v.codigo, v.nombre, v.descripcion, 1, v.orden, 1, NOW(), NOW()
FROM (SELECT id FROM listados WHERE id_root IS NULL AND codigo = 'TIPOS_NODO') r
CROSS JOIN (
    SELECT 'GRUPO' codigo, 'Grupo' nombre, 'Nodo agrupador, no ejecutable' descripcion, 1 orden
    UNION ALL SELECT 'PASO', 'Paso', 'Nodo hoja ejecutable, equivale a una pantalla', 2
    UNION ALL SELECT 'SUBFLUJO', 'Subflujo', 'Nodo que referencia otro flujo completo', 3
) v
WHERE NOT EXISTS (
    SELECT 1 FROM listados x WHERE x.id_root = r.id AND x.codigo = v.codigo
);

-- ── C.3 — Raiz ESTADOS_FLUJO_VERSION ───────────────────────────────────────

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT NULL, 'ESTADOS_FLUJO_VERSION', 'Estados de Version de Flujo', 'Estados del ciclo de vida de una version de flujo', 1, 1, 1, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM listados WHERE id_root IS NULL AND codigo = 'ESTADOS_FLUJO_VERSION');

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT r.id, v.codigo, v.nombre, v.descripcion, 1, v.orden, 1, NOW(), NOW()
FROM (SELECT id FROM listados WHERE id_root IS NULL AND codigo = 'ESTADOS_FLUJO_VERSION') r
CROSS JOIN (
    SELECT 'BORRADOR' codigo, 'Borrador' nombre, 'Version en construccion, no ejecutable' descripcion, 1 orden
    UNION ALL SELECT 'PUBLICADA', 'Publicada', 'Version vigente, disponible para nuevas instancias', 2
    UNION ALL SELECT 'RETIRADA', 'Retirada', 'Version historica, no admite nuevas instancias', 3
) v
WHERE NOT EXISTS (
    SELECT 1 FROM listados x WHERE x.id_root = r.id AND x.codigo = v.codigo
);

-- ── C.4 — Raiz ESTADOS_NODO_INSTANCIA ──────────────────────────────────────

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT NULL, 'ESTADOS_NODO_INSTANCIA', 'Estados de Nodo de Instancia', 'Estados del ciclo de vida de un nodo dentro de una instancia', 1, 1, 1, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM listados WHERE id_root IS NULL AND codigo = 'ESTADOS_NODO_INSTANCIA');

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT r.id, v.codigo, v.nombre, v.descripcion, 1, v.orden, 1, NOW(), NOW()
FROM (SELECT id FROM listados WHERE id_root IS NULL AND codigo = 'ESTADOS_NODO_INSTANCIA') r
CROSS JOIN (
    SELECT 'PENDIENTE' codigo, 'Pendiente' nombre, 'Paso no iniciado' descripcion, 1 orden
    UNION ALL SELECT 'EN_PROCESO', 'En proceso', 'Paso iniciado, esperando datos o respuesta', 2
    UNION ALL SELECT 'COMPLETADO', 'Completado', 'Paso finalizado con exito', 3
    UNION ALL SELECT 'FALLIDO', 'Fallido', 'Paso con error, admite reintento', 4
    UNION ALL SELECT 'OMITIDO', 'Omitido', 'Paso saltado por no ser aplicable', 5
    UNION ALL SELECT 'REVISION_MANUAL', 'Revision manual', 'Paso pendiente de revision humana', 6
) v
WHERE NOT EXISTS (
    SELECT 1 FROM listados x WHERE x.id_root = r.id AND x.codigo = v.codigo
);

-- ── C.5 — Raiz ESTADOS_CONSOLIDACION ───────────────────────────────────────

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT NULL, 'ESTADOS_CONSOLIDACION', 'Estados de Consolidacion', 'Estados del proceso de consolidacion de datos hacia tablas destino', 1, 1, 1, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM listados WHERE id_root IS NULL AND codigo = 'ESTADOS_CONSOLIDACION');

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT r.id, v.codigo, v.nombre, v.descripcion, 1, v.orden, 1, NOW(), NOW()
FROM (SELECT id FROM listados WHERE id_root IS NULL AND codigo = 'ESTADOS_CONSOLIDACION') r
CROSS JOIN (
    SELECT 'PENDIENTE' codigo, 'Pendiente' nombre, 'Consolidacion no ejecutada' descripcion, 1 orden
    UNION ALL SELECT 'EN_PROCESO', 'En proceso', 'Consolidacion en ejecucion', 2
    UNION ALL SELECT 'COMPLETADA', 'Completada', 'Datos llevados a tablas destino', 3
    UNION ALL SELECT 'FALLIDA', 'Fallida', 'Consolidacion con error, admite reintento', 4
) v
WHERE NOT EXISTS (
    SELECT 1 FROM listados x WHERE x.id_root = r.id AND x.codigo = v.codigo
);

-- ── C.6 — Raiz MOMENTOS_ACCION ─────────────────────────────────────────────

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT NULL, 'MOMENTOS_ACCION', 'Momentos de Accion', 'Instante del ciclo de vida de un nodo en que se dispara una accion configurada', 1, 1, 1, NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM listados WHERE id_root IS NULL AND codigo = 'MOMENTOS_ACCION');

INSERT INTO listados (id_root, codigo, nombre, descripcion, activo, orden, habilita, fecha_creacion, fecha_actualizacion)
SELECT r.id, v.codigo, v.nombre, v.descripcion, 1, v.orden, 1, NOW(), NOW()
FROM (SELECT id FROM listados WHERE id_root IS NULL AND codigo = 'MOMENTOS_ACCION') r
CROSS JOIN (
    SELECT 'AL_ENTRAR' codigo, 'Al entrar' nombre, 'Al mostrarse el paso por primera vez' descripcion, 1 orden
    UNION ALL SELECT 'AL_ENVIAR', 'Al enviar', 'Al recibir los datos de salida del paso', 2
    UNION ALL SELECT 'AL_COMPLETAR', 'Al completar', 'Tras validar y persistir el paso con exito', 3
    UNION ALL SELECT 'AL_EVENTO_EXTERNO', 'Al evento externo', 'Al recibir una confirmacion externa (webhook, link de correo, callback)', 4
    UNION ALL SELECT 'AL_EXPIRAR', 'Al expirar', 'Al vencer el tiempo limite del paso', 5
    UNION ALL SELECT 'AL_FALLAR', 'Al fallar', 'Al producirse un error en el paso', 6
) v
WHERE NOT EXISTS (
    SELECT 1 FROM listados x WHERE x.id_root = r.id AND x.codigo = v.codigo
);
