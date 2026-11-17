package com.springboot.cloud.cagr.workflow.exception;

/**
 * Rechazo duro (400) de una operacion del CRUD de nodos ({@code WfNodoArbolService}/
 * {@code NodoAdminService}) o del CRUD de acciones ({@code AccionAdminService}) que corrompería
 * el arbol o violaría uno de sus invariantes estructurales — nunca una excepcion generica:
 * siempre trae un {@code codigo} estable (ver constantes) para que el llamador (wizard) pueda
 * distinguir el caso sin parsear el mensaje. Un solo tipo de excepcion para todos los rechazos
 * duros de ambos CRUDs, en vez de una jerarquia — todos mapean al mismo 400 en
 * {@code AdminFlowExceptionHandler} y se distinguen por {@code codigo}, mismo criterio que
 * {@code ErrorResponse}.
 */
public class NodoOperacionInvalidaException extends WorkflowEngineException {

    public static final String PADRE_REQUERIDO = "PADRE_REQUERIDO";
    public static final String PADRE_ES_PASO = "PADRE_ES_PASO";
    public static final String PADRE_INACTIVO = "PADRE_INACTIVO";
    public static final String CICLO_MOVIMIENTO = "CICLO_MOVIMIENTO";
    public static final String MOVER_RAIZ_PROHIBIDO = "MOVER_RAIZ_PROHIBIDO";
    public static final String DESACTIVAR_RAIZ_PROHIBIDO = "DESACTIVAR_RAIZ_PROHIBIDO";
    public static final String GRUPO_CON_HIJOS_ACTIVOS = "GRUPO_CON_HIJOS_ACTIVOS";
    public static final String GRUPO_SIN_HIJOS_ACTIVOS = "GRUPO_SIN_HIJOS_ACTIVOS";
    public static final String CODIGO_DUPLICADO = "CODIGO_DUPLICADO";
    public static final String REORDEN_INVALIDO = "REORDEN_INVALIDO";
    public static final String RENDER_KEY_NO_DISPONIBLE = "RENDER_KEY_NO_DISPONIBLE";
    public static final String CONFIG_JSON_INVALIDO = "CONFIG_JSON_INVALIDO";
    public static final String TIPO_NODO_INVALIDO = "TIPO_NODO_INVALIDO";
    public static final String ESTADO_NO_CONFIGURABLE_POR_NODO = "ESTADO_NO_CONFIGURABLE_POR_NODO";
    public static final String ESTADO_TIPO_PASO_NO_RESUELTO = "ESTADO_TIPO_PASO_NO_RESUELTO";

    // ── CRUD de acciones (wf_nodo_accion) ──────────────────────────────────
    public static final String NODO_NO_ES_PASO = "NODO_NO_ES_PASO";
    public static final String MOMENTO_NO_PERMITIDO = "MOMENTO_NO_PERMITIDO";
    public static final String HANDLER_KEY_NO_DISPONIBLE = "HANDLER_KEY_NO_DISPONIBLE";
    public static final String CONFIG_JSON_ACCION_INVALIDO = "CONFIG_JSON_ACCION_INVALIDO";
    public static final String ACCION_NO_ENCONTRADA = "ACCION_NO_ENCONTRADA";

    private final String codigo;

    public NodoOperacionInvalidaException(String codigo, String mensaje) {
        super(mensaje);
        this.codigo = codigo;
    }

    public String getCodigo() {
        return codigo;
    }
}
