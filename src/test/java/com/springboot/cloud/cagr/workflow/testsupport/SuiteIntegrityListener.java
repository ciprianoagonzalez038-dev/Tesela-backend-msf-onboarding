package com.springboot.cloud.cagr.workflow.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Properties;

import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestPlan;

/**
 * Diagnostico de ultima instancia, GENUINAMENTE independiente del orden de ejecucion: verifica,
 * cuando TODA la corrida de tests termino -- sin importar el orden en que corrieron las clases,
 * ni si Surefire las corrio en orden aleatorio (ver CLAUDE.md) -- que ONBOARDING quedo con
 * EXACTAMENTE una version PUBLICADA, y deja un mensaje claro y accionable en el log si no.
 *
 * <p><b>IMPORTANTE, verificado empiricamente -- este listener NO hace fallar el build.</b> Una
 * excepcion lanzada desde {@code testPlanExecutionFinished} es capturada y solo logueada como
 * {@code WARN} por {@code CompositeTestExecutionListener} de la propia plataforma JUnit (by
 * design: un {@code TestExecutionListener} es para OBSERVAR la corrida, no para decidir si paso
 * o fallo -- esa responsabilidad es del {@code TestEngine}). Confirmado corriendo la suite con el
 * chequeo forzado a fallar: el log muestra el {@code AssertionError} completo, pero Maven termina
 * en {@code BUILD SUCCESS} igual. Por eso el enforcement real que SI puede fallar el build vive
 * en {@link SuiteIntegrityTest} (un {@code @Test} de verdad) -- este listener queda como el
 * complemento: dado que su disparo es genuinamente independiente del orden (a diferencia de un
 * {@code @Test}, que depende de correr después de todo lo demas), es la señal mas confiable para
 * un humano leyendo el log de CI de "que fue lo que paso", incluso si no es la que rompe el build.
 *
 * <p><b>Por que JDBC directo y no los repositorios de Spring</b>: para cuando este evento
 * dispara, cualquier {@code ApplicationContext} de {@code @SpringBootTest} individual ya pudo
 * haberse cerrado o estar en un estado de cache indefinido -- este listener corre FUERA del
 * ciclo de vida de cualquier contexto de test especifico. Una conexion JDBC propia, de una sola
 * consulta, evita esa dependencia por completo. Las credenciales se leen de
 * {@code application.properties} (el mismo archivo que usa la app real) para no duplicarlas.
 *
 * <p>Registrado via {@code META-INF/services/org.junit.platform.launcher.TestExecutionListener}
 * -- Surefire lo descubre solo, sin configuracion adicional. Invocacion confirmada en caliente
 * (no solo por lectura del codigo): corrida real con un valor de comparacion forzado a fallar,
 * log muestra el disparo.
 */
public class SuiteIntegrityListener implements TestExecutionListener {

    private static final String SQL_CONTEO_PUBLICADAS = """
            SELECT COUNT(*) FROM wf_flujo f
            JOIN wf_flujo_version v ON v.flujo_id = f.id
            JOIN listados l ON l.id = v.estado_id
            WHERE f.codigo = 'ONBOARDING' AND l.codigo = 'PUBLICADA'
            """;

    @Override
    public void testPlanExecutionFinished(TestPlan testPlan) {
        Properties datosConexion = leerPropiedadesDatasource();
        String url = datosConexion.getProperty("spring.datasource.url");
        String usuario = datosConexion.getProperty("spring.datasource.username");
        String password = datosConexion.getProperty("spring.datasource.password");

        if (url == null) {
            // No se pudo leer application.properties (ej. corrida fuera de Maven/Surefire con un
            // classpath distinto) -- no bloquea la corrida por un problema de infraestructura del
            // propio chequeo, pero lo deja bien visible en la salida.
            System.err.println("[SuiteIntegrityListener] No se pudo leer spring.datasource.url "
                    + "de application.properties -- se omite el chequeo final de integridad.");
            return;
        }

        try (Connection conexion = DriverManager.getConnection(url, usuario, password);
                PreparedStatement consulta = conexion.prepareStatement(SQL_CONTEO_PUBLICADAS);
                ResultSet resultado = consulta.executeQuery()) {
            resultado.next();
            int publicadas = resultado.getInt(1);
            if (publicadas != 1) {
                throw new AssertionError(
                        "INTEGRIDAD DE LA SUITE COMPROMETIDA: ONBOARDING deberia tener exactamente "
                        + "1 version PUBLICADA al terminar toda la corrida de tests, tiene "
                        + publicadas + ". Algun test dejo residuo sin restaurar el estado de la "
                        + "version -- revisar los tests que fuerzan estado_id=PUBLICADA sin "
                        + "@Transactional (ver CLAUDE.md, 'Hallazgo real...') y confirmar que usan "
                        + "FlujoOnboardingPublicadoExtension.");
            }
        } catch (SQLException e) {
            throw new IllegalStateException(
                    "No se pudo ejecutar el chequeo final de integridad de ONBOARDING", e);
        }
    }

    private Properties leerPropiedadesDatasource() {
        Properties propiedades = new Properties();
        try (InputStream entrada = SuiteIntegrityListener.class.getClassLoader()
                .getResourceAsStream("application.properties")) {
            if (entrada != null) {
                propiedades.load(entrada);
            }
        } catch (IOException e) {
            // Se maneja arriba: url quedara null y el chequeo se omite con un mensaje claro.
        }
        return propiedades;
    }
}
