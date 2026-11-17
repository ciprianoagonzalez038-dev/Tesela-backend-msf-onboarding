package com.springboot.cloud.cagr.workflow.engine;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.config.ConfigKeys;
import com.springboot.cloud.cagr.workflow.config.ConfigService;

/**
 * Propiedades del tope de intentos por paso, resueltas en vivo desde {@link ConfigService}
 * via las claves {@code PASO_*} de {@link ConfigKeys}. Usadas por {@link WorkflowEngine#enviarPaso}
 * para rechazar un reenvio una vez que {@code pr_nodo_instancia.intentos} alcanza
 * {@code maxIntentos} (ver CLAUDE.md, "Desborde del contador de intentos") y para decidir
 * cuando emitir un WARN de alerta temprana ({@code umbralAlertaIntentos}).
 */
@Component
public class WorkflowStepProperties {

    private final ConfigService configService;

    public WorkflowStepProperties(ConfigService configService) {
        this.configService = configService;
    }

    /** Tope duro de intentos por fila de pr_nodo_instancia; superarlo rechaza el envio con 429. */
    public int getMaxIntentos() {
        return configService.getInt(ConfigKeys.PASO_MAX_INTENTOS);
    }

    /** Umbral (por debajo del tope duro) a partir del cual se emite un WARN de alerta temprana. */
    public int getUmbralAlertaIntentos() {
        return configService.getInt(ConfigKeys.PASO_UMBRAL_ALERTA_INTENTOS);
    }
}
