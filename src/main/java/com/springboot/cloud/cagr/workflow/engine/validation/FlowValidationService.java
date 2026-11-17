package com.springboot.cloud.cagr.workflow.engine.validation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.InvalidPathException;
import com.jayway.jsonpath.JsonPath;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.catalog.ListadoItem;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.domain.WfNodoAccion;
import com.springboot.cloud.cagr.workflow.domain.WfTipoPaso;
import com.springboot.cloud.cagr.workflow.engine.action.StepActionRegistry;
import com.springboot.cloud.cagr.workflow.exception.CatalogCodeNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.FlowNotFoundException;
import com.springboot.cloud.cagr.workflow.repository.WfNodoAccionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfTipoPasoRepository;

/**
 * Validacion estructural exhaustiva de una {@code wf_flujo_version} antes
 * de publicarla. Reemplaza los {@code CHECK} que deliberadamente no se
 * pusieron en base de datos (ver CLAUDE.md, "Modelo de datos" y
 * "Validacion y publicacion"). Nunca se detiene en el primer hallazgo:
 * siempre corre las 26 reglas y devuelve el reporte completo.
 *
 * <p>Construye su propio recorrido del arbol en memoria (no reutiliza
 * {@code FlowDefinitionService.cargarArbol}, que usa la CTE recursiva de
 * MySQL pensada para arboles ya sanos): un ciclo real en
 * {@code nodo_padre_id} —posible, la FK no lo impide— haria abortar esa
 * CTE por el limite de recursion de MySQL en vez de reportarse como un
 * hallazgo controlado.</p>
 */
@Service
public class FlowValidationService {

    private final WfFlujoVersionRepository wfFlujoVersionRepository;
    private final WfNodoRepository wfNodoRepository;
    private final WfNodoAccionRepository wfNodoAccionRepository;
    private final CatalogService catalogService;
    private final StepActionRegistry stepActionRegistry;
    private final SchemaValidationService schemaValidationService;
    private final WfTipoPasoRepository wfTipoPasoRepository;
    private final ObjectMapper objectMapper;

    public FlowValidationService(
            WfFlujoVersionRepository wfFlujoVersionRepository,
            WfNodoRepository wfNodoRepository,
            WfNodoAccionRepository wfNodoAccionRepository,
            CatalogService catalogService,
            StepActionRegistry stepActionRegistry,
            SchemaValidationService schemaValidationService,
            WfTipoPasoRepository wfTipoPasoRepository,
            ObjectMapper objectMapper) {
        this.wfFlujoVersionRepository = wfFlujoVersionRepository;
        this.wfNodoRepository = wfNodoRepository;
        this.wfNodoAccionRepository = wfNodoAccionRepository;
        this.catalogService = catalogService;
        this.stepActionRegistry = stepActionRegistry;
        this.schemaValidationService = schemaValidationService;
        this.wfTipoPasoRepository = wfTipoPasoRepository;
        this.objectMapper = objectMapper;
    }

