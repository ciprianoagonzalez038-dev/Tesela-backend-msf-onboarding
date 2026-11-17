-- ============================================================================
-- Proposito: sembrar el flujo ONBOARDING v1 en las tablas wf_* (definicion):
--            el flujo, su version en BORRADOR, el arbol de 9 nodos
--            (3 grupos + 5 pasos + raiz) y las acciones configuradas
--            (wf_nodo_accion) que despacharan handlers Java aun no
--            implementados. wf_transicion queda vacia por diseno (el
--            recorrido en esta fase es el orden del arbol en profundidad).
-- Fecha:     2026-08-12
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode), tras
--                verificar en Paso A que las 11 tablas wf_*/pr_* existian
--                vacias y que los 15 IDs de listados usados como literales
--                (13, 15-21, 31, 32, 35, 55-58) existian con el id_root
--                esperado.
-- Idempotente: cada INSERT usa WHERE NOT EXISTS; re-ejecutar este script
--              no duplica filas. Corre en una sola transaccion.
--
-- Nota sobre idempotencia de wf_nodo_accion: esa tabla no tiene UNIQUE
-- propio (solo el indice de despacho ix_wf_nodo_accion_despacho). Se usa
-- como clave logica (nodo_id, momento_id, handler_key) para el
-- WHERE NOT EXISTS.
-- ============================================================================

START TRANSACTION;

-- B.1 — wf_flujo
INSERT INTO wf_flujo (codigo, nombre, descripcion, catalogo_estados_root_id, activo)
SELECT 'ONBOARDING', 'Onboarding de usuario',
       'Registro y verificacion de datos basicos de contacto', 13, 1
WHERE NOT EXISTS (SELECT 1 FROM wf_flujo WHERE codigo = 'ONBOARDING');

SET @flujo_id = (SELECT id FROM wf_flujo WHERE codigo = 'ONBOARDING');

-- B.2 — wf_flujo_version
INSERT INTO wf_flujo_version (flujo_id, version, estado_id, estado_root_id, notas_cambio, creado_por)
SELECT @flujo_id, 1, 35, 34,
       'Version inicial: contacto, validacion de correo, OTP, consentimiento biometrico y bienvenida',
       'seed'
WHERE NOT EXISTS (
    SELECT 1 FROM wf_flujo_version WHERE flujo_id = @flujo_id AND version = 1
);

SET @fv_id = (SELECT id FROM wf_flujo_version WHERE flujo_id = @flujo_id AND version = 1);

-- B.3 — wf_nodo: nivel 0 (raiz)
INSERT INTO wf_nodo (flujo_version_id, nodo_padre_id, codigo, tipo_nodo_id, tipo_nodo_root_id,
                      nombre, orden, ruta, nivel, obligatorio, asincrono, config_json)
SELECT @fv_id, NULL, 'ROOT', 31, 30, 'Onboarding', 1, '/', 0, 1, 0, '{}'
WHERE NOT EXISTS (SELECT 1 FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = 'ROOT');

SET @root_id = (SELECT id FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = 'ROOT');

-- B.3 — wf_nodo: nivel 1 (grupos)
INSERT INTO wf_nodo (flujo_version_id, nodo_padre_id, codigo, tipo_nodo_id, tipo_nodo_root_id,
                      nombre, orden, ruta, nivel, obligatorio, asincrono, config_json)
SELECT @fv_id, @root_id, v.codigo, 31, 30, v.nombre, v.orden, v.ruta, 1, 1, 0, '{}'
FROM (
    SELECT 'CONTACTO' AS codigo, 'Datos de contacto' AS nombre, 1 AS orden, '/contacto' AS ruta
    UNION ALL SELECT 'SEGURIDAD', 'Seguridad', 2, '/seguridad'
    UNION ALL SELECT 'CIERRE', 'Cierre', 3, '/cierre'
) v
WHERE NOT EXISTS (
    SELECT 1 FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = v.codigo
);

SET @contacto_id  = (SELECT id FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = 'CONTACTO');
SET @seguridad_id = (SELECT id FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = 'SEGURIDAD');
SET @cierre_id    = (SELECT id FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = 'CIERRE');

-- B.3 — wf_nodo: nivel 2, paso DATOS_CONTACTO (bajo CONTACTO)
INSERT INTO wf_nodo (flujo_version_id, nodo_padre_id, codigo, tipo_nodo_id, tipo_nodo_root_id,
                      nombre, orden, ruta, nivel, obligatorio, asincrono, render_key,
                      estado_entrada_id, estado_resultante_id, config_json, schema_salida)
SELECT @fv_id, @contacto_id, 'DATOS_CONTACTO', 32, 30, 'Datos de contacto', 1,
       '/contacto/datos_contacto', 2, 1, 0, 'contact_form', NULL, 15,
