package com.springboot.cloud.cagr.workflow.engine;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.domain.PrNodoInstancia;
import com.springboot.cloud.cagr.workflow.domain.WfFlujo;
import com.springboot.cloud.cagr.workflow.domain.WfFlujoVersion;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.domain.WfNodoAccion;
import com.springboot.cloud.cagr.workflow.engine.action.ActionContext;
import com.springboot.cloud.cagr.workflow.engine.action.ActionResult;
import com.springboot.cloud.cagr.workflow.engine.action.StepActionRegistry;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.EstructuraFlujo;
import com.springboot.cloud.cagr.workflow.engine.model.EtapaFlujo;
import com.springboot.cloud.cagr.workflow.engine.model.FlowTree;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.engine.model.LoteProcesadoResultado;
import com.springboot.cloud.cagr.workflow.engine.model.PasoResultado;
import com.springboot.cloud.cagr.workflow.engine.model.PasoVista;
import com.springboot.cloud.cagr.workflow.engine.model.ReintentoResultado;
import com.springboot.cloud.cagr.workflow.engine.validation.SchemaValidationService;
import com.springboot.cloud.cagr.workflow.engine.validation.ValidationOutcome;
import com.springboot.cloud.cagr.workflow.exception.InstanceExpiredException;
import com.springboot.cloud.cagr.workflow.exception.InstanceNotFoundException;
import com.springboot.cloud.cagr.workflow.exception.InvalidStepException;
import com.springboot.cloud.cagr.workflow.exception.MaxIntentosExcedidoException;
import com.springboot.cloud.cagr.workflow.exception.StepAwaitingExternalEventException;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrNodoInstanciaRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoAccionRepository;

import jakarta.persistence.EntityManager;

/**
 * Motor generico de ejecucion de workflows: crea instancias, entrega el
 * paso actual, recibe su salida, avanza, y detecta finalizacion. No
 * conoce nada del dominio de ningun proceso concreto (ej. onboarding) —
 * toda esa semantica vive en la configuracion de {@code wf_*} y en los
 * {@link com.springboot.cloud.cagr.workflow.engine.action.StepActionHandler}
 * descubiertos vía {@link StepActionRegistry}.
 *
 * <p><b>Sin idempotencia propia, a proposito</b>: la idempotencia (por
 * {@code Idempotency-Key}) es una preocupacion de la capa de API, no del
 * motor — ver {@link IdempotencyService}. Quien exponga {@code enviarPaso}
 * por HTTP es responsable de envolver la llamada con
 * {@code IdempotencyService.ejecutar(...)} si quiere ese comportamiento.</p>
 */
@Service
@Transactional
public class WorkflowEngine {

    private static final Logger log = LoggerFactory.getLogger(WorkflowEngine.class);

    private final PrInstanciaRepository prInstanciaRepository;
    private final PrNodoInstanciaRepository prNodoInstanciaRepository;
    private final WfNodoAccionRepository wfNodoAccionRepository;
    private final FlowDefinitionService flowDefinitionService;
    private final CatalogService catalogService;
    private final StepActionRegistry stepActionRegistry;
    private final SchemaValidationService schemaValidationService;
    private final ObjectMapper objectMapper;
    private final WorkflowInstanceProperties workflowInstanceProperties;
    private final WorkflowStepProperties workflowStepProperties;
    private final TerminalStateResolver terminalStateResolver;
    private final EntityManager entityManager;

    public WorkflowEngine(
            PrInstanciaRepository prInstanciaRepository,
            PrNodoInstanciaRepository prNodoInstanciaRepository,
            WfNodoAccionRepository wfNodoAccionRepository,
            FlowDefinitionService flowDefinitionService,
            CatalogService catalogService,
            StepActionRegistry stepActionRegistry,
            SchemaValidationService schemaValidationService,
            ObjectMapper objectMapper,
            WorkflowInstanceProperties workflowInstanceProperties,
            WorkflowStepProperties workflowStepProperties,
            TerminalStateResolver terminalStateResolver,
            EntityManager entityManager) {
        this.prInstanciaRepository = prInstanciaRepository;
        this.prNodoInstanciaRepository = prNodoInstanciaRepository;
        this.wfNodoAccionRepository = wfNodoAccionRepository;
        this.flowDefinitionService = flowDefinitionService;
        this.catalogService = catalogService;
        this.stepActionRegistry = stepActionRegistry;
        this.schemaValidationService = schemaValidationService;
        this.objectMapper = objectMapper;
        this.workflowInstanceProperties = workflowInstanceProperties;
        this.workflowStepProperties = workflowStepProperties;
        this.terminalStateResolver = terminalStateResolver;
        this.entityManager = entityManager;
    }

    // ── API publica ──────────────────────────────────────────────────────

    public InstanciaVista crearInstancia(String codigoFlujo, DatosOrigen origen) {
        WfFlujoVersion version = flowDefinitionService.versionPublicada(codigoFlujo);
        WfFlujo flujo = version.getFlujo();

        String catalogoRaizCodigo = catalogService.codigoPorId(flujo.getCatalogoEstadosRootId());
        Long estadoInicialId = catalogService.idPorCodigo(catalogoRaizCodigo, CatalogCodes.INICIAL);

        FlowTree tree = flowDefinitionService.cargarArbol(version.getId());
        if (tree.pasos().isEmpty()) {
            throw new InvalidStepException("El flujo '" + codigoFlujo + "' no tiene nodos PASO ejecutables");
        }
        WfNodo primerPaso = tree.pasos().get(0);

        PrInstancia instancia = new PrInstancia();
        instancia.setId(UUID.randomUUID().toString());
        instancia.setFlujoVersion(version);
        instancia.setEstadoId(estadoInicialId);
        instancia.setNodoActual(primerPaso);
        if (origen != null) {
            instancia.setReferenciaExterna(origen.referenciaExterna());
            instancia.setDeviceId(origen.deviceId());
            instancia.setIp(origen.ip());
            instancia.setUserAgent(origen.userAgent());
        }
        instancia.setExpiraEn(LocalDateTime.now().plusHours(workflowInstanceProperties.getTtlHours()));
        prInstanciaRepository.saveAndFlush(instancia);
        // creado_en/actualizado_en son insertable=false: MySQL los puso al
        // insertar, pero el objeto Java no los conoce hasta recargarlo.
        entityManager.refresh(instancia);

        log.info(
                "Instancia '{}' creada para flujo '{}' v{}, paso inicial '{}'",
                instancia.getId(), codigoFlujo, version.getVersion(), primerPaso.getCodigo());

        PrNodoInstancia nodoInstancia = crearNodoInstanciaPendiente(instancia, primerPaso, (short) 1);
        ResultadoAcciones resultado = ejecutarAcciones(primerPaso, nodoInstancia, CatalogCodes.AL_ENTRAR, null, instancia.getId());
        aplicarFalloSiCorresponde(nodoInstancia, resultado);

        PasoVista pasoVista = construirPasoVista(instancia, nodoInstancia);

        return new InstanciaVista(
                instancia.getId(),
                codigoFlujo,
                version.getId(),
                catalogService.codigoPorId(instancia.getEstadoId()),
                instancia.getCreadoEn(),
                instancia.getExpiraEn(),
                pasoVista);
    }

