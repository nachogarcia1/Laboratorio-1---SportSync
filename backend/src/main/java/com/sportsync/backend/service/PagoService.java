package com.sportsync.backend.service;

import com.mercadopago.MercadoPagoConfig;
import com.mercadopago.client.payment.PaymentClient;
import com.mercadopago.client.preference.PreferenceBackUrlsRequest;
import com.mercadopago.client.preference.PreferenceClient;
import com.mercadopago.client.preference.PreferenceItemRequest;
import com.mercadopago.client.preference.PreferenceRequest;
import com.mercadopago.resources.payment.Payment;
import com.mercadopago.resources.preference.Preference;
import com.sportsync.backend.dto.CrearReservaRequest;
import com.sportsync.backend.model.admin.EstadoPago;
import com.sportsync.backend.model.admin.MetodoPago;
import com.sportsync.backend.model.reserva.Pago;
import com.sportsync.backend.model.reserva.Reserva;
import com.sportsync.backend.model.entidades.Rol;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.model.reserva.PagoMembresia;
import com.sportsync.backend.repository.PagoMembresiaRepository;
import com.sportsync.backend.repository.PagoRepository;
import com.sportsync.backend.repository.UsuarioRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Pagos vía Mercado Pago (Checkout Pro). La confirmación es por webhook:
 * el backend consulta el estado real del pago al proveedor, no confía en el frontend.
 * No se almacenan datos de tarjeta: solo el id de transacción del proveedor.
 */
@Service
public class PagoService {

    private final PagoRepository pagoRepo;
    private final ReservaService reservaService;

    @Value("${sportsync.mp.access-token:}")
    private String accessToken;

    @Value("${sportsync.mp.webhook-url:}")
    private String webhookUrl;

    @Value("${sportsync.frontend.url:http://localhost:5173}")
    private String frontendUrl;

    /** Usa el checkout sandbox de Mercado Pago (sandbox_init_point) en vez del normal. Solo para pruebas. */
    @Value("${sportsync.mp.sandbox:false}")
    private boolean mpSandbox;

    /** Minutos que la reserva bloquea el turno sin pagar; la preferencia de MP vence en el mismo plazo. */
    @Value("${sportsync.reservas.pendiente-ttl-minutos:15}")
    private int ttlPendienteMinutos;

    /** Modo simulación (dev): no llama a MP, usa un checkout local con resultado manual. */
    @Value("${sportsync.pagos.simulacion:false}")
    private boolean simulacionForzada;

    /** Cuota de socio (la misma que cobra la tarjeta simulada). */
    @Value("${sportsync.socio.cuota:5000}")
    private double cuotaSocio;

    // Pagos de membresía (T-36). Por campo para no cambiar el constructor del resto del servicio.
    @org.springframework.beans.factory.annotation.Autowired
    private PagoMembresiaRepository pagoMembresiaRepo;
    @org.springframework.beans.factory.annotation.Autowired
    private MembresiaService membresiaService;
    @org.springframework.beans.factory.annotation.Autowired
    private UsuarioRepository usuarioRepo;

    private final PasarelaPago pasarelaPago;
    private final Environment environment;

    public PagoService(PagoRepository pagoRepo, ReservaService reservaService, PasarelaPago pasarelaPago,
                       Environment environment) {
        this.pagoRepo = pagoRepo;
        this.reservaService = reservaService;
        this.pasarelaPago = pasarelaPago;
        this.environment = environment;
    }

    public record IniciarResult(Long reservaId, Long pagoId, String initPoint, String preferenciaId) {}

    private boolean mpConfigurado() {
        return accessToken != null && !accessToken.isBlank();
    }

    private boolean esPerfilDev() {
        return environment.acceptsProfiles(Profiles.of("dev"));
    }

    /**
     * La simulación existe SOLO en el perfil dev (forzada por config, o porque no hay credenciales de MP).
     * Fuera de dev está siempre deshabilitada: si no, un servidor sin MP configurado dejaría
     * marcar reservas como pagadas desde /pagos/simular.
     */
    private boolean usarSimulacion() {
        return esPerfilDev() && (simulacionForzada || !mpConfigurado());
    }