    public ValidationReport validarParaPublicacion(Long flujoVersionId) {
        List<ValidationIssue> issues = new ArrayList<>();

        WfFlujoVersion version = wfFlujoVersionRepository.findById(flujoVersionId)
                .orElseThrow(() -> new FlowNotFoundException("No existe wf_flujo_version con id " + flujoVersionId));
        WfFlujo flujo = version.getFlujo();
        String estadoVersion = catalogService.codigoPorId(version.getEstadoId());

        // Excluye nodos inactivos (activo=0) -- ver CLAUDE.md, "CRUD de nodos": un nodo
        // desactivado se trata como ausente del arbol logico, tambien para efectos de
        // validacion. Esto alcanza para que R10 (GRUPO sin hijos) cuente solo hijos ACTIVOS,
        // sin ningun cambio en la regla misma -- hijosPorPadreId se construye a partir de esta
        // misma lista ya filtrada.
        List<WfNodo> nodos = wfNodoRepository.findByFlujoVersionIdAndActivoTrueOrderByNivelAscOrdenAsc(flujoVersionId);
        if (nodos.isEmpty()) {
            issues.add(error("R1", "La version no tiene ningun nodo", null));
            return new ValidationReport(issues);
        }

        List<WfNodo> raices = nodos.stream().filter(n -> n.getNodoPadre() == null).toList();
        if (raices.size() != 1) {
            issues.add(error("R1", "Debe existir exactamente un nodo raiz (nodo_padre_id NULL); se encontraron "
                    + raices.size(), null));
        }

        validarPadresEnMismaVersion(nodos, issues);

        Map<Long, List<WfNodo>> hijosPorPadreId = new LinkedHashMap<>();
        for (WfNodo n : nodos) {
            if (n.getNodoPadre() != null) {
                hijosPorPadreId.computeIfAbsent(n.getNodoPadre().getId(), k -> new ArrayList<>()).add(n);
            }
        }
        hijosPorPadreId.values().forEach(lista -> lista.sort(Comparator.comparing(WfNodo::getOrden)));
        validarOrdenSinRepetir(hijosPorPadreId, issues);

        List<WfNodo> pasosOrdenados = new ArrayList<>();
        if (raices.size() == 1) {
            Set<Long> visitados = new HashSet<>();
            recorrer(raices.get(0), 0, null, hijosPorPadreId, visitados, issues, pasosOrdenados);
            for (WfNodo n : nodos) {
                if (!visitados.contains(n.getId())) {
                    issues.add(error("R3", "El nodo '" + n.getCodigo()
                            + "' no es alcanzable desde la raiz (ciclo o subarbol desconectado)", n.getCodigo()));
                }
            }
        }

        boolean hayHojaPaso = pasosOrdenados.stream()
                .anyMatch(n -> !hijosPorPadreId.containsKey(n.getId()) || hijosPorPadreId.get(n.getId()).isEmpty());
        if (!hayHojaPaso) {
            issues.add(error("R7", "No existe ninguna hoja de tipo PASO en el arbol", null));
        }

        for (WfNodo n : nodos) {
            validarNodo(n, flujo, estadoVersion, hijosPorPadreId, issues);
        }

        if (!pasosOrdenados.isEmpty()) {
            WfNodo ultimoPaso = pasosOrdenados.get(pasosOrdenados.size() - 1);
            if (ultimoPaso.getEstadoResultanteId() == null) {
                issues.add(error("R15", "La ultima hoja PASO del recorrido ('" + ultimoPaso.getCodigo()
                        + "') no tiene estado_resultante_id: la instancia nunca alcanzaria un estado final",
                        ultimoPaso.getCodigo()));
            }
        }

        List<Long> idsNodos = nodos.stream().map(WfNodo::getId).toList();
        List<WfNodoAccion> acciones = wfNodoAccionRepository.findByNodoIdIn(idsNodos);
        validarAcciones(nodos, acciones, issues);
        validarConsolidacionFinal(pasosOrdenados, acciones, issues);
        validarIndexadoClaves(nodos, acciones, issues);

        for (WfNodo n : nodos) {
            validarJsonPaths(n, issues);
        }
        validarColisionTargetPath(nodos, issues);

        return new ValidationReport(issues);
    }

    // ── Regla 2 ──────────────────────────────────────────────────────────

    private void validarPadresEnMismaVersion(List<WfNodo> nodos, List<ValidationIssue> issues) {
        Set<Long> idsEnEstaVersion = new HashSet<>();
        for (WfNodo n : nodos) {
            idsEnEstaVersion.add(n.getId());
        }
        for (WfNodo n : nodos) {
            if (n.getNodoPadre() != null && !idsEnEstaVersion.contains(n.getNodoPadre().getId())) {
                issues.add(error("R2", "El nodo '" + n.getCodigo()
                        + "' tiene nodo_padre_id fuera de esta wf_flujo_version", n.getCodigo()));
            }
        }
    }

    // ── Regla 6 ──────────────────────────────────────────────────────────

    private void validarOrdenSinRepetir(Map<Long, List<WfNodo>> hijosPorPadreId, List<ValidationIssue> issues) {
        for (Map.Entry<Long, List<WfNodo>> entry : hijosPorPadreId.entrySet()) {
            Set<Integer> ordenesVistos = new HashSet<>();
            for (WfNodo hijo : entry.getValue()) {
                if (!ordenesVistos.add(hijo.getOrden())) {
                    issues.add(error("R6", "El nodo '" + hijo.getCodigo()
                            + "' repite el orden " + hijo.getOrden() + " con un hermano", hijo.getCodigo()));
                }
            }
        }
    }

    // ── Reglas 3, 4, 5 (recorrido DFS) ───────────────────────────────────

    private void recorrer(
            WfNodo nodo, int nivelEsperado, String rutaEsperadaPadre,
            Map<Long, List<WfNodo>> hijosPorPadreId, Set<Long> visitados,
            List<ValidationIssue> issues, List<WfNodo> pasosOrdenados) {
        if (!visitados.add(nodo.getId())) {
            issues.add(error("R3", "Ciclo detectado: el nodo '" + nodo.getCodigo()
                    + "' ya habia sido visitado en este recorrido", nodo.getCodigo()));
            return;
        }

        if (nodo.getNivel() == null || nodo.getNivel() != nivelEsperado) {
            issues.add(error("R4", "El nivel de '" + nodo.getCodigo() + "' es " + nodo.getNivel()
                    + ", se esperaba " + nivelEsperado + " segun su profundidad real", nodo.getCodigo()));
        }

        String rutaEsperada = rutaEsperadaPadre == null
                ? "/"
                : (rutaEsperadaPadre.equals("/") ? "/" : rutaEsperadaPadre + "/") + nodo.getCodigo().toLowerCase();
        if (rutaEsperadaPadre != null && !rutaEsperada.equals(nodo.getRuta())) {
            issues.add(error("R5", "La ruta de '" + nodo.getCodigo() + "' es '" + nodo.getRuta()
                    + "', se esperaba '" + rutaEsperada + "' (concatenacion en minusculas del codigo de sus ancestros)",
                    nodo.getCodigo()));
        }

        String tipo = tipoDe(nodo, issues);
        boolean esHoja = !hijosPorPadreId.containsKey(nodo.getId()) || hijosPorPadreId.get(nodo.getId()).isEmpty();
        if (CatalogCodes.PASO.equals(tipo) && esHoja) {
            pasosOrdenados.add(nodo);
        }

        for (WfNodo hijo : hijosPorPadreId.getOrDefault(nodo.getId(), List.of())) {
            recorrer(hijo, nivelEsperado + 1, rutaEsperada, hijosPorPadreId, visitados, issues, pasosOrdenados);
        }
    }

