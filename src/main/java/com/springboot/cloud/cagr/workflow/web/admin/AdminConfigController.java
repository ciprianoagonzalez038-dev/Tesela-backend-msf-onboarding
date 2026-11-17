package com.springboot.cloud.cagr.workflow.web.admin;

import java.util.List;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.springboot.cloud.cagr.commons.exceptions.BusinessException;
import com.springboot.cloud.cagr.workflow.config.ConfigException;
import com.springboot.cloud.cagr.workflow.config.ConfigService;
import com.springboot.cloud.cagr.workflow.config.ConfigServiceProperties;
import com.springboot.cloud.cagr.workflow.config.ParametroConfigView;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ConfigParametroDto;
import com.springboot.cloud.cagr.workflow.web.admin.dto.ConfigRecargaResultadoDto;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * <p><b>RUTA ADMINISTRATIVA.</b> Recarga manual y observabilidad de la configuración de
 * negocio de este microservicio, cargada desde ms-parametrizacion (ver
 * {@code workflow/config/}). Mismas consideraciones de seguridad que el resto de
 * {@code web/admin/}: sin autenticación todavía.</p>
 */
@RestController
@RequestMapping("/api/admin/config")
@Tag(name = "Administración de configuración",
        description = "Recarga manual y observabilidad de la configuración de negocio cargada desde "
                + "ms-parametrizacion (rutas administrativas).")
public class AdminConfigController {

    private final ConfigService configService;
    private final ConfigServiceProperties configServiceProperties;

    public AdminConfigController(ConfigService configService, ConfigServiceProperties configServiceProperties) {
        this.configService = configService;
        this.configServiceProperties = configServiceProperties;
    }

    @PostMapping("/recargar")
    @Operation(summary = "Fuerza una recarga inmediata de la configuracion desde ms-parametrizacion; "
            + "502 si ms-parametrizacion no responde (se conserva la configuracion anterior)")
    public ResponseEntity<ConfigRecargaResultadoDto> recargar() {
        try {
            configService.recargar();
        } catch (ConfigException ex) {
            throw new BusinessException(ex.getMessage(), HttpStatus.BAD_GATEWAY);
        }

        List<ParametroConfigView> vigente = configService.listar();
        return ResponseEntity.ok(new ConfigRecargaResultadoDto(vigente.size()));
    }

    @GetMapping
    @Operation(summary = "Lista la configuracion vigente (valores sensibles enmascarados)")
    public ResponseEntity<List<ConfigParametroDto>> listar() {
        List<ConfigParametroDto> resultado = configService.listar().stream()
                .map(this::aDto)
                .toList();
        return ResponseEntity.ok(resultado);
    }

    private ConfigParametroDto aDto(ParametroConfigView p) {
        String valor = esSensible(p.nombre()) ? "****" : p.valor();
        return new ConfigParametroDto(p.nombre(), valor);
    }

    private boolean esSensible(String nombre) {
        String nombreLower = nombre.toLowerCase(Locale.ROOT);
        return configServiceProperties.getSensitiveKeywords().stream()
                .anyMatch(keyword -> nombreLower.contains(keyword.toLowerCase(Locale.ROOT)));
    }
}
