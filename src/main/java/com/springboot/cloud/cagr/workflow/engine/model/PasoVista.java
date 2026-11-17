package com.springboot.cloud.cagr.workflow.engine.model;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Vista del paso (nodo PASO) actual de una instancia: lo que un cliente
 * necesita para renderizar la pantalla y enviar su resultado. No es un DTO
 * de API — eso se construye en una capa posterior a partir de este objeto.
 *
 * @param indicePaso posicion 1-based del paso actual entre los {@code PASO} del flujo
 * @param totalPasos total de nodos {@code PASO} del flujo
 * @param codigoGrupo codigo del nodo GRUPO padre directo (ej. {@code CONTACTO} para {@code DATOS_CONTACTO});
 *         {@code null} si el PASO no tiene padre (no deberia ocurrir en un flujo publicado, ver regla R1)
 * @param nombreGrupo nombre legible del mismo GRUPO padre — el stepper del frontend los necesita
 */
public record PasoVista(
        Long nodoInstanciaId,
        String codigoNodo,
        String nombreNodo,
        String renderKey,
        JsonNode configJson,
        JsonNode entradaJson,
        boolean asincrono,
        int indicePaso,
        int totalPasos,
        String estadoNodoCodigo,
        String codigoGrupo,
        String nombreGrupo) {
}
