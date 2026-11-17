package com.springboot.cloud.cagr.workflow.engine.model;

/**
 * Una etapa (nodo GRUPO de primer nivel bajo la raiz) dentro de {@link EstructuraFlujo}.
 *
 * @param codigo codigo del nodo GRUPO (ej. {@code CONTACTO})
 * @param nombre nombre legible del GRUPO
 * @param totalPasos cantidad de nodos {@code PASO} hijos directos de este GRUPO
 */
public record EtapaFlujo(String codigo, String nombre, int totalPasos) {
}