    public PasoVista obtenerPasoActual(String instanciaId) {
        PrInstancia instancia = cargarInstanciaVigente(instanciaId);
        PrNodoInstancia nodoInstancia = nodoInstanciaVigenteDelActual(instancia);
        return construirPasoVista(instancia, nodoInstancia);
    }

    /**
     * Reconstruye la vista completa de una instancia YA EXISTENTE (a
     * diferencia de {@code crearInstancia}, que la crea). Usado para
     * reanudar sesion (polling de respaldo cuando el WebSocket falla, ver
     * CLAUDE.md "Notificaciones en tiempo real") y para leer el
     * {@code estadoCodigo} vigente tras {@code enviarPaso}/{@code reintentarPaso}.
     *
     * <p>A diferencia de {@link #obtenerPasoActual}, no lanza si la
     * instancia ya esta COMPLETADA (sin nodo actual): es un estado
     * legitimo a consultar, no un error — {@code pasoActual} queda
     * {@code null} en ese caso.</p>
     */
    public InstanciaVista obtenerInstancia(String instanciaId) {
        PrInstancia instancia = cargarInstanciaVigente(instanciaId);
        PasoVista pasoVista = null;
        if (instancia.getNodoActual() != null) {
            PrNodoInstancia nodoInstancia = nodoInstanciaVigenteDelActual(instancia);
            pasoVista = construirPasoVista(instancia, nodoInstancia);
        }
        return new InstanciaVista(
                instancia.getId(),
                instancia.getFlujoVersion().getFlujo().getCodigo(),
                instancia.getFlujoVersion().getId(),
                catalogService.codigoPorId(instancia.getEstadoId()),
                instancia.getCreadoEn(),
                instancia.getExpiraEn(),
                pasoVista);
    }

    /**
     * Estructura completa de etapas (GRUPO de primer nivel bajo la raiz, cada uno con su
     * cantidad de {@code PASO}) de la version que ESTA instancia esta ejecutando — para que el
     * cliente construya un stepper dinamico sin hardcodear la cantidad de pasos por etapa.
     *
     * <p>Se resuelve desde {@code instancia.getFlujoVersion()}, NUNCA desde la version
     * PUBLICADA actual de {@code codigoFlujo}: una instancia iniciada en la v1 debe ver la
     * estructura de la v1 aunque exista una v2 publicada (ver CLAUDE.md,
     * "Versionado de flujos") — por eso este metodo esta scoped por {@code instanciaId}, no
     * por codigo de flujo.</p>
     *
     * <p>Mismo limite de UN solo nivel de agrupamiento que ya tiene {@code PasoVista.codigoGrupo}
     * (el GRUPO padre directo, sin recorrer mas arriba): se seleccionan los nodos GRUPO cuyo
     * padre es la raiz (la raiz misma tambien es de tipo GRUPO, pero no tiene padre — queda
     * excluida). Un flujo con GRUPO anidado dentro de GRUPO no esta soportado hoy, ni aqui ni
     * en {@code progreso} — no es una limitacion nueva de este metodo.</p>
     */
    public EstructuraFlujo obtenerEstructura(String instanciaId) {
        PrInstancia instancia = cargarInstanciaVigente(instanciaId);
        FlowTree tree = flowDefinitionService.cargarArbol(instancia.getFlujoVersion().getId());

        List<EtapaFlujo> etapas = tree.nodos().stream()
                .filter(n -> CatalogCodes.GRUPO.equals(catalogService.codigoPorId(n.getTipoNodoId())))
                .filter(n -> n.getNodoPadre() != null && n.getNodoPadre().getNodoPadre() == null)
                .map(grupo -> new EtapaFlujo(
                        grupo.getCodigo(),
                        grupo.getNombre(),
                        (int) tree.pasos().stream()
                                .filter(p -> p.getNodoPadre() != null && grupo.getId().equals(p.getNodoPadre().getId()))
                                .count()))
                .toList();

        return new EstructuraFlujo(
                instancia.getFlujoVersion().getFlujo().getCodigo(),
                instancia.getFlujoVersion().getVersion(),
                etapas);
    }

