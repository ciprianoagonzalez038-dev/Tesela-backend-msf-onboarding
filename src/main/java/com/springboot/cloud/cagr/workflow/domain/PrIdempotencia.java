package com.springboot.cloud.cagr.workflow.domain;

import java.time.LocalDateTime;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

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
 * Registro de una peticion idempotente identificada por {@code alcance}
 * + {@code clave} (el header {@code Idempotency-Key} del cliente).
 * Reemplaza la cache en memoria que antes vivia dentro de
 * {@code WorkflowEngine} (ver {@code IdempotencyService}): persiste el
 * resultado para que sobreviva un reinicio y sea visible entre multiples
 * instancias del microservicio.
 */
@Entity
@Table(name = "pr_idempotencia")
@Getter
@Setter
@NoArgsConstructor
public class PrIdempotencia {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "clave", length = 120, nullable = false)
    private String clave;

    /** Identifica la operacion (ej. ENVIAR_PASO) para que una misma clave no colisione entre operaciones distintas. */
    @Column(name = "alcance", length = 60, nullable = false)
    private String alcance;

    /** Sin poblar todavia: {@code IdempotencyService.ejecutar(...)} no recibe un instanciaId en su firma actual. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instancia_id")
    private PrInstancia instancia;

    /** SHA-256 del cuerpo de la peticion. Una misma clave con huella distinta es un error del cliente, no un reintento valido. */
    @Column(name = "huella_peticion", columnDefinition = "CHAR(64)", nullable = false)
    private String huellaPeticion;

    @Column(name = "estado_http")
    private Short estadoHttp;

    /** Respuesta original, para devolverla tal cual ante un reintento. */
    @Column(name = "respuesta_json")
    @JdbcTypeCode(SqlTypes.JSON)
    private String respuestaJson;

    /** Puesto por MySQL ({@code DEFAULT CURRENT_TIMESTAMP(6)}); no editable desde Java. */
    @Column(name = "creado_en", insertable = false, updatable = false)
    private LocalDateTime creadoEn;

    /** {@code NULL} significa que la peticion esta EN CURSO: una peticion concurrente con la misma clave debe rechazarse, no ejecutarse en paralelo. */
    @Column(name = "completado_en")
    private LocalDateTime completadoEn;

    @Column(name = "expira_en", nullable = false)
    private LocalDateTime expiraEn;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PrIdempotencia other)) {
            return false;
        }
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
