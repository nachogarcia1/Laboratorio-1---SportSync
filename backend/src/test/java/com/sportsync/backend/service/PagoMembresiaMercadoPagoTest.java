package com.sportsync.backend.service;

import com.mercadopago.resources.payment.Payment;
import com.sportsync.backend.model.admin.EstadoPago;
import com.sportsync.backend.model.entidades.Rol;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.model.reserva.PagoMembresia;
import com.sportsync.backend.repository.PagoMembresiaRepository;
import com.sportsync.backend.repository.PagoRepository;
import com.sportsync.backend.repository.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * T-36: la membresía se activa solo con el pago de Mercado Pago aprobado (y por el monto de la cuota).
 * La llamada real a Mercado Pago se prueba a mano; acá se cubren las reglas sin red.
 */
class PagoMembresiaMercadoPagoTest {

    private final PagoMembresiaRepository pagoRepo = mock(PagoMembresiaRepository.class);
    private final MembresiaService membresiaService = mock(MembresiaService.class);
    private final UsuarioRepository usuarioRepo = mock(UsuarioRepository.class);

    private PagoService servicio;
    private Usuario usuario;
    private PagoMembresia pago;

    @BeforeEach
    void preparar() {
        servicio = new PagoService(mock(PagoRepository.class), mock(ReservaService.class),
                mock(PasarelaPago.class), new MockEnvironment());
        ReflectionTestUtils.setField(servicio, "accessToken", "TEST-token");
        ReflectionTestUtils.setField(servicio, "cuotaSocio", 5000.0);
        ReflectionTestUtils.setField(servicio, "pagoMembresiaRepo", pagoRepo);
        ReflectionTestUtils.setField(servicio, "membresiaService", membresiaService);
        ReflectionTestUtils.setField(servicio, "usuarioRepo", usuarioRepo);

        usuario = new Usuario();
        usuario.setRol(Rol.NO_SOCIO);
        ReflectionTestUtils.setField(usuario, "id", 3L);
        when(usuarioRepo.findById(3L)).thenReturn(Optional.of(usuario));

        pago = new PagoMembresia();
        pago.setUsuario(usuario);
        pago.setMonto(5000);
        ReflectionTestUtils.setField(pago, "id", 9L);
        when(pagoRepo.findById(9L)).thenReturn(Optional.of(pago));
    }

    private Payment mp(String status, String monto) {
        Payment p = mock(Payment.class);
        when(p.getId()).thenReturn(777L);
        when(p.getStatus()).thenReturn(status);
        when(p.getTransactionAmount()).thenReturn(new BigDecimal(monto));
        return p;
    }

    @Test
    void pago_aprobado_por_el_monto_correcto_activa_la_membresia() {
        servicio.procesarNotificacionMembresia(mp("approved", "5000.00"), "9");

        assertEquals(EstadoPago.APROBADO, pago.getEstado());
        assertEquals("777", pago.getProveedorId());
        verify(membresiaService).activar(usuario);
    }

    @Test
    void pago_aprobado_por_un_monto_menor_no_activa_la_membresia() {
        servicio.procesarNotificacionMembresia(mp("approved", "100.00"), "9");

        assertEquals(EstadoPago.PENDIENTE, pago.getEstado());
        verify(membresiaService, never()).activar(any());
    }

    @Test
    void pago_rechazado_no_activa_la_membresia() {
        servicio.procesarNotificacionMembresia(mp("rejected", "5000.00"), "9");

        assertEquals(EstadoPago.RECHAZADO, pago.getEstado());
        verify(membresiaService, never()).activar(any());
    }

    @Test
    void notificacion_repetida_no_activa_dos_veces() {
        pago.setEstado(EstadoPago.APROBADO);
        servicio.procesarNotificacionMembresia(mp("approved", "5000.00"), "9");

        verify(membresiaService, never()).activar(any());
    }

    @Test
    void si_ya_es_socio_el_pago_aprobado_queda_para_reembolso_y_no_se_extiende() {
        usuario.setRol(Rol.SOCIO);
        servicio.procesarNotificacionMembresia(mp("approved", "5000.00"), "9");

        assertEquals(EstadoPago.REEMBOLSADO, pago.getEstado());
        verify(membresiaService, never()).activar(any());
    }

    @Test
    void una_aprobacion_tardia_revive_un_pago_rechazado() {
        pago.setEstado(EstadoPago.RECHAZADO);
        servicio.procesarNotificacionMembresia(mp("approved", "5000.00"), "9");

        assertEquals(EstadoPago.APROBADO, pago.getEstado());
        verify(membresiaService).activar(usuario);
    }

    @Test
    void no_se_inicia_el_pago_sin_credenciales_de_mercado_pago() {
        ReflectionTestUtils.setField(servicio, "accessToken", "");
        assertThrows(IllegalStateException.class, () -> servicio.iniciarPagoMembresia(3L));
        verify(pagoRepo, never()).save(any());
    }

    @Test
    void un_socio_vigente_o_un_admin_no_pueden_iniciar_el_pago() {
        usuario.setRol(Rol.SOCIO);
        assertThrows(IllegalStateException.class, () -> servicio.iniciarPagoMembresia(3L));
        usuario.setRol(Rol.ADMIN);
        assertThrows(IllegalStateException.class, () -> servicio.iniciarPagoMembresia(3L));
        verify(pagoRepo, never()).save(any());
    }
}