    /**
     * Redespacha {@code AL_ENTRAR} sobre el nodo actual — "reenviar
     * codigo"/"reenviar correo". SIN crear una fila nueva de
     * {@code pr_nodo_instancia} ni tocar su estado: a diferencia de
     * {@code enviarPaso}, un rechazo del handler (cooldown, maxReenvios)
     * NO marca el nodo {@code FALLIDO} — sigue {@code PENDIENTE}, el
     * usuario simplemente no pudo reenviar todavia.
     */
    public ReintentoResultado reintentarPaso(String instanciaId, String codigoNodo) {
        PrInstancia instancia = cargarInstanciaVigente(instanciaId);
        WfNodo nodoActual = instancia.getNodoActual();
        if (nodoActual == null || !nodoActual.getCodigo().equals(codigoNodo)) {
            String actualCodigo = nodoActual != null ? nodoActual.getCodigo() : "(ninguno, instancia completada)";
            throw new InvalidStepException(
                    "No se puede reintentar el paso '" + codigoNodo + "': el paso actual de la instancia '" + instanciaId
                            + "' es '" + actualCodigo + "'.");
        }

        PrNodoInstancia nodoInstancia = nodoInstanciaVigenteDelActual(instancia);
        ResultadoAcciones resultado = ejecutarAcciones(nodoActual, nodoInstancia, CatalogCodes.AL_ENTRAR, null, instanciaId);
        PasoVista pasoVista = construirPasoVista(instancia, nodoInstancia);

        if (resultado.fallo()) {
            log.warn(
                    "Reintento del paso '{}' de la instancia '{}' rechazado: {} - {}",
                    codigoNodo, instanciaId, resultado.errorCodigo(), resultado.errorMensaje());
            return ReintentoResultado.fallo(resultado.errorCodigo(), resultado.errorMensaje(), resultado.retryAfterSegundos(), pasoVista);
        }
        log.info("Paso '{}' de la instancia '{}' reintentado (AL_ENTRAR redespachado)", codigoNodo, instanciaId);
        return ReintentoResultado.exito(pasoVista);
    }

    public PasoResultado enviarPaso(String instanciaId, String codigoNodo, JsonNode salida) {
        PrInstancia instancia = cargarInstanciaVigente(instanciaId);
        WfNodo nodoActual = instancia.getNodoActual();
        if (nodoActual == null || !nodoActual.getCodigo().equals(codigoNodo)) {
            String actualCodigo = nodoActual != null ? nodoActual.getCodigo() : "(ninguno, instancia completada)";
            throw new InvalidStepException(
                    "No se puede enviar el paso '" + codigoNodo + "': el paso actual de la instancia '" + instanciaId
                            + "' es '" + actualCodigo + "'. No se permite saltar ni retroceder pasos por esta via.");
        }

        PrNodoInstancia nodoInstancia = nodoInstanciaVigenteDelActual(instancia);

        // Un nodo asincrono NUNCA acepta un enviarPaso, en NINGUN momento de su ciclo de vida:
        // AL_ENTRAR ya disparo la accion que desencadena el evento externo (p.ej. el correo de
        // validacion) en el instante en que la instancia llego a este nodo — desde ahi el paso ya
        // esta esperando, no hace falta (ni tiene sentido) un primer envio "legitimo". El cliente
        // solo consulta por GET o escucha el socket (ver config.ui.pollingSegundos del nodo). Va
        // ANTES de la validacion de schema y de tocar "intentos": un envio rechazado por estado no
        // es un intento del usuario (ver CLAUDE.md, "Pasos asincronos vs pasos con espera").
        if (Boolean.TRUE.equals(nodoActual.getAsincrono()) && estaEnEsperaDeEventoExterno(nodoInstancia)) {
            throw new StepAwaitingExternalEventException(
                    "El paso '" + codigoNodo + "' de la instancia '" + instanciaId + "' ya fue enviado y esta "
                            + "esperando su evento externo; no se puede reenviar.");
        }

        // Tope duro de intentos (defensa en profundidad, independiente del rate limit por
        // instancia): un contador que se desborda deja de ser un limite (ver CLAUDE.md, "Desborde
        // del contador de intentos"). Va ANTES de tocar "intentos" en cualquiera de los dos
        // caminos de abajo (schema invalido o valido) — un rechazo por tope no es un intento mas.
        int intentosActuales = nodoInstancia.getIntentos() != null ? nodoInstancia.getIntentos() : 0;
        if (intentosActuales >= workflowStepProperties.getMaxIntentos()) {
            throw new MaxIntentosExcedidoException(
                    "El paso '" + codigoNodo + "' de la instancia '" + instanciaId + "' alcanzo el limite de "
                            + workflowStepProperties.getMaxIntentos() + " intentos; no se puede reenviar.");
        }

        // La validacion de schema es la AUTORIDAD (la del cliente Flutter es solo UX). Va ANTES de
        // persistir nada mas que el contador de intentos: un payload invalido no debe consumir un
        // intento de handler ni ensuciar el historial con una salida_json que nunca fue valida.
        ValidationOutcome validacionSalida = schemaValidationService.validar(nodoActual.getSchemaSalida(), salida);
        if (!validacionSalida.valido()) {
            int intentosSchemaInvalido = intentosActuales + 1;
            nodoInstancia.setIntentos(intentosSchemaInvalido);
            prNodoInstanciaRepository.save(nodoInstancia);
            advertirSiSuperaUmbral(intentosSchemaInvalido, instanciaId, codigoNodo);
            log.warn(
                    "Paso '{}' de la instancia '{}' rechazado por schema_salida: {} error(es)",
                    codigoNodo, instanciaId, validacionSalida.errores().size());
            return PasoResultado.schemaInvalido(validacionSalida.errores());
        }

        nodoInstancia.setSalidaJson(writeJson(salida));
        int intentosSchemaValido = intentosActuales + 1;
        nodoInstancia.setIntentos(intentosSchemaValido);
        prNodoInstanciaRepository.save(nodoInstancia);
        advertirSiSuperaUmbral(intentosSchemaValido, instanciaId, codigoNodo);

        ResultadoAcciones resultadoEnviar =
                ejecutarAcciones(nodoActual, nodoInstancia, CatalogCodes.AL_ENVIAR, salida, instanciaId);
        if (resultadoEnviar.fallo()) {
            aplicarFalloSiCorresponde(nodoInstancia, resultadoEnviar);
            log.warn(
                    "Paso '{}' de la instancia '{}' quedo FALLIDO en AL_ENVIAR: {} - {}",
                    codigoNodo, instanciaId, resultadoEnviar.errorCodigo(), resultadoEnviar.errorMensaje());
            return PasoResultado.fallido(resultadoEnviar.errorCodigo(), resultadoEnviar.errorMensaje());
        }

        // Un nodo asincrono NUNCA llega aqui abajo: el guard de mas arriba
        // (estaEnEsperaDeEventoExterno) rechaza CUALQUIER enviarPaso sobre un nodo asincrono,
        // incluido el primero — ver CLAUDE.md, "Pasos asincronos vs pasos con espera". De aqui en
        // adelante, enviarPaso solo procesa nodos SINCRONOS: marca COMPLETADO y aplica
        // estado_resultante_id de inmediato, sin estado intermedio de espera.
        marcarNodoCompletado(nodoInstancia);
        if (nodoActual.getEstadoResultanteId() != null) {
            instancia.setEstadoId(nodoActual.getEstadoResultanteId());
            prInstanciaRepository.save(instancia);
        }

        ResultadoAcciones resultadoCompletar =
                ejecutarAcciones(nodoActual, nodoInstancia, CatalogCodes.AL_COMPLETAR, salida, instanciaId);
        if (resultadoCompletar.fallo()) {
            aplicarFalloSiCorresponde(nodoInstancia, resultadoCompletar);
            log.warn(
                    "Paso '{}' de la instancia '{}' quedo FALLIDO en AL_COMPLETAR: {} - {}",
                    codigoNodo, instanciaId, resultadoCompletar.errorCodigo(), resultadoCompletar.errorMensaje());
            return PasoResultado.fallido(resultadoCompletar.errorCodigo(), resultadoCompletar.errorMensaje());
        }

        log.info("Paso '{}' de la instancia '{}' procesado", codigoNodo, instanciaId);

        boolean suspenderPorHandler = resultadoEnviar.suspender() || resultadoCompletar.suspender();
        if (suspenderPorHandler) {
            log.info(
                    "Instancia '{}' SUSPENDIDA tras enviar '{}' (handlerSuspendio=true)",
                    instanciaId, codigoNodo);
            return PasoResultado.suspendido(construirPasoVista(instancia, nodoInstancia));
        }
        return avanzarOFinalizar(instancia);
    }

