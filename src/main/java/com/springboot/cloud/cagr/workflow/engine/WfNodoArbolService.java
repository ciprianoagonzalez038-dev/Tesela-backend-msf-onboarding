package com.springboot.cloud.cagr.workflow.engine;

import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.springboot.cloud.cagr.workflow.catalog.CatalogCodes;
import com.springboot.cloud.cagr.workflow.catalog.CatalogService;
import com.springboot.cloud.cagr.workflow.domain.WfNodo;
import com.springboot.cloud.cagr.workflow.exception.NodoOperacionInvalidaException;
import com.springboot.cloud.cagr.workflow.repository.WfFlujoVersionRepository;
import com.springboot.cloud.cagr.workflow.repository.WfNodoRepository;

/**
 * Recalculo puro del arbol de nodos: insertar, mover, reordenar, desactivar, reactivar.
 * Es la parte mas delicada del CRUD de nodos (Prompt 2 sobre la base del Prompt 1, ver
 * CLAUDE.md "CRUD de nodos") -- un error aqui corrompe el arbol de forma que las reglas de
 * {@code FlowValidationService} corren DESPUES y podrian no cubrir (ej. {@code ruta}/{@code
 * nivel} desincronizados de la jerarquia real).
 *
 * <p><b>No decide clonado ni invalida cache</b> -- eso es responsabilidad de
 * {@code NodoAdminService}, que orquesta sobre el id de version que le pasen (la original o
 * un clon ya creado). Este servicio opera siempre directo sobre el {@code flujoVersionId}
 * recibido, sin conocer si es un BORRADOR nuevo o una PUBLICADA real.</p>
 *
 * <p><b>{@code orden} de hermanos INACTIVOS se congela</b>, nunca se renumera: solo los
 * hermanos ACTIVOS se renumeran consecutivos desde 1 en cada operacion que cambia el
 * conjunto de hijos activos de un padre (insertar, desactivar, reactivar, mover-adentro,
 * mover-afuera). El {@code orden} de un nodo inactivo deja de tener significado funcional
 * mientras siga inactivo -- nada lo lee (esta fuera del arbol logico) -- y si se reactiva,
 * su posicion se decide en ese momento ({@link #reactivar}), no antes.</p>
 */
@Service
public class WfNodoArbolService {

    private final WfNodoRepository wfNodoRepository;
    private final WfFlujoVersionRepository wfFlujoVersionRepository;
    private final CatalogService catalogService;

    public WfNodoArbolService(
            WfNodoRepository wfNodoRepository,
            WfFlujoVersionRepository wfFlujoVersionRepository,
            CatalogService catalogService) {
        this.wfNodoRepository = wfNodoRepository;
        this.wfFlujoVersionRepository = wfFlujoVersionRepository;
        this.catalogService = catalogService;
    }

