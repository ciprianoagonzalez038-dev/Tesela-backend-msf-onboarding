package com.springboot.cloud.cagr.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.onboarding.MsOnboardingApplication;
import com.springboot.cloud.cagr.workflow.domain.PrIdempotencia;
import com.springboot.cloud.cagr.workflow.engine.model.DatosOrigen;
import com.springboot.cloud.cagr.workflow.engine.model.IdempotencyOutcome;
import com.springboot.cloud.cagr.workflow.engine.model.IdempotentResult;
import com.springboot.cloud.cagr.workflow.engine.model.InstanciaVista;
import com.springboot.cloud.cagr.workflow.repository.PrIdempotenciaRepository;
import com.springboot.cloud.cagr.workflow.repository.PrInstanciaRepository;
import com.springboot.cloud.cagr.workflow.testsupport.FlujoOnboardingPublicadoExtension;

/**
 * NO usa {@code @Transactional}: el INSERT inicial de
 * {@link IdempotencyService} corre en su propia transaccion
 * {@code REQUIRES_NEW} y commitea de verdad, independiente de cualquier
 * transaccion externa del metodo de test — un rollback de
 * {@code @Transactional} en el test NO deshace una transaccion
 * {@code REQUIRES_NEW} ya confirmada. Por eso la limpieza es EXPLICITA
 * ({@link #limpiarFilasDePrueba()}), no automatica — y aplica a todos
 * los tests de esta clase, no solo al de concurrencia.
 *
 * <p><b>Bug real corregido</b>: {@code instanciaIdSePersisteCuandoSeProvee} forzaba v1 a
 * {@code PUBLICADA} a mano, SIN restaurarla nunca -- ni {@code @AfterEach} ni {@code finally}.
 * Funcionaba solo porque, mientras ONBOARDING tuvo una unica version, forzar {@code PUBLICADA}
 * sobre algo que YA estaba {@code PUBLICADA} era un no-op invisible -- que "funcionara" no
 * significaba que fuera correcto, y con una segunda version real en la base dejaba esa fila en
 * {@code PUBLICADA} de forma PERMANENTE, sin necesitar ninguna excepcion (mas silencioso todavia
 * que el bug de {@code findById(null)} de otros archivos, ver CLAUDE.md). Ahora
 * {@link FlujoOnboardingPublicadoExtension} deja v1 PUBLICADA antes de cada test y la restaura
 * despues, SIEMPRE -- aplica a toda la clase, no solo a este metodo, que es lo que corresponde:
 * un test no debe poder "andar de casualidad" confiando en que nadie mas necesite el estado real.</p>
 */
@SpringBootTest(classes = MsOnboardingApplication.class)
@ActiveProfiles({"local", "test"})
@ExtendWith(FlujoOnboardingPublicadoExtension.class)
class IdempotencyServiceTest {

    @Autowired
    private IdempotencyService idempotencyService;

    @Autowired
    private PrIdempotenciaRepository prIdempotenciaRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private WorkflowEngine workflowEngine;

    @Autowired
    private PrInstanciaRepository prInstanciaRepository;

    @AfterEach
    void limpiarFilasDePrueba() {
        prIdempotenciaRepository.findAll().stream()
                .filter(fila -> fila.getAlcance() != null && fila.getAlcance().startsWith("TEST_"))
                .forEach(prIdempotenciaRepository::delete);
    }

