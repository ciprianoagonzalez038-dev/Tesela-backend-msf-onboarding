package com.springboot.cloud.cagr.workflow.catalog.support;

import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.catalog.ListadoItem;
import com.springboot.cloud.cagr.workflow.exception.CatalogCodeNotFoundException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Implementación de {@link CatalogService} para tests automatizados — un
 * {@code @SpringBootTest} bajo el perfil {@code test} nunca toca la red hacia ms-lista,
 * es determinístico y rápido (mismo motivo que {@code StaticTestConfigServiceImpl}).
 *
 * <p>Valores hardcodeados = el contenido REAL de los 6 catálogos del motor en
 * {@code listados} al momento de esta migración (verificado vía
 * {@code GET /api/v1/listados} contra ms-lista, no inventado) — mismos ids/códigos que
 * {@code sql/01_catalogos_listados.sql} siembra (más el root {@code ESTADOS_ONBOARDING},
 * preexistente a ese script). Si se agrega un item nuevo a un catálogo del motor, hay
 * que reflejarlo aquí también.</p>
 */
@Service
@Profile("test")
public class StaticTestCatalogServiceImpl implements CatalogService {

    private static final LocalDateTime CARGADO_EN = LocalDateTime.of(2000, 1, 1, 0, 0);

    private static final List<ListadoItem> ITEMS = List.of(
            // ── ESTADOS_ONBOARDING (id=13) ──────────────────────────────────────
            new ListadoItem(13L, null, "ESTADOS_ONBOARDING", "Estados de Onboarding"),
            new ListadoItem(14L, 13L, "INICIAL", "Estado inicial"),
            new ListadoItem(15L, 13L, "CONTACTO_REGISTRADO", "Contacto registrado"),
            new ListadoItem(16L, 13L, "CORREO_PENDIENTE_VALIDACION", "Correo pendiente de validacion"),
            new ListadoItem(17L, 13L, "CORREO_VALIDADO", "Correo validado"),
            new ListadoItem(18L, 13L, "OTP_PENDIENTE", "OTP pendiente"),
            new ListadoItem(19L, 13L, "OTP_VERIFICADO", "OTP verificado"),
            new ListadoItem(20L, 13L, "BIOMETRIA_AUTORIZADA", "Biometria autorizada"),
            new ListadoItem(21L, 13L, "COMPLETADA", "Completada"),
            new ListadoItem(22L, 13L, "EXPIRADA", "Expirada"),
            new ListadoItem(23L, 13L, "REEMPLAZADA", "Reemplazada"),
            new ListadoItem(24L, 13L, "FALLIDA", "Fallida"),

            // ── TIPOS_NODO (id=30) ──────────────────────────────────────────────
            new ListadoItem(30L, null, "TIPOS_NODO", "Tipos de Nodo"),
            new ListadoItem(31L, 30L, "GRUPO", "Grupo"),
            new ListadoItem(32L, 30L, "PASO", "Paso"),
            new ListadoItem(33L, 30L, "SUBFLUJO", "Subflujo"),

            // ── ESTADOS_FLUJO_VERSION (id=34) ────────────────────────────────────
            new ListadoItem(34L, null, "ESTADOS_FLUJO_VERSION", "Estados de Version de Flujo"),
            new ListadoItem(35L, 34L, "BORRADOR", "Borrador"),
            new ListadoItem(36L, 34L, "PUBLICADA", "Publicada"),
            new ListadoItem(37L, 34L, "RETIRADA", "Retirada"),

            // ── ESTADOS_NODO_INSTANCIA (id=38) ───────────────────────────────────
            new ListadoItem(38L, null, "ESTADOS_NODO_INSTANCIA", "Estados de Nodo de Instancia"),
            new ListadoItem(39L, 38L, "PENDIENTE", "Pendiente"),
            new ListadoItem(40L, 38L, "EN_PROCESO", "En proceso"),
            new ListadoItem(41L, 38L, "COMPLETADO", "Completado"),
            new ListadoItem(42L, 38L, "FALLIDO", "Fallido"),
            new ListadoItem(43L, 38L, "OMITIDO", "Omitido"),
            new ListadoItem(44L, 38L, "REVISION_MANUAL", "Revision manual"),

            // ── ESTADOS_CONSOLIDACION (id=46) ────────────────────────────────────
            new ListadoItem(46L, null, "ESTADOS_CONSOLIDACION", "Estados de Consolidacion"),
            new ListadoItem(47L, 46L, "PENDIENTE", "Pendiente"),
            new ListadoItem(48L, 46L, "EN_PROCESO", "En proceso"),
            new ListadoItem(49L, 46L, "COMPLETADA", "Completada"),
            new ListadoItem(50L, 46L, "FALLIDA", "Fallida"),

            // ── MOMENTOS_ACCION (id=54) ──────────────────────────────────────────
            new ListadoItem(54L, null, "MOMENTOS_ACCION", "Momentos de Accion"),
            new ListadoItem(55L, 54L, "AL_ENTRAR", "Al entrar"),
            new ListadoItem(56L, 54L, "AL_ENVIAR", "Al enviar"),
            new ListadoItem(57L, 54L, "AL_COMPLETAR", "Al completar"),
            new ListadoItem(58L, 54L, "AL_EVENTO_EXTERNO", "Al evento externo"),
            new ListadoItem(59L, 54L, "AL_EXPIRAR", "Al expirar"),
            new ListadoItem(60L, 54L, "AL_FALLAR", "Al fallar"),

            // ── ESTADOS_DISPONIBILIDAD (id=78) ───────────────────────────────────
            new ListadoItem(78L, null, "ESTADOS_DISPONIBILIDAD", "Estados de Disponibilidad"),
            new ListadoItem(79L, 78L, "DISPONIBLE", "Disponible"),
            new ListadoItem(80L, 78L, "EN_DESARROLLO", "En desarrollo"),
            new ListadoItem(81L, 78L, "RETIRADO", "Retirado"),

            // ── TIPOS_DATO_CONFIG (id=82) ────────────────────────────────────────
            new ListadoItem(82L, null, "TIPOS_DATO_CONFIG", "Tipos de Dato de Configuracion"),
            new ListadoItem(83L, 82L, "TEXTO", "Texto"),
            new ListadoItem(84L, 82L, "NUMERO", "Numero"),
            new ListadoItem(85L, 82L, "BOOLEANO", "Booleano"),
            new ListadoItem(86L, 82L, "SELECCION", "Seleccion"),
            new ListadoItem(87L, 82L, "CLAVE_I18N", "Clave de traduccion"));

