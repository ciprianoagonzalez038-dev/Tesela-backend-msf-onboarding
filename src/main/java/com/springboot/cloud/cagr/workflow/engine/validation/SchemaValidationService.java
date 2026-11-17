package com.springboot.cloud.cagr.workflow.engine.validation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.networknt.schema.JsonNodePath;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;

/**
 * Valida payloads (entrada/salida de un paso) contra el JSON Schema
 * declarado en {@code wf_nodo.schema_entrada}/{@code schema_salida}.
 *
 * <p>Los schemas compilados se cachean por hash SHA-256 del texto del
 * schema: compilar en cada llamada es costoso y los schemas cambian solo
 * al publicar una version nueva del flujo.</p>
 *
 * <p>Los schemas ya sembrados no declaran {@code "$schema"}, asi que se
 * compilan siempre como draft-07 ({@link SpecVersion.VersionFlag#V7}) —
 * cubre sin problema los keywords que usan (type, required, properties,
 * pattern, format, maxLength, additionalProperties).</p>
 */
@Service
public class SchemaValidationService {

    private static final Logger log = LoggerFactory.getLogger(SchemaValidationService.class);

    private final JsonSchemaFactory schemaFactory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7);
    private final ConcurrentMap<String, JsonSchema> schemasCompilados = new ConcurrentHashMap<>();

    /** {@code schemaJson} nulo o en blanco: un nodo sin schema no restringe nada, la validacion pasa. */
    public ValidationOutcome validar(String schemaJson, JsonNode payload) {
        if (schemaJson == null || schemaJson.isBlank()) {
            return ValidationOutcome.ok();
        }
        JsonSchema schema = obtenerSchemaCompilado(schemaJson);
        Set<ValidationMessage> mensajes = schema.validate(payload == null ? NullNode.getInstance() : payload);
        if (mensajes.isEmpty()) {
            return ValidationOutcome.ok();
        }
        List<ValidationError> errores = mensajes.stream().map(this::mapear).toList();
        return ValidationOutcome.invalido(errores);
    }

    /** Usado por {@code FlowValidationService} (regla 13): confirma que el texto es JSON Schema compilable. */
    public boolean esSchemaCompilable(String schemaJson) {
        if (schemaJson == null || schemaJson.isBlank()) {
            return true;
        }
        try {
            obtenerSchemaCompilado(schemaJson);
            return true;
        } catch (RuntimeException e) {
            log.warn("Schema no compilable: {}", e.getMessage());
            return false;
        }
    }

    private JsonSchema obtenerSchemaCompilado(String schemaJson) {
        String clave = sha256(schemaJson);
        return schemasCompilados.computeIfAbsent(clave, k -> schemaFactory.getSchema(schemaJson));
    }

    private String sha256(String texto) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(texto.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en esta JVM", e);
        }
    }

    private ValidationError mapear(ValidationMessage vm) {
        String codigo = mapearCodigo(vm.getType());
        String campo = extraerCampo(vm);
        return new ValidationError(campo, codigo, mensajeEnEspanol(codigo));
    }

    /**
     * Formato de contrato publico de {@code campo}, SIEMPRE consistente sin importar el tipo
     * de violacion: nombre de propiedad sin prefijo "$", notacion con punto para anidamiento
     * ("contacto.correo"), y cadena vacia si la violacion es de nivel raiz y no corresponde a
     * ninguna propiedad concreta (nunca "$" — ver CLAUDE.md, "SchemaValidationService").
     *
     * <p><b>Regla, verificada empiricamente contra la libreria real (no solo por lectura del
     * javadoc de la libreria, que es ambiguo aqui):</b> cuando {@code getProperty()} viene
     * poblado, {@code getInstanceLocation()} apunta al objeto CONTENEDOR, no a la propiedad —
     * pasa con {@code required} (la propiedad falta, no puede haber una ubicacion propia para
     * algo que no existe) Y TAMBIEN con {@code additionalProperties} (la propiedad "extra" SI
     * existe en la instancia, pero la libreria igual reporta la ubicacion del objeto padre y
     * deja el nombre en {@code getProperty()} — confirmado con un JSON real, no es lo que
     * sugeriria una lectura superficial del comportamiento "obvio" de additionalProperties).
     * Para el resto de keywords (pattern, format, type, minLength, minimum, enum, ...),
     * {@code getProperty()} siempre es {@code null} y {@code getInstanceLocation()} ya apunta
     * directo al campo concreto. Por eso la regla NO distingue por {@code getType()} (evita
     * tener que enumerar a mano cada keyword que use este mecanismo, incluidos los que puedan
     * agregarse a futuro): simplemente prefiere {@code getProperty()} cuando esta poblado.</p>
     */
    private String extraerCampo(ValidationMessage vm) {
        String contenedor = normalizarRuta(vm.getInstanceLocation());
        String propiedad = vm.getProperty();
        if (propiedad != null && !propiedad.isBlank()) {
            return contenedor.isEmpty() ? propiedad : contenedor + "." + propiedad;
        }
        return contenedor;
    }

    /**
     * Convierte la ruta JSONPath cruda de la libreria ({@code "$"}, {@code "$.correo"},
     * {@code "$.contacto.correo"}) al formato de contrato publico: sin el {@code "$"} inicial,
     * notacion con punto para anidamiento, cadena vacia para la raiz.
     */
    private String normalizarRuta(JsonNodePath instanceLocation) {
        if (instanceLocation == null) {
            return "";
        }
        String ruta = instanceLocation.toString();
        if ("$".equals(ruta)) {
            return "";
        }
        return ruta.startsWith("$.") ? ruta.substring(2) : ruta;
    }

    private String mapearCodigo(String keyword) {
        if (keyword == null) {
            return "INVALID";
        }
        return switch (keyword) {
            case "required" -> "REQUIRED";
            case "pattern" -> "PATTERN";
            case "format" -> "FORMAT";
            case "type" -> "TYPE";
            case "additionalProperties" -> "ADDITIONAL_PROPERTY";
            case "minLength" -> "MIN_LENGTH";
            case "maxLength" -> "MAX_LENGTH";
            case "minimum" -> "MINIMUM";
            case "maximum" -> "MAXIMUM";
            case "enum" -> "ENUM";
            default -> keyword.toUpperCase(Locale.ROOT);
        };
    }

    private String mensajeEnEspanol(String codigo) {
        return switch (codigo) {
            case "REQUIRED" -> "El campo es obligatorio";
            case "PATTERN" -> "El valor no cumple el formato esperado";
            case "FORMAT" -> "El valor no tiene un formato valido";
            case "TYPE" -> "El tipo de dato no es el esperado";
            case "ADDITIONAL_PROPERTY" -> "El campo no esta permitido";
            case "MIN_LENGTH" -> "El valor es demasiado corto";
            case "MAX_LENGTH" -> "El valor es demasiado largo";
            case "MINIMUM" -> "El valor es menor al minimo permitido";
            case "MAXIMUM" -> "El valor es mayor al maximo permitido";
            case "ENUM" -> "El valor no esta entre los valores permitidos";
            default -> "El valor no es valido";
        };
    }
}
