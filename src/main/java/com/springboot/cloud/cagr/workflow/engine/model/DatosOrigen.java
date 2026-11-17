package com.springboot.cloud.cagr.workflow.engine.model;

/**
 * Metadatos de origen de una peticion de creacion de instancia. Mapea 1:1
 * a las columnas homonimas de {@code pr_instancia}; ninguno es
 * obligatorio.
 */
public record DatosOrigen(String referenciaExterna, String deviceId, String ip, String userAgent) {
}
