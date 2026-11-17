package com.springboot.cloud.cagr.workflow.engine;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.workflow.domain.PrIdempotencia;
import com.springboot.cloud.cagr.workflow.engine.model.IdempotencyOutcome;
import com.springboot.cloud.cagr.workflow.engine.model.IdempotentResult;
import com.springboot.cloud.cagr.workflow.repository.PrIdempotenciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;

/**
 * Idempotencia persistente por {@code (alcance, clave)} — ver CLAUDE.md,
 * "Idempotencia". Reemplaza la cache en memoria que antes vivia dentro
 * de {@code WorkflowEngine}: el registro de "peticion en curso" se
 * confirma en base de datos ANTES de ejecutar la operacion real (ver
 * {@link #intentarRegistrarEnCurso}), asi que es visible de inmediato
 * para una peticion concurrente en OTRA instancia del microservicio —
 * no solo dentro del mismo proceso — y sobrevive un reinicio.
 *
 * <p>No es especifico de {@code enviarPaso}: {@code alcance} distingue
 * la operacion (ej. {@code ENVIAR_PASO}, {@code CREAR_INSTANCIA},
 * {@code REENVIAR_OTP}) para que una misma clave de dos operaciones
 * distintas no colisione. Ninguna capa del motor lo invoca — es
 * responsabilidad de quien exponga la API (controller), no del motor.</p>
 */
