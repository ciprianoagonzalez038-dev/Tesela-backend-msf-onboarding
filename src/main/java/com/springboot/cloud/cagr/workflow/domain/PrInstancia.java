package com.springboot.cloud.cagr.workflow.domain;

import java.time.LocalDateTime;

import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Instancia de ejecucion de una {@link WfFlujoVersion} por un usuario. NO
 * contiene columnas de negocio por diseno: el motor es agnostico al
 * dominio. Los datos capturados viven unicamente en
 * {@code PrNodoInstancia.salidaJson}.
 *
 * <p>Implementa {@link Persistable} porque {@code id} es un UUID asignado
 * en Java (no {@code @GeneratedValue}): sin esto, Spring Data JPA asume
 * por el id no-nulo que la entidad ya existe y usa {@code merge()} en vez
 * de {@code persist()} en el primer {@code save()}, dejando detached el
 * objeto que el llamador sigue usando.</p>
 */
@Entity
@Table(name = "pr_instancia")
@Getter
@Setter
@NoArgsConstructor
public class PrInstancia implements Persistable<String> {

    /** UUID generado en Java antes de persistir (no autogenerado por la BD). */
    @Id
    @Column(name = "id", columnDefinition = "CHAR(36)")
    private String id;

    @Transient
    private boolean nueva = true;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "flujo_version_id", nullable = false)
    private WfFlujoVersion flujoVersion;

    /**
     * FK simple a {@code listados(id)}, SIN CHECK de root: el catalogo
     * valido lo declara {@code WfFlujo.catalogoEstadosRootId} y se valida
     * en Java al publicar la version.
     */
    @Column(name = "estado_id", nullable = false)
    private Long estadoId;

    /** Nodo en el que quedo posicionada la instancia. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nodo_actual_id")
    private WfNodo nodoActual;

    /**
     * Apunta a la instancia previa que esta instancia reemplaza cuando el
     * usuario reinicia el proceso desde cero.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instancia_reemplazada_id")
    private PrInstancia instanciaReemplazada;

    @Column(name = "referencia_externa", length = 100)
    private String referenciaExterna;

    @Column(name = "device_id", length = 100)
    private String deviceId;

    @Column(name = "ip", length = 45)
    private String ip;

    @Column(name = "user_agent", length = 300)
    private String userAgent;

    /** Puesto por MySQL ({@code DEFAULT CURRENT_TIMESTAMP(6)}); no editable desde Java. */
    @Column(name = "creado_en", insertable = false, updatable = false)
    private LocalDateTime creadoEn;

    /** Puesto/mantenido por MySQL ({@code DEFAULT ... ON UPDATE CURRENT_TIMESTAMP(6)}). */
    @Column(name = "actualizado_en", insertable = false, updatable = false)
    private LocalDateTime actualizadoEn;

    @Column(name = "expira_en", nullable = false)
    private LocalDateTime expiraEn;

    @Column(name = "completado_en")
    private LocalDateTime completadoEn;

    @Override
    public boolean isNew() {
        return nueva;
    }

    @PostPersist
    @PostLoad
    void marcarComoExistente() {
        this.nueva = false;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PrInstancia other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
