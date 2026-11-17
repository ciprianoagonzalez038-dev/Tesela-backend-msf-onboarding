package com.springboot.cloud.cagr.workflow.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.springboot.cloud.cagr.workflow.domain.PrEventoToken;

public interface PrEventoTokenRepository extends JpaRepository<PrEventoToken, String> {

    Optional<PrEventoToken> findByTokenHash(String tokenHash);

    /** Historial de envios de un proposito para un nodo instancia — cooldown y conteo de reenvios en OtpSendHandler. */
    List<PrEventoToken> findByNodoInstanciaIdAndPropositoOrderByCreadoEnDesc(Long nodoInstanciaId, String proposito);

    /** Token vigente (no consumido) mas reciente de un proposito para una instancia — verificacion en OtpVerifyHandler. */
    Optional<PrEventoToken> findTopByInstanciaIdAndPropositoAndConsumidoEnIsNullOrderByCreadoEnDesc(
            String instanciaId, String proposito);
}
