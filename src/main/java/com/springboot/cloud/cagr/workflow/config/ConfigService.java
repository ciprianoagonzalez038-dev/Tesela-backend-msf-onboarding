package com.springboot.cloud.cagr.workflow.config;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Fuente única de configuración DE NEGOCIO de ms-onboarding — reemplaza los antiguos
 * {@code @ConfigurationProperties} de negocio (TTLs, topes, crons, CORS, URLs de
 * validación, etc.), que ahora viven en ms-parametrizacion y se consultan vía HTTP
 * (ver {@code RemoteConfigServiceImpl}).
 *
 * <p>El tipo lo decide quien consume el valor, no la tabla — todos los valores llegan
 * como texto desde ms-parametrizacion y cada getter intenta convertir al tipo pedido.</p>
 *
 * <p><b>Nunca hay defaults locales de respaldo.</b> Si {@code nombre} no existe en la
 * configuración cargada, o el valor no convierte al tipo pedido, cada implementación
 * lanza {@link ConfigException} nombrando el parámetro y el valor recibido — un
 * parámetro faltante o mal tipado es un error de despliegue que debe verse de inmediato,
 * nunca degradarse en silencio a {@code null} o a un valor por defecto oculto.</p>
 *
 * <p>Incluye además el contrato de introspección/ciclo de vida que necesitan
 * {@code ConfigServiceHealthIndicator} y {@code AdminConfigController} — se declara acá,
 * no en la implementación concreta, para que ambos puedan depender de esta interfaz (no
 * de {@code RemoteConfigServiceImpl}) y sigan funcionando igual bajo el perfil de test
 * (ver {@code StaticTestConfigServiceImpl}), sin arriesgar que el contexto de un
 * {@code @SpringBootTest} falle al arrancar por no encontrar el bean de producción.</p>
 */
public interface ConfigService {

    String getString(String nombre);

    int getInt(String nombre);

    boolean getBoolean(String nombre);

    List<String> getList(String nombre);

    /**
     * Convención: el valor crudo se interpreta como HORAS si no trae sufijo de unidad
     * reconocido por Spring ({@code org.springframework.boot.convert.DurationStyle}) —
     * coincide con cómo están sembrados los TTL hoy ({@code "24"}, no {@code "24h"} ni
     * {@code "PT24H"}).
     */
    Duration getDuration(String nombre);

    /** {@code true} desde la primera carga exitosa en adelante — nunca vuelve a {@code false}. */
    boolean estaCargado();

    /** {@code null} si todavía no hubo ninguna carga exitosa. */
    LocalDateTime ultimaCargaExitosa();

    int totalParametros();

    /**
     * Fuerza una recarga inmediata. A diferencia del refresco periódico (que ante un
     * fallo conserva la configuración anterior y solo loguea WARN), esta recarga es
     * disparada explícitamente por un administrador — si falla, lanza
     * {@link ConfigException} en vez de responder éxito en silencio.
     */
    void recargar();

    /** Configuración vigente completa, ordenada por nombre — para {@code GET /api/admin/config}. */
    List<ParametroConfigView> listar();
}