    /** Crea la reserva PENDIENTE_PAGO + el Pago + la preferencia de checkout en MP (o simulado). */
    @Transactional
    public IniciarResult iniciarPago(CrearReservaRequest req, MetodoPago metodo) {
        if (metodo == null) metodo = MetodoPago.MERCADO_PAGO;

        Reserva reserva = reservaService.crearReservaPendiente(req);

        Pago pago = new Pago();
        pago.setReserva(reserva);
        pago.setMonto(reserva.getPrecioTotal());
        pago.setMetodo(metodo);
        pago.setEstado(EstadoPago.PENDIENTE);
        pago = pagoRepo.save(pago);

        // Pago con tarjeta (crédito/débito): formulario propio + pasarela mock.
        if (metodo == MetodoPago.TARJETA_CREDITO || metodo == MetodoPago.TARJETA_DEBITO) {
            pago.setPreferenciaId("TARJETA");
            pagoRepo.save(pago);
            String url = frontendUrl + "/pago/tarjeta?reserva=" + reserva.getId();
            return new IniciarResult(reserva.getId(), pago.getId(), url, "TARJETA");
        }

        // Modo simulación (dev): checkout local en vez de Mercado Pago
        if (usarSimulacion()) {
            pago.setPreferenciaId("SIMULADO");
            pagoRepo.save(pago);
            String simUrl = frontendUrl + "/pago/simular?reserva=" + reserva.getId();
            return new IniciarResult(reserva.getId(), pago.getId(), simUrl, "SIMULADO");
        }

        if (!mpConfigurado()) {
            throw new IllegalStateException(
                    "Mercado Pago no está configurado (falta MP_ACCESS_TOKEN). Pagá con tarjeta.");
        }

        Preference preference = crearPreferenciaMp("Reserva de cancha — SportSync",
                reserva.getPrecioTotal(), String.valueOf(pago.getId()), urlRetornoReserva(reserva.getId()));
        pago.setPreferenciaId(preference.getId());
        pagoRepo.save(pago);
        return new IniciarResult(reserva.getId(), pago.getId(), urlDeCheckout(preference), preference.getId());
    }

    /** Prefijo del external_reference de un pago de evento: "G-" + grupo (en las reservas comunes es el id del Pago). */
    static final String PREFIJO_EVENTO = "G-";

    private String urlRetornoReserva(Long reservaId) {
        return frontendUrl + "/pago/resultado?reserva=" + reservaId;
    }

    private String urlDeCheckout(Preference preference) {
        return mpSandbox && preference.getSandboxInitPoint() != null
                ? preference.getSandboxInitPoint() : preference.getInitPoint();
    }

    /** Crea la preferencia de Checkout Pro. {@code retorno}: URL a la que vuelve el usuario tras pagar. */
    private Preference crearPreferenciaMp(String titulo, double monto, String externalReference, String retorno) {
        try {
            MercadoPagoConfig.setAccessToken(accessToken);

            PreferenceItemRequest item = PreferenceItemRequest.builder()
                    .title(titulo)
                    .quantity(1)
                    .unitPrice(montoParaMp(monto))
                    .currencyId("ARS")
                    .build();

            PreferenceBackUrlsRequest backUrls = PreferenceBackUrlsRequest.builder()
                    .success(retorno).failure(retorno).pending(retorno)
                    .build();

            PreferenceRequest.PreferenceRequestBuilder builder = PreferenceRequest.builder()
                    .items(List.of(item))
                    .backUrls(backUrls)
                    .externalReference(externalReference)
                    // La preferencia deja de aceptar pagos cuando vence la reserva pendiente.
                    .expires(true)
                    .expirationDateTo(java.time.OffsetDateTime.now().plusMinutes(ttlPendienteMinutos));
            // Vuelta automática al sitio tras un pago aprobado. MP la rechaza con back_urls que no sean https
            // (por ejemplo localhost), así que solo se pide con un frontend público.
            if (frontendUrl.startsWith("https://")) {
                builder.autoReturn("approved");
            }
            if (webhookUrl != null && !webhookUrl.isBlank()) {
                builder.notificationUrl(webhookUrl);
            }

            return new PreferenceClient().create(builder.build());
        } catch (com.mercadopago.exceptions.MPApiException e) {
            // MP devuelve el detalle real en el cuerpo de la respuesta (no en getMessage)
            String detalle = e.getApiResponse() != null ? e.getApiResponse().getContent() : e.getMessage();
            throw new IllegalStateException("No se pudo iniciar el pago con Mercado Pago: " + detalle, e);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo iniciar el pago con Mercado Pago: " + e.getMessage(), e);
        }
    }