'{
  "ui": { "tituloKey": "onboarding.contacto.titulo" },
  "claves_identidad": [
    { "tipo": "CORREO",   "path": "$.correo" },
    { "tipo": "TELEFONO", "path": "$.telefono" }
  ],
  "target_path": "$.contacto"
}',
'{
  "type": "object",
  "required": ["correo","telefono","indicativo"],
  "properties": {
    "correo":     { "type":"string", "format":"email", "maxLength":320 },
    "indicativo": { "type":"string", "pattern":"^\\\\+[0-9]{1,4}$" },
    "telefono":   { "type":"string", "pattern":"^[0-9]{7,15}$" }
  },
  "additionalProperties": false
}'
WHERE NOT EXISTS (SELECT 1 FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = 'DATOS_CONTACTO');

-- B.3 — wf_nodo: nivel 2, paso VALIDACION_CORREO (bajo CONTACTO)
INSERT INTO wf_nodo (flujo_version_id, nodo_padre_id, codigo, tipo_nodo_id, tipo_nodo_root_id,
                      nombre, orden, ruta, nivel, obligatorio, asincrono, render_key,
                      estado_entrada_id, estado_resultante_id, timeout_segundos, config_json, schema_salida)
SELECT @fv_id, @contacto_id, 'VALIDACION_CORREO', 32, 30, 'Validacion de correo', 2,
       '/contacto/validacion_correo', 2, 1, 1, 'email_link_wait', 16, 17, 1800,
'{
  "ui": { "tituloKey": "onboarding.correo.titulo", "pollingSegundos": 5 },
  "mapeo_entrada": { "destino": "$.contacto.correo" },
  "token": { "proposito": "VALIDACION_CORREO", "vigenciaSegundos": 1800 }
}',
'{ "type":"object", "additionalProperties": false }'
WHERE NOT EXISTS (SELECT 1 FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = 'VALIDACION_CORREO');

-- B.3 — wf_nodo: nivel 2, paso CODIGO_OTP (bajo CONTACTO)
INSERT INTO wf_nodo (flujo_version_id, nodo_padre_id, codigo, tipo_nodo_id, tipo_nodo_root_id,
                      nombre, orden, ruta, nivel, obligatorio, asincrono, render_key,
                      estado_entrada_id, estado_resultante_id, timeout_segundos, config_json, schema_salida)
SELECT @fv_id, @contacto_id, 'CODIGO_OTP', 32, 30, 'Codigo de verificacion', 3,
       '/contacto/codigo_otp', 2, 1, 0, 'otp_input', 18, 19, 600,
'{
  "ui": { "tituloKey": "onboarding.otp.titulo", "digitos": 6, "cooldownSegundos": 60, "maxReenvios": 3 },
  "mapeo_entrada": { "destino": "$.contacto.telefono", "indicativo": "$.contacto.indicativo" }
}',
'{
  "type":"object",
  "required":["codigo"],
  "properties": { "codigo": { "type":"string", "pattern":"^[0-9]{6}$" } },
  "additionalProperties": false
}'
WHERE NOT EXISTS (SELECT 1 FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = 'CODIGO_OTP');

-- B.3 — wf_nodo: nivel 2, paso CONSENTIMIENTO_BIOMETRICO (bajo SEGURIDAD)
INSERT INTO wf_nodo (flujo_version_id, nodo_padre_id, codigo, tipo_nodo_id, tipo_nodo_root_id,
                      nombre, orden, ruta, nivel, obligatorio, asincrono, render_key,
                      estado_entrada_id, estado_resultante_id, config_json, schema_salida)
SELECT @fv_id, @seguridad_id, 'CONSENTIMIENTO_BIOMETRICO', 32, 30, 'Autorizacion de biometria', 1,
       '/seguridad/consentimiento_biometrico', 2, 1, 0, 'biometric_consent', NULL, 20,
'{
  "ui": { "tituloKey": "onboarding.biometria.titulo" },
  "consentimiento": {
    "finalidadCodigo": "BIOMETRIA",
    "textoVersion": "2026-08-v1",
    "obligatorio": true
  },
  "target_path": "$.seguridad"
}',
'{
  "type":"object",
  "required":["otorgado"],
  "properties": { "otorgado": { "type":"boolean" } },
  "additionalProperties": false
}'
WHERE NOT EXISTS (SELECT 1 FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = 'CONSENTIMIENTO_BIOMETRICO');

-- B.3 — wf_nodo: nivel 2, paso BIENVENIDA (bajo CIERRE)
INSERT INTO wf_nodo (flujo_version_id, nodo_padre_id, codigo, tipo_nodo_id, tipo_nodo_root_id,
                      nombre, orden, ruta, nivel, obligatorio, asincrono, render_key,
                      estado_entrada_id, estado_resultante_id, config_json, schema_salida)
SELECT @fv_id, @cierre_id, 'BIENVENIDA', 32, 30, 'Bienvenida', 1,
       '/cierre/bienvenida', 2, 1, 0, 'welcome', NULL, 21,
