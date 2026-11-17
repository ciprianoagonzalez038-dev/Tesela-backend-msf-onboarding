package com.springboot.cloud.cagr.workflow.engine;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfTipoAccionCampo;
import com.springboot.cloud.cagr.workflow.exception.NodoOperacionInvalidaException;
import com.springboot.cloud.cagr.workflow.repository.WfTipoAccionCampoRepository;

/**
 * Valida, al crear o editar una {@code wf_nodo_accion}, que su {@code config_json} cumpla lo que
 * {@code wf_tipo_accion_campo} declara para su {@code handlerKey} -- hermana estructural de
 * {@link ConfigJsonCampoValidator} (mismo algoritmo, mismo criterio de rechazo duro en el
 * momento de guardar). No se unifica en una sola clase: {@code WfTipoPasoCampo}/{@code
 * WfTipoAccionCampo} son tipos JPA sin interfaz comun -- mismo criterio que {@code TipoPasoDto}/
 * {@code TipoAccionDto} ya son DTOs paralelos, no unificados (ver CLAUDE.md, "CRUD de
 * acciones").
 */
@Component
public class ConfigJsonAccionCampoValidator {

    private final WfTipoAccionCampoRepository wfTipoAccionCampoRepository;
    private final CatalogService catalogService;

    public ConfigJsonAccionCampoValidator(
            WfTipoAccionCampoRepository wfTipoAccionCampoRepository, CatalogService catalogService) {
        this.wfTipoAccionCampoRepository = wfTipoAccionCampoRepository;
        this.catalogService = catalogService;
    }

    public void validar(Long tipoAccionId, JsonNode configJson) {
        for (WfTipoAccionCampo campo : wfTipoAccionCampoRepository.findByTipoAccionIdOrderByOrdenAsc(tipoAccionId)) {
            JsonNode valor = leerRuta(configJson, campo.getRutaConfig());
            boolean presente = valor != null && !valor.isNull();

            if (Boolean.TRUE.equals(campo.getObligatorio()) && !presente) {
                throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.CONFIG_JSON_ACCION_INVALIDO,
                        "El campo obligatorio '" + campo.getRutaConfig() + "' (" + campo.getEtiqueta()
                                + ") falta en config_json");
            }
            if (presente) {
                validarTipoDato(campo, valor);
            }
        }
    }

    private void validarTipoDato(WfTipoAccionCampo campo, JsonNode valor) {
        String tipoDato = catalogService.codigoPorId(campo.getTipoDatoId());
        boolean tipoOk = switch (tipoDato) {
            case CatalogCodes.TEXTO, CatalogCodes.CLAVE_I18N, CatalogCodes.SELECCION -> valor.isTextual();
            case CatalogCodes.NUMERO -> valor.isNumber();
            case CatalogCodes.BOOLEANO -> valor.isBoolean();
            default -> true;
        };
        if (!tipoOk) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.CONFIG_JSON_ACCION_INVALIDO,
                    "El campo '" + campo.getRutaConfig() + "' (" + campo.getEtiqueta() + ") deberia ser de tipo "
                            + tipoDato + " pero el valor en config_json no lo es");
        }
    }

    private JsonNode leerRuta(JsonNode raiz, String rutaPunto) {
        JsonNode actual = raiz;
        for (String parte : rutaPunto.split("\\.")) {
            if (actual == null) {
                return null;
            }
            actual = actual.get(parte);
        }
        return actual;
    }
}
