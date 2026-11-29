package com.sportsync.backend.service;

import com.sportsync.backend.dto.CrearEventoRequest;
import com.sportsync.backend.dto.CrearReservaRequest;
import com.sportsync.backend.exception.EventoNoDisponibleException;
import com.sportsync.backend.exception.TurnoNoDisponibleException;
import com.sportsync.backend.exception.UsuarioNoEncontradoException;
import com.sportsync.backend.model.admin.EstadoCancha;
import com.sportsync.backend.model.admin.EstadoReserva;
import com.sportsync.backend.model.cancha.ItemEquipamiento;
import com.sportsync.backend.model.cancha.Cancha;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.model.reserva.Reserva;
import com.sportsync.backend.model.reserva.ReservaEquipamiento;
import com.sportsync.backend.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.sportsync.backend.model.entidades.Rol;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ReservaService {

    private final ReservaRepository reservaRepo;
    private final CanchaRepository canchaRepo;
    private final UsuarioRepository usuarioRepo;
    private final ItemEquipamientoRepository itemRepo;
    private final ReservaEquipamientoRepository reservaEquipRepo;
    private final PrecioInteligenteService precioService;
    private final ExpiracionReservasService expiracionService;
    private final MembresiaService membresiaService;

    // Horas mínimas para cancelar sin multa (configurable)
    private static final int HORAS_MIN_CANCELACION = 2;
    // Precio fijo de iluminación
    private static final double PRECIO_ILUMINACION = 500.0;

    private static final double DESCUENTO_SOCIO       = 0.10;
    private static final int    MAX_RESERVAS_SOCIO     = 5;
    private static final int    MAX_RESERVAS_NO_SOCIO  = 2;
    private static final int    DIAS_ANTICIPO_SOCIO    = 30;
    private static final int    DIAS_ANTICIPO_NO_SOCIO = 7;

    // Antelación mínima (minutos) para reservar un turno; en la tz de la sede
    @Value("${sportsync.reservas.antelacion-minima-minutos:30}")
    private int antelacionMinimaMinutos;

    public ReservaService(ReservaRepository reservaRepo,
                          CanchaRepository canchaRepo,
                          UsuarioRepository usuarioRepo,
                          ItemEquipamientoRepository itemRepo,
                          ReservaEquipamientoRepository reservaEquipRepo, PrecioInteligenteService precioService,
                          ExpiracionReservasService expiracionService,
                          MembresiaService membresiaService) {
        this.membresiaService = membresiaService;
        this.reservaRepo = reservaRepo;
        this.canchaRepo = canchaRepo;
        this.usuarioRepo = usuarioRepo;
        this.itemRepo = itemRepo;
        this.reservaEquipRepo = reservaEquipRepo;
        this.precioService = precioService;
        this.expiracionService = expiracionService;
    }

    // ── UC-30: Slots disponibles ──────────────────────────────────────────────

    public List<Reserva> obtenerReservasDelDia(Long canchaId, LocalDate fecha) {
        // Una reserva con el pago en curso también ocupa el turno (T-02).
        return reservaRepo.findByCanchaIdAndFechaAndEstadoIn(
                canchaId, fecha, List.of(EstadoReserva.ACTIVA, EstadoReserva.PENDIENTE_PAGO));
    }

    /** Antelación mínima (minutos) para reservar; el frontend la usa para grisar turnos. */
    public int getAntelacionMinimaMinutos() {
        return antelacionMinimaMinutos;
    }

    // ── UC-40: Crear reserva ──────────────────────────────────────────────────

    /** Crea la reserva en PENDIENTE_PAGO (flujo con pago). No recalcula precios hasta confirmarse. */
    @Transactional
    public Reserva crearReservaPendiente(CrearReservaRequest req) {
        return crearReservaConEstado(req, EstadoReserva.PENDIENTE_PAGO, false);
    }

    private Reserva crearReservaConEstado(CrearReservaRequest req, EstadoReserva estadoInicial, boolean recalcular) {
        return crearReservaConEstado(req, estadoInicial, recalcular, null);
    }

    /** {@code grupoEvento} != null: la reserva es parte de un evento de socios (no cuenta contra el límite). */
    private Reserva crearReservaConEstado(CrearReservaRequest req, EstadoReserva estadoInicial, boolean recalcular,
                                          String grupoEvento) {
        if (req.getFecha() == null || req.getHoraInicio() == null || req.getHoraFin() == null) {
            throw new IllegalArgumentException("La fecha y los horarios de inicio y fin son obligatorios.");
        }
        // Un turno de duración cero no tiene sentido y, para la restricción anti-solapamiento de la
        // base, se interpretaría como un turno de 24 horas.
        if (req.getHoraFin().equals(req.getHoraInicio())) {
            throw new IllegalArgumentException("La hora de fin debe ser distinta de la de inicio.");
        }

        // Validar que la cancha existe y está habilitada
        Cancha cancha = canchaRepo.findById(req.getCanchaId())
                .orElseThrow(() -> new UsuarioNoEncontradoException("Cancha no encontrada."));

        if (cancha.getEstado() != EstadoCancha.HABILITADA) {
            throw new IllegalStateException("La cancha está en mantenimiento.");
        }

        // Validar horario vencido / antelación mínima, usando la zona horaria de la sede.
        // Esta validación es la autoridad: aunque el frontend lo permita, el backend rechaza.
        ZoneId zona = ZoneId.of(cancha.getSede().getZonaHoraria());
        ZonedDateTime ahora = ZonedDateTime.now(zona);
        ZonedDateTime inicioReserva = ZonedDateTime.of(req.getFecha(), req.getHoraInicio(), zona);

        if (inicioReserva.isBefore(ahora)) {
            throw new IllegalArgumentException("No podés reservar en un horario que ya pasó.");
        }
        if (inicioReserva.isBefore(ahora.plusMinutes(antelacionMinimaMinutos))) {
            throw new IllegalArgumentException(
                    "Tenés que reservar con al menos " + antelacionMinimaMinutos + " minutos de anticipación.");
        }

        // Libera los turnos de pagos abandonados antes de mirar si el turno está ocupado.
        expiracionService.expirarVencidas();

        // UC-31: Validar anti-solapamiento
        boolean solapado = reservaRepo.existeSolapamiento(
                req.getCanchaId(), req.getFecha(), req.getHoraInicio(), req.getHoraFin());

        if (solapado) {
            throw new TurnoNoDisponibleException(MENSAJE_TURNO_NO_DISPONIBLE);
        }

        // Si la membresía venció, deja de ser socio antes de calcular precios y límites.
        membresiaService.vencerDelUsuario(req.getUsuarioId());
        Usuario usuario = usuarioRepo.findById(req.getUsuarioId())
                .orElseThrow(() -> new UsuarioNoEncontradoException("Usuario no encontrado."));

        boolean esSocio = usuario.getRol() == Rol.SOCIO;

        // Validar días máximos de anticipación
        int diasMaximos = esSocio ? DIAS_ANTICIPO_SOCIO : DIAS_ANTICIPO_NO_SOCIO;
        if (req.getFecha().isAfter(LocalDate.now().plusDays(diasMaximos))) {
            throw new IllegalArgumentException(
                    "Solo podés reservar con hasta " + diasMaximos + " días de anticipación." +
                            (!esSocio ? " Los socios pueden reservar hasta " + DIAS_ANTICIPO_SOCIO + " días antes." : "")
            );
        }

        // Validar máximo de reservas vigentes: solo cuentan las ACTIVAS cuyo turno todavía no terminó
        // (las canceladas, vencidas, pendientes de pago y pasadas no ocupan cupo).
        int maxReservas = esSocio ? MAX_RESERVAS_SOCIO : MAX_RESERVAS_NO_SOCIO;
        long reservasVigentes = grupoEvento != null ? 0 : reservaRepo.contarVigentesDelUsuario(
                req.getUsuarioId(), ahora.toLocalDate(), ahora.toLocalTime());
        if (reservasVigentes >= maxReservas) {
            throw new IllegalStateException(
                    "Alcanzaste el límite de " + maxReservas + " reservas vigentes (tenés " + reservasVigentes
                            + "). Las reservas canceladas, vencidas o pasadas no cuentan." +
                            (!esSocio ? " Los socios pueden tener hasta " + MAX_RESERVAS_SOCIO + "." : "")
            );
        }

        // Iluminación: solo disponible si el turno arranca a las 18:00 o más tarde (validación dura)
        if (req.isIluminacion() && req.getHoraInicio().isBefore(LocalTime.of(18, 0))) {
            throw new IllegalArgumentException("La iluminación solo está disponible para turnos desde las 18:00.");
        }

        // Calcular precio base
        double descuento = precioService.obtenerDescuento(req.getCanchaId(), req.getHoraInicio(), req.getFecha());
        double precio    = cancha.getPrecioBase() * (1 - descuento);
        if (esSocio) precio *= (1 - DESCUENTO_SOCIO);
        if (req.isIluminacion()) precio += PRECIO_ILUMINACION * (esSocio ? (1 - DESCUENTO_SOCIO) : 1.0);

        // Crear reserva
        Reserva reserva = new Reserva();
        reserva.setCancha(cancha);
        reserva.setUsuario(usuario);
        reserva.setFecha(req.getFecha());
        reserva.setHoraInicio(req.getHoraInicio());
        reserva.setHoraFin(req.getHoraFin());
        reserva.setIluminacion(req.isIluminacion());
        reserva.setEstado(estadoInicial);
        reserva.setPrecioBase(cancha.getPrecioBase());
        reserva.setDescuentoAplicado(descuento);
        reserva.setGrupoEvento(grupoEvento);

        // Agregar equipamiento si hay (validando disponibilidad y stock)
        if (req.getEquipamiento() != null && !req.getEquipamiento().isEmpty()) {
            for (CrearReservaRequest.ItemCantidad ic : req.getEquipamiento()) {
                ItemEquipamiento item = itemRepo.findById(ic.getItemId())
                        .orElseThrow(() -> new UsuarioNoEncontradoException("Item no encontrado."));
                if (!item.isDisponible()) {
                    throw new IllegalStateException("El extra '" + item.getNombre() + "' no está disponible.");
                }
                if (ic.getCantidad() <= 0) {
                    throw new IllegalArgumentException("La cantidad de '" + item.getNombre() + "' debe ser mayor a 0.");
                }
                if (ic.getCantidad() > item.getStock()) {
                    throw new IllegalStateException("No hay stock suficiente de '" + item.getNombre()
                            + "' (disponible: " + item.getStock() + ").");
                }
                double precioItem = item.getPrecioPorUnidad() * ic.getCantidad();
                if (esSocio) precioItem *= (1 - DESCUENTO_SOCIO);
                precio += precioItem;
            }
        }

        reserva.setPrecioTotal(precio);
        Reserva guardada;
        try {
            // saveAndFlush: la restricción anti-solapamiento de la base se evalúa al ejecutar el INSERT,
            // así que hay que forzarlo acá para poder traducir el error en lugar de que explote en el commit.
            guardada = reservaRepo.saveAndFlush(reserva);
        } catch (DataIntegrityViolationException e) {
            if (esViolacionDeSolapamiento(e)) {
                throw new TurnoNoDisponibleException(MENSAJE_TURNO_NO_DISPONIBLE, e);
            }
            throw e;
        }

        // Guardar detalle de equipamiento
        if (req.getEquipamiento() != null) {
            for (CrearReservaRequest.ItemCantidad ic : req.getEquipamiento()) {
                ItemEquipamiento item = itemRepo.findById(ic.getItemId()).get();
                ReservaEquipamiento re = new ReservaEquipamiento();
                re.setReserva(guardada);
                re.setItem(item);
                re.setCantidad(ic.getCantidad());
                re.setPrecioUnitario(item.getPrecioPorUnidad());
                reservaEquipRepo.save(re);
            }
        }
        if (recalcular) {
            Long canchaIdTrigger = req.getCanchaId();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    precioService.recalcularCancha(canchaIdTrigger);
                }
            });
        }

        return guardada;
    }

    // ── T-35: reservas en bloque para socios (evento) ─────────────────────────

    /**
     * Canchas habilitadas de una sede con su disponibilidad y precio (de socio) para un día y horario.
     * Sirve para que el socio elija las canchas del evento.
     */
    @Transactional
    public List<Map<String, Object>> disponibilidadEvento(Long sedeId, LocalDate fecha, LocalTime inicio,
                                                          LocalTime fin, boolean iluminacion) {
        if (fecha == null || inicio == null || fin == null) {
            throw new IllegalArgumentException("La fecha y los horarios de inicio y fin son obligatorios.");
        }
        expiracionService.expirarVencidas();
        List<Map<String, Object>> resultado = new java.util.ArrayList<>();
        for (Cancha c : canchaRepo.findBySedeIdAndEstado(sedeId, EstadoCancha.HABILITADA)) {
            Map<String, Object> fila = new HashMap<>();
            fila.put("canchaId", c.getId());
            fila.put("nombre", c.getNombre());
            fila.put("tipo", c.getTipo());
            fila.put("libre", !reservaRepo.existeSolapamiento(c.getId(), fecha, inicio, fin));
            fila.put("precio", precioDeSocio(c, fecha, inicio, iluminacion));
            resultado.add(fila);
        }
        return resultado;
    }

    private double precioDeSocio(Cancha cancha, LocalDate fecha, LocalTime inicio, boolean iluminacion) {
        double descuento = precioService.obtenerDescuento(cancha.getId(), inicio, fecha);
        double precio = cancha.getPrecioBase() * (1 - descuento) * (1 - DESCUENTO_SOCIO);
        if (iluminacion) precio += PRECIO_ILUMINACION * (1 - DESCUENTO_SOCIO);
        return precio;
    }

    /**
     * Crea las reservas (PENDIENTE_PAGO) de un evento de socios: una por cancha, todas del mismo día y horario.
     * Es todo o nada: si alguna cancha no está libre no se crea ninguna y se informa cuáles están ocupadas.
     * Las reservas del evento comparten {@code grupoEvento} y no cuentan contra el límite de reservas.
     */
    @Transactional
    public List<Reserva> crearEvento(CrearEventoRequest req) {
        membresiaService.vencerDelUsuario(req.getUsuarioId());
        Usuario usuario = usuarioRepo.findById(req.getUsuarioId())
                .orElseThrow(() -> new UsuarioNoEncontradoException("Usuario no encontrado."));
        if (usuario.getRol() != Rol.SOCIO) {
            throw new IllegalStateException("Solo los socios pueden reservar varias canchas para un evento.");
        }
        if (req.getSedeId() == null || req.getCanchaIds() == null || req.getCanchaIds().isEmpty()) {
            throw new IllegalArgumentException("Elegí al menos una cancha para el evento.");
        }

        // Canchas sin repetir, todas de la sede indicada y habilitadas.
        List<Cancha> canchas = new java.util.ArrayList<>();
        for (Long id : new java.util.LinkedHashSet<>(req.getCanchaIds())) {
            Cancha c = canchaRepo.findById(id)
                    .orElseThrow(() -> new UsuarioNoEncontradoException("Cancha no encontrada."));
            if (!c.getSede().getId().equals(req.getSedeId())) {
                throw new IllegalArgumentException("La cancha '" + c.getNombre() + "' no pertenece a esa sede.");
            }
            if (c.getEstado() != EstadoCancha.HABILITADA) {
                throw new IllegalStateException("La cancha '" + c.getNombre() + "' está en mantenimiento.");
            }
            canchas.add(c);
        }
        if (req.getFecha() == null || req.getHoraInicio() == null || req.getHoraFin() == null) {
            throw new IllegalArgumentException("La fecha y los horarios de inicio y fin son obligatorios.");
        }

        // Todo o nada: se revisan todas antes de crear alguna, para informar cuáles están ocupadas.
        expiracionService.expirarVencidas();
        List<Map<String, Object>> ocupadas = new java.util.ArrayList<>();
        for (Cancha c : canchas) {
            if (reservaRepo.existeSolapamiento(c.getId(), req.getFecha(), req.getHoraInicio(), req.getHoraFin())) {
                ocupadas.add(Map.of("id", c.getId(), "nombre", c.getNombre()));
            }
        }
        if (!ocupadas.isEmpty()) {
            throw new EventoNoDisponibleException(
                    "Hay canchas que ya no están libres en ese horario. No se reservó ninguna.", ocupadas);
        }

        String grupo = java.util.UUID.randomUUID().toString();
        List<Reserva> creadas = new java.util.ArrayList<>();
        for (Cancha c : canchas) {
            CrearReservaRequest una = new CrearReservaRequest();
            una.setUsuarioId(usuario.getId());
            una.setCanchaId(c.getId());
            una.setFecha(req.getFecha());
            una.setHoraInicio(req.getHoraInicio());
            una.setHoraFin(req.getHoraFin());
            una.setIluminacion(req.isIluminacion());
            // Si otro pedido gana una cancha justo ahora, el INSERT falla y se deshace todo el evento.
            creadas.add(crearReservaConEstado(una, EstadoReserva.PENDIENTE_PAGO, false, grupo));
        }
        return creadas;
    }

    /** Las reservas del mismo evento que {@code reserva} (ella incluida), o solo ella si no es de un evento. */
    public List<Reserva> reservasDelMismoEvento(Reserva reserva) {
        if (reserva.getGrupoEvento() == null) return List.of(reserva);
        return reservaRepo.findByGrupoEventoOrderByCanchaIdAsc(reserva.getGrupoEvento());
    }

    /**
     * Confirma todas las reservas de un evento cuyo pago fue aprobado. Todo o nada: si alguna ya no se puede
     * confirmar (venció y otra persona tomó esa cancha), no se confirma ninguna y las pendientes se cancelan.
     *
     * @return false si no se pudo confirmar el evento: hay que reembolsar el pago
     */
    @Transactional
    public boolean confirmarGrupo(List<Reserva> reservas) {
        boolean todasConfirmables = reservas.stream()
                .allMatch(r -> r.getEstado() == EstadoReserva.ACTIVA || puedeConfirmarse(r));
        if (!todasConfirmables) {
            for (Reserva r : reservas) {
                if (r.getEstado() == EstadoReserva.PENDIENTE_PAGO) cancelarPorPago(r);
            }
            return false;
        }
        for (Reserva r : reservas) confirmarReserva(r);
        return true;
    }

    /** Cancela todas las reservas de un evento (pago rechazado, vencido o cancelado). */
    @Transactional
    public void cancelarGrupoPorPago(List<Reserva> reservas) {
        for (Reserva r : reservas) cancelarPorPago(r);
    }

    static final String MENSAJE_TURNO_NO_DISPONIBLE =
            "Ese turno ya fue reservado o tiene un pago en curso. Elegí otro horario.";

    /** SQLSTATE 23P01 = exclusion_violation: la restricción reserva_sin_solapamiento rechazó el INSERT. */
    private static final String SQLSTATE_EXCLUSION_VIOLATION = "23P01";

    private static boolean esViolacionDeSolapamiento(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && SQLSTATE_EXCLUSION_VIOLATION.equals(sql.getSQLState())) {
                return true;
            }
            if (t.getCause() == t) break;
        }
        return false;
    }

    /**
     * Confirma una reserva cuyo pago fue aprobado y dispara el recálculo de precios.
     * Si la reserva había vencido (CANCELADA por falta de pago) y el turno sigue libre, se reactiva.
     *
     * @return false si el turno ya lo tomó otra persona: la reserva queda cancelada y el pago hay que reembolsarlo
     */
    @Transactional
    public boolean confirmarReserva(Reserva reserva) {
        if (reserva.getEstado() == EstadoReserva.ACTIVA) return true;
        if (!puedeConfirmarse(reserva)) return false;

        reserva.setEstado(EstadoReserva.ACTIVA);
        reservaRepo.save(reserva);
        Long canchaId = reserva.getCancha().getId();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                precioService.recalcularCancha(canchaId);
            }
        });
        return true;
    }

    /** Una reserva pendiente se puede confirmar; una vencida, solo si nadie más tomó el turno. */
    private boolean puedeConfirmarse(Reserva r) {
        if (r.getEstado() == EstadoReserva.PENDIENTE_PAGO) return true;
        if (r.getEstado() != EstadoReserva.CANCELADA) return false;
        return !reservaRepo.existeSolapamientoExcluyendo(
                r.getId(), r.getCancha().getId(), r.getFecha(), r.getHoraInicio(), r.getHoraFin());
    }

    /** Antes de cobrar: falla si la reserva venció y otra persona ya tomó el turno (así no se cobra en vano). */
    @Transactional(readOnly = true)
    public void verificarQueSePuedePagar(Reserva reserva) {
        if (!puedeConfirmarse(reserva) && reserva.getEstado() != EstadoReserva.ACTIVA) {
            throw new TurnoNoDisponibleException(
                    "La reserva venció y el turno ya no está disponible. Elegí otro horario.");
        }
    }

    /** Cancela una reserva (pago rechazado/vencido/cancelado). */
    @Transactional
    public void cancelarPorPago(Reserva reserva) {
        reserva.setEstado(EstadoReserva.CANCELADA);
        reservaRepo.save(reserva);
    }

    // ── UC-41: Historial de reservas ──────────────────────────────────────────

    public List<Reserva> historialUsuario(Long usuarioId) {
        return reservaRepo.findByUsuarioId(usuarioId);
    }

    public List<Reserva> reservasSinCalificarAdmin(Long usuarioId) {
        return reservaRepo.findReservasSinCalificarAdmin(usuarioId, LocalDate.now(), LocalTime.now());
    }

    // ── UC-42: Cancelar reserva ───────────────────────────────────────────────

    @Transactional
    public Reserva cancelarReserva(Long reservaId, Long usuarioId) {
        Reserva reserva = reservaRepo.findById(reservaId)
                .orElseThrow(() -> new UsuarioNoEncontradoException("Reserva no encontrada."));

        if (!reserva.getUsuario().getId().equals(usuarioId)) {
            throw new IllegalStateException("No podés cancelar una reserva que no es tuya.");
        }

        if (reserva.getEstado() != EstadoReserva.ACTIVA) {
            throw new IllegalStateException("La reserva ya está cancelada o rechazada.");
        }

        // Verificar regla de horas mínimas
        LocalDateTime inicioReserva = LocalDateTime.of(reserva.getFecha(), reserva.getHoraInicio());
        LocalDateTime ahora = LocalDateTime.now();
        long horasRestantes = java.time.Duration.between(ahora, inicioReserva).toHours();

        if (horasRestantes < HORAS_MIN_CANCELACION) {
            throw new IllegalStateException(
                    "No podés cancelar con menos de " + HORAS_MIN_CANCELACION + " horas de anticipación.");
        }

        // Cancelar una reserva de un evento cancela el evento completo (todas sus canchas).
        for (Reserva r : reservasDelMismoEvento(reserva)) {
            if (r.getEstado() == EstadoReserva.ACTIVA || r.getEstado() == EstadoReserva.PENDIENTE_PAGO) {
                r.setEstado(EstadoReserva.CANCELADA);
                reservaRepo.save(r);
            }
        }
        return reserva;
    }

    public Map<String, Object> calcularPrecioPreview(Long canchaId, LocalTime hora, Long usuarioId, LocalDate fecha) {
        Cancha cancha = canchaRepo.findById(canchaId)
                .orElseThrow(() -> new UsuarioNoEncontradoException("Cancha no encontrada."));

        boolean esSocio = false;
        if (usuarioId != null) {
            membresiaService.vencerDelUsuario(usuarioId);
            Usuario u = usuarioRepo.findById(usuarioId).orElse(null);
            esSocio = u != null && u.getRol() == Rol.SOCIO;
        }

        double descuento                   = precioService.obtenerDescuento(canchaId, hora, fecha);
        double precioTrasPrecioInteligente = cancha.getPrecioBase() * (1 - descuento);
        double precioFinal                 = esSocio ? precioTrasPrecioInteligente * (1 - DESCUENTO_SOCIO) : precioTrasPrecioInteligente;

        Map<String, Object> result = new HashMap<>();
        result.put("precioBase",                  cancha.getPrecioBase());
        result.put("descuentoPorcentaje",         Math.round(descuento * 100));
        result.put("precioTrasPrecioInteligente", precioTrasPrecioInteligente);
        result.put("precioFinal",                 precioFinal);
        result.put("esSocio",                     esSocio);
        result.put("descuentoSocio",              esSocio ? 10 : 0);
        return result;
    }

    public List<Map<String, Object>> obtenerDescuentosCancha(Long canchaId) {
        return precioService.obtenerDescuentosPorCancha(canchaId);
    }
}