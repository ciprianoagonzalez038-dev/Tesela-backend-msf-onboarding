package com.springboot.cloud.cagr.workflow.web.dto;

import java.util.List;

/**
 * Estructura completa de etapas de la version del flujo que una instancia esta ejecutando —
 * para que el cliente construya un stepper dinamico sin hardcodear la cantidad de pasos por
 * etapa (ver {@code GET /instancias/{instanciaId}/estructura}).
 *
 * <p>Estatica durante toda la vida de la instancia (una version publicada es inmutable, ver
 * CLAUDE.md "Versionado de flujos") — pensada para pedirse UNA sola vez y cachearse del lado
 * cliente. La posicion ACTUAL del usuario dentro de esta estructura sigue viniendo, como antes,
 * en {@code PasoResponse.progreso} de cada respuesta de paso (indiceActual/codigoGrupo) — este
 * DTO deliberadamente no repite esa informacion.</p>
 *
 * @param codigoFlujo codigo de {@code wf_flujo} (ej. {@code ONBOARDING})
 * @param version numero de version que la instancia esta ejecutando — no necesariamente la
 *         version PUBLICADA actual
 * @param etapas etapas en orden de aparicion en el arbol
 */
public record EstructuraFlujoResponse(String codigoFlujo, int version, List<EtapaEstructuraResponse> etapas) {
}
