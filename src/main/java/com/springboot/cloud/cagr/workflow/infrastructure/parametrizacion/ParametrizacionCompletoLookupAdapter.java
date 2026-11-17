package com.springboot.cloud.cagr.workflow.infrastructure.parametrizacion;

import com.springboot.cloud.cagr.commons.parametrizacion.ParametrizacionCompletoPort;
import com.springboot.cloud.cagr.commons.parametrizacion.ParametrizacionRemoteClient;
import com.springboot.cloud.cagr.commons.parametrizacion.ParametrizacionRemotoException;
import com.springboot.cloud.cagr.commons.parametrizacion.dto.ParametroRemotoDto;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Adapter de infraestructura de {@link ParametrizacionCompletoPort} — delega el
 * transporte al {@link ParametrizacionRemoteClient} que {@code ms-commons} ya
 * auto-registra ({@code ParametrizacionRemoteClientAutoConfiguration}, activa por las
 * mismas precondiciones que {@code CatalogoRemoteClientAutoConfiguration} — ver
 * {@code config/RestClientConfig}). Mirror exacto de
 * {@code infrastructure.catalogo.ListadoCompletoLookupAdapter} para el otro transversal.
 *
 * <p>Delegación 1:1, sin traducir el fallo: {@link ParametrizacionRemotoException} se
 * deja propagar tal cual — es {@code RemoteConfigServiceImpl} quien decide qué significa
 * "no pude precargar la configuración" (conservar la anterior, loguear WARN), no este
 * adapter.</p>
 */
@Component
public class ParametrizacionCompletoLookupAdapter implements ParametrizacionCompletoPort {

    private final ParametrizacionRemoteClient parametrizacionRemoteClient;

    public ParametrizacionCompletoLookupAdapter(ParametrizacionRemoteClient parametrizacionRemoteClient) {
        this.parametrizacionRemoteClient = parametrizacionRemoteClient;
    }

    @Override
    public Map<String, ParametroRemotoDto> cargarConfiguracionCompleta() {
        return parametrizacionRemoteClient.cargarConfiguracionCompleta();
    }
}
