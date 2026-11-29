package com.sportsync.backend.service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Verifica la firma de las notificaciones (webhooks) de Mercado Pago (T-06).
 * Mercado Pago manda la cabecera {@code x-signature: ts=...,v1=...} y {@code x-request-id}; la firma es
 * HMAC-SHA256 (hex) del texto {@code id:<data.id>;request-id:<x-request-id>;ts:<ts>;} con la clave secreta
 * de la aplicación (panel de Mercado Pago → Webhooks → clave secreta).
 */
public final class FirmaWebhookMercadoPago {

    private FirmaWebhookMercadoPago() {}

    public static boolean esValida(String secreto, String cabeceraFirma, String requestId, String dataId) {
        if (secreto == null || secreto.isBlank() || cabeceraFirma == null || dataId == null) return false;
        String ts = null;
        String v1 = null;
        for (String parte : cabeceraFirma.split(",")) {
            String[] kv = parte.trim().split("=", 2);
            if (kv.length != 2) continue;
            if (kv[0].equals("ts")) ts = kv[1];
            else if (kv[0].equals("v1")) v1 = kv[1];
        }
        if (ts == null || v1 == null) return false;

        String manifiesto = "id:" + dataId.toLowerCase() + ";"
                + (requestId != null ? "request-id:" + requestId + ";" : "")
                + "ts:" + ts + ";";
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secreto.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String esperada = HexFormat.of().formatHex(mac.doFinal(manifiesto.getBytes(StandardCharsets.UTF_8)));
            return MessageDigest.isEqual(esperada.getBytes(StandardCharsets.UTF_8),
                    v1.toLowerCase().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }
}
