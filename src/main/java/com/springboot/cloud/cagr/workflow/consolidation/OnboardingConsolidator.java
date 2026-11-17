package com.springboot.cloud.cagr.workflow.consolidation;

import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.cloud.cagr.workflow.consolidation.payload.OnboardingPayload;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

/**
 * {@link ProcessConsolidator} del flujo {@code ONBOARDING}. Tipa el payload
 * consolidado contra {@link OnboardingPayload} y lo valida con
 * {@code jakarta.validation} antes de considerar cualquier envio a
 * ms-usuario.
 */
@Component
public class OnboardingConsolidator implements ProcessConsolidator {

    private static final String FLUJO_CODIGO = "ONBOARDING";

    private static final Logger log = LoggerFactory.getLogger(OnboardingConsolidator.class);

    /**
     * Copia INDEPENDIENTE del {@code ObjectMapper} compartido de la aplicacion, con
     * {@code FAIL_ON_UNKNOWN_PROPERTIES} habilitado — nunca se muta en sitio el bean
     * {@code ObjectMapper} original: lo usan {@code SchemaValidationService} y el resto
     * del motor, y cambiar sus features globalmente alteraria su comportamiento de
     * deserializacion en todo el microservicio.
     */
    private final ObjectMapper bindingMapper;
    private final Validator validator;

    public OnboardingConsolidator(ObjectMapper objectMapper, Validator validator) {
        this.bindingMapper = objectMapper.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.validator = validator;
    }

    @Override
    public String flujoCodigo() {
        return FLUJO_CODIGO;
    }

    @Override
    public ConsolidationResult consolidar(JsonNode payload, String instanciaId, JsonNode entidadesPrevias) {
        OnboardingPayload tipado;
        try {
            tipado = bindingMapper.convertValue(payload, OnboardingPayload.class);
        } catch (IllegalArgumentException e) {
            return ConsolidationResult.fallo("El payload consolidado no tiene la forma esperada: " + e.getMessage());
        }

        Set<ConstraintViolation<OnboardingPayload>> violaciones = validator.validate(tipado);
        if (!violaciones.isEmpty()) {
            String detalle = violaciones.stream()
                    .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                    .collect(Collectors.joining("; "));
            return ConsolidationResult.fallo(detalle);
        }

        // TODO: llamar a ms-usuario para crear el usuario real a partir de 'tipado'. Debe seguir
        // el patron de ListadoLookupAdapter (ms-usuario): RestClient.Builder @LoadBalanced apuntando
        // a http://ms-usuario (nombre logico resuelto via Eureka, nunca URL literal) + circuit breaker
        // Resilience4j. Requiere agregar spring-cloud-starter-circuitbreaker-resilience4j al pom.xml,
        // lo cual NO se hace en este prompt. 'entidadesPrevias' (vacio en el primer intento) debe
        // usarse para decidir upsert en vez de duplicar si esta es la segunda vez que se llama tras
        // un fallo parcial.
        log.info("ONBOARDING: payload consolidado validado para instancia '{}': {}", instanciaId, tipado);

        return ConsolidationResult.exito(bindingMapper.createObjectNode());
    }
}