    private static final Map<Long, ListadoItem> POR_ID =
            ITEMS.stream().collect(Collectors.toUnmodifiableMap(ListadoItem::id, i -> i));

    private static final Map<String, Long> RAIZ_ID_POR_CODIGO = ITEMS.stream()
            .filter(i -> i.idRoot() == null)
            .collect(Collectors.toUnmodifiableMap(ListadoItem::codigo, ListadoItem::id));

    private static final Map<Long, Map<String, ListadoItem>> ITEMS_POR_RAIZ_ID = ITEMS.stream()
            .filter(i -> i.idRoot() != null)
            .collect(Collectors.groupingBy(
                    ListadoItem::idRoot,
                    Collectors.toUnmodifiableMap(ListadoItem::codigo, i -> i)));

    @Override
    public Long idRaiz(String codigoRaiz) {
        Long id = RAIZ_ID_POR_CODIGO.get(codigoRaiz);
        if (id == null) {
            throw new CatalogCodeNotFoundException("No existe una raiz de catalogo con codigo '" + codigoRaiz + "'");
        }
        return id;
    }

    @Override
    public Long idPorCodigo(String codigoRaiz, String codigoItem) {
        Long raizId = idRaiz(codigoRaiz);
        ListadoItem item = ITEMS_POR_RAIZ_ID.getOrDefault(raizId, Map.of()).get(codigoItem);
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
        ListadoItem item = POR_ID.get(id);
        if (item == null) {
            throw new CatalogCodeNotFoundException("No existe ninguna fila de catalogo con id " + id);
        }
        return item;
    }

    @Override
    public List<ListadoItem> itemsDeRaiz(String codigoRaiz) {
        Long raizId = idRaiz(codigoRaiz);
        return ITEMS_POR_RAIZ_ID.getOrDefault(raizId, Map.of()).values().stream()
                .sorted(Comparator.comparing(ListadoItem::id))
                .toList();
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
    public int totalItems() {
        return POR_ID.size();
    }

    @Override
    public void recargar() {
        // No-op: no hay ms-lista real que consultar bajo el perfil de test.
    }
}
