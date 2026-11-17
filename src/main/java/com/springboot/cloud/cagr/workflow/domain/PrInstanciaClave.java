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
 * Clave de identidad extraida de la salida de un paso segun configuracion
 * ({@code WfNodo.configJson.claves_identidad}), para detectar reinicio de
 * proceso, aplicar rate limiting y localizar instancias para supresion de
 * datos (Ley 1581) sin escanear columnas JSON.
 */
@Entity
@Table(name = "pr_instancia_clave")
@Getter
@Setter
@NoArgsConstructor
public class PrInstanciaClave {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instancia_id", nullable = false)
    private PrInstancia instancia;

    /** Tipo de clave declarado por configuracion (ej. CORREO, TELEFONO). El motor no conoce su semantica. */
    @Column(name = "clave_tipo", length = 40, nullable = false)
    private String claveTipo;

    /** Valor normalizado en Java antes de indexar (ej. minusculas y trim para correos). */
    @Column(name = "clave_valor", length = 320, nullable = false)
    private String claveValor;

    /** Puesto por MySQL ({@code DEFAULT CURRENT_TIMESTAMP(6)}); no editable desde Java. */
    @Column(name = "registrado_en", insertable = false, updatable = false)
    private LocalDateTime registradoEn;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PrInstanciaClave other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
