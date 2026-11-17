package com.springboot.cloud.cagr.workflow.engine.action;

import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;

/**
 * Datos que el motor entrega a un {@link StepActionHandler} al despacharlo.
 *
 * @param instanciaId id de la {@code pr_instancia}
 * @param nodoInstanciaId id de la fila vigente de {@code pr_nodo_instancia}
 * @param nodo el {@code wf_nodo} sobre el que se dispara la accion
 * @param configAccion {@code wf_nodo_accion.config_json} parseado; puede ser {@code null}
 * @param salidaPaso salida enviada por el cliente para este paso; {@code null} si aun no se envio (ej. en AL_ENTRAR)
 * @param contexto salidas de pasos anteriores de la misma instancia, indexadas por {@code codigo} de nodo (plano,
 *         no fusionado por {@code target_path}; el documento fusionado completo, para handlers que necesitan ver
 *         TODA la instancia, lo calcula {@code PayloadAssembler.ensamblar} de forma independiente — ver
 *         {@code consolidation/})
 * @param entradaResuelta {@code mapeo_entrada} de {@code nodo.configJson} ya resuelto contra el documento
 *         fusionado — la MISMA resolucion que {@code WorkflowEngine.construirEntradaJson} calcula para
 *         {@code pr_nodo_instancia.entrada_json}, pero disponible YA en {@code AL_ENTRAR}: ese campo de base de
 *         datos todavia esta {@code NULL} en ese momento (se persiste despues, en {@code construirPasoVista}).
 *         Objeto vacio si el nodo no declara {@code mapeo_entrada}.
 */
public record ActionContext(
        String instanciaId,
        Long nodoInstanciaId,
        WfNodo nodo,
        JsonNode configAccion,
        JsonNode salidaPaso,
        Map<String, JsonNode> contexto,
        JsonNode entradaResuelta) {
}