    // ── T-35: pago de un evento de socios (varias reservas, un solo cobro) ────

    public record IniciarEventoResult(String grupo, Long reservaId, java.util.List<Long> reservaIds,
                                      double total, String initPoint, String preferenciaId) {}

    /**
     * Crea las reservas del evento (PENDIENTE_PAGO, todo o nada) con un Pago por reserva y prepara UN solo cobro
     * por el total. {@code reservaId} del resultado es la de la primera cancha: con ese id se paga y se confirma
     * el evento completo (tarjeta, simulación o Mercado Pago).
     */
    @Transactional
    public IniciarEventoResult iniciarPagoEvento(com.sportsync.backend.dto.CrearEventoRequest req) {
        MetodoPago metodo = req.getMetodo() == null ? MetodoPago.MERCADO_PAGO : req.getMetodo();
        List<Reserva> reservas = reservaService.crearEvento(req);

        java.util.List<Pago> pagos = new java.util.ArrayList<>();
        double total = 0;
        for (Reserva r : reservas) {
            Pago p = new Pago();
            p.setReserva(r);
            p.setMonto(r.getPrecioTotal());
            p.setMetodo(metodo);
            p.setEstado(EstadoPago.PENDIENTE);
            pagos.add(pagoRepo.save(p));
            total += r.getPrecioTotal();
        }
        Reserva principal = reservas.get(0);
        String grupo = principal.getGrupoEvento();

        String url;
        String preferenciaId;
        if (metodo == MetodoPago.TARJETA_CREDITO || metodo == MetodoPago.TARJETA_DEBITO) {
            preferenciaId = "TARJETA";
            url = frontendUrl + "/pago/tarjeta?reserva=" + principal.getId();
        } else if (usarSimulacion()) {
            preferenciaId = "SIMULADO";
            url = frontendUrl + "/pago/simular?reserva=" + principal.getId();
        } else {
            if (!mpConfigurado()) {
                throw new IllegalStateException(
                        "Mercado Pago no está configurado (falta MP_ACCESS_TOKEN). Pagá con tarjeta.");
            }
            Preference preference = crearPreferenciaMp(
                    "Evento de socios — SportSync (" + reservas.size() + " canchas)",
                    total, PREFIJO_EVENTO + grupo, urlRetornoReserva(principal.getId()));
            preferenciaId = preference.getId();
            url = urlDeCheckout(preference);
        }
        for (Pago p : pagos) {
            p.setPreferenciaId(preferenciaId);
            pagoRepo.save(p);
        }
        return new IniciarEventoResult(grupo, principal.getId(),
                reservas.stream().map(Reserva::getId).toList(), montoParaMp(total).doubleValue(), url, preferenciaId);
    }

    /**
     * Concilia una reserva con Mercado Pago sin depender del webhook ni de que el navegador vuelva con el
     * {@code payment_id}: busca en MP los pagos con nuestra referencia (el id del Pago, o "G-grupo" en un evento) y,
     * si hay uno aprobado, lo procesa como si hubiera llegado la notificación. Es seguro llamarlo varias veces.
     * Un error de red o de MP no se propaga: la reserva simplemente sigue como estaba.
     */
    @Transactional
    public void conciliarConMercadoPago(Long reservaId) {
        if (!mpConfigurado()) return;
        Pago pago = pagoRepo.findByReservaId(reservaId).orElse(null);
        if (pago == null || pago.getMetodo() != MetodoPago.MERCADO_PAGO) return;
        if (pago.getEstado() == EstadoPago.APROBADO || pago.getEstado() == EstadoPago.REEMBOLSADO) return;

        String referencia = esDeEvento(pago)
                ? PREFIJO_EVENTO + pago.getReserva().getGrupoEvento()
                : String.valueOf(pago.getId());
        buscarPagoAprobadoPorReferencia(referencia);
    }

    // ── T-36: pago de la membresía de socio con Mercado Pago ──────────────────

    /** Prefijo del external_reference de un pago de membresía: "M-" + id del PagoMembresia. */
    static final String PREFIJO_MEMBRESIA = "M-";

    public record IniciarMembresiaResult(Long pagoId, double monto, String initPoint, String preferenciaId) {}

