-- ============================================================================
-- Proposito: agregar cooldownSegundos/maxReenvios al bloque "ui" del
--            config_json de VALIDACION_CORREO (flujo ONBOARDING), para que
--            EmailValidationSendHandler limite el reenvio del correo de
--            validacion con el mismo criterio que OtpSendHandler ya aplica a
--            CODIGO_OTP (ver CLAUDE.md, "Cooldown de reenvio de correo de
--            validacion"). Antes de este UPDATE el correo se podia reenviar
--            sin limite (el codigo nuevo de EmailValidationSendHandler ya
--            trae defaults de 60s/3 reenvios si estas claves faltan, asi que
--            este UPDATE solo hace explicito el valor, no habilita la
--            proteccion por si solo).
--
--            El WHERE resuelve la version PUBLICADA por CODIGO contra
--            listados (join wf_flujo_version.estado_id -> listados,
--            filtrando codigo='PUBLICADA' bajo la raiz ESTADOS_FLUJO_VERSION)
--            en vez de tomar "ORDER BY version DESC LIMIT 1" (la ultima
--            version CREADA) -- evita que, en cuanto exista una v2 en
--            BORRADOR, este UPDATE toque el borrador en vez de la version
--            realmente en produccion.
-- Fecha:     2026-08-16
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode "Cierre de 5
--                hallazgos del recorrido end-to-end", item 4), con la
--                correccion del filtro por estado pedida en un turno
--                posterior.
--
-- Es una edicion directa sobre la version vigente (v1, PUBLICADA), no una
-- version nueva: no altera schema_salida, render_key, el arbol del flujo ni
-- los datos que el usuario aporta -- coherente con CLAUDE.md, "Versionado de
-- flujos" (cambios cosmeticos/parametros de UI se editan sobre la version
-- vigente). Unica salvedad: instancias YA detenidas en VALIDACION_CORREO
-- podrian recibir 429 en un reintento posterior a este despliegue, donde
-- antes no lo recibian -- cambio de comportamiento esperado, no ruptura
-- estructural.
-- ============================================================================

UPDATE wf_nodo
SET config_json = JSON_SET(config_json, '$.ui.cooldownSegundos', 60, '$.ui.maxReenvios', 3)
WHERE codigo = 'VALIDACION_CORREO'
  AND flujo_version_id = (
        SELECT wfv.id
        FROM wf_flujo_version wfv
        JOIN wf_flujo wf ON wf.id = wfv.flujo_id
        JOIN listados l ON l.id = wfv.estado_id
        WHERE wf.codigo = 'ONBOARDING'
          AND l.codigo = 'PUBLICADA'
          AND l.id_root = (SELECT id FROM listados WHERE codigo = 'ESTADOS_FLUJO_VERSION' AND id_root IS NULL)
  );
