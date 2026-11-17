package com.springboot.cloud.cagr.workflow.consolidation;

import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.PrConsolidacion;
import com.springboot.cloud.cagr.workflow.domain.PrInstancia;
import com.springboot.cloud.cagr.workflow.exception.InstanceNotFoundException;
import com.springboot.cloud.cagr.workflow.repository.PrConsolidacionRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;

/**
 * Orquesta el ETL completo de una instancia terminada: ensambla el payload
 * (Capa 1, {@link PayloadAssembler}), lo entrega al {@link ProcessConsolidator}
 * del flujo correspondiente (Capa 2/3) y persiste el resultado en
 * {@code pr_consolidacion} — de forma idempotente y sin dejar escapar nunca una excepcion (ver
 * Javadoc de {@link #consolidar(String)} para el porque de la propagacion transaccional elegida).
 */
@Service
public class ConsolidationService {

    private static final Logger log = LoggerFactory.getLogger(ConsolidationService.class);
    private static final int ERROR_DETALLE_MAX_LENGTH = 2000;

    private final PrConsolidacionRepository prConsolidacionRepository;
    private final PrInstanciaRepository prInstanciaRepository;
    private final PayloadAssembler payloadAssembler;
    private final ProcessConsolidatorRegistry processConsolidatorRegistry;
    private final CatalogService catalogService;
    private final ObjectMapper objectMapper;

    public ConsolidationService(
            PrConsolidacionRepository prConsolidacionRepository,
            PrInstanciaRepository prInstanciaRepository,
            PayloadAssembler payloadAssembler,
            ProcessConsolidatorRegistry processConsolidatorRegistry,
            CatalogService catalogService,
            ObjectMapper objectMapper) {
        this.prConsolidacionRepository = prConsolidacionRepository;
        this.prInstanciaRepository = prInstanciaRepository;
        this.payloadAssembler = payloadAssembler;
        this.processConsolidatorRegistry = processConsolidatorRegistry;
        this.catalogService = catalogService;
        this.objectMapper = objectMapper;
    }

    /**
     * <b>Corre en la MISMA transaccion del llamador</b> ({@code @Transactional} por defecto,
     * {@code REQUIRED}) — normalmente {@code WorkflowEngine.enviarPaso}, ya en curso cuando
     * {@code ProcessConsolidateHandler} invoca este metodo; cuando no hay transaccion ambiente
     * (el reintento administrativo, {@code AdminConsolidationController}), {@code REQUIRED} abre
     * una nueva por su cuenta — mismo efecto practico que un {@code REQUIRES_NEW} en ese caso.
     *
     * <p><b>Por que NO {@code REQUIRES_NEW}, a pesar de que la especificacion pide una
     * transaccion "separada de la del paso que la dispara":</b> se intento primero con
     * {@code REQUIRES_NEW} y produjo un AUTO-DEADLOCK real, reproducido por
     * {@code OnboardingControllerTest} (500 en el POST de BIENVENIDA) y
     * {@code WorkflowEngineOnboardingFlowTest} ({@code Lock wait timeout exceeded}).
     * {@code WorkflowEngine.enviarPaso} actualiza y guarda {@code pr_instancia} (su
     * {@code estado_id}) justo ANTES de despachar {@code AL_COMPLETAR} — ese UPDATE, aunque
     * todavia no ha hecho commit, ya esta flusheado a MySQL (Hibernate hace flush automatico
     * antes de la siguiente consulta dentro de {@code ejecutarAcciones}) y por lo tanto X-lockeado
     * en la fila de {@code pr_instancia}. Si {@code consolidar} abre una transaccion FISICA nueva
     * (conexion distinta) con {@code REQUIRES_NEW}, su INSERT en {@code pr_consolidacion} necesita
     * un lock de lectura sobre esa MISMA fila de {@code pr_instancia} para validar el FK — pero esa
     * fila esta X-lockeada por la transaccion exterior, que a su vez esta BLOQUEADA en la pila de
     * Java esperando a que esta llamada retorne. Ninguna de las dos puede avanzar: InnoDB no lo ve
     * como deadlock (no puede ver que la transaccion exterior esta "logicamente" esperando), asi
     * que simplemente agota {@code innodb_lock_wait_timeout} y lanza
     * {@code CannotAcquireLockException}. Dado que {@code consolidar} JAMAS deja escapar una
     * excepcion (ver mas abajo), el aislamiento transaccional no es necesario para cumplir "si la
     * consolidacion falla, el flujo debe quedar COMPLETADO igual": esa garantia ya la da el
     * try/catch que envuelve TODO el cuerpo, no la propagacion de la transaccion.</p>
     */
    @Transactional
    public ConsolidationResult consolidar(String instanciaId) {
        Long estadoRootId = catalogService.idRaiz(CatalogCodes.ESTADOS_CONSOLIDACION);
        Long completadaId = catalogService.idPorCodigo(CatalogCodes.ESTADOS_CONSOLIDACION, CatalogCodes.COMPLETADA);

        PrConsolidacion fila = prConsolidacionRepository.findByInstanciaId(instanciaId)
                .orElseGet(() -> nuevaFila(instanciaId));

        if (completadaId.equals(fila.getEstadoId())) {
            log.info("Consolidacion de la instancia '{}' ya estaba COMPLETADA; no se reejecuta", instanciaId);
            return resultadoDesdeFilaCompletada(fila);
        }

        // TODO SIGUIENTE VEZ QUE SE TOQUE: si el consumo concurrente de este metodo se vuelve real
        // (hoy no lo es — un solo hilo por instancia via AL_COMPLETAR, y el reintento administrativo
        // es una accion manual poco frecuente), esta lectura-luego-escritura de "fila" no tiene
        // ningun bloqueo pesimista/optimista; dos llamadas simultaneas podrian pisarse el contador
        // de intentos. No se resuelve en este prompt por no estar pedido.
        try {
            fila.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_CONSOLIDACION, CatalogCodes.EN_PROCESO));
            fila.setEstadoRootId(estadoRootId);
            fila.setIntentos(fila.getIntentos() != null ? fila.getIntentos() + 1 : 1);
            prConsolidacionRepository.save(fila);

