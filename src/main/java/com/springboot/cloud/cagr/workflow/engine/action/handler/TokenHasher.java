package com.springboot.cloud.cagr.workflow.engine.action.handler;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Generacion de tokens/codigos y su hash SHA-256, compartida por los
 * handlers que emiten un {@code pr_evento_token}
 * ({@link EmailValidationSendHandler}, {@link OtpSendHandler},
 * {@link OtpVerifyHandler}) y por {@link ConsentRecordHandler} (hash del
 * texto legal). No es un bean de Spring: son funciones puras, sin estado.
 */
final class TokenHasher {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private TokenHasher() {
    }

    /** Token aleatorio criptograficamente seguro, codificado en Base64 URL-safe sin padding. */
    static String generarTokenBase64UrlSafe(int bytes) {
        byte[] buffer = new byte[bytes];
        SECURE_RANDOM.nextBytes(buffer);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer);
    }

    /** Codigo numerico de exactamente {@code digitos} caracteres (con ceros a la izquierda si aplica). */
    static String generarCodigoNumerico(int digitos) {
        StringBuilder codigo = new StringBuilder(digitos);
        for (int i = 0; i < digitos; i++) {
            codigo.append(SECURE_RANDOM.nextInt(10));
        }
        return codigo.toString();
    }

    /** SHA-256 del texto, en hexadecimal minusculas. */
    static String sha256Hex(String texto) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(texto.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en esta JVM", e);
        }
    }
}