    /** Crea el pago PENDIENTE de la cuota de socio y la preferencia de checkout. La membresía no se activa todavía. */
    @Transactional
    public IniciarMembresiaResult iniciarPagoMembresia(Long usuarioId) {
        if (!mpConfigurado()) {
            throw new IllegalStateException(
                    "Mercado Pago no está configurado (falta MP_ACCESS_TOKEN). Pagá con tarjeta.");
        }
        membresiaService.vencerDelUsuario(usuarioId);   // si la anterior venció, se puede renovar
        Usuario usuario = usuarioRepo.findById(usuarioId)
                .orElseThrow(() -> new IllegalStateException("Usuario no encontrado."));
        if (usuario.getRol() == Rol.ADMIN)
            throw new IllegalStateException("Los administradores no pueden acreditarse como socios.");
        if (usuario.getRol() == Rol.SOCIO)
            throw new IllegalStateException("El usuario ya es socio.");

        PagoMembresia pago = new PagoMembresia();
        pago.setUsuario(usuario);
        pago.setMonto(cuotaSocio);
        pago.setMetodo(MetodoPago.MERCADO_PAGO);
        pago.setEstado(EstadoPago.PENDIENTE);
        pago = pagoMembresiaRepo.save(pago);

        Preference preference = crearPreferenciaMp("Membresía de socio — SportSync", cuotaSocio,
                PREFIJO_MEMBRESIA + pago.getId(), frontendUrl + "/pago/membresia?pago=" + pago.getId());
        pago.setPreferenciaId(preference.getId());
        pagoMembresiaRepo.save(pago);
        return new IniciarMembresiaResult(pago.getId(), montoParaMp(cuotaSocio).doubleValue(),
                urlDeCheckout(preference), preference.getId());
    }

    /** Misma máquina de estados que las reservas; aprobado activa la membresía, y el monto debe coincidir. */
    void procesarNotificacionMembresia(Payment payment, String pagoId) {
        PagoMembresia pago = pagoMembresiaRepo.findById(Long.parseLong(pagoId)).orElse(null);
        if (pago == null) return;
        EstadoPago nuevo = mapearEstado(payment.getStatus());
        if (!transicionPermitida(pago.getEstado(), nuevo)) return;   // repetida o atrasada

        if (nuevo == EstadoPago.APROBADO && payment.getTransactionAmount() != null
                && payment.getTransactionAmount().subtract(montoParaMp(pago.getMonto())).abs()
                        .compareTo(new BigDecimal("0.01")) > 0) {
            System.err.println("Pago de membresía " + pago.getId() + ": MP aprobó " + payment.getTransactionAmount()
                    + " pero se esperaban " + pago.getMonto() + ". No se activa la membresía.");
            return;
        }

        pago.setProveedorId(String.valueOf(payment.getId()));
        pago.setEstado(nuevo);
        if (nuevo == EstadoPago.APROBADO) {
            membresiaService.vencerDelUsuario(pago.getUsuario().getId());
            if (pago.getUsuario().getRol() == Rol.SOCIO) {
                // Ya era socio vigente (por ejemplo pagó dos veces): no se extiende, se marca para devolver el dinero.
                pago.setEstado(EstadoPago.REEMBOLSADO);
                System.err.println("Pago de membresía " + pago.getId() + " aprobado pero el usuario ya es socio: "
                        + "REEMBOLSAR manualmente en el proveedor.");
            } else {
                membresiaService.activar(pago.getUsuario());
            }
        }
        pagoMembresiaRepo.save(pago);
    }

    /**
     * Confirma un pago de membresía sin depender del webhook: con {@code paymentId} consulta ese pago a MP; sin él,
     * busca en MP los pagos con la referencia "M-id". Un error de MP no se propaga: el pago queda como estaba.
     */
    @Transactional
    public PagoMembresia confirmarPagoMembresia(Long pagoId, String paymentId) {
        PagoMembresia pago = pagoMembresiaRepo.findById(pagoId)
                .orElseThrow(() -> new IllegalStateException("No hay un pago de membresía con ese id."));
        if (paymentId != null && !paymentId.isBlank()) {
            procesarNotificacion("payment", paymentId);
        } else if (mpConfigurado() && pago.getEstado() == EstadoPago.PENDIENTE) {
            buscarPagoAprobadoPorReferencia(PREFIJO_MEMBRESIA + pagoId);
        }
        return pagoMembresiaRepo.findById(pagoId).orElseThrow();
    }