    public PasoVista avanzar(String instanciaId) {
        PrInstancia instancia = cargarInstanciaVigente(instanciaId);
        FlowTree tree = flowDefinitionService.cargarArbol(instancia.getFlujoVersion().getId());
        WfNodo actual = instancia.getNodoActual();
        WfNodo siguiente = resolverSiguiente(tree, actual).orElseThrow(() -> new InvalidStepException(
                "No hay un siguiente paso despues de '" + (actual != null ? actual.getCodigo() : "(ninguno)")
                        + "' para la instancia '" + instanciaId + "'"));
        return avanzarInterno(instancia, siguiente);
    }

    public void completarEventoExterno(String instanciaId, Long nodoInstanciaId) {
        PrInstancia instancia = cargarInstanciaVigente(instanciaId);
        PrNodoInstancia nodoInstancia = prNodoInstanciaRepository.findById(nodoInstanciaId)
                .orElseThrow(() -> new InvalidStepException("No existe pr_nodo_instancia con id " + nodoInstanciaId));

        if (!nodoInstancia.getInstancia().getId().equals(instanciaId)) {
            throw new InvalidStepException(
                    "El nodoInstanciaId " + nodoInstanciaId + " no pertenece a la instancia '" + instanciaId + "'");
        }
        WfNodo nodo = nodoInstancia.getNodo();
        if (instancia.getNodoActual() == null || !instancia.getNodoActual().getId().equals(nodo.getId())) {
            throw new InvalidStepException(
                    "El nodo del evento externo no es el nodo actual de la instancia '" + instanciaId + "'");
        }

        marcarNodoCompletado(nodoInstancia);
        if (nodo.getEstadoResultanteId() != null) {
            instancia.setEstadoId(nodo.getEstadoResultanteId());
            prInstanciaRepository.save(instancia);
        }

        ResultadoAcciones resultado =
                ejecutarAcciones(nodo, nodoInstancia, CatalogCodes.AL_EVENTO_EXTERNO, null, instanciaId);
        aplicarFalloSiCorresponde(nodoInstancia, resultado);

        log.info("Evento externo completo el nodo '{}' de la instancia '{}'", nodo.getCodigo(), instanciaId);

        avanzarOFinalizar(instancia);
    }

    /**
     * Procesa UN lote de instancias con {@code expira_en} vencido y estado NO terminal: las
     * marca con el codigo de {@link WorkflowInstanceProperties#getEstadoExpirada()} (resuelto por
     * flujo) y despacha {@code AL_EXPIRAR} sobre su nodo actual — reusando {@link #ejecutarAcciones}
     * como cualquier otro momento del ciclo de vida. Un fallo del handler NO revierte la
     * expiracion (el TTL vencio independientemente de si el efecto secundario funciono); se
     * cuenta en {@code accionesFallidas} y se loguea. Usado por {@code ExpiracionInstanciasJob}
     * (llamado repetidamente hasta que un lote vuelva incompleto — ver su Javadoc para por que
     * este metodo, y no el job, es quien abre la transaccion).
     */
    public LoteProcesadoResultado expirarLoteInstanciasVencidas(int tamLote) {
        Set<Long> estadosTerminalesIds = terminalStateResolver.resolverIdsEstadosTerminales();
        if (estadosTerminalesIds.isEmpty()) {
            log.warn("expirarLoteInstanciasVencidas: no se pudo resolver ningun estado terminal; se omite el lote");
            return LoteProcesadoResultado.VACIO;
        }

        List<PrInstancia> vencidas = prInstanciaRepository.seleccionarLoteExpiradas(
                estadosTerminalesIds, LocalDateTime.now(), tamLote);

        int accionesFallidas = 0;
        for (PrInstancia instancia : vencidas) {
            String raizCodigo = catalogService.codigoPorId(instancia.getFlujoVersion().getFlujo().getCatalogoEstadosRootId());
            Long estadoExpiradaId = catalogService.idPorCodigo(raizCodigo, workflowInstanceProperties.getEstadoExpirada());
            instancia.setEstadoId(estadoExpiradaId);
            prInstanciaRepository.save(instancia);

            WfNodo nodoActual = instancia.getNodoActual();
            if (nodoActual != null) {
                PrNodoInstancia nodoInstanciaVigente = prNodoInstanciaRepository
                        .findTopByInstanciaIdAndNodoIdOrderBySecuenciaDesc(instancia.getId(), nodoActual.getId())
                        .orElse(null);
                if (nodoInstanciaVigente != null) {
                    ResultadoAcciones resultado =
                            ejecutarAcciones(nodoActual, nodoInstanciaVigente, CatalogCodes.AL_EXPIRAR, null, instancia.getId());
                    if (resultado.fallo()) {
                        accionesFallidas++;
                        log.warn(
                                "AL_EXPIRAR fallo para la instancia '{}': {} - {}",
                                instancia.getId(), resultado.errorCodigo(), resultado.errorMensaje());
                    }
                }
            }
            log.info("Instancia '{}' marcada EXPIRADA (TTL vencido)", instancia.getId());
        }
        return new LoteProcesadoResultado(vencidas.size(), accionesFallidas);
    }

