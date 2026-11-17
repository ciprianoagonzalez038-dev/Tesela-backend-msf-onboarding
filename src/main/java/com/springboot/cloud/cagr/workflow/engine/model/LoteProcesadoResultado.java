package com.springboot.cloud.cagr.workflow.engine.model;

/**
 * Resultado de procesar UN lote en un job de expiracion
 * ({@code WorkflowEngine.expirarLoteInstanciasVencidas}/{@code expirarLotePasosVencidos}).
 *
 * @param procesadas filas del lote a las que se les aplico la transicion de estado (siempre
 *         ocurre, el TTL vencio independientemente de si el despacho de accion funciono)
 * @param accionesFallidas cuantas de esas filas tuvieron un fallo en el despacho de
 *         AL_EXPIRAR/AL_FALLAR (efecto secundario; no revierte la transicion de estado)
 */
public record LoteProcesadoResultado(int procesadas, int accionesFallidas) {

    public static final LoteProcesadoResultado VACIO = new LoteProcesadoResultado(0, 0);
}