    /** Busca en MP los pagos con esa referencia y procesa el primero aprobado, como si llegara la notificación. */
    private void buscarPagoAprobadoPorReferencia(String referencia) {
        try {
            MercadoPagoConfig.setAccessToken(accessToken);
            java.util.Map<String, Object> filtros = new java.util.HashMap<>();
            filtros.put("external_reference", referencia);
            filtros.put("sort", "date_created");
            filtros.put("criteria", "desc");
            List<Payment> encontrados = new PaymentClient()
                    .search(com.mercadopago.net.MPSearchRequest.builder().offset(0).limit(10).filters(filtros).build())
                    .getResults();
            if (encontrados == null) return;
            encontrados.stream()
                    .filter(p -> "approved".equals(p.getStatus()))
                    .findFirst()
                    .ifPresent(p -> procesarNotificacion("payment", String.valueOf(p.getId())));
        } catch (Exception e) {
            System.err.println("No se pudo conciliar " + referencia + " con Mercado Pago: " + e.getMessage());
        }
    }

    private static boolean esDeEvento(Pago pago) {
        return pago.getReserva() != null && pago.getReserva().getGrupoEvento() != null;
    }

    /** Total del evento tal como se le informa a la pasarela (suma de los pagos, con 2 decimales). */
    private static BigDecimal totalDelGrupo(List<Pago> pagos) {
        return montoParaMp(pagos.stream().mapToDouble(Pago::getMonto).sum());
    }

    /**
     * Aplica el resultado de UN pago a todas las reservas del evento: aprobado confirma el evento completo
     * (o lo marca para reembolso si ya no se puede), rechazado/cancelado/vencido lo cancela completo.
     */
    private void aplicarResultadoGrupo(List<Pago> pagos, EstadoPago nuevo, String proveedorId) {
        for (Pago p : pagos) {
            p.setProveedorId(proveedorId);
            p.setEstado(nuevo);
            pagoRepo.save(p);
        }
        List<Reserva> reservas = pagos.stream().map(Pago::getReserva).toList();
        if (nuevo == EstadoPago.APROBADO) {
            if (!reservaService.confirmarGrupo(reservas)) {
                for (Pago p : pagos) {
                    p.setEstado(EstadoPago.REEMBOLSADO);
                    pagoRepo.save(p);
                }
                System.err.println("Evento " + reservas.get(0).getGrupoEvento() + ": pago aprobado pero el evento ya no "
                        + "se puede confirmar (otra persona tomó una cancha): REEMBOLSAR manualmente en el proveedor.");
            }
        } else if (nuevo == EstadoPago.RECHAZADO || nuevo == EstadoPago.CANCELADO || nuevo == EstadoPago.VENCIDO) {
            reservaService.cancelarGrupoPorPago(reservas);
        }
    }

    private void procesarNotificacionEvento(Payment payment, String grupo) {
        List<Pago> pagos = pagoRepo.findByGrupoEvento(grupo);
        if (pagos.isEmpty()) return;
        EstadoPago nuevo = mapearEstado(payment.getStatus());
        if (!transicionPermitida(pagos.get(0).getEstado(), nuevo)) return;   // repetida o atrasada

        BigDecimal esperado = totalDelGrupo(pagos);
        if (nuevo == EstadoPago.APROBADO && payment.getTransactionAmount() != null
                && payment.getTransactionAmount().subtract(esperado).abs().compareTo(new BigDecimal("0.01")) > 0) {
            System.err.println("Evento " + grupo + ": MP aprobó " + payment.getTransactionAmount()
                    + " pero se esperaban " + esperado + ". No se confirma el evento.");
            return;
        }
        aplicarResultadoGrupo(pagos, nuevo, String.valueOf(payment.getId()));
    }

