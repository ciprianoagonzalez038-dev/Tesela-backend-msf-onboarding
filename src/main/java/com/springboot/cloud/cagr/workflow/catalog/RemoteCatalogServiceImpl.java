package com.springboot.cloud.cagr.workflow.catalog;

import com.springboot.cloud.cagr.commons.catalogo.CatalogoCompletoPort;
import com.springboot.cloud.cagr.commons.catalogo.dto.CatalogoItemDto;
import com.springboot.cloud.cagr.commons.remotecache.RemoteCache;
import com.springboot.cloud.cagr.commons.remotecache.RemoteCacheException;
import com.springboot.cloud.cagr.workflow.exception.CatalogCodeNotFoundException;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Implementación de producción de {@link CatalogService} — el catálogo vigente vive en
 * memoria, en mapas inmutables reemplazados atómicamente (nunca mutados en sitio). El
 * ciclo de vida (precarga con reintentos/backoff, refresco por TTL que conserva ante
 * fallo, health, recarga) lo orquesta
 * {@link com.springboot.cloud.cagr.commons.remotecache.RemoteCache} — ver su Javadoc y
 * el {@code CLAUDE.md} de {@code ms-commons} ("Consumo remoto genérico") para el
 * mecanismo completo. Esta clase solo aporta lo propio: cómo se indexan los ítems
 * (por id, por raíz, por código dentro de una raíz) y la resolución de dominio de
 * {@link CatalogService}.
 */
@Slf4j
@Service
@Profile("!test")
public class RemoteCatalogServiceImpl implements CatalogService {

    private final RemoteCache<List<CatalogoItemDto>> cache;

    private volatile Map<Long, ListadoItem> porId = Map.of();
    private volatile Map<String, Long> raizIdPorCodigo = Map.of();
    private volatile Map<Long, Map<String, ListadoItem>> itemsPorRaizId = Map.of();

    public RemoteCatalogServiceImpl(CatalogoCompletoPort catalogoCompletoPort,
                                     CatalogServiceProperties properties) {
        Duration ttlRefresco = DurationStyle.detectAndParse(properties.getTtlRefresco(), ChronoUnit.MINUTES);
        this.cache = new RemoteCache<>("catalogo", catalogoCompletoPort::findAll, this::indexar, ttlRefresco);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void alArrancar() {
        cache.iniciar();
    }

    @PreDestroy
    public void alDetener() {
        cache.detener();
    }

    private void indexar(List<CatalogoItemDto> items) {
        Map<Long, ListadoItem> nuevoPorId = new HashMap<>();
        Map<String, Long> nuevaRaizIdPorCodigo = new HashMap<>();
        Map<Long, List<ListadoItem>> hijosPorRaizId = new HashMap<>();

        for (CatalogoItemDto dto : items) {
            ListadoItem item = new ListadoItem(dto.getId(), dto.getIdRoot(), dto.getCodigo(), dto.getNombre());
            nuevoPorId.put(item.id(), item);
            if (item.idRoot() == null) {
                nuevaRaizIdPorCodigo.put(item.codigo(), item.id());
            } else {
                hijosPorRaizId.computeIfAbsent(item.idRoot(), k -> new ArrayList<>()).add(item);
            }
        }

        Map<Long, Map<String, ListadoItem>> itemsInmutables = new HashMap<>();
        hijosPorRaizId.forEach((raizId, hijos) -> {
            Map<String, ListadoItem> porCodigo = new HashMap<>();
            hijos.forEach(h -> porCodigo.put(h.codigo(), h));
            itemsInmutables.put(raizId, Map.copyOf(porCodigo));
        });

        this.porId = Map.copyOf(nuevoPorId);
        this.raizIdPorCodigo = Map.copyOf(nuevaRaizIdPorCodigo);
        this.itemsPorRaizId = Map.copyOf(itemsInmutables);
        log.info("Catalogo cargado desde ms-lista: {} items, {} raices.", porId.size(), raizIdPorCodigo.size());
    }

    // ── CatalogService — resolución ───────────────────────────────────────────

    @Override
    public Long idRaiz(String codigoRaiz) {
        Long id = raizIdPorCodigo.get(codigoRaiz);
        if (id == null) {
            throw new CatalogCodeNotFoundException("No existe una raiz de catalogo con codigo '" + codigoRaiz + "'");
        }
        return id;
    }

    @Override
    public Long idPorCodigo(String codigoRaiz, String codigoItem) {
        Long raizId = idRaiz(codigoRaiz);
        ListadoItem item = itemsPorRaizId.getOrDefault(raizId, Map.of()).get(codigoItem);
        if (item == null) {
            throw new CatalogCodeNotFoundException(
                    "No existe el item '" + codigoItem + "' bajo la raiz de catalogo '" + codigoRaiz + "'");
        }
        return item.id();
    }

    @Override
    public String codigoPorId(Long id) {
        return itemPorId(id).codigo();
    }

    @Override
    public ListadoItem itemPorId(Long id) {
        ListadoItem item = porId.get(id);
        if (item == null) {
            throw new CatalogCodeNotFoundException("No existe ninguna fila de catalogo con id " + id);
        }
        return item;
    }

    @Override
    public List<ListadoItem> itemsDeRaiz(String codigoRaiz) {
        Long raizId = idRaiz(codigoRaiz);
        return itemsPorRaizId.getOrDefault(raizId, Map.of()).values().stream()
                .sorted(Comparator.comparing(ListadoItem::id))
                .toList();
    }

    // ── CatalogService — introspección/ciclo de vida ───────────────────────────

    @Override
    public boolean estaCargado() {
        return cache.estaCargado();
    }

    @Override
    public LocalDateTime ultimaCargaExitosa() {
        return cache.ultimaCargaExitosa();
    }

    @Override
    public int totalItems() {
        return porId.size();
    }

    @Override
    public void recargar() {
        try {
            cache.recargar();
        } catch (RemoteCacheException ex) {
            throw new CatalogException(ex.getMessage(), ex);
        }
    }
}
