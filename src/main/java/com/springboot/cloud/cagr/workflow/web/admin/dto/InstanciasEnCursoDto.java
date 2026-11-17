package com.springboot.cloud.cagr.workflow.web.admin.dto;

/**
 * Cuenta de instancias sin completar de una version -- expone
 * {@code PrInstanciaRepository.countByFlujoVersionIdAndCompletadoEnIsNull}, hasta ahora uso
 * interno exclusivo de {@code NodoAdminService}.
 */
public record InstanciasEnCursoDto(long enCurso) {
}