    /**
     * Procesa UN lote de pasos (filas {@code pr_nodo_instancia}) en {@code PENDIENTE}/{@code EN_PROCESO}
     * con {@code expira_en} vencido, cuya instancia sigue activa (filtrado en la propia consulta,
     * ver {@code PrNodoInstanciaRepository.seleccionarLotePasosVencidos}). Los marca {@code FALLIDO}
     * con {@code error_codigo='TIMEOUT'} (reusa {@link #aplicarFalloSiCorresponde}, el mismo
     * camino que usa cualquier fallo de handler bloqueante) y despacha {@code AL_FALLAR}. Aplica
     * sobre todo a pasos asincronos (ej. {@code VALIDACION_CORREO} nunca completado); la instancia
     * en si NO se toca aqui — si tambien vence su propio TTL, la expira
     * {@link #expirarLoteInstanciasVencidas} por separado.
     */
    public LoteProcesadoResultado expirarLotePasosVencidos(int tamLote) {
        Set<Long> estadosTerminalesIds = terminalStateResolver.resolverIdsEstadosTerminales();
        if (estadosTerminalesIds.isEmpty()) {
            log.warn("expirarLotePasosVencidos: no se pudo resolver ningun estado terminal; se omite el lote");
            return LoteProcesadoResultado.VACIO;
        }
        Long pendienteId = catalogService.idPorCodigo(CatalogCodes.ESTADOS_NODO_INSTANCIA, CatalogCodes.PENDIENTE);
        Long enProcesoId = catalogService.idPorCodigo(CatalogCodes.ESTADOS_NODO_INSTANCIA, CatalogCodes.EN_PROCESO);

        List<PrNodoInstancia> vencidos = prNodoInstanciaRepository.seleccionarLotePasosVencidos(
                pendienteId, enProcesoId, estadosTerminalesIds, LocalDateTime.now(), tamLote);

        ResultadoAcciones timeout = new ResultadoAcciones(
                true, "TIMEOUT", "El paso supero su tiempo maximo de espera (timeout_segundos)", false, null);

        int accionesFallidas = 0;
        for (PrNodoInstancia nodoInstancia : vencidos) {
            aplicarFalloSiCorresponde(nodoInstancia, timeout);

            WfNodo nodo = nodoInstancia.getNodo();
            ResultadoAcciones resultado =
                    ejecutarAcciones(nodo, nodoInstancia, CatalogCodes.AL_FALLAR, null, nodoInstancia.getInstancia().getId());
            if (resultado.fallo()) {
                accionesFallidas++;
                log.warn(
                        "AL_FALLAR fallo para el nodo_instancia '{}': {} - {}",
                        nodoInstancia.getId(), resultado.errorCodigo(), resultado.errorMensaje());
            }
            log.info("Nodo instancia '{}' (nodo '{}') marcado FALLIDO por TIMEOUT", nodoInstancia.getId(), nodo.getCodigo());
        }
        return new LoteProcesadoResultado(vencidos.size(), accionesFallidas);
    }

    // ── Punto de extension ───────────────────────────────────────────────

    /**
     * Determina el siguiente nodo PASO a partir del actual. HOY: usa el
     * orden plano de {@code FlowTree.pasos()} (recorrido del arbol en
     * profundidad, ver {@code ruta_orden}). PUNTO DE EXTENSION: cuando se
     * implementen las transiciones condicionales de {@code wf_transicion},
     * este metodo debe:
     * <ol>
     *   <li>Consultar {@code WfTransicionRepository.findByNodoOrigenIdOrderByOrdenEvaluacionAsc(actual.getId())}</li>
     *   <li>Evaluar {@code condicion_expr} de cada una contra el documento fusionado (ver {@link #contextoFusionado})</li>
     *   <li>Devolver el {@code nodo_destino} de la primera que aplique, o el de la marcada {@code es_default}</li>
     *   <li>Si no hay transiciones para el nodo, mantener el comportamiento actual como fallback</li>
     * </ol>
     */
    protected Optional<WfNodo> resolverSiguiente(FlowTree tree, WfNodo actual) {
        if (actual == null) {
            return Optional.empty();
        }
        List<WfNodo> pasos = tree.pasos();
        int indice = pasos.indexOf(actual);
        if (indice < 0 || indice + 1 >= pasos.size()) {
            return Optional.empty();
        }
        return Optional.of(pasos.get(indice + 1));
    }

    // ── Helpers privados ─────────────────────────────────────────────────

    private PasoResultado avanzarOFinalizar(PrInstancia instancia) {
        FlowTree tree = flowDefinitionService.cargarArbol(instancia.getFlujoVersion().getId());
        WfNodo actual = instancia.getNodoActual();
        Optional<WfNodo> siguienteOpt = resolverSiguiente(tree, actual);
        if (siguienteOpt.isEmpty()) {
            instancia.setCompletadoEn(LocalDateTime.now());
            prInstanciaRepository.save(instancia);
            log.info(
                    "Instancia '{}' COMPLETADA (no hay siguiente paso tras '{}')",
                    instancia.getId(), actual != null ? actual.getCodigo() : "(ninguno)");
            return PasoResultado.instanciaCompletada();
        }
        return PasoResultado.avanza(avanzarInterno(instancia, siguienteOpt.get()));
    }

