package com.sportsync.backend.service;

import com.sportsync.backend.model.admin.EstadoPago;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.sportsync.backend.model.admin.EstadoPago.*;
import static org.junit.jupiter.api.Assertions.*;

/** T-27: reglas puras del flujo de Mercado Pago (transiciones de estado y monto enviado a MP). */
class PagoMercadoPagoReglasTest {

    @Test
    void un_pago_pendiente_acepta_cualquier_resultado() {
        for (EstadoPago nuevo : EstadoPago.values()) {
            assertTrue(PagoService.transicionPermitida(PENDIENTE, nuevo), nuevo.name());
        }
        assertTrue(PagoService.transicionPermitida(null, APROBADO));
    }

    @Test
    void una_notificacion_repetida_no_cambia_nada() {
        assertFalse(PagoService.transicionPermitida(APROBADO, APROBADO));
        assertFalse(PagoService.transicionPermitida(RECHAZADO, RECHAZADO));
    }

    @Test
    void un_pago_aprobado_no_vuelve_a_pendiente_ni_a_rechazado_pero_si_puede_reembolsarse() {
        assertFalse(PagoService.transicionPermitida(APROBADO, PENDIENTE));
        assertFalse(PagoService.transicionPermitida(APROBADO, RECHAZADO));
        assertFalse(PagoService.transicionPermitida(APROBADO, CANCELADO));
        assertTrue(PagoService.transicionPermitida(APROBADO, REEMBOLSADO));
    }

    @Test
    void un_pago_reembolsado_es_final() {
        for (EstadoPago nuevo : EstadoPago.values()) {
            assertFalse(PagoService.transicionPermitida(REEMBOLSADO, nuevo), nuevo.name());
        }
    }

    @Test
    void una_aprobacion_tardia_puede_revivir_un_pago_rechazado_cancelado_o_vencido() {
        for (EstadoPago actual : new EstadoPago[]{RECHAZADO, CANCELADO, VENCIDO}) {
            assertTrue(PagoService.transicionPermitida(actual, APROBADO), actual.name());
            assertFalse(PagoService.transicionPermitida(actual, PENDIENTE), actual.name());
        }
    }

    @Test
    void el_monto_para_mp_se_redondea_a_dos_decimales() {
        assertEquals(new BigDecimal("8100.00"), PagoService.montoParaMp(8100.000000001));
        assertEquals(new BigDecimal("9000.00"), PagoService.montoParaMp(10000 * (1 - 0.10)));
        assertEquals(new BigDecimal("1234.57"), PagoService.montoParaMp(1234.5678));
    }
}
