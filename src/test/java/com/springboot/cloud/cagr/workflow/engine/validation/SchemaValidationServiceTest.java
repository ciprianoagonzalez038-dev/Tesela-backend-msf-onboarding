package com.springboot.cloud.cagr.workflow.engine.validation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Unitario puro (sin {@code @SpringBootTest}): {@link SchemaValidationService}
 * no tiene dependencias de Spring, solo de la libreria de validacion.
 */
class SchemaValidationServiceTest {

    private static final String SCHEMA = """
            {
              "type": "object",
              "required": ["nombre"],
              "properties": {
                "nombre": { "type": "string", "pattern": "^[A-Za-z]+$" }
              },
              "additionalProperties": false
            }
            """;

    /** Anida "correo" (required) y "edad" (format/pattern) dentro de "contacto", para probar la notacion con punto. */
    private static final String SCHEMA_ANIDADO = """
            {
              "type": "object",
              "properties": {
                "contacto": {
                  "type": "object",
                  "required": ["correo"],
                  "properties": {
                    "correo": { "type": "string", "format": "email" }
                  }
                }
              }
            }
            """;

    private static final String SCHEMA_FORMATO = """
            {
              "type": "object",
              "properties": {
                "correo": { "type": "string", "format": "email" }
              }
            }
            """;