    // ── Reglas 8-14 (por nodo) ────────────────────────────────────────────

    private void validarNodo(WfNodo n, WfFlujo flujo, String estadoVersion, Map<Long, List<WfNodo>> hijosPorPadreId, List<ValidationIssue> issues) {
        String tipo = tipoDe(n, issues);
        boolean tieneHijos = hijosPorPadreId.containsKey(n.getId()) && !hijosPorPadreId.get(n.getId()).isEmpty();

        if (CatalogCodes.PASO.equals(tipo)) {
            if (n.getRenderKey() == null || n.getRenderKey().isBlank()) {
                issues.add(error("R8", "El nodo PASO '" + n.getCodigo() + "' no tiene render_key", n.getCodigo()));
            } else {
                validarTipoPasoDelCatalogo(n, flujo, estadoVersion, issues);
            }
            if (tieneHijos) {
                issues.add(error("R11", "El nodo PASO '" + n.getCodigo() + "' tiene hijos; un PASO debe ser una hoja", n.getCodigo()));
            }
        } else if (CatalogCodes.GRUPO.equals(tipo)) {
            if (n.getRenderKey() != null) {
                issues.add(error("R9", "El nodo GRUPO '" + n.getCodigo() + "' tiene render_key poblado", n.getCodigo()));
            }
            if (!tieneHijos) {
                issues.add(error("R10", "El nodo GRUPO '" + n.getCodigo() + "' no tiene ningun hijo", n.getCodigo()));
            }
        } else if (CatalogCodes.SUBFLUJO.equals(tipo)) {
            if (n.getSubflujoVersion() == null) {
                issues.add(error("R12", "El nodo SUBFLUJO '" + n.getCodigo() + "' no tiene subflujo_version_id", n.getCodigo()));
            } else {
                String estadoSubflujo = catalogService.codigoPorId(n.getSubflujoVersion().getEstadoId());
                if (!CatalogCodes.PUBLICADA.equals(estadoSubflujo)) {
                    issues.add(error("R12", "El nodo SUBFLUJO '" + n.getCodigo()
                            + "' referencia una wf_flujo_version que no esta PUBLICADA (estado actual: "
                            + estadoSubflujo + ")", n.getCodigo()));
                }
            }
        }

        validarJsonValido(n.getConfigJson(), "config_json", n.getCodigo(), issues);
        validarJsonValido(n.getSchemaEntrada(), "schema_entrada", n.getCodigo(), issues);
        validarJsonValido(n.getSchemaSalida(), "schema_salida", n.getCodigo(), issues);
        if (n.getSchemaEntrada() != null && !schemaValidationService.esSchemaCompilable(n.getSchemaEntrada())) {
            issues.add(error("R13", "schema_entrada de '" + n.getCodigo() + "' no es un JSON Schema compilable", n.getCodigo()));
        }
        if (n.getSchemaSalida() != null && !schemaValidationService.esSchemaCompilable(n.getSchemaSalida())) {
            issues.add(error("R13", "schema_salida de '" + n.getCodigo() + "' no es un JSON Schema compilable", n.getCodigo()));
        }

        if (n.getEstadoEntradaId() != null) {
            validarEstadoDelCatalogoDeclarado(n.getEstadoEntradaId(), flujo, "estado_entrada_id", n.getCodigo(), issues);
        }
        if (n.getEstadoResultanteId() != null) {
            validarEstadoDelCatalogoDeclarado(n.getEstadoResultanteId(), flujo, "estado_resultante_id", n.getCodigo(), issues);
        }
    }

