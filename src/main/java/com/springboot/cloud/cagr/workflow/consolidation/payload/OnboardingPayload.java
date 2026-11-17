package com.springboot.cloud.cagr.workflow.consolidation.payload;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Forma tipada del payload consolidado del flujo {@code ONBOARDING}, tal
 * como lo produce {@code PayloadAssembler.ensamblar(...)} sobre el seed v1
 * (target_path {@code $.contacto} de {@code DATOS_CONTACTO} y
 * {@code $.seguridad} de {@code CONSENTIMIENTO_BIOMETRICO} — ver
 * {@code schema_salida} de ambos nodos). Especifico del proceso: vive junto
 * a {@code OnboardingConsolidator}, no en el paquete generico de
 * consolidacion.
 */
public record OnboardingPayload(
        @Valid @NotNull Contacto contacto,
        @Valid @NotNull Seguridad seguridad) {

    public record Contacto(
            @NotBlank @Email String correo,
            @NotBlank String indicativo,
            @NotBlank String telefono) {
    }

    public record Seguridad(
            @NotNull Boolean otorgado) {
    }
}
