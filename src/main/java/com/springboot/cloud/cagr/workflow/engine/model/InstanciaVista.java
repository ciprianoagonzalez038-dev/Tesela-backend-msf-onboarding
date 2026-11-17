package com.springboot.cloud.cagr.workflow.engine.model;

import java.time.LocalDateTime;

/** Vista de una {@code pr_instancia} recien creada, con su paso actual anidado. */
public record InstanciaVista(
        String instanciaId,
        String codigoFlujo,
        Long flujoVersionId,
        String estadoCodigo,
        LocalDateTime creadoEn,
        LocalDateTime expiraEn,
        PasoVista pasoActual) {
}