    /**
     * Reglas 22, 23, 24 y 27 — el catálogo {@code wf_tipo_paso} deja de ser decorativo y pasa a
     * ser autoridad verificada al publicar (ver CLAUDE.md, "Módulo de metadatos", "schema_salida
     * movido al catálogo de tipos" y "estados movidos al catálogo de tipos"). Resuelve UNA sola
     * vez contra {@link WfTipoPasoRepository} para derivar las cuatro: si el {@code render_key}
     * no resuelve, ninguna de las otras tres tiene contra qué comparar y se omiten (R22 ya
     * reportó el problema real).
     */
    private void validarTipoPasoDelCatalogo(WfNodo n, WfFlujo flujo, String estadoVersion, List<ValidationIssue> issues) {
        Optional<WfTipoPaso> tipoPasoOpt = wfTipoPasoRepository.findByRenderKey(n.getRenderKey());
        if (tipoPasoOpt.isEmpty()) {
            issues.add(error("R22", "El nodo PASO '" + n.getCodigo() + "' usa render_key '" + n.getRenderKey()
                    + "', que no existe en el catalogo wf_tipo_paso", n.getCodigo()));
            return;
        }

        WfTipoPaso tipoPaso = tipoPasoOpt.get();
        String estadoTipoPaso = catalogService.codigoPorId(tipoPaso.getEstadoId());
        if (!CatalogCodes.DISPONIBLE.equals(estadoTipoPaso)) {
            issues.add(error("R22", "El nodo PASO '" + n.getCodigo() + "' usa render_key '" + n.getRenderKey()
                    + "', que existe en el catalogo pero esta en estado " + estadoTipoPaso + ", no DISPONIBLE",
                    n.getCodigo()));
        }

        boolean nodoAsincrono = Boolean.TRUE.equals(n.getAsincrono());
        boolean tipoAsincrono = Boolean.TRUE.equals(tipoPaso.getAsincrono());
        if (nodoAsincrono != tipoAsincrono) {
            issues.add(error("R23", "El nodo PASO '" + n.getCodigo() + "' tiene asincrono=" + nodoAsincrono
                    + " pero su tipo (render_key '" + n.getRenderKey() + "') declara asincrono=" + tipoAsincrono
                    + " en wf_tipo_paso — deben coincidir", n.getCodigo()));
        }

        validarSchemaSalidaDelCatalogo(n, tipoPaso, estadoVersion, issues);
        validarEstadosDelCatalogo(n, tipoPaso, flujo, estadoVersion, issues);
    }

    /**
     * Regla 27 — hermana de R24, mismo mecanismo pero para {@code estado_entrada_id}/{@code
     * estado_resultante_id} en vez de {@code schema_salida}: el TIPO declara el estado por
     * CODIGO ({@code estado_entrada_codigo}/{@code estado_resultante_codigo}), el NODO lo tiene
     * congelado por ID ({@code wf_nodo.estado_entrada_id}/{@code estado_resultante_id}, resuelto
     * al crear el nodo — ver {@code NodoAdminService.aplicarTipoPaso}). Esta regla es la RED, no
     * la primera linea: la resolucion al crear ya rechaza un codigo que no existe en el catalogo
     * del flujo; esta regla cubre lo que esa primera linea no puede ver -- un catalogo que
     * cambio DESPUES de crear el nodo, o un nodo insertado por SQL sin pasar por el CRUD.
     *
     * <p><b>Misma severidad condicional que R24</b>: {@code ERROR} en {@code BORRADOR} (bloquea
     * publicar, hay alguien editando, el desajuste es accionable), {@code WARNING} en {@code
     * PUBLICADA}/{@code RETIRADA} (el nodo congelo su estado a proposito; que el catalogo haya
     * evolucionado despues no es un defecto de esa version).</p>
     */
    private void validarEstadosDelCatalogo(WfNodo n, WfTipoPaso tipoPaso, WfFlujo flujo, String estadoVersion, List<ValidationIssue> issues) {
        validarEstadoDelTipo(n, tipoPaso, flujo, estadoVersion, n.getEstadoEntradaId(),
                tipoPaso.getEstadoEntradaCodigo(), "estado de entrada", issues);
        validarEstadoDelTipo(n, tipoPaso, flujo, estadoVersion, n.getEstadoResultanteId(),
                tipoPaso.getEstadoResultanteCodigo(), "estado resultante", issues);
    }

