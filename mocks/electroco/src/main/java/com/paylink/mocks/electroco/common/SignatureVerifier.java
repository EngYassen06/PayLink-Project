package com.paylink.mocks.electroco.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

@Component
public class SignatureVerifier {

    private final String apiSecret;

    public SignatureVerifier(@Value("${electroco.api.secret:}") String apiSecret) {
        this.apiSecret = apiSecret;
    }

    public boolean verifyGet(String signature, String requestPath) {
        String canonical = "GET:" + requestPath;
        return verify(signature, canonical.getBytes(StandardCharsets.UTF_8));
    }

    public boolean verify(String signature, byte[] payload) {
        if (apiSecret == null || apiSecret.isBlank() || signature == null || signature.isBlank()) {
            return false;
        }

        byte[] providedSignature;
        try {
            providedSignature = HexFormat.of().parseHex(signature);
        } catch (IllegalArgumentException ex) {
            return false;
        }

        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(
                    apiSecret.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"
            ));
            return MessageDigest.isEqual(hmac.doFinal(payload), providedSignature);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Unable to verify ElectroCo request signature", ex);
        }
    }
}
