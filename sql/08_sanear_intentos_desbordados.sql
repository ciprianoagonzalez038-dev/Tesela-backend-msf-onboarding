-- ============================================================================
-- Proposito: sanear pr_nodo_instancia.id = 694 (instancia
--            16c07267-50e3-4f07-961c-040900739cd3, nodo VALIDACION_CORREO),
--            cuyo campo intentos quedo en -27228 tras desbordar SMALLINT
--            durante el incidente real (reenvio ilimitado del paso, ver
--            CLAUDE.md "Reenvio de pasos asincronos" y "Desborde del
--            contador de intentos"). Un valor negativo es invalido bajo
--            cualquier interpretacion.
--
--            38516 es el conteo REAL de envios de VALIDACION_CORREO para esa
--            instancia, verificado por grep exacto del log de consola del
--            proceso mvnw spring-boot:run que atendio el incidente
--            (C:\Users\cipri\AppData\Local\Temp\ms-onboarding.log, lineas
--            "Paso 'VALIDACION_CORREO' de la instancia '...' COMPLETADO") —
--            no una estimacion. Coincide con las 38517 filas de
--            pr_idempotencia para esa instancia (la fila extra es la
--            creacion inicial de la instancia).
--
--            DEBE ejecutarse DESPUES de sql/07_ampliar_intentos_a_int.sql:
--            38516 no cabe en SMALLINT (rango hasta 32767).
-- Fecha:     2026-08-16
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario (plan mode), tras mostrar
--                el UPDATE y esperar confirmacion en un turno posterior al
--                diagnostico.
--
-- Nota: NO se toca pr_idempotencia (las filas expiran solas via
-- LimpiezaIdempotenciaJob) ni se borra la instancia (se conserva completa
-- como evidencia).
-- ============================================================================

UPDATE pr_nodo_instancia
SET intentos = 38516
WHERE id = 694
  AND instancia_id = '16c07267-50e3-4f07-961c-040900739cd3'
  AND intentos = -27228;