    @Test
    void primeraLlamadaEjecutaYPersisteLaRespuestaYElEstadoHttp() throws Exception {
        AtomicInteger invocaciones = new AtomicInteger();
        JsonNode peticion = objectMapper.readTree("{\"a\":1}");

        IdempotencyOutcome<String> outcome = idempotencyService.ejecutar(
                "TEST_PRIMERA", "clave-1", null, peticion, () -> {
                    invocaciones.incrementAndGet();
                    return new IdempotentResult<>("resultado-ok", 201);
                });

        assertThat(outcome.estado()).isEqualTo(IdempotencyOutcome.Estado.EJECUTADA);
        assertThat(outcome.resultado()).isEqualTo("resultado-ok");
        assertThat(outcome.estadoHttp()).isEqualTo(201);
        assertThat(invocaciones.get()).isEqualTo(1);

        PrIdempotencia fila = prIdempotenciaRepository.findByAlcanceAndClave("TEST_PRIMERA", "clave-1").orElseThrow();
        assertThat(fila.getCompletadoEn()).isNotNull();
        assertThat(fila.getRespuestaJson()).contains("resultado-ok");
        assertThat(fila.getEstadoHttp()).isEqualTo((short) 201);
        assertThat(fila.getHuellaPeticion()).hasSize(64);
        assertThat(fila.getInstancia()).as("sin instanciaId, la FK queda sin poblar").isNull();
    }

    @Test
    void segundaLlamadaMismaClaveYMismoCuerpoDevuelveRepetidaSinReejecutar() throws Exception {
        AtomicInteger invocaciones = new AtomicInteger();
        JsonNode peticion = objectMapper.readTree("{\"b\":2}");

        idempotencyService.ejecutar("TEST_REPETIDA", "clave-1", null, peticion, () -> {
            invocaciones.incrementAndGet();
            return new IdempotentResult<>("primera", 200);
        });

        IdempotencyOutcome<String> segunda = idempotencyService.ejecutar(
                "TEST_REPETIDA", "clave-1", null, peticion, () -> {
                    invocaciones.incrementAndGet();
                    return new IdempotentResult<>("segunda-no-deberia-verse", 200);
                });

        assertThat(segunda.estado()).isEqualTo(IdempotencyOutcome.Estado.REPETIDA);
        assertThat(invocaciones.get()).isEqualTo(1);
        assertThat(segunda.respuestaAlmacenada().asText()).isEqualTo("primera");
        assertThat(segunda.estadoHttp()).isEqualTo(200);
    }

    @Test
    void mismaClaveConCuerpoDistintoDevuelveConflictoHuella() throws Exception {
        idempotencyService.ejecutar(
                "TEST_CONFLICTO", "clave-1", null, objectMapper.readTree("{\"c\":1}"),
                () -> new IdempotentResult<>("ok", 200));

        IdempotencyOutcome<String> resultado = idempotencyService.ejecutar(
                "TEST_CONFLICTO", "clave-1", null, objectMapper.readTree("{\"c\":2}"),
                () -> new IdempotentResult<>("no-deberia-ejecutarse", 200));

        assertThat(resultado.estado()).isEqualTo(IdempotencyOutcome.Estado.CONFLICTO_HUELLA);
    }

    @Test
    void filaEnCursoDevuelveEnProceso() throws Exception {
        JsonNode peticion = objectMapper.readTree("{\"d\":1}");

        PrIdempotencia enCurso = new PrIdempotencia();
        enCurso.setAlcance("TEST_EN_PROCESO");
        enCurso.setClave("clave-1");
        enCurso.setHuellaPeticion(huellaDePrueba(peticion));
        enCurso.setExpiraEn(LocalDateTime.now().plusHours(1));
        prIdempotenciaRepository.saveAndFlush(enCurso);

        IdempotencyOutcome<String> resultado = idempotencyService.ejecutar(
                "TEST_EN_PROCESO", "clave-1", null, peticion, () -> new IdempotentResult<>("no-deberia-ejecutarse", 200));

        assertThat(resultado.estado()).isEqualTo(IdempotencyOutcome.Estado.EN_PROCESO);
    }

    @Test
    void claveNullEjecutaSinRegistrarNada() throws Exception {
        AtomicInteger invocaciones = new AtomicInteger();
        JsonNode peticion = objectMapper.readTree("{\"e\":1}");

        IdempotencyOutcome<String> resultado = idempotencyService.ejecutar(
                "TEST_SIN_CLAVE", null, null, peticion, () -> {
                    invocaciones.incrementAndGet();
                    return new IdempotentResult<>("ok", 200);
                });

        assertThat(resultado.estado()).isEqualTo(IdempotencyOutcome.Estado.EJECUTADA);
        assertThat(invocaciones.get()).isEqualTo(1);
        assertThat(prIdempotenciaRepository.findByAlcanceAndClave("TEST_SIN_CLAVE", null)).isEmpty();
    }

