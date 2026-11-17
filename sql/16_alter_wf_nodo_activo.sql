-- ============================================================================
-- Proposito: agregar desactivacion logica a wf_nodo -- "eliminar una
--            pantalla" la desactiva, nunca la borra fisicamente (decision
--            del CRUD de nodos, PROMPT 2 -- este script es solo PROMPT 1:
--            el ALTER y el filtrado transversal de lo ya existente).
-- Fecha:     2026-08-20
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Ejecutado por: aprobacion explicita del usuario.
--
-- Un nodo activo=0 se trata como AUSENTE del arbol logico: excluido de la
-- validacion (FlowValidationService), del recorrido de ejecucion y del
-- calculo de progreso (FlowDefinitionService/WorkflowEngine), y no cuenta
-- para "el GRUPO tiene al menos un hijo" (R10) -- ver CLAUDE.md, "CRUD de
-- nodos -- filtrado transversal de activo (PROMPT 1)".
--
-- Su ruta/nivel/orden quedan CONGELADOS al momento de desactivarse -- no se
-- siguen recalculando, son solo registro historico (mismo criterio que
-- wf_nodo.schema_salida queda congelado en una version publicada).
--
-- clonarVersion (FlowPublicationService) copia el valor de activo TAL CUAL,
-- sin filtrar -- decision explicita: filtrar convertiria un soft-delete en
-- hard-delete en cuanto alguien clone la version (ver CLAUDE.md).
--
-- Cambio de indice: ix_wf_nodo_padre (nodo_padre_id, orden) se reemplaza por
-- uno que ademas cubre activo, porque toda consulta de hermanos que el
-- futuro CRUD (PROMPT 2) va a necesitar filtra por
-- "nodo_padre_id=? AND activo=1 ORDER BY orden" -- el indice de 3 columnas
-- sigue sirviendo cualquier consulta que solo use nodo_padre_id (o
-- nodo_padre_id+activo) por la regla del prefijo izquierdo, asi que no se
-- pierde cobertura.
-- ============================================================================

ALTER TABLE wf_nodo
  ADD COLUMN activo TINYINT(1) NOT NULL DEFAULT 1
    COMMENT 'Desactivacion logica de una pantalla/nodo -- nunca se borra fisicamente. Un nodo inactivo se trata como ausente del arbol logico: se excluye de la validacion, del recorrido de ejecucion, y no cuenta para "el GRUPO tiene al menos un hijo" (R10).',
  DROP INDEX ix_wf_nodo_padre,
  ADD INDEX ix_wf_nodo_padre_activo (nodo_padre_id, activo, orden);