    /**
     * Distingue DOS fallos distintos, con acciones correctivas distintas -- nunca los reporta con
     * el mismo mensaje:
     * <ul>
     *   <li><b>El nodo y el tipo no coinciden</b> (el tipo declara/no declara un codigo distinto
     *       de lo que el nodo tiene congelado, o el codigo SI resuelve pero a un id distinto): se
     *       corrige recreando el nodo, para que vuelva a tomar el valor correcto del tipo.</li>
     *   <li><b>El codigo que el tipo pide ya no existe en el catalogo del flujo</b>: no es un
     *       desajuste del nodo -- es que el catalogo (en {@code ms-lista}) perdio un codigo que
     *       el tipo necesita. Se corrige agregando ese codigo al catalogo, nunca tocando el
     *       nodo.</li>
     * </ul>
     */
    private void validarEstadoDelTipo(WfNodo n, WfTipoPaso tipoPaso, WfFlujo flujo, String estadoVersion,
            Long estadoIdNodo, String estadoCodigoTipo, String etiqueta, List<ValidationIssue> issues) {
        boolean esBorrador = CatalogCodes.BORRADOR.equals(estadoVersion);

        if (estadoCodigoTipo == null) {
            if (estadoIdNodo != null) {
                String mensaje = "El nodo PASO '" + n.getCodigo() + "' tiene un " + etiqueta + " configurado, "
                        + "pero su tipo (render_key '" + n.getRenderKey() + "') no declara ninguno en el catalogo. "
                        + "Recree el nodo para que quede sin " + etiqueta + ", igual que su tipo.";
                issues.add(esBorrador ? error("R27", mensaje, n.getCodigo()) : warning("R27", mensaje, n.getCodigo()));
            }
            return;
        }

        String raizCodigo = catalogService.codigoPorId(flujo.getCatalogoEstadosRootId());
        Long estadoIdSegunTipo;
        try {
            estadoIdSegunTipo = catalogService.idPorCodigo(raizCodigo, estadoCodigoTipo);
        } catch (CatalogCodeNotFoundException e) {
            String mensaje = "El tipo de pantalla '" + tipoPaso.getNombreHumano() + "' (render_key '"
                    + n.getRenderKey() + "') requiere el " + etiqueta + " '" + estadoCodigoTipo + "' en el "
                    + "catalogo '" + raizCodigo + "' de este proceso, pero ese codigo ya no existe ahi. Esto NO "
                    + "es un desajuste del nodo '" + n.getCodigo() + "': el catalogo perdio un codigo que el tipo "
                    + "necesita. Agregue el codigo '" + estadoCodigoTipo + "' al catalogo, o este tipo de "
                    + "pantalla no se puede usar en este proceso.";
            issues.add(esBorrador ? error("R27", mensaje, n.getCodigo()) : warning("R27", mensaje, n.getCodigo()));
            return;
        }

        if (!estadoIdSegunTipo.equals(estadoIdNodo)) {
            String mensaje = esBorrador
                    ? "El nodo PASO '" + n.getCodigo() + "' (render_key '" + n.getRenderKey() + "') tiene un "
                            + etiqueta + " distinto al que declara su tipo en el catalogo. Recree el nodo para "
                            + "que tome el valor correcto."
                    : "El tipo '" + n.getRenderKey() + "' cambio su " + etiqueta + " en el catalogo despues de "
                            + "que esta version se publico; las instancias en curso del nodo '" + n.getCodigo()
                            + "' siguen usando el valor congelado, sin verse afectadas. Si quiere absorber el "
                            + "cambio, cree una version nueva.";
            issues.add(esBorrador ? error("R27", mensaje, n.getCodigo()) : warning("R27", mensaje, n.getCodigo()));
        }
    }

    /**
     * Regla 24 — {@code wf_nodo.schema_salida} debe coincidir con {@code wf_tipo_paso.schema_salida_json}
     * del tipo (el contrato técnico lo define el TIPO, no el nodo — ver CLAUDE.md). Sin efecto si
     * el tipo declara {@code schemaConfigurable} (hoy solo {@code dynamic_form}): ahí el schema es
     * cosa del nodo, no hay nada que comparar contra el catálogo.
     *
     * <p>Compara árboles JSON parseados ({@link JsonNode#equals(Object)}, estructural — no
     * depende del orden de claves), nunca el texto crudo.</p>
     *
     * <p><b>Severidad condicional al estado de la versión</b> (decisión explícita del usuario):
     * {@code BORRADOR} → {@code ERROR} (bloquea publicar: hay alguien todavía editando, el
     * desajuste es accionable). {@code PUBLICADA}/{@code RETIRADA} → {@code WARNING} (el nodo
     * congeló su schema a propósito; que el catálogo haya evolucionado después no es un defecto
     * de esa versión, así que nunca debe leerse como un `ERROR` que sugiera algo roto). La regla
     * SIEMPRE se evalúa — nunca se salta según el estado — así la comparación real corre incluso
     * sobre versiones publicadas, en vez de un resultado vacío por regla salteada.</p>
     */
    private void validarSchemaSalidaDelCatalogo(WfNodo n, WfTipoPaso tipoPaso, String estadoVersion, List<ValidationIssue> issues) {
        if (Boolean.TRUE.equals(tipoPaso.getSchemaConfigurable())) {
            return;
        }

        boolean esBorrador = CatalogCodes.BORRADOR.equals(estadoVersion);

        if (tipoPaso.getSchemaSalidaJson() == null) {
            String mensaje = "El tipo '" + n.getRenderKey() + "' (usado por el nodo PASO '" + n.getCodigo()
                    + "') está DISPONIBLE pero no tiene schema_salida_json definido en wf_tipo_paso — no hay "
                    + "contra qué comparar el schema_salida congelado de este nodo.";
            issues.add(esBorrador ? error("R24", mensaje, n.getCodigo()) : warning("R24", mensaje, n.getCodigo()));
            return;
        }

        JsonNode schemaTipo = parsearJsonSilencioso(tipoPaso.getSchemaSalidaJson());
        JsonNode schemaNodo = parsearJsonSilencioso(n.getSchemaSalida());
        if (schemaTipo == null || schemaNodo == null) {
            return; // JSON invalido en alguno de los dos — ya reportado por R13
        }

        if (!schemaTipo.equals(schemaNodo)) {
            String mensaje = esBorrador
                    ? "El nodo PASO '" + n.getCodigo() + "' (render_key '" + n.getRenderKey()
                            + "') tiene un schema_salida distinto al de su tipo en el catálogo. Actualícelo antes "
                            + "de publicar. Schema vigente en el catálogo: " + tipoPaso.getSchemaSalidaJson()
                            + ". Schema del nodo: " + n.getSchemaSalida() + "."
                    : "El tipo '" + n.getRenderKey() + "' cambió su schema en el catálogo después de que esta "
                            + "versión se publicó; las instancias en curso del nodo '" + n.getCodigo()
                            + "' siguen usando el schema congelado de la versión, sin verse afectadas. Si quiere "
                            + "absorber el cambio, cree una versión nueva. Schema vigente en el catálogo: "
                            + tipoPaso.getSchemaSalidaJson() + ". Schema congelado en esta versión: "
                            + n.getSchemaSalida() + ".";
            issues.add(esBorrador ? error("R24", mensaje, n.getCodigo()) : warning("R24", mensaje, n.getCodigo()));
        }
    }