    @Test
    void instanciaIdSePersisteCuandoSeProvee() throws Exception {
        // No hay @Transactional en esta clase (ver Javadoc): crearInstancia tambien commitea de
        // verdad, asi que se limpia explicitamente en el finally — no solo la fila de
        // pr_idempotencia (ya cubierta por limpiarFilasDePrueba), tambien la pr_instancia creada.
        // v1 ya esta PUBLICADA (FlujoOnboardingPublicadoExtension corrio antes de este metodo).
        InstanciaVista instanciaVista = workflowEngine.crearInstancia(
                "ONBOARDING", new DatosOrigen("ref-test", "device-test", "127.0.0.1", "JUnit"));

        try {
            idempotencyService.ejecutar(
                    "TEST_CON_INSTANCIA", "clave-1", instanciaVista.instanciaId(), objectMapper.readTree("{\"g\":1}"),
                    () -> new IdempotentResult<>("ok", 200));

            PrIdempotencia fila = prIdempotenciaRepository.findByAlcanceAndClave("TEST_CON_INSTANCIA", "clave-1").orElseThrow();
            assertThat(fila.getInstancia()).isNotNull();
            assertThat(fila.getInstancia().getId()).isEqualTo(instanciaVista.instanciaId());
        } finally {
            // Cascada (ON DELETE CASCADE) se lleva tambien pr_nodo_instancia y pr_idempotencia.
            prInstanciaRepository.deleteById(instanciaVista.instanciaId());
        }
    }

    @Test
    void dosHilosConcurrentesConLaMismaClaveSoloUnoEjecuta() throws Exception {
        AtomicInteger invocaciones = new AtomicInteger();
        JsonNode peticion = objectMapper.readTree("{\"f\":1}");
        CountDownLatch salida = new CountDownLatch(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Callable<IdempotencyOutcome<String>> tarea = () -> {
            salida.countDown();
            salida.await(5, TimeUnit.SECONDS);
            return idempotencyService.ejecutar("TEST_CONCURRENCIA", "clave-1", null, peticion, () -> {
                invocaciones.incrementAndGet();
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return new IdempotentResult<>("resultado-concurrente", 200);
            });
        };

        try {
            Future<IdempotencyOutcome<String>> futuro1 = executor.submit(tarea);
            Future<IdempotencyOutcome<String>> futuro2 = executor.submit(tarea);

            IdempotencyOutcome<String> resultado1 = futuro1.get(10, TimeUnit.SECONDS);
            IdempotencyOutcome<String> resultado2 = futuro2.get(10, TimeUnit.SECONDS);

            assertThat(invocaciones.get())
                    .as("exactamente un hilo debio ejecutar el Supplier — el otro debio ver EN_PROCESO/REPETIDA")
                    .isEqualTo(1);

            List<IdempotencyOutcome.Estado> estados = List.of(resultado1.estado(), resultado2.estado());
            assertThat(estados).filteredOn(e -> e == IdempotencyOutcome.Estado.EJECUTADA).hasSize(1);
            assertThat(estados)
                    .filteredOn(e -> e != IdempotencyOutcome.Estado.EJECUTADA)
                    .singleElement()
                    .matches(e -> e == IdempotencyOutcome.Estado.EN_PROCESO || e == IdempotencyOutcome.Estado.REPETIDA);
        } finally {
            executor.shutdownNow();
        }
    }

    /** Replica el algoritmo de {@code IdempotencyService.sha256Hex} (privado) para plantar una fila con huella coincidente. */
    private String huellaDePrueba(JsonNode peticion) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(objectMapper.writeValueAsString(peticion).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }
}