    private PasoVista avanzarInterno(PrInstancia instancia, WfNodo siguiente) {
        PrNodoInstancia nodoInstancia = crearNodoInstanciaPendiente(instancia, siguiente, (short) 1);
        if (siguiente.getEstadoEntradaId() != null) {
            instancia.setEstadoId(siguiente.getEstadoEntradaId());
        }
        instancia.setNodoActual(siguiente);
        prInstanciaRepository.save(instancia);

        ResultadoAcciones resultado =
                ejecutarAcciones(siguiente, nodoInstancia, CatalogCodes.AL_ENTRAR, null, instancia.getId());
        aplicarFalloSiCorresponde(nodoInstancia, resultado);

        log.info("Instancia '{}' avanzo al paso '{}'", instancia.getId(), siguiente.getCodigo());

        return construirPasoVista(instancia, nodoInstancia);
    }

    private PrNodoInstancia crearNodoInstanciaPendiente(PrInstancia instancia, WfNodo nodo, short secuencia) {
        PrNodoInstancia nodoInstancia = new PrNodoInstancia();
        nodoInstancia.setInstancia(instancia);
        nodoInstancia.setNodo(nodo);
        nodoInstancia.setSecuencia(secuencia);
        nodoInstancia.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_NODO_INSTANCIA, CatalogCodes.PENDIENTE));
        nodoInstancia.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_NODO_INSTANCIA));
        nodoInstancia.setIntentos(0);
        nodoInstancia.setIniciadoEn(LocalDateTime.now());
        // wf_nodo.timeout_segundos = null significa "sin limite" — expira_en queda NULL, y por lo
        // tanto invisible para ExpiracionPasosJob (que solo busca expira_en vencido). Este es el
        // UNICO lugar donde se crea una fila pr_nodo_instancia, asi que es el unico sitio que
        // necesita este wiring (antes de este prompt, timeout_segundos nunca se leia en ningun lado).
        if (nodo.getTimeoutSegundos() != null) {
            nodoInstancia.setExpiraEn(LocalDateTime.now().plusSeconds(nodo.getTimeoutSegundos()));
        }
        return prNodoInstanciaRepository.save(nodoInstancia);
    }

    private void marcarNodoCompletado(PrNodoInstancia nodoInstancia) {
        nodoInstancia.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_NODO_INSTANCIA, CatalogCodes.COMPLETADO));
        nodoInstancia.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_NODO_INSTANCIA));
        nodoInstancia.setCompletadoEn(LocalDateTime.now());
        prNodoInstanciaRepository.save(nodoInstancia);
    }

    /**
     * {@code true} si un nodo asincrono todavia esta esperando su evento externo — es decir, si la
     * fila vigente de {@code pr_nodo_instancia} sigue en un estado NO terminal. La pregunta no es
     * "en que estado especifico esta" (antes solo reconocia {@code EN_PROCESO}, un estado que solo
     * existia despues de un primer envio "exitoso" via {@code enviarPaso} — la causa del bug real
     * documentado en CLAUDE.md, "Pasos asincronos vs pasos con espera"): un nodo asincrono ya esta
     * esperando su evento externo desde el instante en que se crea (recien {@code PENDIENTE},
     * {@code AL_ENTRAR} ya disparo la accion que lo desencadena), y sigue esperando aunque
     * {@link com.springboot.cloud.cagr.workflow.scheduler.ExpiracionPasosJob} lo haya marcado
     * {@code FALLIDO} por timeout (no hay ningun envio legitimo posible despues de eso tampoco).
     * Solo dos caminos lo sacan de la espera: {@link #completarEventoExterno} ({@code COMPLETADO})
     * o, en teoria, {@code OMITIDO}/{@code REVISION_MANUAL} si algun otro mecanismo futuro los
     * asigna — de ahi la lista explicita de terminales en vez de comparar contra un unico codigo.
     */
    private boolean estaEnEsperaDeEventoExterno(PrNodoInstancia nodoInstancia) {
        Set<String> estadosTerminales = Set.of(
                CatalogCodes.COMPLETADO, CatalogCodes.FALLIDO, CatalogCodes.OMITIDO, CatalogCodes.REVISION_MANUAL);
        String estadoActual = catalogService.codigoPorId(nodoInstancia.getEstadoId());
        return !estadosTerminales.contains(estadoActual);
    }

    /**
     * Alerta temprana (WARN) cuando los intentos de un nodo superan un umbral por debajo del tope
     * duro ({@link MaxIntentosExcedidoException}) — visibilidad de un problema en desarrollo antes
     * de que llegue a rechazarse (ver CLAUDE.md, "Desborde del contador de intentos").
     */
    private void advertirSiSuperaUmbral(int intentos, String instanciaId, String codigoNodo) {
        if (intentos > workflowStepProperties.getUmbralAlertaIntentos()) {
            log.warn(
                    "Nodo '{}' de la instancia '{}' supero el umbral de alerta de intentos ({}): intentos actuales = {}",
                    codigoNodo, instanciaId, workflowStepProperties.getUmbralAlertaIntentos(), intentos);
        }
    }

    private void aplicarFalloSiCorresponde(PrNodoInstancia nodoInstancia, ResultadoAcciones resultado) {
        if (!resultado.fallo()) {
            return;
        }
        nodoInstancia.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_NODO_INSTANCIA, CatalogCodes.FALLIDO));
        nodoInstancia.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_NODO_INSTANCIA));
        nodoInstancia.setErrorCodigo(resultado.errorCodigo());
        nodoInstancia.setErrorDetalle(resultado.errorMensaje());
        prNodoInstanciaRepository.save(nodoInstancia);
        log.error(
                "Nodo instancia {} marcado FALLIDO: {} - {}",
                nodoInstancia.getId(), resultado.errorCodigo(), resultado.errorMensaje());
    }

    private PrInstancia cargarInstanciaVigente(String instanciaId) {
        PrInstancia instancia = prInstanciaRepository.findById(instanciaId)
                .orElseThrow(() -> new InstanceNotFoundException("No existe una instancia con id '" + instanciaId + "'"));
        if (instancia.getCompletadoEn() == null
                && instancia.getExpiraEn() != null
                && instancia.getExpiraEn().isBefore(LocalDateTime.now())) {
            throw new InstanceExpiredException("La instancia '" + instanciaId + "' expiro el " + instancia.getExpiraEn());
        }
        return instancia;
    }

    private PrNodoInstancia nodoInstanciaVigenteDelActual(PrInstancia instancia) {
        WfNodo nodoActual = instancia.getNodoActual();
        if (nodoActual == null) {
            throw new InvalidStepException(
                    "La instancia '" + instancia.getId() + "' no tiene un nodo actual (¿ya esta completada?)");
        }
        return prNodoInstanciaRepository
                .findTopByInstanciaIdAndNodoIdOrderBySecuenciaDesc(instancia.getId(), nodoActual.getId())
                .orElseThrow(() -> new InvalidStepException(
                        "No existe pr_nodo_instancia para el nodo actual de la instancia '" + instancia.getId() + "'"));
    }

    private PasoVista construirPasoVista(PrInstancia instancia, PrNodoInstancia nodoInstancia) {
        WfNodo nodo = nodoInstancia.getNodo();

        JsonNode entrada = construirEntradaJson(instancia.getId(), nodo);
        nodoInstancia.setEntradaJson(writeJson(entrada));
        prNodoInstanciaRepository.save(nodoInstancia);

        // NO bloqueante: un fallo aqui es un mapeo_entrada mal configurado (problema de
        // configuracion del flujo), no algo que el usuario pueda o deba corregir.
        ValidationOutcome validacionEntrada = schemaValidationService.validar(nodo.getSchemaEntrada(), entrada);
        if (!validacionEntrada.valido()) {
            log.warn(
                    "entrada_json construido para el nodo '{}' (instancia '{}') no cumple schema_entrada: {}",
                    nodo.getCodigo(), instancia.getId(), validacionEntrada.errores());
        }

        FlowTree tree = flowDefinitionService.cargarArbol(instancia.getFlujoVersion().getId());
        int indice = tree.pasos().indexOf(nodo) + 1;
        int total = tree.pasos().size();

        WfNodo grupoPadre = nodo.getNodoPadre();

        return new PasoVista(
                nodoInstancia.getId(),
                nodo.getCodigo(),
                nodo.getNombre(),
                nodo.getRenderKey(),
                parseJson(nodo.getConfigJson()),
                entrada,
                Boolean.TRUE.equals(nodo.getAsincrono()),
                indice,
                total,
                catalogService.codigoPorId(nodoInstancia.getEstadoId()),
                grupoPadre != null ? grupoPadre.getCodigo() : null,
                grupoPadre != null ? grupoPadre.getNombre() : null);
    }

    /**
     * Resuelve {@code mapeo_entrada} del {@code config_json} del nodo:
     * cada clave apunta a una ruta JsonPath evaluada sobre el documento
     * fusionado (ver {@link #contextoFusionado}).
     */
    private JsonNode construirEntradaJson(String instanciaId, WfNodo nodo) {
        JsonNode config = parseJson(nodo.getConfigJson());
        JsonNode mapeoEntrada = config.get("mapeo_entrada");
        ObjectNode entrada = objectMapper.createObjectNode();
        if (mapeoEntrada == null || !mapeoEntrada.isObject()) {
            return entrada;
        }
        JsonNode documento = contextoFusionado(instanciaId);
        Iterator<Map.Entry<String, JsonNode>> campos = mapeoEntrada.fields();
        while (campos.hasNext()) {
            Map.Entry<String, JsonNode> campo = campos.next();
            String expresion = campo.getValue().asText();
            JsonNode valor = evaluarJsonPath(documento, expresion);
            if (valor == null) {
                log.warn(
                        "mapeo_entrada: la ruta '{}' del nodo '{}' no resolvio ningun valor sobre el contexto acumulado",
                        expresion, nodo.getCodigo());
                entrada.putNull(campo.getKey());
            } else {
                entrada.set(campo.getKey(), valor);
            }
        }
        return entrada;
    }

    /**
     * Documento JSON fusionado en memoria a partir de las filas vigentes
     * (mayor secuencia) y COMPLETADAS de {@code pr_nodo_instancia}: por
     * cada una cuyo nodo declare {@code config_json.target_path} en la
     * forma simple {@code $.<clave>} (un solo nivel — lo unico que usan
     * los datos sembrados hoy), coloca su {@code salida_json} bajo esa
     * clave. Es el documento contra el que se evaluan las rutas JsonPath
     * de {@code mapeo_entrada} — NO es lo mismo que
     * {@link ActionContext#contexto()}, que es un mapa plano por codigo de
     * nodo (ver Javadoc de {@code ActionContext}).
     */
    private ObjectNode contextoFusionado(String instanciaId) {
        ObjectNode documento = objectMapper.createObjectNode();
        Long completadoId = catalogService.idPorCodigo(CatalogCodes.ESTADOS_NODO_INSTANCIA, CatalogCodes.COMPLETADO);
        for (PrNodoInstancia vigente : vigentesPorNodo(instanciaId).values()) {
            if (!completadoId.equals(vigente.getEstadoId()) || vigente.getSalidaJson() == null) {
                continue;
            }
            WfNodo nodo = vigente.getNodo();
            JsonNode config = parseJson(nodo.getConfigJson());
            JsonNode targetPathNode = config.get("target_path");
            if (targetPathNode == null || !targetPathNode.isTextual()) {
                continue;
            }
            String clave = claveSimpleDeTargetPath(targetPathNode.asText());
            if (clave == null) {
                log.warn(
                        "target_path '{}' del nodo '{}' no es de la forma simple $.<clave>; se ignora al fusionar el contexto",
                        targetPathNode.asText(), nodo.getCodigo());
                continue;
            }
            documento.set(clave, parseJson(vigente.getSalidaJson()));
        }
        return documento;
    }

    private String claveSimpleDeTargetPath(String targetPath) {
        if (targetPath == null || !targetPath.startsWith("$.")) {
            return null;
        }
        String resto = targetPath.substring(2);
        if (resto.isEmpty() || resto.contains(".") || resto.contains("[")) {
            return null;
        }
        return resto;
    }

    /** Filas vigentes de pr_nodo_instancia de una instancia: la de mayor secuencia por nodo. */
    private Map<Long, PrNodoInstancia> vigentesPorNodo(String instanciaId) {
        List<PrNodoInstancia> todas = prNodoInstanciaRepository.findByInstanciaIdOrderByIdAsc(instanciaId);
        Map<Long, PrNodoInstancia> vigentes = new LinkedHashMap<>();
        for (PrNodoInstancia fila : todas) {
            Long nodoId = fila.getNodo().getId();
            PrNodoInstancia actual = vigentes.get(nodoId);
            if (actual == null || fila.getSecuencia() > actual.getSecuencia()) {
                vigentes.put(nodoId, fila);
            }
        }
        return vigentes;
    }

    private Map<String, JsonNode> contextoPlano(String instanciaId) {
        Map<String, JsonNode> contexto = new HashMap<>();
        for (PrNodoInstancia vigente : vigentesPorNodo(instanciaId).values()) {
            if (vigente.getSalidaJson() != null) {
                contexto.put(vigente.getNodo().getCodigo(), parseJson(vigente.getSalidaJson()));
            }
        }
        return contexto;
    }

    private JsonNode evaluarJsonPath(JsonNode documento, String expresion) {
        try {
            String json = objectMapper.writeValueAsString(documento);
            Object valor = JsonPath.read(json, expresion);
            return objectMapper.valueToTree(valor);
        } catch (PathNotFoundException e) {
            return null;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar el documento para evaluar JsonPath '" + expresion + "'", e);
        }
    }

    private ResultadoAcciones ejecutarAcciones(
            WfNodo nodo, PrNodoInstancia nodoInstancia, String momentoCodigo, JsonNode salidaPaso, String instanciaId) {
        Long momentoId = catalogService.idPorCodigo(CatalogCodes.MOMENTOS_ACCION, momentoCodigo);
        List<WfNodoAccion> acciones =
                wfNodoAccionRepository.findByNodoIdAndMomentoIdAndActivoTrueOrderByOrdenAsc(nodo.getId(), momentoId);

        // Calculado una sola vez por lote de acciones (no depende de cual accion se despache):
        // varios handlers necesitan el mapeo_entrada del nodo ya resuelto, que aun no esta
        // persistido en pr_nodo_instancia en este punto del ciclo (ver Javadoc de ActionContext).
        JsonNode entradaResuelta = construirEntradaJson(instanciaId, nodo);

        boolean suspender = false;
        for (WfNodoAccion accion : acciones) {
            JsonNode configAccion = accion.getConfigJson() != null ? parseJson(accion.getConfigJson()) : null;
            ActionContext ctx = new ActionContext(
                    instanciaId, nodoInstancia.getId(), nodo, configAccion, salidaPaso, contextoPlano(instanciaId),
                    entradaResuelta);

            String handlerKey = accion.getHandlerKey();

            // Un handler que pidio ejecutarse despues del commit (ver
            // StepActionHandler.ejecutarDespuesDelCommit, hoy solo WsNotifyHandler) se pospone via
            // TransactionSynchronizationManager en vez de despacharse aqui mismo — evita la carrera
            // donde una notificacion en tiempo real (WebSocket) llega al cliente ANTES de que la
            // transaccion que la origino haya comiteado, y el cliente lee estado viejo (ver
            // CLAUDE.md, "Carrera entre WS_NOTIFY y el commit"). Su resultado ya no puede afectar
            // este momento (la transaccion ya termino cuando corre) — se trata como exito
            // inmediato para el lote actual; un fallo diferido solo se loguea.
            if (stepActionRegistry.esAsincronoTrasCommit(handlerKey) && TransactionSynchronizationManager.isSynchronizationActive()) {
                log.info(
                        "Handler '{}' (momento={}, nodo={}, instancia={}) diferido a post-commit",
                        handlerKey, momentoCodigo, nodo.getCodigo(), instanciaId);
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        ActionResult resultadoDiferido = stepActionRegistry.dispatch(handlerKey, ctx);
                        if (resultadoDiferido.esFallo()) {
                            log.warn(
                                    "Handler '{}' (post-commit, momento={}, nodo={}) fallo — ignorado, el flujo ya avanzo: {} - {}",
                                    handlerKey, momentoCodigo, nodo.getCodigo(),
                                    resultadoDiferido.errorCodigo(), resultadoDiferido.errorMensaje());
                        }
                    }
                });
                continue;
            }

            log.info(
                    "Despachando handler '{}' (momento={}, nodo={}, instancia={})",
                    handlerKey, momentoCodigo, nodo.getCodigo(), instanciaId);
            ActionResult resultado = stepActionRegistry.dispatch(handlerKey, ctx);

            if (resultado.esFallo()) {
                log.warn(
                        "Handler '{}' fallo (momento={}, nodo={}): {} - {}",
                        handlerKey, momentoCodigo, nodo.getCodigo(), resultado.errorCodigo(), resultado.errorMensaje());
                if (Boolean.TRUE.equals(accion.getBloqueante())) {
                    return new ResultadoAcciones(true, resultado.errorCodigo(), resultado.errorMensaje(), false, resultado.retryAfterSegundos());
                }
            } else if (resultado.esSuspender()) {
                suspender = true;
            }
        }
        return new ResultadoAcciones(false, null, null, suspender, null);
    }

    private JsonNode parseJson(String json) {
        if (json == null) {
            return NullNode.getInstance();
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON invalido almacenado en base de datos: " + json, e);
        }
    }

    private String writeJson(JsonNode node) {
        try {
            return objectMapper.writeValueAsString(node == null ? NullNode.getInstance() : node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar JsonNode a texto", e);
        }
    }

    /** Resultado agregado de ejecutar todas las acciones de un momento sobre un nodo. */
    private record ResultadoAcciones(
            boolean fallo, String errorCodigo, String errorMensaje, boolean suspender, Integer retryAfterSegundos) {
    }
}
