package com.springboot.cloud.cagr.workflow.consolidation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

/**
 * JUnit puro (sin Spring): {@link OnboardingConsolidator} solo depende de un
 * {@code ObjectMapper} y un {@code Validator} de Bean Validation, ambos
 * construibles directamente.
 */
class OnboardingConsolidatorTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final OnboardingConsolidator consolidador = new OnboardingConsolidator(objectMapper, VALIDATOR);

    @Test
    void payloadValidoProduceExito() throws Exception {
        JsonNode payload = objectMapper.readTree(
                "{\"contacto\":{\"correo\":\"a@b.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"},"
                        + "\"seguridad\":{\"otorgado\":true}}");

        ConsolidationResult resultado = consolidador.consolidar(payload, "instancia-test", objectMapper.createObjectNode());

        assertThat(resultado.exitosa()).isTrue();
        assertThat(resultado.errorDetalle()).isNull();
    }

    @Test
    void campoDesconocidoFallaElBind() throws Exception {
        JsonNode payload = objectMapper.readTree(
                "{\"contacto\":{\"correo\":\"a@b.com\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\",\"extra\":\"x\"},"
                        + "\"seguridad\":{\"otorgado\":true}}");

        ConsolidationResult resultado = consolidador.consolidar(payload, "instancia-test", objectMapper.createObjectNode());

        assertThat(resultado.exitosa()).isFalse();
        assertThat(resultado.errorDetalle()).isNotBlank();
    }

    @Test
    void correoInvalidoFallaLaValidacion() throws Exception {
        JsonNode payload = objectMapper.readTree(
                "{\"contacto\":{\"correo\":\"no-es-un-correo\",\"indicativo\":\"+57\",\"telefono\":\"3001234567\"},"
                        + "\"seguridad\":{\"otorgado\":true}}");

        ConsolidationResult resultado = consolidador.consolidar(payload, "instancia-test", objectMapper.createObjectNode());

        assertThat(resultado.exitosa()).isFalse();
        assertThat(resultado.errorDetalle()).contains("correo");
    }

    @Test
    void campoFaltanteFallaLaValidacion() throws Exception {
        JsonNode payload = objectMapper.readTree(
                "{\"contacto\":{\"correo\":\"a@b.com\",\"indicativo\":\"+57\"},\"seguridad\":{\"otorgado\":true}}");

        ConsolidationResult resultado = consolidador.consolidar(payload, "instancia-test", objectMapper.createObjectNode());

        assertThat(resultado.exitosa()).isFalse();
        assertThat(resultado.errorDetalle()).isNotBlank();
    }
}
