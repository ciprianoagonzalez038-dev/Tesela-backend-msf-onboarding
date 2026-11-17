package com.springboot.cloud.cagr.workflow.web.admin.dto;

/** Fila de {@code pr_nodo_instancia} con intentos anomalos, ver {@code AdminAnomaliaController}. */
public record AnomaliaNodoDto(String instanciaId, String codigoNodo, int intentos) {
}
