-- ============================================================================
-- Proposito: sembrar el catalogo de metadatos del motor de workflow --
--            wf_tipo_paso (+ wf_tipo_paso_campo) y wf_tipo_accion -- para que
--            el wizard de app_admin_web (otro proyecto) pueda ofrecer
--            nombres humanos, descripciones y formularios de configuracion
--            en vez de exponer render_key/handler_key/config_json crudos.
-- Fecha:     2026-08-20
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode), tras verificar
--                en PASO A que los 5 render_key y 7 handler_key sembrados en
--                sql/05_seed_flujo_onboarding.sql son exactamente los que
--                cubre este script, y que el unico nodo asincrono real
--                (VALIDACION_CORREO, render_key=email_link_wait,
--                wf_nodo.asincrono=1) coincide con el asincrono=1 sembrado
--                aqui para ese tipo (verificado por consulta antes de
--                escribir este script, no asumido).
-- Idempotente: cada INSERT usa WHERE NOT EXISTS (por render_key/handler_key,
--              o por (tipo_paso_id, ruta_config) en wf_tipo_paso_campo);
--              re-ejecutar este script no duplica filas. Corre en una sola
--              transaccion.
--
-- Ids literales de listados usados (ver sql/11_catalogos_metadatos_wf.sql,
-- verificados por consulta antes de escribir este script -- NO asumidos):
--   ESTADOS_DISPONIBILIDAD (root=78): DISPONIBLE=79, EN_DESARROLLO=80
--   TIPOS_DATO_CONFIG (root=82): TEXTO=83, NUMERO=84, BOOLEANO=85,
--                                 SELECCION=86, CLAVE_I18N=87
-- Mismo criterio que sql/05_seed_flujo_onboarding.sql: ids literales
-- verificados, no subconsulta -- consistente con el resto de los seeds wf_*.
--
-- Alcance de los campos de configuracion (wf_tipo_paso_campo): solo las
-- rutas ui.*/config real que un funcional elegiria por nodo -- NO las rutas
-- estructurales (claves_identidad, target_path, mapeo_entrada) que son fijas
-- por render_key y nunca varian entre nodos que lo usen. Mismo criterio que
-- el propio ejemplo del prompt para otp_input (solo digitos/
-- cooldownSegundos/maxReenvios/tituloKey, no mapeo_entrada).
--
-- momentos_permitidos de wf_tipo_accion: verificados leyendo el codigo de
-- cada StepActionHandler (engine/action/handler/*.java), no inferidos del
-- nombre -- ver el reporte de la conversacion que aprobo este script para el
-- detalle handler por handler. Todos coinciden con el (unico) momento en que
-- cada handler esta realmente sembrado y usado en wf_flujo_version v1,
-- EXCEPTO WS_NOTIFY: su codigo no lee salidaPaso/entradaResuelta ni ningun
-- dato especifico de un momento -- solo ctx.configAccion()/ctx.nodo()/
-- ctx.instanciaId(), poblados identicamente en los 6 momentos por
-- WorkflowEngine.ejecutarAcciones -- por eso declara 3 momentos (AL_COMPLETAR,
-- AL_EVENTO_EXTERNO, AL_FALLAR) en vez de uno solo, con el mismo respaldo de
-- lectura de codigo, no una suposicion del nombre.
-- ============================================================================

-- ── Guarda de fallo evidente ─────────────────────────────────────────────────
-- Mismo mecanismo que ms-parametrizacion/sql/12_seed_fedegan.sql: si algun id
-- literal usado abajo no corresponde al codigo esperado en `listados`, el
-- script aborta con un error real ANTES de insertar nada -- nunca sembrar en
-- silencio un id equivocado que el FK compuesto aceptaria igual mientras el
-- root coincida. Uso de <=> (comparacion NULL-safe): si el id no existe,
-- la subconsulta devuelve NULL y una comparacion normal (<>) con NULL da NULL
-- (no dispara el IF), no una falla -- <=> evita ese agujero.

SET @chk_disponible    := (SELECT codigo FROM listados WHERE id = 79 AND id_root = 78);
SET @chk_en_desarrollo := (SELECT codigo FROM listados WHERE id = 80 AND id_root = 78);
SET @chk_texto         := (SELECT codigo FROM listados WHERE id = 83 AND id_root = 82);
SET @chk_numero        := (SELECT codigo FROM listados WHERE id = 84 AND id_root = 82);
SET @chk_booleano      := (SELECT codigo FROM listados WHERE id = 85 AND id_root = 82);
SET @chk_clave_i18n    := (SELECT codigo FROM listados WHERE id = 87 AND id_root = 82);

SET @seed_guard_sql := IF(
    NOT (@chk_disponible <=> 'DISPONIBLE')
    OR NOT (@chk_en_desarrollo <=> 'EN_DESARROLLO')
    OR NOT (@chk_texto <=> 'TEXTO')
    OR NOT (@chk_numero <=> 'NUMERO')
    OR NOT (@chk_booleano <=> 'BOOLEANO')
    OR NOT (@chk_clave_i18n <=> 'CLAVE_I18N'),
    'SELECT * FROM ERROR_IDS_LITERALES_CATALOGO_METADATOS_WF_NO_COINCIDEN_VERIFICAR_LISTADOS',
    CONCAT(
        'SELECT ''OK'' AS verificacion, ',
        '''79=DISPONIBLE,80=EN_DESARROLLO,83=TEXTO,84=NUMERO,85=BOOLEANO,87=CLAVE_I18N'' AS ids_verificados'
    )
);
PREPARE seed_guard_stmt FROM @seed_guard_sql;
EXECUTE seed_guard_stmt;
DEALLOCATE PREPARE seed_guard_stmt;

START TRANSACTION;

-- ── B.1 — wf_tipo_paso: los 5 DISPONIBLE ────────────────────────────────────

INSERT INTO wf_tipo_paso (render_key, nombre_humano, descripcion, icono, estado_id, estado_root_id, asincrono, orden)
SELECT 'contact_form', 'Datos de contacto',
       'Pide al usuario su correo electronico y su numero de celular, para poder contactarlo durante el proceso.',
       'pi pi-id-card', 79, 78, 0, 1
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso WHERE render_key = 'contact_form');

INSERT INTO wf_tipo_paso (render_key, nombre_humano, descripcion, icono, estado_id, estado_root_id, asincrono, orden)
SELECT 'email_link_wait', 'Validacion de correo por enlace',
       'Envia un enlace de confirmacion al correo del usuario y espera a que lo abra antes de continuar.',
       'pi pi-envelope', 79, 78, 1, 2
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso WHERE render_key = 'email_link_wait');

INSERT INTO wf_tipo_paso (render_key, nombre_humano, descripcion, icono, estado_id, estado_root_id, asincrono, orden)
SELECT 'otp_input', 'Codigo de verificacion',
       'Pide al usuario que escriba el codigo que se le envio por mensaje de texto, para confirmar que el numero de celular es suyo.',
       'pi pi-key', 79, 78, 0, 3
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso WHERE render_key = 'otp_input');

INSERT INTO wf_tipo_paso (render_key, nombre_humano, descripcion, icono, estado_id, estado_root_id, asincrono, orden)
SELECT 'biometric_consent', 'Autorizacion de datos biometricos',
       'Pide al usuario su autorizacion explicita para el uso de sus datos biometricos antes de continuar.',
       'pi pi-shield', 79, 78, 0, 4
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso WHERE render_key = 'biometric_consent');

INSERT INTO wf_tipo_paso (render_key, nombre_humano, descripcion, icono, estado_id, estado_root_id, asincrono, orden)
SELECT 'welcome', 'Pantalla de bienvenida',
       'Muestra un mensaje final de bienvenida al usuario, indicando que el registro termino con exito.',
       'pi pi-flag', 79, 78, 0, 5
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso WHERE render_key = 'welcome');

-- ── B.2 — wf_tipo_paso: los 3 EN_DESARROLLO, sin campos ─────────────────────

INSERT INTO wf_tipo_paso (render_key, nombre_humano, descripcion, icono, estado_id, estado_root_id, asincrono, orden)
SELECT 'document_capture', 'Captura de documento de identidad',
       'Permite al usuario fotografiar su documento de identidad para validar sus datos. Todavia no esta disponible en la aplicacion.',
       'pi pi-camera', 80, 78, 0, 6
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso WHERE render_key = 'document_capture');

INSERT INTO wf_tipo_paso (render_key, nombre_humano, descripcion, icono, estado_id, estado_root_id, asincrono, orden)
SELECT 'liveness_check', 'Verificacion de identidad con selfie',
       'Le pide al usuario tomarse una selfie para confirmar que es una persona real y que coincide con su documento. Todavia no esta disponible en la aplicacion.',
       'pi pi-eye', 80, 78, 0, 7
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso WHERE render_key = 'liveness_check');

INSERT INTO wf_tipo_paso (render_key, nombre_humano, descripcion, icono, estado_id, estado_root_id, asincrono, orden)
SELECT 'dynamic_form', 'Formulario configurable',
       'Un formulario cuyos campos se arman segun la configuracion del flujo, para pedir datos adicionales sin crear una pantalla nueva. Todavia no esta disponible en la aplicacion.',
       'pi pi-sliders-h', 80, 78, 0, 8
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso WHERE render_key = 'dynamic_form');

-- ── B.3 — wf_tipo_paso_campo: campos de los 5 tipos DISPONIBLE ──────────────

SET @tp_contact_form         = (SELECT id FROM wf_tipo_paso WHERE render_key = 'contact_form');
SET @tp_email_link_wait      = (SELECT id FROM wf_tipo_paso WHERE render_key = 'email_link_wait');
SET @tp_otp_input            = (SELECT id FROM wf_tipo_paso WHERE render_key = 'otp_input');
SET @tp_biometric_consent    = (SELECT id FROM wf_tipo_paso WHERE render_key = 'biometric_consent');
SET @tp_welcome              = (SELECT id FROM wf_tipo_paso WHERE render_key = 'welcome');

-- contact_form
INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_contact_form, 'ui.tituloKey', 'Texto del titulo',
       'Clave de traduccion del titulo que se muestra en la pantalla.', 87, 82, 1, NULL, 1
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_contact_form AND ruta_config = 'ui.tituloKey');

-- email_link_wait
INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_email_link_wait, 'ui.tituloKey', 'Texto del titulo',
       'Clave de traduccion del titulo que se muestra en la pantalla.', 87, 82, 1, NULL, 1
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_email_link_wait AND ruta_config = 'ui.tituloKey');

INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_email_link_wait, 'ui.pollingSegundos', 'Frecuencia de verificacion (segundos)',
       'Cada cuantos segundos la aplicacion consulta si el usuario ya confirmo el enlace.', 84, 82, 1, '5', 2
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_email_link_wait AND ruta_config = 'ui.pollingSegundos');

INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_email_link_wait, 'token.vigenciaSegundos', 'Vigencia del enlace (segundos)',
       'Tiempo maximo que el enlace de confirmacion permanece valido antes de expirar.', 84, 82, 1, '1800', 3
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_email_link_wait AND ruta_config = 'token.vigenciaSegundos');

-- otp_input
INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_otp_input, 'ui.tituloKey', 'Texto del titulo',
       'Clave de traduccion del titulo que se muestra en la pantalla.', 87, 82, 1, NULL, 1
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_otp_input AND ruta_config = 'ui.tituloKey');

INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_otp_input, 'ui.digitos', 'Cantidad de digitos',
       'Cuantos digitos tiene el codigo que el usuario debe escribir.', 84, 82, 1, '6', 2
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_otp_input AND ruta_config = 'ui.digitos');

INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_otp_input, 'ui.cooldownSegundos', 'Espera para reenviar (segundos)',
       'Cuanto debe esperar el usuario antes de poder pedir que le reenvien el codigo.', 84, 82, 1, '60', 3
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_otp_input AND ruta_config = 'ui.cooldownSegundos');

INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_otp_input, 'ui.maxReenvios', 'Maximo de reenvios',
       'Cuantas veces se le puede reenviar el codigo al usuario antes de bloquear el intento.', 84, 82, 1, '3', 4
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_otp_input AND ruta_config = 'ui.maxReenvios');

-- biometric_consent
INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_biometric_consent, 'ui.tituloKey', 'Texto del titulo',
       'Clave de traduccion del titulo que se muestra en la pantalla.', 87, 82, 1, NULL, 1
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_biometric_consent AND ruta_config = 'ui.tituloKey');

INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_biometric_consent, 'consentimiento.finalidadCodigo', 'Codigo de finalidad',
       'Identifica para que se usaran los datos biometricos autorizados (ej. BIOMETRIA).', 83, 82, 1, NULL, 2
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_biometric_consent AND ruta_config = 'consentimiento.finalidadCodigo');

INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_biometric_consent, 'consentimiento.textoVersion', 'Version del texto legal',
       'Identifica que version del texto de autorizacion acepto el usuario, para poder auditar cambios futuros.', 83, 82, 1, NULL, 3
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_biometric_consent AND ruta_config = 'consentimiento.textoVersion');

INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_biometric_consent, 'consentimiento.obligatorio', 'Es obligatorio autorizar',
       'Si esta activo, el usuario no puede continuar sin dar su autorizacion.', 85, 82, 1, 'true', 4
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_biometric_consent AND ruta_config = 'consentimiento.obligatorio');

-- welcome
INSERT INTO wf_tipo_paso_campo (tipo_paso_id, ruta_config, etiqueta, ayuda, tipo_dato_id, tipo_dato_root_id, obligatorio, valor_por_defecto, orden)
SELECT @tp_welcome, 'ui.tituloKey', 'Texto del titulo',
       'Clave de traduccion del titulo que se muestra en la pantalla.', 87, 82, 1, NULL, 1
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_paso_campo WHERE tipo_paso_id = @tp_welcome AND ruta_config = 'ui.tituloKey');

-- ── B.4 — wf_tipo_accion: las 7 DISPONIBLE ──────────────────────────────────

INSERT INTO wf_tipo_accion (handler_key, nombre_humano, descripcion, estado_id, estado_root_id, momentos_permitidos, orden)
SELECT 'IDENTITY_KEYS_INDEX', 'Registrar datos de contacto para reconocimiento futuro',
       'Guarda el correo y el celular del usuario para que el sistema los reconozca si esa persona intenta registrarse de nuevo con los mismos datos.',
       79, 78, JSON_ARRAY('AL_COMPLETAR'), 1
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_accion WHERE handler_key = 'IDENTITY_KEYS_INDEX');

INSERT INTO wf_tipo_accion (handler_key, nombre_humano, descripcion, estado_id, estado_root_id, momentos_permitidos, orden)
SELECT 'EMAIL_VALIDATION_SEND', 'Enviar enlace de confirmacion por correo',
       'Envia un correo electronico al usuario con un enlace para confirmar que su direccion de correo es valida.',
       79, 78, JSON_ARRAY('AL_ENTRAR'), 2
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_accion WHERE handler_key = 'EMAIL_VALIDATION_SEND');

INSERT INTO wf_tipo_accion (handler_key, nombre_humano, descripcion, estado_id, estado_root_id, momentos_permitidos, orden)
SELECT 'WS_NOTIFY', 'Avisar a la aplicacion en tiempo real',
       'Avisa a la aplicacion del usuario, sin que tenga que refrescar la pantalla, que algo cambio (por ejemplo, que ya se confirmo su correo).',
       79, 78, JSON_ARRAY('AL_COMPLETAR', 'AL_EVENTO_EXTERNO', 'AL_FALLAR'), 3
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_accion WHERE handler_key = 'WS_NOTIFY');

INSERT INTO wf_tipo_accion (handler_key, nombre_humano, descripcion, estado_id, estado_root_id, momentos_permitidos, orden)
SELECT 'OTP_SEND', 'Enviar codigo por mensaje de texto',
       'Envia un codigo de verificacion por mensaje de texto (SMS) al celular del usuario.',
       79, 78, JSON_ARRAY('AL_ENTRAR'), 4
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_accion WHERE handler_key = 'OTP_SEND');

INSERT INTO wf_tipo_accion (handler_key, nombre_humano, descripcion, estado_id, estado_root_id, momentos_permitidos, orden)
SELECT 'OTP_VERIFY', 'Verificar codigo de mensaje de texto',
       'Comprueba que el codigo que el usuario escribio coincide con el que se le envio por mensaje de texto.',
       79, 78, JSON_ARRAY('AL_ENVIAR'), 5
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_accion WHERE handler_key = 'OTP_VERIFY');

INSERT INTO wf_tipo_accion (handler_key, nombre_humano, descripcion, estado_id, estado_root_id, momentos_permitidos, orden)
SELECT 'CONSENT_RECORD', 'Registrar autorizacion del usuario',
       'Guarda la autorizacion que dio el usuario para el uso de sus datos biometricos, junto con la fecha y la version del texto que acepto.',
       79, 78, JSON_ARRAY('AL_COMPLETAR'), 6
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_accion WHERE handler_key = 'CONSENT_RECORD');

INSERT INTO wf_tipo_accion (handler_key, nombre_humano, descripcion, estado_id, estado_root_id, momentos_permitidos, orden)
SELECT 'PROCESS_CONSOLIDATE', 'Guardar los datos definitivos del registro',
       'Traslada los datos capturados durante el registro hacia las tablas definitivas del sistema, una vez que el proceso termina con exito.',
       79, 78, JSON_ARRAY('AL_COMPLETAR'), 7
WHERE NOT EXISTS (SELECT 1 FROM wf_tipo_accion WHERE handler_key = 'PROCESS_CONSOLIDATE');

COMMIT;
