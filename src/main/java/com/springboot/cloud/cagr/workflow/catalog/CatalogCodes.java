package com.springboot.cloud.cagr.workflow.catalog;

/**
 * Codigos de raiz e item del catalogo {@code listados} que el motor
 * GENERICO conoce por nombre (infraestructura propia del motor, no del
 * dominio de un proceso concreto). PROHIBIDO escribir IDs numericos
 * literales en el codigo Java: siempre resolver estos codigos via
 * {@link CatalogService}.
 *
 * <p>No incluye codigos de catalogos propios de un proceso (ej.
 * ESTADOS_ONBOARDING): el motor los descubre dinamicamente a partir de
 * {@code wf_flujo.catalogoEstadosRootId}, nunca los referencia por
 * nombre.</p>
 */
public final class CatalogCodes {

    private CatalogCodes() {
    }

    // ── Raices genericas del motor ──────────────────────────────────────
    public static final String TIPOS_NODO = "TIPOS_NODO";
    public static final String ESTADOS_FLUJO_VERSION = "ESTADOS_FLUJO_VERSION";
    public static final String ESTADOS_NODO_INSTANCIA = "ESTADOS_NODO_INSTANCIA";
    public static final String MOMENTOS_ACCION = "MOMENTOS_ACCION";
    public static final String ESTADOS_CONSOLIDACION = "ESTADOS_CONSOLIDACION";

    // ── TIPOS_NODO ───────────────────────────────────────────────────────
    public static final String GRUPO = "GRUPO";
    public static final String PASO = "PASO";
    public static final String SUBFLUJO = "SUBFLUJO";

    // ── ESTADOS_FLUJO_VERSION ────────────────────────────────────────────
    public static final String BORRADOR = "BORRADOR";
    public static final String PUBLICADA = "PUBLICADA";
    public static final String RETIRADA = "RETIRADA";

    // ── ESTADOS_NODO_INSTANCIA ───────────────────────────────────────────
    public static final String PENDIENTE = "PENDIENTE";
    public static final String EN_PROCESO = "EN_PROCESO";
    public static final String COMPLETADO = "COMPLETADO";
    public static final String FALLIDO = "FALLIDO";
    public static final String OMITIDO = "OMITIDO";
    public static final String REVISION_MANUAL = "REVISION_MANUAL";

    // ── MOMENTOS_ACCION ──────────────────────────────────────────────────
    public static final String AL_ENTRAR = "AL_ENTRAR";
    public static final String AL_ENVIAR = "AL_ENVIAR";
    public static final String AL_COMPLETAR = "AL_COMPLETAR";
    public static final String AL_EVENTO_EXTERNO = "AL_EVENTO_EXTERNO";
    public static final String AL_EXPIRAR = "AL_EXPIRAR";
    public static final String AL_FALLAR = "AL_FALLAR";

    /**
     * ── ESTADOS_CONSOLIDACION (especificos) ─────────────────────────────
     * Grafia distinta (femenino) de {@code COMPLETADO}/{@code FALLIDO} de
     * ESTADOS_NODO_INSTANCIA — NO intercambiables aunque compartan raiz
     * conceptual. {@code PENDIENTE}/{@code EN_PROCESO} de arriba si son
     * reutilizables tal cual (mismo texto en ambos catalogos).
     */
    public static final String COMPLETADA = "COMPLETADA";
    public static final String FALLIDA = "FALLIDA";

    /**
     * Convencion (no una raiz): codigo del primer item de CUALQUIER
     * catalogo de estados de instancia que un {@code wf_flujo} declare en
     * {@code catalogoEstadosRootId}. No es especifico de ningun proceso.
     */
    public static final String INICIAL = "INICIAL";

    // ── ESTADOS_DISPONIBILIDAD — catalogo de wf_tipo_paso/wf_tipo_accion ───
    // Compartido por ambas tablas (mismo root), ver sql/11_catalogos_metadatos_wf.sql.
    public static final String ESTADOS_DISPONIBILIDAD = "ESTADOS_DISPONIBILIDAD";
    public static final String DISPONIBLE = "DISPONIBLE";
    public static final String EN_DESARROLLO = "EN_DESARROLLO";
    public static final String RETIRADO = "RETIRADO";

    // ── TIPOS_DATO_CONFIG — tipo de dato de un wf_tipo_paso_campo/wf_tipo_accion_campo ──
    public static final String TIPOS_DATO_CONFIG = "TIPOS_DATO_CONFIG";
    public static final String TEXTO = "TEXTO";
    public static final String NUMERO = "NUMERO";
    public static final String BOOLEANO = "BOOLEANO";
    public static final String SELECCION = "SELECCION";
    public static final String CLAVE_I18N = "CLAVE_I18N";
}