    /**
     * Procesa la notificación (webhook) de Mercado Pago. MP envía type=payment con el
     * id del pago; consultamos su estado real y actualizamos Pago + Reserva.
     */
    @Transactional
    public void procesarNotificacion(String tipo, String dataId) {
        if (!mpConfigurado() || dataId == null || dataId.isBlank()) return;
        if (tipo != null && !tipo.equals("payment")) return; // solo notificaciones de pago

        try {
            MercadoPagoConfig.setAccessToken(accessToken);
            Payment payment = new PaymentClient().get(Long.parseLong(dataId));
            String externalRef = payment.getExternalReference(); // = id del Pago, o "G-<grupo>" en un evento
            if (externalRef == null) return;
            if (externalRef.startsWith(PREFIJO_MEMBRESIA)) {
                procesarNotificacionMembresia(payment, externalRef.substring(PREFIJO_MEMBRESIA.length()));
                return;
            }
            if (externalRef.startsWith(PREFIJO_EVENTO)) {
                procesarNotificacionEvento(payment, externalRef.substring(PREFIJO_EVENTO.length()));
                return;
            }

            Pago pago = pagoRepo.findById(Long.parseLong(externalRef)).orElse(null);
            if (pago == null) return;

            EstadoPago nuevo = mapearEstado(payment.getStatus());
            if (!transicionPermitida(pago.getEstado(), nuevo)) return; // notificación repetida o atrasada

            // Defensa extra: un pago aprobado por un monto menor al de la reserva no la confirma.
            if (nuevo == EstadoPago.APROBADO && payment.getTransactionAmount() != null
                    && payment.getTransactionAmount().subtract(montoParaMp(pago.getMonto())).abs()
                            .compareTo(new BigDecimal("0.01")) > 0) {
                System.err.println("Pago " + pago.getId() + ": MP aprobó " + payment.getTransactionAmount()
                        + " pero se esperaban " + pago.getMonto() + ". No se confirma la reserva.");
                return;
            }

            pago.setProveedorId(String.valueOf(payment.getId()));
            pago.setEstado(nuevo);
            pagoRepo.save(pago);

            // Transición de la reserva según el resultado del pago
            if (nuevo == EstadoPago.APROBADO) {
                confirmarOMarcarReembolso(pago);
            } else if (nuevo == EstadoPago.RECHAZADO || nuevo == EstadoPago.CANCELADO || nuevo == EstadoPago.VENCIDO) {
                reservaService.cancelarPorPago(pago.getReserva());
            }
        } catch (com.mercadopago.exceptions.MPApiException e) {
            // 404 = el id no existe (por ejemplo la notificación de prueba del panel): no hay nada que reintentar.
            if (e.getStatusCode() == 404) return;
            throw new IllegalStateException("Error consultando el pago a Mercado Pago: " + e.getMessage(), e);
        } catch (com.mercadopago.exceptions.MPException e) {
            throw new IllegalStateException("Error consultando el pago a Mercado Pago: " + e.getMessage(), e);
        } catch (NumberFormatException e) {
            // data.id o external_reference con formato inesperado: no es un pago nuestro.
        }
    }

