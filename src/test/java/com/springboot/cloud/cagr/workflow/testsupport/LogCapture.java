package com.springboot.cloud.cagr.workflow.testsupport;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Captura, en pruebas, las lineas de log INFO que un handler emite a
 * proposito para permitir probar el flujo manualmente (ver
 * {@code EmailValidationSendHandler}/{@code OtpSendHandler}: nunca
 * persisten el token/codigo en texto plano, solo su hash — el log es el
 * UNICO lugar donde el valor real aparece). Reutiliza ese mismo canal
 * para pruebas automaticas en vez de exponer el valor en claro por algun
 * otro medio en produccion.
 *
 * <p>Uso: {@code try (LogCapture captura = LogCapture.attach(MiHandler.class)) { ... }}.</p>
 */
public final class LogCapture implements AutoCloseable {

    private final Logger logger;
    private final ListAppender<ILoggingEvent> appender;

    private LogCapture(Logger logger, ListAppender<ILoggingEvent> appender) {
        this.logger = logger;
        this.appender = appender;
    }

    public static LogCapture attach(Class<?> clase) {
        Logger logger = (Logger) LoggerFactory.getLogger(clase);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return new LogCapture(logger, appender);
    }

    /** Primer valor capturado por el grupo 1 de {@code patron} entre todos los mensajes logueados. */
    public String extraerPrimero(Pattern patron) {
        for (ILoggingEvent evento : appender.list) {
            Matcher matcher = patron.matcher(evento.getFormattedMessage());
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        throw new IllegalStateException("Ningun mensaje logueado coincide con el patron " + patron);
    }

    public List<ILoggingEvent> eventos() {
        return appender.list;
    }

    @Override
    public void close() {
        logger.detachAppender(appender);
        appender.stop();
    }
}
