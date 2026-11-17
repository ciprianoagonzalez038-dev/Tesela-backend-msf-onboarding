package com.springboot.cloud.cagr.workflow.engine.model;

import java.util.List;

/**
 * Estructura completa de etapas de la version de un flujo que una instancia concreta esta
 * ejecutando — para que el cliente construya un stepper dinamico en vez de hardcodear un mapa
 * estatico de grupos. No es un DTO de API — eso se construye en una capa posterior a partir de
 * este objeto (ver {@code web.dto.EstructuraFlujoResponse}).
 *
 * @param codigoFlujo codigo de {@code wf_flujo} (ej. {@code ONBOARDING})
 * @param version numero de version de {@code wf_flujo_version} — la que la instancia esta
 *         ejecutando, NO necesariamente la version PUBLICADA actual (ver
 *         {@code WorkflowEngine.obtenerEstructura})
 * @param etapas etapas (nodos GRUPO de primer nivel bajo la raiz), en orden de aparicion en el arbol
 */
public record EstructuraFlujo(String codigoFlujo, int version, List<EtapaFlujo> etapas) {
}
