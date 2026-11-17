package com.springboot.cloud.cagr.workflow.config.support;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import com.springboot.cloud.cagr.workflow.config.ConfigException;
import com.springboot.cloud.cagr.workflow.config.ConfigKeys;
import com.springboot.cloud.cagr.workflow.config.ConfigService;
import com.springboot.cloud.cagr.workflow.config.ParametroConfigView;

/**
 * Implementación de {@link ConfigService} para tests automatizados — reemplaza el rol que
 * cumplía {@code application-local.properties} apagando los 4 jobs (ver
 * {@code SchedulerProperties}): un {@code @SpringBootTest} bajo el perfil {@code test} nunca
 * toca la red hacia ms-parametrizacion, es determinístico y rápido.
 *
 * <p>Valores hardcodeados = los mismos defaults documentados hoy en
 * {@code application.properties} de ms-onboarding, EXCEPTO los 4 jobs de
 * {@code JOB_*_HABILITADO} ({@link ConfigKeys}), forzados a {@code false} — mismo motivo que
 * tenía el override que existía en {@code application-local.properties} antes de esta
 * migración: con {@code @EnableScheduling} activo, un test no debe disparar crons reales
 * contra la base de datos real.</p>
 *
 * <p><b>{@code Environment} consultado ANTES que el mapa hardcodeado.</b> Algunos tests
 * (ej. {@code ExpiracionInstanciasJobTest}, {@code LimpiezaIdempotenciaJobTest}) ya usaban
 * {@code @TestPropertySource(properties = "JOB_<job>_HABILITADO=true")} para
 * habilitar puntualmente un job y probar su {@code @Scheduled} real. Para no romper ese
 * patrón (y no tener que tocar esos tests uno por uno), cada getter primero pregunta al
 * {@link Environment} — si el valor está ahí (vía {@code @TestPropertySource} o cualquier
 * otro {@code PropertySource} de test), gana; si no, cae al default hardcodeado de abajo.</p>
 */
@Service
@Profile("test")
public class StaticTestConfigServiceImpl implements ConfigService {

    private static final LocalDateTime CARGADO_EN = LocalDateTime.of(2000, 1, 1, 0, 0);

    private final Environment environment;

    public StaticTestConfigServiceImpl(Environment environment) {
        this.environment = environment;
    }

    private static final Map<String, String> VALORES = Map.ofEntries(
            Map.entry(ConfigKeys.INSTANCIA_TTL_HORAS, "24"),
            Map.entry(ConfigKeys.INSTANCIA_ESTADOS_TERMINALES, "COMPLETADA,EXPIRADA,REEMPLAZADA,FALLIDA"),
            Map.entry(ConfigKeys.INSTANCIA_ESTADO_REEMPLAZADA, "REEMPLAZADA"),
            Map.entry(ConfigKeys.INSTANCIA_ESTADO_EXPIRADA, "EXPIRADA"),
            Map.entry(ConfigKeys.IDEMPOTENCIA_TTL_HORAS, "24"),
            Map.entry(ConfigKeys.PASO_MAX_INTENTOS, "50"),
            Map.entry(ConfigKeys.PASO_UMBRAL_ALERTA_INTENTOS, "10"),
            Map.entry(ConfigKeys.ANOMALIA_UMBRAL_IDEMPOTENCIA_ULTIMA_HORA, "200"),
            Map.entry(ConfigKeys.JOB_EXPIRACION_INSTANCIAS_HABILITADO, "false"),
            Map.entry(ConfigKeys.JOB_EXPIRACION_INSTANCIAS_TAMANO_LOTE, "200"),
            Map.entry(ConfigKeys.JOB_EXPIRACION_PASOS_HABILITADO, "false"),
            Map.entry(ConfigKeys.JOB_EXPIRACION_PASOS_TAMANO_LOTE, "200"),
            Map.entry(ConfigKeys.JOB_PURGA_DATOS_HABILITADO, "false"),
            Map.entry(ConfigKeys.JOB_PURGA_DATOS_TAMANO_LOTE, "200"),
            Map.entry(ConfigKeys.JOB_PURGA_DATOS_RETENCION_DIAS, "90"),
            Map.entry(ConfigKeys.JOB_LIMPIEZA_IDEMPOTENCIA_HABILITADO, "false"),
            Map.entry(ConfigKeys.RATE_LIMIT_MAX_PETICIONES_POR_MINUTO, "60"),
            Map.entry(ConfigKeys.MENSAJERIA_ORIGENES_PERMITIDOS, "http://localhost:5000,http://localhost:5001"),
            Map.entry(ConfigKeys.VALIDACION_ORIGEN_PUBLICO, "http://localhost:8005"),
            Map.entry(ConfigKeys.VALIDACION_URL_EXITO, "http://localhost:3000/onboarding/exito"),
            Map.entry(ConfigKeys.VALIDACION_URL_ERROR, "http://localhost:3000/onboarding/error"));

    @Override
    public String getString(String nombre) {
        return valorCrudo(nombre);
    }

    @Override
    public int getInt(String nombre) {
        String valor = valorCrudo(nombre);
        try {
            return Integer.parseInt(valor.trim());
        } catch (NumberFormatException ex) {
            throw new ConfigException("Parametro '" + nombre + "' = '" + valor + "' no es un entero valido");
        }
    }

    @Override
    public boolean getBoolean(String nombre) {
        String valor = valorCrudo(nombre).trim();
        if ("true".equalsIgnoreCase(valor)) {
            return true;
        }
        if ("false".equalsIgnoreCase(valor)) {
            return false;
        }
        throw new ConfigException("Parametro '" + nombre + "' = '" + valor + "' no es un booleano valido "
                + "(se esperaba 'true' o 'false')");
    }

    @Override
    public List<String> getList(String nombre) {
        String valor = valorCrudo(nombre).trim();
        if (valor.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(valor.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    @Override
    public Duration getDuration(String nombre) {
        String valor = valorCrudo(nombre).trim();
        try {
            return DurationStyle.detectAndParse(valor, ChronoUnit.HOURS);
        } catch (IllegalArgumentException ex) {
            throw new ConfigException("Parametro '" + nombre + "' = '" + valor + "' no es una duracion valida");
        }
    }

    @Override
    public boolean estaCargado() {
        return true;
    }

    @Override
    public LocalDateTime ultimaCargaExitosa() {
        return CARGADO_EN;
    }

    @Override
    public int totalParametros() {
        return VALORES.size();
    }

    @Override
    public void recargar() {
        // No-op: no hay ms-parametrizacion real que consultar bajo el perfil de test.
    }

    @Override
    public List<ParametroConfigView> listar() {
        return VALORES.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> new ParametroConfigView(e.getKey(), e.getValue()))
                .collect(Collectors.toList());
    }

    private String valorCrudo(String nombre) {
        String desdeEntorno = environment.getProperty(nombre);
        if (desdeEntorno != null) {
            return desdeEntorno;
        }
        String valor = VALORES.get(nombre);
        if (valor == null) {
            throw new ConfigException("Parametro '" + nombre + "' no existe en "
                    + "StaticTestConfigServiceImpl — agregalo si un test nuevo lo necesita");
        }
        return valor;
    }
}