    /**
     * Inserta {@code nuevo} como hijo de {@code codigoPadre}. El llamador ({@code
     * NodoAdminService}) ya poblo en {@code nuevo} todos los campos de contenido (codigo,
     * tipoNodoId/tipoNodoRootId, nombre, obligatorio, asincrono, renderKey, estados,
     * subflujoVersion, timeoutSegundos, configJson, schemaEntrada, schemaSalida) -- este
     * metodo solo resuelve los campos ESTRUCTURALES (padre, flujoVersion, ruta, nivel,
     * orden, activo) y persiste.
     */
    @Transactional
    public WfNodo insertar(Long flujoVersionId, String codigoPadre, WfNodo nuevo) {
        if (codigoPadre == null || codigoPadre.isBlank()) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.PADRE_REQUERIDO,
                    "codigoPadre es obligatorio: este CRUD agrega nodos a un arbol existente, no crea raices nuevas");
        }
        WfNodo padre = buscarPorCodigo(flujoVersionId, codigoPadre);
        rechazarSiPadreEsPaso(padre);
        rechazarSiPadreInactivo(padre);

        if (wfNodoRepository.findByFlujoVersionIdAndCodigo(flujoVersionId, nuevo.getCodigo()).isPresent()) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.CODIGO_DUPLICADO,
                    "Ya existe un nodo con codigo '" + nuevo.getCodigo() + "' en esta version (activo o inactivo)");
        }

        nuevo.setFlujoVersion(wfFlujoVersionRepository.getReferenceById(flujoVersionId));
        nuevo.setNodoPadre(padre);
        nuevo.setRuta(rutaHija(padre, nuevo.getCodigo()));
        nuevo.setNivel((short) (padre.getNivel() + 1));
        nuevo.setActivo(true);
        nuevo.setOrden(siguienteOrden(padre.getId()));

        return wfNodoRepository.save(nuevo);
    }

    /**
     * Mueve {@code codigo} para que pase a ser hijo de {@code codigoNuevoPadre}. Recalcula
     * recursivamente {@code ruta}/{@code nivel} de TODO el subarbol movido (activos e
     * inactivos: la ruta es un dato estructural que debe seguir siendo correcta incluso para
     * un nodo inactivo, ej. si mas adelante se reactiva). El {@code orden} solo se toca en
     * los hermanos directos del padre origen (renumerados tras la salida) y se asigna al
     * final de los hermanos activos del padre destino -- el resto del subarbol movido
     * conserva su {@code orden} relativo entre si, porque ese orden es entre HERMANOS y
     * ningun conjunto de hermanos mas alla del nodo movido cambia.
     */
    @Transactional
    public WfNodo mover(Long flujoVersionId, String codigo, String codigoNuevoPadre) {
        if (codigoNuevoPadre == null || codigoNuevoPadre.isBlank()) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.PADRE_REQUERIDO,
                    "codigoNuevoPadre es obligatorio");
        }
        WfNodo nodo = buscarPorCodigo(flujoVersionId, codigo);
        if (nodo.getNodoPadre() == null) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.MOVER_RAIZ_PROHIBIDO,
                    "No se puede mover la raiz del arbol: dejaria la version sin raiz o con mas de una");
        }
        WfNodo padreOrigen = nodo.getNodoPadre();
        WfNodo destino = buscarPorCodigo(flujoVersionId, codigoNuevoPadre);

        if (Objects.equals(padreOrigen.getId(), destino.getId())) {
            // Reparentar al mismo padre que ya tiene: no-op estructural, nada que recalcular.
            return nodo;
        }

        if (destino.getId().equals(nodo.getId()) || destino.getRuta().startsWith(nodo.getRuta() + "/")) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.CICLO_MOVIMIENTO,
                    "El destino '" + destino.getCodigo() + "' es el propio nodo o esta dentro de su propio subarbol");
        }
        rechazarSiPadreEsPaso(destino);
        rechazarSiPadreInactivo(destino);
        rechazarSiUltimoHijoActivoDeGrupo(padreOrigen, nodo);

        // Salida del padre origen: renumerar los hermanos activos que quedan.
        if (Boolean.TRUE.equals(nodo.getActivo())) {
            renumerarHermanosActivos(padreOrigen.getId(), nodo.getId());
        }

        // Calculado ANTES de mutar nodo: si se llamara despues de nodo.setNodoPadre(destino), el
        // auto-flush de Hibernate (nodo ya esta managed, con nodo_padre_id sucio) se dispararia
        // antes del SELECT de siguienteOrden() y el propio nodo ya contaria como hijo de destino.
        Integer ordenNuevo = Boolean.TRUE.equals(nodo.getActivo()) ? siguienteOrden(destino.getId()) : null;

        nodo.setNodoPadre(destino);
        nodo.setRuta(rutaHija(destino, nodo.getCodigo()));
        nodo.setNivel((short) (destino.getNivel() + 1));
        if (ordenNuevo != null) {
            nodo.setOrden(ordenNuevo);
        }
        wfNodoRepository.save(nodo);

        recalcularSubarbol(nodo);

        return nodo;
    }

    /** Renumera los hijos ACTIVOS de {@code codigoPadre} segun {@code codigosEnOrden} (1..N, sin huecos). */
    @Transactional
    public List<WfNodo> reordenar(Long flujoVersionId, String codigoPadre, List<String> codigosEnOrden) {
        if (codigoPadre == null || codigoPadre.isBlank()) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.PADRE_REQUERIDO,
                    "codigoPadre es obligatorio");
        }
        WfNodo padre = buscarPorCodigo(flujoVersionId, codigoPadre);
        List<WfNodo> hijosActivos = wfNodoRepository.findByNodoPadreIdAndActivoTrueOrderByOrdenAsc(padre.getId());

        if (hijosActivos.size() != codigosEnOrden.size()
                || !hijosActivos.stream().map(WfNodo::getCodigo).allMatch(codigosEnOrden::contains)) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.REORDEN_INVALIDO,
                    "codigosEnOrden debe contener exactamente los " + hijosActivos.size()
                            + " hijo(s) activo(s) de '" + codigoPadre + "', sin repetir ni omitir ninguno");
        }

        List<WfNodo> reordenados = codigosEnOrden.stream()
                .map(cod -> hijosActivos.stream().filter(h -> h.getCodigo().equals(cod)).findFirst().orElseThrow())
                .toList();
        for (int i = 0; i < reordenados.size(); i++) {
            reordenados.get(i).setOrden(i + 1);
            wfNodoRepository.save(reordenados.get(i));
        }
        return reordenados;
    }

    /** Desactivacion logica: {@code codigo} queda ausente del arbol logico (ver {@code WfNodo.activo}). */
    @Transactional
    public WfNodo desactivar(Long flujoVersionId, String codigo) {
        WfNodo nodo = buscarPorCodigo(flujoVersionId, codigo);
        if (nodo.getNodoPadre() == null) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.DESACTIVAR_RAIZ_PROHIBIDO,
                    "No se puede desactivar la raiz del arbol");
        }
        if (!Boolean.TRUE.equals(nodo.getActivo())) {
            return nodo; // idempotente: ya estaba inactivo
        }
        rechazarSiEsGrupoConHijosActivos(nodo);
        rechazarSiUltimoHijoActivoDeGrupo(nodo.getNodoPadre(), nodo);

        nodo.setActivo(false);
        wfNodoRepository.save(nodo);
        renumerarHermanosActivos(nodo.getNodoPadre().getId(), nodo.getId());
        return nodo;
    }

    /**
     * Reactivacion: {@code codigo} vuelve a ser parte del arbol logico, al final de los
     * hermanos activos de su padre (su {@code orden} congelado ya no significa nada tras el
     * tiempo transcurrido -- se puede reordenar despues si hace falta).
     */
    @Transactional
    public WfNodo reactivar(Long flujoVersionId, String codigo) {
        WfNodo nodo = buscarPorCodigo(flujoVersionId, codigo);
        if (Boolean.TRUE.equals(nodo.getActivo())) {
            return nodo; // idempotente: ya estaba activo
        }
        WfNodo padre = nodo.getNodoPadre();
        if (padre != null && !Boolean.TRUE.equals(padre.getActivo())) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.PADRE_INACTIVO,
                    "El padre '" + padre.getCodigo() + "' esta inactivo: reactive el nodo padre primero");
        }
        // Calculado ANTES de nodo.setActivo(true): mismo motivo que en mover() -- el auto-flush
        // de Hibernate contaria al propio nodo si la query corriera despues de ensuciarlo.
        Integer ordenNuevo = padre == null ? nodo.getOrden() : siguienteOrden(padre.getId());
        nodo.setActivo(true);
        nodo.setOrden(ordenNuevo);
        return wfNodoRepository.save(nodo);
    }

    // ── Rechazos duros ───────────────────────────────────────────────────

    private void rechazarSiPadreEsPaso(WfNodo padre) {
        if (CatalogCodes.PASO.equals(catalogService.codigoPorId(padre.getTipoNodoId()))) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.PADRE_ES_PASO,
                    "El nodo '" + padre.getCodigo() + "' es de tipo PASO: un PASO debe ser una hoja, no puede recibir hijos");
        }
    }

    /**
     * Generaliza el "caso 1" del invariante de GRUPO (ver CLAUDE.md): mover un nodo -- de
     * cualquier tipo, no solo GRUPO -- para que quede bajo un padre inactivo lo haria
     * inalcanzable desde la raiz activa (la CTE de {@code FlowDefinitionService} exige
     * {@code activo=1} en TODA la cadena de ancestros, no solo en el nodo mismo), aunque su
     * propia columna {@code activo} siga en {@code true}. Es el mismo tipo de bug que el
     * hallazgo de cache del Prompt 1: silencioso, sin error, sin log.
     */
    private void rechazarSiPadreInactivo(WfNodo padre) {
        if (!Boolean.TRUE.equals(padre.getActivo())) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.PADRE_INACTIVO,
                    "El nodo '" + padre.getCodigo()
                            + "' esta inactivo: un hijo quedaria inalcanzable en el arbol activo aunque su propio "
                            + "activo sea true (la cadena completa de ancestros debe estar activa)");
        }
    }

    private void rechazarSiEsGrupoConHijosActivos(WfNodo nodo) {
        if (CatalogCodes.GRUPO.equals(catalogService.codigoPorId(nodo.getTipoNodoId()))
                && !wfNodoRepository.findByNodoPadreIdAndActivoTrueOrderByOrdenAsc(nodo.getId()).isEmpty()) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.GRUPO_CON_HIJOS_ACTIVOS,
                    "El GRUPO '" + nodo.getCodigo()
                            + "' todavia tiene hijos activos: desactivelos (o muevalos) primero, uno por uno, antes "
                            + "de desactivar el grupo -- desactivarlo directo ocultaria todo el subarbol de un solo golpe");
        }
    }

    private void rechazarSiUltimoHijoActivoDeGrupo(WfNodo padre, WfNodo hijoQueSale) {
        if (padre == null || !Boolean.TRUE.equals(padre.getActivo())
                || !CatalogCodes.GRUPO.equals(catalogService.codigoPorId(padre.getTipoNodoId()))
                || !Boolean.TRUE.equals(hijoQueSale.getActivo())) {
            return;
        }
        long hermanosActivosRestantes = wfNodoRepository.findByNodoPadreIdAndActivoTrueOrderByOrdenAsc(padre.getId())
                .stream().filter(h -> !h.getId().equals(hijoQueSale.getId())).count();
        if (hermanosActivosRestantes == 0) {
            throw new NodoOperacionInvalidaException(NodoOperacionInvalidaException.GRUPO_SIN_HIJOS_ACTIVOS,
                    "'" + hijoQueSale.getCodigo() + "' es el ultimo hijo activo del GRUPO '" + padre.getCodigo()
                            + "': la operacion lo dejaria sin ningun hijo activo. Agregue o reactive un reemplazo "
                            + "antes de sacar este, si el objetivo es vaciar el grupo para llenarlo con otra cosa");
        }
    }

    // ── Recalculo estructural ────────────────────────────────────────────

    private WfNodo buscarPorCodigo(Long flujoVersionId, String codigo) {
        return wfNodoRepository.findByFlujoVersionIdAndCodigo(flujoVersionId, codigo)
                .orElseThrow(() -> new NodoOperacionInvalidaException(NodoOperacionInvalidaException.PADRE_REQUERIDO,
                        "No existe un nodo con codigo '" + codigo + "' en la version " + flujoVersionId));
    }

    private String rutaHija(WfNodo padre, String codigoHijo) {
        String rutaPadre = padre.getRuta();
        return ("/".equals(rutaPadre) ? "/" : rutaPadre + "/") + codigoHijo.toLowerCase();
    }

    private int siguienteOrden(Long padreId) {
        return wfNodoRepository.findByNodoPadreIdAndActivoTrueOrderByOrdenAsc(padreId).size() + 1;
    }

    private void renumerarHermanosActivos(Long padreId, Long idExcluido) {
        List<WfNodo> hermanos = wfNodoRepository.findByNodoPadreIdAndActivoTrueOrderByOrdenAsc(padreId).stream()
                .filter(h -> !h.getId().equals(idExcluido))
                .toList();
        for (int i = 0; i < hermanos.size(); i++) {
            hermanos.get(i).setOrden(i + 1);
            wfNodoRepository.save(hermanos.get(i));
        }
    }

    private void recalcularSubarbol(WfNodo nodo) {
        for (WfNodo hijo : wfNodoRepository.findByNodoPadreIdOrderByOrdenAsc(nodo.getId())) {
            hijo.setRuta(rutaHija(nodo, hijo.getCodigo()));
            hijo.setNivel((short) (nodo.getNivel() + 1));
            wfNodoRepository.save(hijo);
            recalcularSubarbol(hijo);
        }
    }
}