'{ "ui": { "tituloKey": "onboarding.bienvenida.titulo" } }',
'{ "type":"object", "additionalProperties": false }'
WHERE NOT EXISTS (SELECT 1 FROM wf_nodo WHERE flujo_version_id = @fv_id AND codigo = 'BIENVENIDA');

SET @datos_contacto_id = (SELECT id FROM wf_nodo WHERE flujo_version_id=@fv_id AND codigo='DATOS_CONTACTO');
SET @validacion_correo_id = (SELECT id FROM wf_nodo WHERE flujo_version_id=@fv_id AND codigo='VALIDACION_CORREO');
SET @codigo_otp_id = (SELECT id FROM wf_nodo WHERE flujo_version_id=@fv_id AND codigo='CODIGO_OTP');
SET @consentimiento_biometrico_id = (SELECT id FROM wf_nodo WHERE flujo_version_id=@fv_id AND codigo='CONSENTIMIENTO_BIOMETRICO');
SET @bienvenida_id = (SELECT id FROM wf_nodo WHERE flujo_version_id=@fv_id AND codigo='BIENVENIDA');

-- B.4 — wf_nodo_accion (idempotencia por nodo_id + momento_id + handler_key)

INSERT INTO wf_nodo_accion (nodo_id, momento_id, momento_root_id, handler_key, orden, bloqueante, config_json)
SELECT @datos_contacto_id, 57, 54, 'IDENTITY_KEYS_INDEX', 1, 1, NULL
WHERE NOT EXISTS (
    SELECT 1 FROM wf_nodo_accion
    WHERE nodo_id = @datos_contacto_id AND momento_id = 57 AND handler_key = 'IDENTITY_KEYS_INDEX'
);

INSERT INTO wf_nodo_accion (nodo_id, momento_id, momento_root_id, handler_key, orden, bloqueante, config_json)
SELECT @validacion_correo_id, 55, 54, 'EMAIL_VALIDATION_SEND', 1, 1,
       '{"plantilla":"validacion_correo","canal":"EMAIL"}'
WHERE NOT EXISTS (
    SELECT 1 FROM wf_nodo_accion
    WHERE nodo_id = @validacion_correo_id AND momento_id = 55 AND handler_key = 'EMAIL_VALIDATION_SEND'
);

INSERT INTO wf_nodo_accion (nodo_id, momento_id, momento_root_id, handler_key, orden, bloqueante, config_json)
SELECT @validacion_correo_id, 58, 54, 'WS_NOTIFY', 1, 0,
       '{"evento":"PASO_COMPLETADO"}'
WHERE NOT EXISTS (
    SELECT 1 FROM wf_nodo_accion
    WHERE nodo_id = @validacion_correo_id AND momento_id = 58 AND handler_key = 'WS_NOTIFY'
);

INSERT INTO wf_nodo_accion (nodo_id, momento_id, momento_root_id, handler_key, orden, bloqueante, config_json)
SELECT @codigo_otp_id, 55, 54, 'OTP_SEND', 1, 1,
       '{"canal":"SMS","digitos":6,"vigenciaSegundos":600}'
WHERE NOT EXISTS (
    SELECT 1 FROM wf_nodo_accion
    WHERE nodo_id = @codigo_otp_id AND momento_id = 55 AND handler_key = 'OTP_SEND'
);

INSERT INTO wf_nodo_accion (nodo_id, momento_id, momento_root_id, handler_key, orden, bloqueante, config_json)
SELECT @codigo_otp_id, 56, 54, 'OTP_VERIFY', 1, 1,
       '{"maxIntentos":3}'
WHERE NOT EXISTS (
    SELECT 1 FROM wf_nodo_accion
    WHERE nodo_id = @codigo_otp_id AND momento_id = 56 AND handler_key = 'OTP_VERIFY'
);

INSERT INTO wf_nodo_accion (nodo_id, momento_id, momento_root_id, handler_key, orden, bloqueante, config_json)
SELECT @consentimiento_biometrico_id, 57, 54, 'CONSENT_RECORD', 1, 1, NULL
WHERE NOT EXISTS (
    SELECT 1 FROM wf_nodo_accion
    WHERE nodo_id = @consentimiento_biometrico_id AND momento_id = 57 AND handler_key = 'CONSENT_RECORD'
);

INSERT INTO wf_nodo_accion (nodo_id, momento_id, momento_root_id, handler_key, orden, bloqueante, config_json)
SELECT @bienvenida_id, 57, 54, 'PROCESS_CONSOLIDATE', 1, 1, NULL
WHERE NOT EXISTS (
    SELECT 1 FROM wf_nodo_accion
    WHERE nodo_id = @bienvenida_id AND momento_id = 57 AND handler_key = 'PROCESS_CONSOLIDATE'
);

-- B.5 — wf_transicion: sin inserts, la tabla queda vacia por diseno.

COMMIT;
