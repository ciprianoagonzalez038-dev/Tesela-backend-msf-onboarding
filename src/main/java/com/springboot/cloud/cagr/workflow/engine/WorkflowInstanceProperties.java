package com.springboot.cloud.cagr.workflow.engine;

import java.util.List;

import org.springframework.stereotype.Component;

import com.springboot.cloud.cagr.workflow.config.ConfigKeys;
import com.springboot.cloud.cagr.workflow.config.ConfigService;

/**
 * Propiedades de ejecucion de instancias, resueltas en vivo desde {@link ConfigService}
 * (ms-parametrizacion) via las claves {@code INSTANCIA_*} de {@link ConfigKeys} — antes
 * cargadas una sola vez al arranque vía {@code @ConfigurationProperties}, ahora cada getter
 * consulta la configuración vigente en el momento de la llamada. Firma pública sin cambios: nada de lo
 * que inyecta esta clase (ver {@code WorkflowEngine}, {@code InstanceRestartService},
 * {@code TerminalStateResolver}) necesitó modificarse.
 */
@Component
public class WorkflowInstanceProperties {

    private final ConfigService configService;

    public WorkflowInstanceProperties(ConfigService configService) {
        this.configService = configService;
    }

    /** Horas de vigencia de una instancia desde su creacion, si no se completa antes. */
    public long getTtlHours() {
        return configService.getDuration(ConfigKeys.INSTANCIA_TTL_HORAS).toHours();
    }

    /**
     * Codigos (dentro del catalogo de estados propio de CADA {@code wf_flujo}, resuelto via
     * {@code catalogoEstadosRootId}) que cuentan como estado TERMINAL de una instancia — usados
     * por los jobs de expiracion/purga y por el reinicio de proceso ({@code TerminalStateResolver}).
     */
    public List<String> getEstadosTerminales() {
        return configService.getList(ConfigKeys.INSTANCIA_ESTADOS_TERMINALES);
    }

    /** Codigo de estado que {@code InstanceRestartService} usa para marcar una instancia reemplazada. */
    public String getEstadoReemplazada() {
        return configService.getString(ConfigKeys.INSTANCIA_ESTADO_REEMPLAZADA);
    }

    /** Codigo de estado que {@code WorkflowEngine.expirarLoteInstanciasVencidas} usa al vencer el TTL. */
    public String getEstadoExpirada() {
        return configService.getString(ConfigKeys.INSTANCIA_ESTADO_EXPIRADA);
    }
}