    /** MP exige a lo sumo 2 decimales; el precio se calcula con double y puede traer ruido (p. ej. 8100.000000001). */
    static BigDecimal montoParaMp(double monto) {
        return BigDecimal.valueOf(monto).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /**
     * Evita que una notificación repetida o atrasada deshaga un estado final. Una aprobación tardía sí
     * puede revivir un pago rechazado, cancelado o vencido (el usuario puede reintentar en el mismo checkout).
     */
    static boolean transicionPermitida(EstadoPago actual, EstadoPago nuevo) {
        if (actual == null || actual == EstadoPago.PENDIENTE) return true;
        if (actual == nuevo) return false;
        return switch (actual) {
            case APROBADO -> nuevo == EstadoPago.REEMBOLSADO;
            case REEMBOLSADO -> false;
            default -> nuevo == EstadoPago.APROBADO; // RECHAZADO, CANCELADO, VENCIDO
        };
    }

    /**
     * Confirma la reserva de un pago aprobado. Si el turno ya lo tomó otra persona (la reserva había vencido),
     * el pago se marca REEMBOLSADO para que se devuelva el dinero: la devolución en el proveedor es manual.
     */
    private void confirmarOMarcarReembolso(Pago pago) {
        if (!reservaService.confirmarReserva(pago.getReserva())) {
            pago.setEstado(EstadoPago.REEMBOLSADO);
            pagoRepo.save(pago);
            System.err.println("Pago " + pago.getId() + " aprobado pero la reserva " + pago.getReserva().getId()
                    + " ya venció y el turno fue tomado: REEMBOLSAR manualmente en el proveedor.");
        }
    }

    private EstadoPago mapearEstado(String mpStatus) {
        if (mpStatus == null) return EstadoPago.PENDIENTE;
        return switch (mpStatus) {
            case "approved"   -> EstadoPago.APROBADO;
            case "rejected"   -> EstadoPago.RECHAZADO;
            case "cancelled"  -> EstadoPago.CANCELADO;
            case "refunded", "charged_back" -> EstadoPago.REEMBOLSADO;
            default           -> EstadoPago.PENDIENTE; // in_process, pending, authorized...
        };
    }

    /**
     * Simula el resultado de un pago (solo dev). Aplica la MISMA máquina de estados
     * que el webhook real: actualiza el Pago y la Reserva según el resultado.
     */
    @Transactional
    public Pago simularResultado(Long reservaId, EstadoPago resultado) {
        if (!usarSimulacion())
            throw new IllegalStateException("La simulación de pagos no está habilitada.");

        Pago pago = pagoRepo.findByReservaId(reservaId)
                .orElseThrow(() -> new IllegalStateException("No hay pago para esa reserva."));

        if (esDeEvento(pago)) {   // evento: el resultado vale para todas sus canchas
            aplicarResultadoGrupo(pagoRepo.findByGrupoEvento(pago.getReserva().getGrupoEvento()), resultado,
                    "SIM-" + System.currentTimeMillis());
            return pagoRepo.findByReservaId(reservaId).orElseThrow();
        }

        pago.setProveedorId("SIM-" + System.currentTimeMillis());
        pago.setEstado(resultado);
        pagoRepo.save(pago);

        if (resultado == EstadoPago.APROBADO) {
            confirmarOMarcarReembolso(pago);
        } else if (resultado == EstadoPago.RECHAZADO || resultado == EstadoPago.CANCELADO
                || resultado == EstadoPago.VENCIDO) {
            reservaService.cancelarPorPago(pago.getReserva());
        }
        return pago;
    }

    /**
     * Procesa el pago con tarjeta de una reserva pendiente, usando la pasarela mock.
     * Solo confirma la reserva si el pago es APROBADO. Rechazo/datos inválidos dejan
     * la reserva PENDIENTE_PAGO (reintentable) y devuelven el resultado para el front.
     */
    @Transactional
    public com.sportsync.backend.dto.ResultadoPago procesarPagoTarjeta(
            Long reservaId, com.sportsync.backend.dto.DatosTarjeta tarjeta) {
        Pago pago = pagoRepo.findByReservaId(reservaId)
                .orElseThrow(() -> new IllegalStateException("No hay pago para esa reserva."));
        if (esDeEvento(pago)) {
            return procesarPagoTarjetaEvento(pago, tarjeta);
        }
        // Si la reserva venció y el turno ya es de otra persona, se corta antes de cobrar.
        reservaService.verificarQueSePuedePagar(pago.getReserva());

        com.sportsync.backend.dto.ResultadoPago resultado = pasarelaPago.cobrar(
                new com.sportsync.backend.dto.SolicitudPago(
                        BigDecimal.valueOf(pago.getMonto()),
                        "Reserva de cancha SportSync",
                        tarjeta));

        if (resultado.fueAprobado()) {
            pago.setProveedorId(resultado.getTransaccionId());
            pago.setEstado(EstadoPago.APROBADO);
            pagoRepo.save(pago);
            confirmarOMarcarReembolso(pago);
        }
        return resultado;
    }

    /** Un solo cobro por el total del evento; si se aprueba, se confirman todas sus canchas. */
    private com.sportsync.backend.dto.ResultadoPago procesarPagoTarjetaEvento(
            Pago pago, com.sportsync.backend.dto.DatosTarjeta tarjeta) {
        List<Pago> pagos = pagoRepo.findByGrupoEvento(pago.getReserva().getGrupoEvento());
        if (pagos.stream().anyMatch(p -> p.getEstado() == EstadoPago.APROBADO)) {
            throw new IllegalStateException("El evento ya fue pagado.");
        }
        // Si alguna cancha venció y otra persona la tomó, se corta antes de cobrar.
        pagos.forEach(p -> reservaService.verificarQueSePuedePagar(p.getReserva()));

        com.sportsync.backend.dto.ResultadoPago resultado = pasarelaPago.cobrar(
                new com.sportsync.backend.dto.SolicitudPago(
                        totalDelGrupo(pagos), "Evento de socios SportSync (" + pagos.size() + " canchas)", tarjeta));
        if (resultado.fueAprobado()) {
            aplicarResultadoGrupo(pagos, EstadoPago.APROBADO, resultado.getTransaccionId());
        }
        return resultado;
    }

    public Pago obtenerPorReserva(Long reservaId) {
        return pagoRepo.findByReservaId(reservaId)
                .orElseThrow(() -> new IllegalStateException("No hay pago para esa reserva."));
    }
}
