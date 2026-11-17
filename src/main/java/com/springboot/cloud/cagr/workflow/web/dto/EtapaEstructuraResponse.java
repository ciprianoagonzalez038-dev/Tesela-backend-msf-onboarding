package com.springboot.cloud.cagr.workflow.web.dto;

/**
 * Una etapa dentro de {@link EstructuraFlujoResponse} — mismo shape que
 * {@code engine.model.EtapaFlujo}, como DTO de API propio (nunca se expone un objeto del motor
 * directamente).
 *
 * @param codigo codigo del nodo GRUPO (ej. {@code CONTACTO}) — nunca el id numerico de {@code wf_nodo}
 * @param nombre nombre legible de la etapa
 * @param totalPasos cantidad de pasos que tiene esta etapa
 */
public record EtapaEstructuraResponse(String codigo, String nombre, int totalPasos) {
}
