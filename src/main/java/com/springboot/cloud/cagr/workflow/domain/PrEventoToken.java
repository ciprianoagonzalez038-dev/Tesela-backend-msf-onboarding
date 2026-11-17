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
 * Evento externo que despierta un paso asincrono: el link de validacion de
 * correo hoy, webhooks de proveedores despues.
 *
 * <p>Implementa {@link Persistable} por la misma razon que {@link PrInstancia}:
 * {@code id} es un UUID asignado en Java, no {@code @GeneratedValue}.</p>
 */
@Entity
@Table(name = "pr_evento_token")
@Getter
@Setter
@NoArgsConstructor
public class PrEventoToken implements Persistable<String> {

    /** UUID generado en Java antes de persistir (no autogenerado por la BD). */
    @Id
    @Column(name = "id", columnDefinition = "CHAR(36)")
    private String id;

    @Transient
    private boolean nueva = true;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instancia_id", nullable = false)
    private PrInstancia instancia;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nodo_instancia_id", nullable = false)
    private PrNodoInstancia nodoInstancia;

    /**
     * SHA-256 en hexadecimal del token. PROHIBIDO almacenar el token en
     * claro; el valor real viaja en la URL enviada al usuario y el
     * servidor compara hashes.
     */
    @Column(name = "token_hash", columnDefinition = "CHAR(64)", nullable = false)
    private String tokenHash;

    @Column(name = "proposito", length = 60, nullable = false)
    private String proposito;

    @Column(name = "expira_en", nullable = false)
    private LocalDateTime expiraEn;

    /** Marca de un solo uso. Un token consumido no se reutiliza. */
    @Column(name = "consumido_en")
    private LocalDateTime consumidoEn;

    @Column(name = "ip_consumo", length = 45)
    private String ipConsumo;

    /** Puesto por MySQL ({@code DEFAULT CURRENT_TIMESTAMP(6)}); no editable desde Java. */
    @Column(name = "creado_en", insertable = false, updatable = false)
    private LocalDateTime creadoEn;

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
        if (!(o instanceof PrEventoToken other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
