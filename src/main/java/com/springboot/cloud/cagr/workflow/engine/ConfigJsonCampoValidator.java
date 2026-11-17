package com.springboot.cloud.cagr.workflow.engine;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfTipoPasoCampo;
import com.springboot.cloud.cagr.workflow.exception.NodoOperacionInvalidaException;
import com.springboot.cloud.cagr.workflow.repository.WfTipoPasoCampoRepository;

/**
 * Valida, al crear o editar un nodo PASO, que {@code config_json} cumpla lo que {@code
 * wf_tipo_paso_campo} declara para su {@code renderKey}: campos obligatorios presentes, tipo
 * de dato correcto. Rechazo duro (400, via {@link NodoOperacionInvalidaException}) -- a
 * diferencia de R20/R21 de {@code FlowValidationService} (warnings de publicacion), esto se
 * corre en el momento de guardar el nodo, no al publicar: un {@code config_json} incompleto
 * para un tipo conocido es un error de captura, no una decision de negocio postergable.
 *
 * <p>Solo valida los campos DECLARADOS -- no rechaza rutas adicionales presentes en {@code
 * config_json} (ej. {@code target_path}/{@code mapeo_entrada}/{@code claves_identidad}, que
 * son wiring estructural del motor, no campos de formulario del wizard).</p>
 */
@Component
public class ConfigJsonCampoValidator {

    private final WfTipoPasoCampoRepository wfTipoPasoCampoRepository;
    private final CatalogService catalogService;

    public ConfigJsonCampoValidator(WfTipoPasoCampoRepository wfTipoPasoCampoRepository, CatalogService catalogService) {
        this.wfTipoPasoCampoRepository = wfTipoPasoCampoRepository;
        this.catalogService = catalogService;
    }

    public void validar(Long tipoPasoId, JsonNode configJson) {
        for (WfTipoPasoCampo campo : wfTipoPasoCampoRepository.findByTipoPasoIdOrderByOrdenAsc(tipoPasoId)) {
            JsonNode valor = leerRuta(configJson, campo.getRutaConfig());
            boolean presente = valor != null && !valor.isNull();

            if (Boolean.TRUE.equals(campo.getObligatorio()) && !presente) {
                throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.CONFIG_JSON_INVALIDO,
                        "El campo obligatorio '" + campo.getRutaConfig() + "' (" + campo.getEtiqueta()
                                + ") falta en config_json");
            }
            if (presente) {
                validarTipoDato(campo, valor);
            }
        }
    }

    private void validarTipoDato(WfTipoPasoCampo campo, JsonNode valor) {
        String tipoDato = catalogService.codigoPorId(campo.getTipoDatoId());
        boolean tipoOk = switch (tipoDato) {
            case CatalogCodes.TEXTO, CatalogCodes.CLAVE_I18N, CatalogCodes.SELECCION -> valor.isTextual();
            case CatalogCodes.NUMERO -> valor.isNumber();
            case CatalogCodes.BOOLEANO -> valor.isBoolean();
            default -> true;
        };
        if (!tipoOk) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.CONFIG_JSON_INVALIDO,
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
