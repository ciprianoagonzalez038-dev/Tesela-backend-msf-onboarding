-- ============================================================================
-- Proposito: recuperar el arbol de wf_nodo ACTIVOS de una wf_flujo_version
--            dada, ordenado en profundidad (recorrido pre-order).
-- Fecha:     2026-08-12 (actualizado 2026-08-20: filtro activo=1, ver abajo)
-- Base de datos destino: db_ms_products (MySQL 8.0.45)
-- Parametro: :flujoVersionId (BIGINT) — se referencia dos veces: filtra el
--            miembro ancla (nodos raiz) y el miembro recursivo (hijos). Sin
--            el filtro en el miembro recursivo, la recursion se saldria de
--            la version de flujo solicitada y recorreria TODO wf_nodo por
--            la FK de auto-referencia nodo_padre_id.
--
-- Filtro activo=1 (agregado 2026-08-20, CRUD de nodos PROMPT 1): un nodo
--            desactivado se trata como AUSENTE del arbol logico -- se
--            excluye en AMBOS miembros de la CTE (ancla y recursivo), no
--            solo en el ancla, para que ningun subarbol cuelgue de un nodo
--            que ya no deberia estar. Ver CLAUDE.md, "CRUD de nodos --
--            filtrado transversal de activo (PROMPT 1)".
--
-- Por que NO se ordena por `ruta`:
--   `ruta` es la ruta materializada legible (ej. '/contacto/celular'),
--   construida concatenando los `codigo` de los nodos ancestros. Sirve para
--   filtrar subarboles (LIKE '/contacto/%'), pero NO para ordenar en
--   profundidad: ordena lexicograficamente por texto, no por el `orden`
--   numerico de negocio. Dos hermanos con orden 2 y 10 saldrian invertidos
--   ('/paso10' < '/paso2' lexicograficamente). Ver CLAUDE.md, seccion
--   "Modelo de datos > Semantica de la columna ruta": PROHIBIDO usar `ruta`
--   para ordenar.
--
-- Como se resuelve: se construye una columna calculada `ruta_orden` dentro
--   de la propia CTE recursiva, concatenando en cada nivel el `orden` del
--   nodo con padding de ceros (LPAD(orden, 5, '0')), separado por '.'. Esto
--   produce claves tipo '00001', '00001.00002', '00001.00002.00010', que sí
--   ordenan lexicograficamente en el mismo orden que el recorrido en
--   profundidad basado en `orden`.
--
-- CAST obligatorio en el miembro ancla (IMPORTANTE):
--   MySQL fija el tipo de cada columna de una CTE recursiva segun el tipo
--   del miembro ancla (el primer SELECT, antes del UNION ALL) — no segun el
--   miembro recursivo. LPAD(n.orden, 5, '0') sin CAST devuelve un tipo
--   inferido con longitud maxima 5 caracteres (el ancho literal de ese
--   LPAD). Si no se envuelve en CAST(... AS CHAR(500)), MySQL fija la
--   columna `ruta_orden` de TODA la CTE en CHAR(5)/VARCHAR(5), y a partir
--   del segundo nivel de recursion el CONCAT(a.ruta_orden, '.', ...) —que ya
--   mide mas de 5 caracteres— se trunca SILENCIOSAMENTE a 5 caracteres, sin
--   lanzar error. El resultado es un ordenamiento incorrecto y dificil de
--   detectar (funciona bien en el nivel 1, falla a partir del nivel 2). El
--   CAST AS CHAR(500) en el miembro ancla fuerza el ancho correcto para
--   toda la recursion.
--
-- Validado (sin ejecutar contra datos reales, sin insertar filas de
--   prueba): se corrio con @flujoVersionId = 999999999 (inexistente) y
--   devolvio 0 filas sin error de sintaxis.
-- ============================================================================

WITH RECURSIVE arbol_nodo AS (
    SELECT n.id, n.flujo_version_id, n.nodo_padre_id, n.codigo,
           n.tipo_nodo_id, n.nombre, n.orden, n.ruta, n.nivel,
           CAST(LPAD(n.orden, 5, '0') AS CHAR(500)) AS ruta_orden
    FROM wf_nodo n
    WHERE n.flujo_version_id = :flujoVersionId
      AND n.nodo_padre_id IS NULL
      AND n.activo = 1
    UNION ALL
    SELECT h.id, h.flujo_version_id, h.nodo_padre_id, h.codigo,
           h.tipo_nodo_id, h.nombre, h.orden, h.ruta, h.nivel,
           CONCAT(a.ruta_orden, '.', LPAD(h.orden, 5, '0'))
    FROM wf_nodo h
    INNER JOIN arbol_nodo a ON h.nodo_padre_id = a.id
    WHERE h.flujo_version_id = :flujoVersionId
      AND h.activo = 1
)
SELECT * FROM arbol_nodo ORDER BY ruta_orden;