@Service
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

    private final PrIdempotenciaRepository prIdempotenciaRepository;
    private final PrInstanciaRepository prInstanciaRepository;
    private final ObjectMapper objectMapper;
    private final IdempotencyProperties properties;
    private final TransactionTemplate transactionTemplateRequiresNew;

    public IdempotencyService(
            PrIdempotenciaRepository prIdempotenciaRepository,
            PrInstanciaRepository prInstanciaRepository,
            ObjectMapper objectMapper,
            IdempotencyProperties properties,
            PlatformTransactionManager transactionManager) {
        this.prIdempotenciaRepository = prIdempotenciaRepository;
        this.prInstanciaRepository = prInstanciaRepository;
        this.objectMapper = objectMapper;
        this.properties = properties;
        // Gestion PROGRAMATICA (no @Transactional) a proposito: @Transactional depende del proxy
        // AOP del bean, y los tres tramos REQUIRES_NEW de abajo se invocan desde metodos privados
        // de esta MISMA clase (auto-invocacion) — una anotacion ahi se ignora en silencio, porque
        // la llamada nunca pasa por el proxy. TransactionTemplate abre y cierra la transaccion
        // directo contra el PlatformTransactionManager, sin depender de un proxy ni de como se
        // invoca el metodo, asi que REQUIRES_NEW se respeta de verdad.
        this.transactionTemplateRequiresNew = new TransactionTemplate(transactionManager);
        this.transactionTemplateRequiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Ejecuta {@code operacion} con idempotencia por {@code (alcance, clave)}. Si {@code clave} es
     * {@code null} o esta en blanco, la idempotencia es opcional: ejecuta directo, sin registrar nada.
     *
     * @param instanciaId {@code pr_instancia} asociada, si ya existe (nullable — ej. {@code CREAR_INSTANCIA}
     *         todavia no tiene una instancia al momento de llamar)
     * @param operacion debe devolver el valor real junto con el codigo HTTP que el controller
     *         pretende responder (ver {@link IdempotentResult}) — ambos se persisten para poder
     *         devolver la MISMA respuesta ante un reintento
     */
    public <T> IdempotencyOutcome<T> ejecutar(
            String alcance, String clave, String instanciaId, JsonNode peticion, Supplier<IdempotentResult<T>> operacion) {
        if (clave == null || clave.isBlank()) {
            IdempotentResult<T> resultado = operacion.get();
            return IdempotencyOutcome.ejecutada(resultado.valor(), resultado.estadoHttp());
        }

        String huella = sha256Hex(writeJson(peticion));

        if (!intentarRegistrarEnCurso(alcance, clave, instanciaId, huella)) {
            return resolverDesdeFilaExistente(alcance, clave, huella);
        }

        try {
            IdempotentResult<T> resultado = operacion.get();
            marcarCompletada(alcance, clave, resultado);
            return IdempotencyOutcome.ejecutada(resultado.valor(), resultado.estadoHttp());
        } catch (RuntimeException e) {
            liberarTrasFallo(alcance, clave);
            throw e;
        }
    }

    /**
     * Intenta el INSERT de la fila guardia ({@code completado_en = NULL}) en su propia transaccion
     * {@code REQUIRES_NEW}. {@code true} si tuvo exito (primera vez que se ve esta clave);
     * {@code false} si choco contra {@code uq_pr_idempotencia_clave} (ya existia). Detecta la
     * colision capturando {@link DataIntegrityViolationException} — NO consulta antes de insertar,
     * porque eso seria una condicion de carrera (dos peticiones podrian pasar la consulta a la vez
     * y ambas terminar insertando).
     */
    private boolean intentarRegistrarEnCurso(String alcance, String clave, String instanciaId, String huella) {
        try {
            transactionTemplateRequiresNew.executeWithoutResult(status -> {
                PrIdempotencia fila = new PrIdempotencia();
                fila.setAlcance(alcance);
                fila.setClave(clave);
                if (instanciaId != null) {
                    fila.setInstancia(prInstanciaRepository.getReferenceById(instanciaId));
                }
                fila.setHuellaPeticion(huella);
                fila.setExpiraEn(LocalDateTime.now().plusHours(properties.getTtlHours()));
                prIdempotenciaRepository.saveAndFlush(fila);
            });
            return true;
        } catch (DataIntegrityViolationException e) {
            log.info("Idempotencia: alcance='{}' clave='{}' ya registrada — no es la primera vez", alcance, clave);
            return false;
        }
    }

    private <T> IdempotencyOutcome<T> resolverDesdeFilaExistente(String alcance, String clave, String huella) {
        PrIdempotencia fila = prIdempotenciaRepository.findByAlcanceAndClave(alcance, clave)
                .orElseThrow(() -> new IllegalStateException(
                        "El INSERT de idempotencia choco contra el UNIQUE pero la fila (alcance='" + alcance
                                + "', clave='" + clave + "') no aparece: condicion de carrera inesperada"));

        if (!fila.getHuellaPeticion().equals(huella)) {
            log.warn("Idempotencia: alcance='{}' clave='{}' con huella distinta a la registrada — CONFLICTO_HUELLA",
                    alcance, clave);
            return IdempotencyOutcome.conflictoHuella();
        }
        if (fila.getCompletadoEn() == null) {
            return IdempotencyOutcome.enProceso();
        }
        Integer estadoHttp = fila.getEstadoHttp() != null ? fila.getEstadoHttp().intValue() : null;
        return IdempotencyOutcome.repetida(parseJson(fila.getRespuestaJson()), estadoHttp);
    }

    /**
     * Persiste la respuesta y el estado HTTP, y marca {@code completado_en}, en su propia
     * transaccion {@code REQUIRES_NEW}. Si esto corriera en la transaccion ambiente del llamador y
     * esa transaccion hiciera rollback despues por cualquier otra razon, la fila quedaria con
     * {@code completado_en = NULL} para siempre — bloqueando con "en curso" todos los reintentos
     * futuros de esta clave. Un REQUIRES_NEW propio evita ese estado inconsistente.
     */
    private void marcarCompletada(String alcance, String clave, IdempotentResult<?> resultado) {
        transactionTemplateRequiresNew.executeWithoutResult(status -> {
            PrIdempotencia fila = prIdempotenciaRepository.findByAlcanceAndClave(alcance, clave)
                    .orElseThrow(() -> new IllegalStateException(
                            "No se encontro la fila de idempotencia (alcance='" + alcance + "', clave='" + clave
                                    + "') al intentar marcarla completada"));
            fila.setRespuestaJson(writeJson(resultado.valor()));
            fila.setEstadoHttp((short) resultado.estadoHttp());
            fila.setCompletadoEn(LocalDateTime.now());
            prIdempotenciaRepository.save(fila);
        });
    }

    /**
     * Borra la fila guardia tras un fallo real de la operacion, en su propia transaccion
     * {@code REQUIRES_NEW}. Sin esto, un fallo dejaria la clave atascada en "en curso"
     * indefinidamente — el mismo problema que resuelve {@link #marcarCompletada}, en el camino de
     * error. No hay columna de "fallo" en el esquema: liberar la fila permite que un reintento del
     * cliente empiece de cero.
     */
    private void liberarTrasFallo(String alcance, String clave) {
        transactionTemplateRequiresNew.executeWithoutResult(status ->
                prIdempotenciaRepository.findByAlcanceAndClave(alcance, clave).ifPresent(prIdempotenciaRepository::delete));
    }

    private String writeJson(Object valor) {
        try {
            return objectMapper.writeValueAsString(valor);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar a JSON para idempotencia", e);
        }
    }

    private JsonNode parseJson(String json) {
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON invalido almacenado en pr_idempotencia.respuesta_json: " + json, e);
        }
    }

    private String sha256Hex(String texto) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(texto.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en esta JVM", e);
        }
    }
}
