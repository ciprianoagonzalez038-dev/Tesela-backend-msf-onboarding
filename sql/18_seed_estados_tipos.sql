-- Puebla estado_entrada_codigo/estado_resultante_codigo de los 5 wf_tipo_paso DISPONIBLE con
-- los valores REALES copiados de los nodos ya sembrados de ONBOARDING v1 (05_seed_flujo_onboarding.sql)
-- -- no retipeados a mano, mismo criterio que 15_seed_schema_salida_tipos.sql.
--
-- document_capture, liveness_check, dynamic_form (EN_DESARROLLO) quedan sin tocar: sus columnas
-- siguen NULL, igual que su schema_salida_json -- ningun widget las usa todavia (ver CLAUDE.md).

UPDATE wf_tipo_paso SET estado_entrada_codigo = NULL, estado_resultante_codigo = 'CONTACTO_REGISTRADO'
  WHERE render_key = 'contact_form';

UPDATE wf_tipo_paso SET estado_entrada_codigo = 'CORREO_PENDIENTE_VALIDACION', estado_resultante_codigo = 'CORREO_VALIDADO'
  WHERE render_key = 'email_link_wait';

UPDATE wf_tipo_paso SET estado_entrada_codigo = 'OTP_PENDIENTE', estado_resultante_codigo = 'OTP_VERIFICADO'
  WHERE render_key = 'otp_input';

UPDATE wf_tipo_paso SET estado_entrada_codigo = NULL, estado_resultante_codigo = 'BIOMETRIA_AUTORIZADA'
  WHERE render_key = 'biometric_consent';

UPDATE wf_tipo_paso SET estado_entrada_codigo = NULL, estado_resultante_codigo = 'COMPLETADA'
  WHERE render_key = 'welcome';