    private JsonNode parsearJsonSilencioso(String json) {
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /** Regla 14: sustituye al CHECK de base de datos que deliberadamente no se puso. */
    private void validarEstadoDelCatalogoDeclarado(Long estadoId, WfFlujo flujo, String campo, String contexto, List<ValidationIssue> issues) {
        try {
            ListadoItem item = catalogService.itemPorId(estadoId);
            if (item.idRoot() == null || !item.idRoot().equals(flujo.getCatalogoEstadosRootId())) {
                issues.add(error("R14", campo + " (id=" + estadoId
                        + ") no pertenece al catalogo declarado en wf_flujo.catalogo_estados_root_id", contexto));
            }
        } catch (CatalogCodeNotFoundException e) {
            issues.add(error("R14", campo + " (id=" + estadoId + ") no existe en listados", contexto));
        }
    }

    private String tipoDe(WfNodo nodo, List<ValidationIssue> issues) {
        try {
            return catalogService.codigoPorId(nodo.getTipoNodoId());
        } catch (CatalogCodeNotFoundException e) {
            issues.add(error("R14", "tipo_nodo_id de '" + nodo.getCodigo() + "' no existe en listados", nodo.getCodigo()));
            return "";
        }
    }

    // ── Reglas 16-19 (acciones) ───────────────────────────────────────────

    private void validarAcciones(List<WfNodo> nodos, List<WfNodoAccion> acciones, List<ValidationIssue> issues) {
        Map<Long, List<WfNodoAccion>> accionesPorNodoId = new HashMap<>();
        for (WfNodoAccion a : acciones) {
            accionesPorNodoId.computeIfAbsent(a.getNodo().getId(), k -> new ArrayList<>()).add(a);
            if (Boolean.TRUE.equals(a.getActivo()) && !stepActionRegistry.existe(a.getHandlerKey())) {
                issues.add(error("R16", "El handler_key '" + a.getHandlerKey()
                        + "' de una accion activa no existe en StepActionRegistry", a.getNodo().getCodigo()));
            }
            validarJsonValido(a.getConfigJson(), "config_json de wf_nodo_accion", a.getNodo().getCodigo(), issues, "R17");
        }

        Long alEventoExternoId = catalogService.idPorCodigo(CatalogCodes.MOMENTOS_ACCION, CatalogCodes.AL_EVENTO_EXTERNO);
        for (WfNodo n : nodos) {
            List<WfNodoAccion> accionesNodo = accionesPorNodoId.getOrDefault(n.getId(), List.of());
            boolean tieneAlEventoExternoActiva = accionesNodo.stream()
                    .anyMatch(a -> alEventoExternoId.equals(a.getMomentoId()) && Boolean.TRUE.equals(a.getActivo()));
            boolean tieneAlEventoExternoCualquiera = accionesNodo.stream()
                    .anyMatch(a -> alEventoExternoId.equals(a.getMomentoId()));

            if (Boolean.TRUE.equals(n.getAsincrono()) && !tieneAlEventoExternoActiva) {
                issues.add(error("R18", "El nodo '" + n.getCodigo()
                        + "' es asincrono pero no tiene ninguna accion activa en AL_EVENTO_EXTERNO: nunca se desbloquearia",
                        n.getCodigo()));
            }
            if (!Boolean.TRUE.equals(n.getAsincrono()) && tieneAlEventoExternoCualquiera) {
                issues.add(error("R19", "El nodo '" + n.getCodigo()
                        + "' no es asincrono pero tiene alguna accion configurada en AL_EVENTO_EXTERNO", n.getCodigo()));
            }
        }
    }

    // ── Regla 25 (ERROR) — CAPA 3 del CRUD de acciones ────────────────────

    /**
     * El ultimo {@code PASO} alcanzable del recorrido debe tener una accion {@code
     * PROCESS_CONSOLIDATE} activa en {@code AL_COMPLETAR}. Reusa {@code pasosOrdenados}, la
     * MISMA lista que ya arma el recorrido DFS de {@link #validarParaPublicacion} (no se
     * recalcula, no pasa por {@code FlowDefinitionService}) — la misma fuente que ya usa R15
     * para "la ultima hoja PASO del recorrido". {@code ProcessConsolidateHandler} no tiene
     * ninguna nocion de "soy el ultimo paso" en su propio codigo — es responsabilidad de esta
     * regla, no del handler (ver CLAUDE.md, "CRUD de acciones").
     *
     * <p><b>Severidad ERROR</b>: un flujo que completa sin consolidar deja los datos capturados
     * sin llegar a destino — el usuario final ve exito y el dato se pierde, sin ningun sintoma
     * observable. Es la peor falla posible en este sistema.</p>
     *
     * <p><b>Depende de que el recorrido sea lineal — pendiente explicito</b>: valido hoy porque
     * {@code wf_transicion} esta deliberadamente vacia (el recorrido es el orden del arbol en
     * profundidad, ver su propio Javadoc). El dia que existan bifurcaciones condicionales,
     * "el ultimo paso" puede dejar de ser unico y esta regla necesita repensarse.</p>
     */
    private void validarConsolidacionFinal(List<WfNodo> pasosOrdenados, List<WfNodoAccion> acciones, List<ValidationIssue> issues) {
        if (pasosOrdenados.isEmpty()) {
            return; // ya reportado por R7 (sin ninguna hoja PASO)
        }
        WfNodo ultimoPaso = pasosOrdenados.get(pasosOrdenados.size() - 1);
        Long alCompletarId = catalogService.idPorCodigo(CatalogCodes.MOMENTOS_ACCION, CatalogCodes.AL_COMPLETAR);
        boolean tieneConsolidacion = acciones.stream()
                .anyMatch(a -> a.getNodo().getId().equals(ultimoPaso.getId())
                        && "PROCESS_CONSOLIDATE".equals(a.getHandlerKey())
                        && alCompletarId.equals(a.getMomentoId())
                        && Boolean.TRUE.equals(a.getActivo()));
        if (!tieneConsolidacion) {
            issues.add(error("R25", "El ultimo paso del flujo ('" + ultimoPaso.getCodigo() + "') no tiene "
                    + "configurada la accion de consolidacion final. Sin ella, el proceso se completa pero los "
                    + "datos capturados no se guardan. Agregue la accion PROCESS_CONSOLIDATE a este paso, "
                    + "disparada al completarlo.", ultimoPaso.getCodigo()));
        }
    }

    // ── Regla 26 (ERROR) — CAPA 3 del CRUD de acciones ────────────────────

    /**
     * Todo nodo que declare {@code claves_identidad} en su {@code config_json} debe tener una
     * accion {@code IDENTITY_KEYS_INDEX} activa en {@code AL_COMPLETAR}. Reusa el mismo parseo
     * de {@code claves_identidad} que ya hace {@link #validarJsonPaths} (R20).
     *
     * <p><b>Severidad ERROR — mismo criterio que ya justifica otras reglas ERROR de este
     * archivo, no una excepcion</b>: a diferencia de R25 el flujo en si sigue funcionando (no
     * hay perdida de datos capturados), pero la ausencia es silenciosa por construccion — nadie
     * la nota mirando el comportamiento observable del flujo (el usuario completa el onboarding
     * sin errores, siempre). La deteccion de reinicio y el rate limiting por identidad dejan de
     * operar sin ningun sintoma hasta que ocurre el incidente que debian prevenir.</p>
     */
    private void validarIndexadoClaves(List<WfNodo> nodos, List<WfNodoAccion> acciones, List<ValidationIssue> issues) {
        Long alCompletarId = catalogService.idPorCodigo(CatalogCodes.MOMENTOS_ACCION, CatalogCodes.AL_COMPLETAR);
        for (WfNodo n : nodos) {
            if (!declaraClavesIdentidad(n.getConfigJson())) {
                continue;
            }
            boolean tieneIndexado = acciones.stream()
                    .anyMatch(a -> a.getNodo().getId().equals(n.getId())
                            && "IDENTITY_KEYS_INDEX".equals(a.getHandlerKey())
                            && alCompletarId.equals(a.getMomentoId())
                            && Boolean.TRUE.equals(a.getActivo()));
            if (!tieneIndexado) {
                issues.add(error("R26", "El paso '" + n.getCodigo() + "' captura claves de identidad "
                        + "(correo/telefono) pero no tiene configurada la accion de indexado. Sin ella, el "
                        + "sistema no puede detectar si un usuario ya inicio este proceso antes, y los limites de "
                        + "intentos por identidad no se aplican. Agregue la accion IDENTITY_KEYS_INDEX a este "
                        + "paso, disparada al completarlo.", n.getCodigo()));
            }
        }
    }

    private boolean declaraClavesIdentidad(String configJson) {
        if (configJson == null) {
            return false;
        }
        try {
            JsonNode config = objectMapper.readTree(configJson);
            JsonNode clavesIdentidad = config.get("claves_identidad");
            return clavesIdentidad != null && clavesIdentidad.isArray() && !clavesIdentidad.isEmpty();
        } catch (JsonProcessingException e) {
            return false; // ya reportado por R13
        }
    }

    // ── Regla 20 (WARNING) ────────────────────────────────────────────────

    private void validarJsonPaths(WfNodo n, List<ValidationIssue> issues) {
        if (n.getConfigJson() == null) {
            return;
        }
        JsonNode config;
        try {
            config = objectMapper.readTree(n.getConfigJson());
        } catch (JsonProcessingException e) {
            return; // ya reportado por R13
        }

        JsonNode mapeoEntrada = config.get("mapeo_entrada");
        if (mapeoEntrada != null && mapeoEntrada.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> campos = mapeoEntrada.fields();
            while (campos.hasNext()) {
                Map.Entry<String, JsonNode> campo = campos.next();
                validarJsonPathExpr(campo.getValue().asText(), "mapeo_entrada." + campo.getKey(), n.getCodigo(), issues);
            }
        }

        JsonNode clavesIdentidad = config.get("claves_identidad");
        if (clavesIdentidad != null && clavesIdentidad.isArray()) {
            for (JsonNode clave : clavesIdentidad) {
                String ruta = clave.path("path").asText(null);
                if (ruta != null) {
                    validarJsonPathExpr(ruta, "claves_identidad", n.getCodigo(), issues);
                }
            }
        }
    }

    private void validarJsonPathExpr(String expresion, String campo, String contexto, List<ValidationIssue> issues) {
        try {
            JsonPath.compile(expresion);
        } catch (InvalidPathException e) {
            issues.add(warning("R20", campo + ": la ruta JsonPath '" + expresion + "' no es sintacticamente valida", contexto));
        }
    }

    // ── Regla 21 (WARNING) ────────────────────────────────────────────────

    private void validarColisionTargetPath(List<WfNodo> nodos, List<ValidationIssue> issues) {
        Map<String, List<String>> codigosPorTargetPath = new HashMap<>();
        for (WfNodo n : nodos) {
            String targetPath = extraerTargetPath(n.getConfigJson());
            if (targetPath != null) {
                codigosPorTargetPath.computeIfAbsent(targetPath, k -> new ArrayList<>()).add(n.getCodigo());
            }
        }
        codigosPorTargetPath.forEach((targetPath, codigos) -> {
            if (codigos.size() > 1) {
                issues.add(warning("R21", "target_path '" + targetPath + "' se repite en los nodos "
                        + String.join(", ", codigos) + ": el ultimo en completarse sobrescribe a los demas "
                        + "en el contexto fusionado", String.join(",", codigos)));
            }
        });
    }

    private String extraerTargetPath(String configJson) {
        if (configJson == null) {
            return null;
        }
        try {
            JsonNode config = objectMapper.readTree(configJson);
            JsonNode targetPath = config.get("target_path");
            return targetPath != null && targetPath.isTextual() ? targetPath.asText() : null;
        } catch (JsonProcessingException e) {
            return null; // ya reportado por R13
        }
    }

    // ── Helpers comunes ────────────────────────────────────────────────────

    private void validarJsonValido(String texto, String campo, String contexto, List<ValidationIssue> issues) {
        validarJsonValido(texto, campo, contexto, issues, "R13");
    }

    private void validarJsonValido(String texto, String campo, String contexto, List<ValidationIssue> issues, String regla) {
        if (texto == null) {
            return;
        }
        try {
            objectMapper.readTree(texto);
        } catch (JsonProcessingException e) {
            issues.add(error(regla, campo + " no es JSON sintacticamente valido: " + e.getOriginalMessage(), contexto));
        }
    }

    private ValidationIssue error(String regla, String mensaje, String contexto) {
        return new ValidationIssue(ValidationSeverity.ERROR, regla, mensaje, contexto);
    }

    private ValidationIssue warning(String regla, String mensaje, String contexto) {
        return new ValidationIssue(ValidationSeverity.WARNING, regla, mensaje, contexto);
    }
}