    private final SchemaValidationService service = new SchemaValidationService();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void schemaNuloOEnBlancoSiemprePasa() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"cualquiera\":\"cosa\"}");

        assertThat(service.validar(null, payload).valido()).isTrue();
        assertThat(service.validar("", payload).valido()).isTrue();
        assertThat(service.validar("   ", payload).valido()).isTrue();
    }

    @Test
    void payloadValidoPasa() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"nombre\":\"Juan\"}");

        ValidationOutcome outcome = service.validar(SCHEMA, payload);

        assertThat(outcome.valido()).isTrue();
        assertThat(outcome.errores()).isEmpty();
    }

    @Test
    void campoFaltanteFallaConCodigoRequired() throws Exception {
        JsonNode payload = objectMapper.readTree("{}");

        ValidationOutcome outcome = service.validar(SCHEMA, payload);

        assertThat(outcome.valido()).isFalse();
        assertThat(outcome.errores())
                .anySatisfy(e -> {
                    assertThat(e.codigo()).isEqualTo("REQUIRED");
                    assertThat(e.campo()).isEqualTo("nombre");
                    assertThat(e.mensaje()).isEqualTo("El campo es obligatorio");
                });
    }

    @Test
    void campoRequeridoAnidadoUsaNotacionConPuntoSinPrefijoDolar() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"contacto\":{}}");

        ValidationOutcome outcome = service.validar(SCHEMA_ANIDADO, payload);

        assertThat(outcome.valido()).isFalse();
        assertThat(outcome.errores())
                .anySatisfy(e -> {
                    assertThat(e.codigo()).isEqualTo("REQUIRED");
                    assertThat(e.campo()).isEqualTo("contacto.correo");
                });
    }

    @Test
    void patronIncorrectoFallaConCodigoPatternYCampoSinPrefijoDolar() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"nombre\":\"123\"}");

        ValidationOutcome outcome = service.validar(SCHEMA, payload);

        assertThat(outcome.valido()).isFalse();
        assertThat(outcome.errores())
                .anySatisfy(e -> {
                    assertThat(e.codigo()).isEqualTo("PATTERN");
                    assertThat(e.campo()).isEqualTo("nombre");
                    assertThat(e.mensaje()).isEqualTo("El valor no cumple el formato esperado");
                });
    }

    @Test
    void formatoInvalidoFallaConCodigoFormatYCampoSinPrefijoDolar() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"correo\":\"no-es-un-correo\"}");

        ValidationOutcome outcome = service.validar(SCHEMA_FORMATO, payload);

        assertThat(outcome.valido()).isFalse();
        assertThat(outcome.errores())
                .anySatisfy(e -> {
                    assertThat(e.codigo()).isEqualTo("FORMAT");
                    assertThat(e.campo()).isEqualTo("correo");
                    assertThat(e.mensaje()).isEqualTo("El valor no tiene un formato valido");
                });
    }

    @Test
    void propiedadAdicionalFallaConCodigoAdditionalPropertyYCampoSinPrefijoDolar() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"nombre\":\"Juan\",\"extra\":\"no permitido\"}");

        ValidationOutcome outcome = service.validar(SCHEMA, payload);

        assertThat(outcome.valido()).isFalse();
        assertThat(outcome.errores())
                .anySatisfy(e -> {
                    assertThat(e.codigo()).isEqualTo("ADDITIONAL_PROPERTY");
                    assertThat(e.campo()).isEqualTo("extra");
                    assertThat(e.mensaje()).isEqualTo("El campo no esta permitido");
                });
    }

    @Test
    void propiedadAdicionalAnidadaUsaNotacionConPunto() throws Exception {
        // La libreria reporta la ubicacion del OBJETO CONTENEDOR para additionalProperties,
        // igual que hace con required -- no del campo extra en si (verificado empiricamente,
        // no es lo que sugeriria una lectura superficial del comportamiento "obvio" de
        // additionalProperties). Sin este caso, extraerCampo podria "arreglar" required y
        // dejar additionalProperties anidado roto sin que ningun test lo note.
        String schema = """
                {
                  "type": "object",
                  "properties": {
                    "contacto": {
                      "type": "object",
                      "properties": { "correo": { "type": "string" } },
                      "additionalProperties": false
                    }
                  }
                }
                """;
        JsonNode payload = objectMapper.readTree("{\"contacto\":{\"correo\":\"a@b.com\",\"extra\":\"x\"}}");

        ValidationOutcome outcome = service.validar(schema, payload);

        assertThat(outcome.valido()).isFalse();
        assertThat(outcome.errores())
                .anySatisfy(e -> {
                    assertThat(e.codigo()).isEqualTo("ADDITIONAL_PROPERTY");
                    assertThat(e.campo()).isEqualTo("contacto.extra");
                });
    }

    @Test
    void violacionDeNivelRaizUsaCadenaVaciaComoCampoNuncaElSignoPesos() throws Exception {
        // El schema exige un objeto; el payload es un array -- la violacion de "type" es de
        // nivel raiz, no corresponde a ninguna propiedad concreta.
        JsonNode payload = objectMapper.readTree("[1,2,3]");

        ValidationOutcome outcome = service.validar(SCHEMA, payload);

        assertThat(outcome.valido()).isFalse();
        assertThat(outcome.errores())
                .anySatisfy(e -> {
                    assertThat(e.codigo()).isEqualTo("TYPE");
                    assertThat(e.campo()).isEqualTo("");
                });
    }

    @Test
    void erroresMixtosEnLaMismaValidacionUsanElMismoFormatoDeCampo() throws Exception {
        // Mismo escenario reportado por el cliente: un REQUIRED (indicativo ausente) y un
        // FORMAT (correo invalido) en la misma peticion -- antes de la correccion, campo salia
        // "indicativo" (nombre plano) para uno y "$.correo" (ruta JsonPath) para el otro.
        String schema = """
                {
                  "type": "object",
                  "required": ["correo", "indicativo"],
                  "properties": {
                    "correo": { "type": "string", "format": "email" },
                    "indicativo": { "type": "string" }
                  }
                }
                """;
        JsonNode payload = objectMapper.readTree("{\"correo\":\"no-es-un-correo\"}");

        ValidationOutcome outcome = service.validar(schema, payload);

        assertThat(outcome.valido()).isFalse();
        assertThat(outcome.errores()).hasSize(2);
        assertThat(outcome.errores())
                .extracting("campo")
                .containsExactlyInAnyOrder("correo", "indicativo");
        assertThat(outcome.errores())
                .noneMatch(e -> e.campo().startsWith("$"));
    }

    @Test
    void esSchemaCompilableDetectaSchemaInvalido() {
        assertThat(service.esSchemaCompilable(null)).isTrue();
        assertThat(service.esSchemaCompilable(SCHEMA)).isTrue();
        assertThat(service.esSchemaCompilable("{ esto no es json valido")).isFalse();
    }
}
