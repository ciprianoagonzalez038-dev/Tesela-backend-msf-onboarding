package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.time.LocalDateTime;

/** Resumen de una {@code wf_flujo_version} para listados administrativos. Nunca expone la entidad JPA. */
public record VersionResumenDto(
        Long id,
        Integer version,
        String estado,
        String notasCambio,
        String creadoPor,
        LocalDateTime creadoEn,
        String publicadoPor,
        LocalDateTime publicadoEn) {
}
