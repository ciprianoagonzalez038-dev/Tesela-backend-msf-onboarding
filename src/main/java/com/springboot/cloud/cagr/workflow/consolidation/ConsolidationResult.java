package com.springboot.cloud.cagr.workflow.consolidation;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Resultado de un intento de consolidacion, tanto de un
 * {@link ProcessConsolidator} individual como de
 * {@link ConsolidationService#consolidar(String)} (que reusa este mismo
 * tipo para el resultado global).
 *
 * @param exitosa si la consolidacion se completo sin errores
 * @param entidadesCreadas mapa de IDs generados en las tablas destino (ej. {@code {"usuario": 4471}});
 *         vacio si {@code exitosa} es {@code false} o si la implementacion todavia no crea nada real
 * @param errorDetalle detalle del fallo (validacion, bind, o cualquier otro); {@code null} si {@code exitosa}
 */
public record ConsolidationResult(boolean exitosa, JsonNode entidadesCreadas, String errorDetalle) {

    public static ConsolidationResult exito(JsonNode entidadesCreadas) {
        return new ConsolidationResult(true, entidadesCreadas, null);
    }

    public static ConsolidationResult fallo(String errorDetalle) {
        return new ConsolidationResult(false, null, errorDetalle);
    }
}
