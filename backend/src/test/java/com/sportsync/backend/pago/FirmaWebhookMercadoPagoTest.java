package com.sportsync.backend.pago;

import com.sportsync.backend.service.FirmaWebhookMercadoPago;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

/** T-06: verificación de la firma x-signature de los webhooks de Mercado Pago. */
class FirmaWebhookMercadoPagoTest {

    private static final String SECRETO = "clave-secreta-de-prueba";

    private static String firmar(String secreto, String manifiesto) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secreto.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(manifiesto.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void una_firma_correcta_es_valida() throws Exception {
        String v1 = firmar(SECRETO, "id:12345;request-id:req-1;ts:1700000000;");
        assertTrue(FirmaWebhookMercadoPago.esValida(SECRETO, "ts=1700000000,v1=" + v1, "req-1", "12345"));
    }

    @Test
    void el_id_alfanumerico_se_normaliza_a_minusculas() throws Exception {
        String v1 = firmar(SECRETO, "id:abc123;request-id:req-1;ts:1700000000;");
        assertTrue(FirmaWebhookMercadoPago.esValida(SECRETO, "ts=1700000000,v1=" + v1, "req-1", "ABC123"));
    }

    @Test
    void una_firma_con_otra_clave_es_invalida() throws Exception {
        String v1 = firmar("otra-clave", "id:12345;request-id:req-1;ts:1700000000;");
        assertFalse(FirmaWebhookMercadoPago.esValida(SECRETO, "ts=1700000000,v1=" + v1, "req-1", "12345"));
    }

    @Test
    void si_cambia_el_id_de_la_notificacion_la_firma_deja_de_valer() throws Exception {
        String v1 = firmar(SECRETO, "id:12345;request-id:req-1;ts:1700000000;");
        assertFalse(FirmaWebhookMercadoPago.esValida(SECRETO, "ts=1700000000,v1=" + v1, "req-1", "99999"));
    }

    @Test
    void sin_cabecera_o_mal_formada_es_invalida() {
        assertFalse(FirmaWebhookMercadoPago.esValida(SECRETO, null, "req-1", "12345"));
        assertFalse(FirmaWebhookMercadoPago.esValida(SECRETO, "basura", "req-1", "12345"));
        assertFalse(FirmaWebhookMercadoPago.esValida(SECRETO, "ts=1", "req-1", "12345"));
        assertFalse(FirmaWebhookMercadoPago.esValida(SECRETO, "ts=1,v1=00", "req-1", null));
    }
}
