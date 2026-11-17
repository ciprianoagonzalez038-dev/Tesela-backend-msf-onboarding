package com.springboot.cloud.cagr.workflow.config;

/**
 * Nombres de los 25 parametros de negocio que ms-onboarding pide a {@link ConfigService}
 * (ms-parametrizacion), en la convencion definitiva del ecosistema
 * (MAYUSCULAS_CON_GUION_BAJO, sin prefijo de aplicacion — ver
 * ms-parametrizacion/CLAUDE.md, "Convencion de nombres de parametros"). PROHIBIDO escribir el
 * literal de un nombre de parametro disperso por el codigo: siempre referenciar estas
 * constantes, mismo criterio que {@link com.springboot.cloud.cagr.workflow.catalog.CatalogCodes}
 * para codigos de catalogo.
 */
public final class ConfigKeys {

    private ConfigKeys() {
    }

    // ── Instancia ──────────────────────────────────────────────────────
    public static final String INSTANCIA_TTL_HORAS = "INSTANCIA_TTL_HORAS";
    public static final String INSTANCIA_ESTADOS_TERMINALES = "INSTANCIA_ESTADOS_TERMINALES";
    public static final String INSTANCIA_ESTADO_REEMPLAZADA = "INSTANCIA_ESTADO_REEMPLAZADA";
    public static final String INSTANCIA_ESTADO_EXPIRADA = "INSTANCIA_ESTADO_EXPIRADA";

    // ── Idempotencia ───────────────────────────────────────────────────
    public static final String IDEMPOTENCIA_TTL_HORAS = "IDEMPOTENCIA_TTL_HORAS";

    // ── Paso ───────────────────────────────────────────────────────────
    public static final String PASO_MAX_INTENTOS = "PASO_MAX_INTENTOS";
    public static final String PASO_UMBRAL_ALERTA_INTENTOS = "PASO_UMBRAL_ALERTA_INTENTOS";

    // ── Anomalia ───────────────────────────────────────────────────────
    public static final String ANOMALIA_UMBRAL_IDEMPOTENCIA_ULTIMA_HORA =
            "ANOMALIA_UMBRAL_IDEMPOTENCIA_ULTIMA_HORA";

    // ── Job: expiracion de instancias ─────────────────────────────────
    public static final String JOB_EXPIRACION_INSTANCIAS_HABILITADO = "JOB_EXPIRACION_INSTANCIAS_HABILITADO";
    public static final String JOB_EXPIRACION_INSTANCIAS_CRON = "JOB_EXPIRACION_INSTANCIAS_CRON";
    public static final String JOB_EXPIRACION_INSTANCIAS_TAMANO_LOTE = "JOB_EXPIRACION_INSTANCIAS_TAMANO_LOTE";

    // ── Job: expiracion de pasos ──────────────────────────────────────
    public static final String JOB_EXPIRACION_PASOS_HABILITADO = "JOB_EXPIRACION_PASOS_HABILITADO";
    public static final String JOB_EXPIRACION_PASOS_CRON = "JOB_EXPIRACION_PASOS_CRON";
    public static final String JOB_EXPIRACION_PASOS_TAMANO_LOTE = "JOB_EXPIRACION_PASOS_TAMANO_LOTE";

    // ── Job: purga de datos ───────────────────────────────────────────
    public static final String JOB_PURGA_DATOS_HABILITADO = "JOB_PURGA_DATOS_HABILITADO";
    public static final String JOB_PURGA_DATOS_CRON = "JOB_PURGA_DATOS_CRON";
    public static final String JOB_PURGA_DATOS_TAMANO_LOTE = "JOB_PURGA_DATOS_TAMANO_LOTE";
    public static final String JOB_PURGA_DATOS_RETENCION_DIAS = "JOB_PURGA_DATOS_RETENCION_DIAS";

    // ── Job: limpieza de idempotencia ─────────────────────────────────
    public static final String JOB_LIMPIEZA_IDEMPOTENCIA_HABILITADO = "JOB_LIMPIEZA_IDEMPOTENCIA_HABILITADO";
    public static final String JOB_LIMPIEZA_IDEMPOTENCIA_CRON = "JOB_LIMPIEZA_IDEMPOTENCIA_CRON";

    // ── Rate limit ─────────────────────────────────────────────────────
    public static final String RATE_LIMIT_MAX_PETICIONES_POR_MINUTO = "RATE_LIMIT_MAX_PETICIONES_POR_MINUTO";

    // ── Mensajeria ─────────────────────────────────────────────────────
    public static final String MENSAJERIA_ORIGENES_PERMITIDOS = "MENSAJERIA_ORIGENES_PERMITIDOS";

    // ── Validacion ─────────────────────────────────────────────────────
    public static final String VALIDACION_ORIGEN_PUBLICO = "VALIDACION_ORIGEN_PUBLICO";
    public static final String VALIDACION_URL_EXITO = "VALIDACION_URL_EXITO";
    public static final String VALIDACION_URL_ERROR = "VALIDACION_URL_ERROR";
}
