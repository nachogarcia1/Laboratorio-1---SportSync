package com.sportsync.backend.service;

import com.sportsync.backend.model.admin.EstadoMembresia;
import com.sportsync.backend.model.admin.Membresia;
import com.sportsync.backend.model.entidades.Rol;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.repository.MembresiaRepository;
import com.sportsync.backend.repository.UsuarioRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Vencimiento de membresías (T-32). El estado "vencida" no se guarda: se deriva de la fecha (una membresía ACTIVA
 * con vencimiento anterior a hoy). Lo que sí se actualiza es el rol: al vencer, el usuario pasa de SOCIO a NO_SOCIO
 * y deja de recibir los beneficios.
 *
 * El vencimiento se aplica en un job por hora y también "al usarlo" (reservar, ver el perfil, renovar), porque en
 * un servidor que se duerme un job puede no correr.
 */
@Service
public class MembresiaService {

    public static final ZoneId ZONA = ZoneId.of("America/Argentina/Buenos_Aires");

    public static final String VIGENTE = "VIGENTE";
    public static final String VENCIDA = "VENCIDA";
    public static final String SIN_MEMBRESIA = "SIN_MEMBRESIA";

    private final MembresiaRepository membresiaRepo;
    private final UsuarioRepository usuarioRepo;
    private final Clock clock;

    public MembresiaService(MembresiaRepository membresiaRepo, UsuarioRepository usuarioRepo, Clock clock) {
        this.membresiaRepo = membresiaRepo;
        this.usuarioRepo = usuarioRepo;
        this.clock = clock;
    }

    /** Hoy, en la zona horaria de Argentina (el servidor puede estar en UTC). */
    public LocalDate hoy() {
        return LocalDate.now(clock.withZone(ZONA));
    }

    /** Pasa a NO_SOCIO a todos los socios con la membresía vencida. @return cuántos usuarios se degradaron */
    @Transactional
    public int vencerVencidas() {
        int n = 0;
        for (Membresia m : membresiaRepo.findVencidasConUsuarioSocio(hoy())) {
            degradar(m.getUsuario());
            n++;
        }
        return n;
    }

    /** Aplica el vencimiento a un usuario puntual, justo antes de usar su rol. */
    @Transactional
    public void vencerDelUsuario(Long usuarioId) {
        if (usuarioId == null) return;
        usuarioRepo.findById(usuarioId).ifPresent(u -> {
            if (u.getRol() != Rol.SOCIO) return;
            membresiaRepo.findByUsuarioIdAndEstado(usuarioId, EstadoMembresia.ACTIVA)
                    .filter(m -> m.getFechaVencimiento().isBefore(hoy()))
                    .ifPresent(m -> degradar(u));
        });
    }

    /**
     * Convierte al usuario en socio por 12 meses (cancela la membresía ACTIVA anterior, si hay). La usan los dos
     * caminos de pago: la tarjeta simulada y Mercado Pago.
     */
    @Transactional
    public Membresia activar(Usuario usuario) {
        membresiaRepo.findByUsuarioIdAndEstado(usuario.getId(), EstadoMembresia.ACTIVA)
                .ifPresent(m -> { m.setEstado(EstadoMembresia.CANCELADA); membresiaRepo.save(m); });

        usuario.setRol(Rol.SOCIO);
        usuarioRepo.save(usuario);

        Membresia membresia = new Membresia();
        membresia.setUsuario(usuario);
        membresia.setFechaInicio(hoy());
        membresia.setFechaVencimiento(hoy().plusYears(1));
        membresia.setEstado(EstadoMembresia.ACTIVA);
        return membresiaRepo.save(membresia);
    }

    private void degradar(Usuario u) {
        u.setRol(Rol.NO_SOCIO);
        usuarioRepo.save(u);
    }

    /** Estado de la membresía de un usuario: { estado, fechaInicio, fechaVencimiento, diasRestantes, rol }. */
    @Transactional
    public Map<String, Object> estado(Long usuarioId) {
        vencerDelUsuario(usuarioId);
        Usuario u = usuarioRepo.findById(usuarioId).orElseThrow();
        Map<String, Object> r = describir(membresiaRepo.findFirstByUsuarioIdOrderByIdDesc(usuarioId).orElse(null));
        r.put("rol", u.getRol().name());
        return r;
    }

    /** Para el panel del admin: usuarioId → estado de su membresía más reciente. */
    @Transactional
    public Map<Long, Map<String, Object>> estadosDeTodos() {
        vencerVencidas();
        Map<Long, Membresia> ultima = new HashMap<>();
        for (Membresia m : membresiaRepo.findAll()) {
            Long id = m.getUsuario().getId();
            if (!ultima.containsKey(id) || ultima.get(id).getId() < m.getId()) ultima.put(id, m);
        }
        Map<Long, Map<String, Object>> resultado = new LinkedHashMap<>();
        ultima.forEach((id, m) -> resultado.put(id, describir(m)));
        return resultado;
    }

    private Map<String, Object> describir(Membresia m) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (m == null || m.getEstado() != EstadoMembresia.ACTIVA) {
            r.put("estado", SIN_MEMBRESIA);
            return r;
        }
        long dias = ChronoUnit.DAYS.between(hoy(), m.getFechaVencimiento());
        r.put("estado", dias >= 0 ? VIGENTE : VENCIDA);
        r.put("fechaInicio", m.getFechaInicio().toString());
        r.put("fechaVencimiento", m.getFechaVencimiento().toString());
        r.put("diasRestantes", Math.max(dias, 0));
        return r;
    }

    /** Revisión de uso general: devuelve las membresías ya vencidas (para pruebas y reportes). */
    @Transactional(readOnly = true)
    public List<Membresia> vencidasPendientes() {
        return membresiaRepo.findVencidasConUsuarioSocio(hoy());
    }
}
