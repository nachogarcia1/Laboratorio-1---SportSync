package com.sportsync.backend.controller;

import com.sportsync.backend.dto.IniciarPagoRequest;
import com.sportsync.backend.exception.TurnoNoDisponibleException;
import com.sportsync.backend.model.reserva.Pago;
import com.sportsync.backend.service.FirmaWebhookMercadoPago;
import com.sportsync.backend.service.PagoService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/pagos")
public class PagoController {

    private final PagoService service;
    private final String webhookSecret;
    private final com.sportsync.backend.service.UsuarioService usuarioService;
    private final com.sportsync.backend.service.MembresiaService membresiaService;
    private final com.sportsync.backend.config.JwtUtil jwtUtil;

    public PagoController(PagoService service,
                          @org.springframework.beans.factory.annotation.Value("${sportsync.mp.webhook-secret:}") String webhookSecret,
                          com.sportsync.backend.service.UsuarioService usuarioService,
                          com.sportsync.backend.service.MembresiaService membresiaService,
                          com.sportsync.backend.config.JwtUtil jwtUtil) {
        this.service = service;
        this.webhookSecret = webhookSecret;
        this.usuarioService = usuarioService;
        this.membresiaService = membresiaService;
        this.jwtUtil = jwtUtil;
    }

    // POST /pagos/membresia/iniciar?usuarioId=X — la persona quiere hacerse socio pagando con Mercado Pago.
    // Crea el pago PENDIENTE y devuelve { pagoId, monto, initPoint, preferenciaId }; la membresía se activa al aprobarse.
    @PostMapping("/membresia/iniciar")
    @PreAuthorize("@authz.esUsuario(#usuarioId)")
    public ResponseEntity<?> iniciarMembresia(@RequestParam Long usuarioId) {
        try {
            return ResponseEntity.ok(service.iniciarPagoMembresia(usuarioId));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // POST /pagos/membresia/confirmar?pagoId=X[&paymentId=Y] — al volver del checkout (o sin volver, buscando por
    // referencia). Devuelve el estado del pago y, si ya es socio, el token nuevo (el JWT lleva el rol) y las fechas.
    @PostMapping("/membresia/confirmar")
    @PreAuthorize("@authz.esDuenioDePagoMembresia(#pagoId)")
    public ResponseEntity<?> confirmarMembresia(@RequestParam Long pagoId,
                                                @RequestParam(required = false) String paymentId) {
        try {
            var pago = service.confirmarPagoMembresia(pagoId, paymentId);
            var usuario = usuarioService.obtenerPorId(pago.getUsuarioId());
            Map<String, Object> r = new java.util.LinkedHashMap<>();
            r.put("estado", pago.getEstado());
            r.put("rol", usuario.getRol());
            if (usuario.getRol() == com.sportsync.backend.model.entidades.Rol.SOCIO
                    && pago.getEstado() == com.sportsync.backend.model.admin.EstadoPago.APROBADO) {
                var m = membresiaService.estado(usuario.getId());
                r.put("token", jwtUtil.generarToken(usuario.getEmail(), usuario.getRol().name()));
                r.put("fechaInicioSocio", m.get("fechaInicio"));
                r.put("fechaVencimientoSocio", m.get("fechaVencimiento"));
            }
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // POST /pagos/iniciar — crea reserva PENDIENTE_PAGO + pago + preferencia de MP
    @PostMapping("/iniciar")
    @PreAuthorize("@authz.puedeIniciarPago(#req)")
    public ResponseEntity<?> iniciar(@RequestBody IniciarPagoRequest req) {
        try {
            PagoService.IniciarResult r = service.iniciarPago(req.getReserva(), req.getMetodo());
            return ResponseEntity.ok(Map.of(
                    "reservaId",     r.reservaId(),
                    "pagoId",        r.pagoId(),
                    "initPoint",     r.initPoint(),
                    "preferenciaId", r.preferenciaId()
            ));
        } catch (TurnoNoDisponibleException e) {
            return ResponseEntity.status(409).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    // POST /pagos/evento/iniciar — un socio reserva varias canchas de una sede para el mismo día y horario.
    // Todo o nada: si alguna cancha no está libre responde 409 con las ocupadas y no crea ninguna reserva.
    // Devuelve { grupo, reservaId, reservaIds, total, initPoint, preferenciaId }; con reservaId se paga todo el evento.
    @PostMapping("/evento/iniciar")
    @PreAuthorize("hasRole('SOCIO') and @authz.esUsuario(#req.usuarioId)")
    public ResponseEntity<?> iniciarEvento(@RequestBody com.sportsync.backend.dto.CrearEventoRequest req) {
        try {
            return ResponseEntity.ok(service.iniciarPagoEvento(req));
        } catch (com.sportsync.backend.exception.EventoNoDisponibleException e) {
            return ResponseEntity.status(409).body(Map.of(
                    "error", e.getMessage(), "canchasOcupadas", e.getCanchasOcupadas()));
        } catch (TurnoNoDisponibleException e) {
            return ResponseEntity.status(409).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // POST /pagos/webhook — notificación de Mercado Pago (público, sin auth).
    // MP puede mandar ?type=payment&data.id=... o ?topic=payment&id=...
    @PostMapping("/webhook")
    public ResponseEntity<?> webhook(@RequestParam Map<String, String> params,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     @RequestHeader(value = "x-signature", required = false) String firma,
                                     @RequestHeader(value = "x-request-id", required = false) String requestId) {
        String tipo  = params.getOrDefault("type", params.get("topic"));
        String dataId = params.get("data.id");
        if (dataId == null) dataId = params.get("id");
        if (dataId == null && body != null && body.get("data") instanceof Map<?, ?> data) {
            Object id = ((Map<?, ?>) data).get("id");
            if (id != null) dataId = String.valueOf(id);
        }
        // Si hay clave secreta configurada (MP_WEBHOOK_SECRET), se exige firma válida. Aun sin ella, el
        // estado del pago nunca se toma de la notificación: procesarNotificacion lo consulta a la API de MP.
        if (webhookSecret != null && !webhookSecret.isBlank()
                && !FirmaWebhookMercadoPago.esValida(webhookSecret, firma, requestId, params.get("data.id"))) {
            return ResponseEntity.status(401).body(Map.of("error", "Firma inválida"));
        }
        service.procesarNotificacion(tipo, dataId);
        return ResponseEntity.ok().build(); // MP espera 200 para no reintentar
    }

    // POST /pagos/confirmar — confirmación al volver del checkout (sin depender del webhook).
    // El front pasa el payment_id que MP agregó a la back_url; el backend consulta el estado
    // real a MP (no confía en el front) y devuelve el pago actualizado. Sin payment_id, el backend
    // busca en MP los pagos de esa reserva por su referencia.
    @PostMapping("/confirmar")
    @PreAuthorize("@authz.esDuenioDeReserva(#reservaId)")
    public ResponseEntity<?> confirmar(@RequestParam(required = false) String paymentId,
                                       @RequestParam Long reservaId) {
        try {
            if (paymentId != null && !paymentId.isBlank()) {
                service.procesarNotificacion("payment", paymentId);
            } else {
                // Sin payment_id (por ejemplo, el usuario no volvió desde Mercado Pago): se busca el pago por referencia.
                service.conciliarConMercadoPago(reservaId);
            }
            return ResponseEntity.ok(service.obtenerPorReserva(reservaId));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // POST /pagos/tarjeta?reservaId=X — procesa el pago con tarjeta (pasarela mock).
    // Body: DatosTarjeta. Devuelve el ResultadoPago (aprobado/rechazado/datos inválidos).
    @PostMapping("/tarjeta")
    @PreAuthorize("@authz.esDuenioDeReserva(#reservaId)")
    public ResponseEntity<?> pagarConTarjeta(@RequestParam Long reservaId,
                                             @RequestBody com.sportsync.backend.dto.DatosTarjeta tarjeta) {
        try {
            return ResponseEntity.ok(service.procesarPagoTarjeta(reservaId, tarjeta));
        } catch (TurnoNoDisponibleException e) {
            return ResponseEntity.status(409).body(Map.of("error", e.getMessage()));
        } catch (IllegalStateException | IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // POST /pagos/simular — (solo dev) fija el resultado del pago y aplica la transición de la reserva.
    // ?reservaId=X&resultado=APROBADO|RECHAZADO|PENDIENTE|...
    @PostMapping("/simular")
    @PreAuthorize("@authz.esDuenioDeReserva(#reservaId)")
    public ResponseEntity<?> simular(@RequestParam Long reservaId,
                                     @RequestParam com.sportsync.backend.model.admin.EstadoPago resultado) {
        try {
            return ResponseEntity.ok(service.simularResultado(reservaId, resultado));
        } catch (IllegalStateException | IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // GET /pagos/reserva/{reservaId} — estado del pago (para que el front muestre el resultado)
    @GetMapping("/reserva/{reservaId}")
    @PreAuthorize("@authz.esDuenioDeReservaOAdmin(#reservaId)")
    public ResponseEntity<?> estado(@PathVariable Long reservaId) {
        try {
            Pago pago = service.obtenerPorReserva(reservaId);
            return ResponseEntity.ok(pago);
        } catch (Exception e) {
            return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
        }
    }
}
