package com.springboot.cloud.cagr.workflow.domain;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Evidencia de autorizacion bajo Ley 1581 de Colombia. Filas INMUTABLES
 * desde la aplicacion: nunca se actualizan ni se borran; una revocacion se
 * registra como fila nueva con {@code otorgado = false}.
 */
@Entity
@Table(name = "pr_consentimiento")
@Getter
@Setter
@NoArgsConstructor
public class PrConsentimiento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instancia_id", nullable = false)
    private PrInstancia instancia;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nodo_instancia_id")
    private PrNodoInstancia nodoInstancia;

    /** Cada finalidad se registra por separado; no se admite un consentimiento global unico. */
    @Column(name = "finalidad_codigo", length = 60, nullable = false)
    private String finalidadCodigo;

    @Column(name = "otorgado", nullable = false)
    private Boolean otorgado;

    @Column(name = "texto_version", length = 40, nullable = false)
    private String textoVersion;

    /** SHA-256 del texto legal exacto que el usuario acepto, para poder demostrar que version vio. */
    @Column(name = "texto_hash", columnDefinition = "CHAR(64)", nullable = false)
    private String textoHash;

    @Column(name = "ip", length = 45)
    private String ip;

    @Column(name = "user_agent", length = 300)
    private String userAgent;

    /** Puesto por MySQL ({@code DEFAULT CURRENT_TIMESTAMP(6)}); no editable desde Java. */
    @Column(name = "registrado_en", insertable = false, updatable = false)
    private LocalDateTime registradoEn;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PrConsentimiento other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
