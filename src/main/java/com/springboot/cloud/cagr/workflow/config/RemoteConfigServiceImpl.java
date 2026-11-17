package com.springboot.cloud.cagr.workflow.config;

import com.springboot.cloud.cagr.commons.parametrizacion.ParametrizacionCompletoPort;
import com.springboot.cloud.cagr.commons.parametrizacion.dto.ParametroRemotoDto;
import com.springboot.cloud.cagr.commons.remotecache.RemoteCache;
import com.springboot.cloud.cagr.commons.remotecache.RemoteCacheException;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Implementación de producción de {@link ConfigService} — la configuración vigente vive
 * en memoria, en un {@link Map} inmutable reemplazado atómicamente (nunca mutado en
 * sitio). El ciclo de vida (precarga con reintentos/backoff, refresco por TTL que
 * conserva ante fallo, health, recarga) lo orquesta
 * {@link com.springboot.cloud.cagr.commons.remotecache.RemoteCache} — ver su Javadoc y
 * el {@code CLAUDE.md} de {@code ms-commons} ("Consumo remoto genérico") para el
 * mecanismo completo. Esta clase solo aporta lo propio: cómo se indexa la configuración
 * y los getters tipados de {@link ConfigService}.
 */
@Slf4j
@Service
@Profile("!test")
public class RemoteConfigServiceImpl implements ConfigService {

    private final RemoteCache<Map<String, ParametroRemotoDto>> cache;

    private volatile Map<String, ParametroRemotoDto> configuracion = Map.of();

    public RemoteConfigServiceImpl(ParametrizacionCompletoPort parametrizacionCompletoPort,
                                    ConfigServiceProperties properties) {
        Duration ttlRefresco = DurationStyle.detectAndParse(properties.getTtlRefresco(), ChronoUnit.MINUTES);
        this.cache = new RemoteCache<>("configuracion", parametrizacionCompletoPort::cargarConfiguracionCompleta,
                this::indexar, ttlRefresco);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void alArrancar() {
        cache.iniciar();
    }

    @PreDestroy
    public void alDetener() {
        cache.detener();
    }

    private void indexar(Map<String, ParametroRemotoDto> nuevaConfiguracion) {
        this.configuracion = nuevaConfiguracion;
        log.info("Configuracion cargada desde ms-parametrizacion: {} parametros.", nuevaConfiguracion.size());
    }

    // ── ConfigService — introspección/ciclo de vida ───────────────────────────

    @Override
    public boolean estaCargado() {
        return cache.estaCargado();
    }

    @Override
    public LocalDateTime ultimaCargaExitosa() {
        return cache.ultimaCargaExitosa();
    }

    @Override
    public int totalParametros() {
        return configuracion.size();
    }

    @Override
    public void recargar() {
        try {
            cache.recargar();
        } catch (RemoteCacheException ex) {
            throw new ConfigException(ex.getMessage(), ex);
        }
    }

    @Override
    public List<ParametroConfigView> listar() {
        return configuracion.values().stream()
                .sorted(Comparator.comparing(ParametroRemotoDto::getNombre))
                .map(p -> new ParametroConfigView(p.getNombre(), p.getValor()))
                .collect(Collectors.toList());
    }

    // ── ConfigService — getters tipados ───────────────────────────────────────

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

    private String valorCrudo(String nombre) {
        ParametroRemotoDto parametro = configuracion.get(nombre);
        if (parametro == null) {
            throw new ConfigException("Parametro '" + nombre + "' no existe en la configuracion cargada "
                    + "desde ms-parametrizacion");
        }
        return parametro.getValor();
    }
}
