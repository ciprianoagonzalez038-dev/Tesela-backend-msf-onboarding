-- Agrega el estado de entrada y el estado resultante al catalogo de tipos de pantalla
-- (wf_tipo_paso), para que el CRUD de nodos los copie desde el TIPO en vez de pedirselos
-- al llamador -- mismo criterio ya aplicado a schema_salida_json/asincrono (ver
-- 14_alter_wf_tipo_paso_schema.sql y CLAUDE.md, "Datos que migraron del nodo al tipo").
--
-- wf_nodo.estado_entrada_id / estado_resultante_id NO cambian: siguen siendo la copia
-- CONGELADA que ve el motor (WorkflowEngine) y que persiste igual aunque el catalogo
-- despues evolucione -- una version publicada congela sus estados igual que congela su
-- schema_salida. Lo que cambia es SOLO quien los escribe.

ALTER TABLE wf_tipo_paso
  ADD COLUMN estado_entrada_codigo VARCHAR(50) NULL
    COMMENT 'CODIGO (NO id) del estado que toma la instancia al ENTRAR a un nodo de este tipo -- distinto de estado_id de esta misma tabla, que SI es un id con FK a listados: no confundir los dos. Se guarda como codigo porque se resuelve contra el catalogo de estados del FLUJO que use este tipo (wf_flujo.catalogo_estados_root_id), y ese catalogo es distinto por cada flujo -- por eso esta columna NO tiene FK: un id fijo apuntaria a una fila concreta de listados y ataria el tipo de pantalla al catalogo del primer proceso que lo use; un codigo se re-resuelve por cada flujo consumidor. NULL es un valor VALIDO, no un olvido: significa que este tipo de pantalla no cambia el estado de la instancia al entrar (ej. contact_form, biometric_consent, welcome). NO agregar NOT NULL a esta columna.',
  ADD COLUMN estado_resultante_codigo VARCHAR(50) NULL
    COMMENT 'CODIGO (NO id) del estado que toma la instancia al COMPLETAR un nodo de este tipo -- misma aclaracion que estado_entrada_codigo: no es lo mismo que estado_id (que si es un id con FK), y no tiene FK por el mismo motivo (se resuelve contra el catalogo de cada flujo consumidor, no contra una fila fija). NULL es en principio un valor valido (un tipo que no produce transicion de estado al completarse), aunque hoy los 5 tipos DISPONIBLE reales siempre lo declaran -- ver CLAUDE.md, hueco de coherencia agrupado con el de schema_salida_json. NO agregar NOT NULL a esta columna.';