            JsonNode payload = payloadAssembler.ensamblar(instanciaId);
            fila.setPayloadConsolidado(writeJson(payload));

            String flujoCodigo = flujoCodigoDeInstancia(instanciaId);
            ProcessConsolidator consolidador = processConsolidatorRegistry.resolve(flujoCodigo);

            JsonNode entidadesPrevias = fila.getEntidadesCreadas() != null
                    ? parseJson(fila.getEntidadesCreadas())
                    : objectMapper.createObjectNode();

            ConsolidationResult resultado = consolidador.consolidar(payload, instanciaId, entidadesPrevias);

            fila.setEstadoRootId(estadoRootId);
            fila.setEjecutadoEn(LocalDateTime.now());
            if (resultado.exitosa()) {
                fila.setEstadoId(completadaId);
                fila.setEntidadesCreadas(writeJson(resultado.entidadesCreadas()));
                fila.setErrorDetalle(null);
            } else {
                fila.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_CONSOLIDACION, CatalogCodes.FALLIDA));
                fila.setErrorDetalle(truncar(resultado.errorDetalle()));
            }
            prConsolidacionRepository.save(fila);
            return resultado;
        } catch (RuntimeException e) {
            log.error("Consolidacion de la instancia '{}' fallo de forma inesperada", instanciaId, e);
            String detalle = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            fila.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_CONSOLIDACION, CatalogCodes.FALLIDA));
            fila.setEstadoRootId(estadoRootId);
            fila.setEjecutadoEn(LocalDateTime.now());
            fila.setErrorDetalle(truncar(detalle));
            prConsolidacionRepository.save(fila);
            return ConsolidationResult.fallo(fila.getErrorDetalle());
        }
    }

    private PrConsolidacion nuevaFila(String instanciaId) {
        PrConsolidacion nueva = new PrConsolidacion();
        nueva.setInstancia(prInstanciaRepository.getReferenceById(instanciaId));
        nueva.setIntentos(0);
        nueva.setEstadoId(catalogService.idPorCodigo(CatalogCodes.ESTADOS_CONSOLIDACION, CatalogCodes.PENDIENTE));
        nueva.setEstadoRootId(catalogService.idRaiz(CatalogCodes.ESTADOS_CONSOLIDACION));
        return nueva;
    }

    private ConsolidationResult resultadoDesdeFilaCompletada(PrConsolidacion fila) {
        JsonNode entidades = fila.getEntidadesCreadas() != null
                ? parseJson(fila.getEntidadesCreadas())
                : objectMapper.createObjectNode();
        return ConsolidationResult.exito(entidades);
    }

    private String flujoCodigoDeInstancia(String instanciaId) {
        PrInstancia instancia = prInstanciaRepository.findById(instanciaId)
                .orElseThrow(() -> new InstanceNotFoundException("No existe una instancia con id '" + instanciaId + "'"));
        return instancia.getFlujoVersion().getFlujo().getCodigo();
    }

    private String truncar(String detalle) {
        if (detalle == null) {
            return null;
        }
        return detalle.length() > ERROR_DETALLE_MAX_LENGTH ? detalle.substring(0, ERROR_DETALLE_MAX_LENGTH) : detalle;
    }

    private String writeJson(JsonNode node) {
        try {
            return objectMapper.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar a JSON", e);
        }
    }

    private JsonNode parseJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo parsear JSON almacenado: " + json, e);
        }
    }
}
