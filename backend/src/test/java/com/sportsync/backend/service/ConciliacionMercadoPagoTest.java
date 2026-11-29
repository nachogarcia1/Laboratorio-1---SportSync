package com.sportsync.backend.service;

import com.sportsync.backend.model.admin.EstadoPago;
import com.sportsync.backend.model.admin.MetodoPago;
import com.sportsync.backend.model.reserva.Pago;
import com.sportsync.backend.model.reserva.Reserva;
import com.sportsync.backend.repository.PagoRepository;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * T-41: la conciliación con Mercado Pago solo actúa sobre pagos de Mercado Pago que siguen sin aprobarse.
 * (La búsqueda real contra Mercado Pago se probó a mano con un pago aprobado; acá se cubren los casos sin red.)
 */
class ConciliacionMercadoPagoTest {

    private final PagoRepository pagoRepo = mock(PagoRepository.class);
    private final ReservaService reservaService = mock(ReservaService.class);

    private PagoService servicio(String token) {
        PagoService s = new PagoService(pagoRepo, reservaService, mock(PasarelaPago.class), new MockEnvironment());
        ReflectionTestUtils.setField(s, "accessToken", token);
        return s;
    }

    private Pago pago(MetodoPago metodo, EstadoPago estado) {
        Pago p = new Pago();
        p.setReserva(new Reserva());
        p.setMetodo(metodo);
        p.setEstado(estado);
        when(pagoRepo.findByReservaId(7L)).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    void sin_token_de_mercado_pago_no_hace_nada() {
        pago(MetodoPago.MERCADO_PAGO, EstadoPago.PENDIENTE);
        servicio("").conciliarConMercadoPago(7L);
        verify(pagoRepo, never()).findByReservaId(any());
    }

    @Test
    void un_pago_con_tarjeta_no_se_concilia_con_mercado_pago() {
        Pago p = pago(MetodoPago.TARJETA_CREDITO, EstadoPago.PENDIENTE);
        servicio("TEST-token").conciliarConMercadoPago(7L);
        verify(pagoRepo, never()).save(any());
        org.junit.jupiter.api.Assertions.assertEquals(EstadoPago.PENDIENTE, p.getEstado());
    }

    @Test
    void un_pago_ya_aprobado_o_reembolsado_no_se_vuelve_a_conciliar() {
        for (EstadoPago ya : new EstadoPago[]{EstadoPago.APROBADO, EstadoPago.REEMBOLSADO}) {
            Pago p = pago(MetodoPago.MERCADO_PAGO, ya);
            servicio("TEST-token").conciliarConMercadoPago(7L);
            verify(pagoRepo, never()).save(any());
            org.junit.jupiter.api.Assertions.assertEquals(ya, p.getEstado());
        }
    }

    @Test
    void una_reserva_sin_pago_se_ignora() {
        when(pagoRepo.findByReservaId(8L)).thenReturn(Optional.empty());
        servicio("TEST-token").conciliarConMercadoPago(8L);
        verify(pagoRepo, never()).save(any());
    }
}
