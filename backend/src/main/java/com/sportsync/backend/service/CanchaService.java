package com.sportsync.backend.service;

import com.sportsync.backend.exception.UsuarioNoEncontradoException;
import com.sportsync.backend.model.cancha.Cancha;
import com.sportsync.backend.model.admin.EstadoCancha;
import com.sportsync.backend.model.sede.Sede;
import com.sportsync.backend.repository.CanchaRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class CanchaService {

    private final CanchaRepository repo;
    private final SedeService sedeService;

    public CanchaService(CanchaRepository repo, SedeService sedeService) {
        this.repo = repo;
        this.sedeService = sedeService;
    }

    // ── Listado por sede ──────────────────────────────────────────────────────

    public List<Cancha> listarPorSede(Long sedeId) {
        return repo.findBySedeId(sedeId);
    }

    public List<Cancha> listarHabilitadasPorSede(Long sedeId) {
        return repo.findBySedeIdAndEstado(sedeId, EstadoCancha.HABILITADA);
    }

    // ── Búsqueda por nombre y tipo ────────────────────────────────────────────

    public List<Cancha> buscar(String nombre, Integer tipo) {
        // Pre-calcular el patrón LIKE: "%" = todos, "%texto%" = filtrado por nombre
        // Evita pasar null a LOWER() en SQL, lo que causa "function lower(bytea) does not exist"
        String patron = (nombre == null || nombre.isBlank()) ? "%" : ("%" + nombre.toLowerCase() + "%");
        return repo.buscar(EstadoCancha.HABILITADA, patron, tipo);
    }

    // ── Filtros públicos (UC-21) ──────────────────────────────────────────────

    public List<Cancha> filtrar(Long sedeId, Integer tipo) {
        if (sedeId != null && tipo != null) {
            return repo.findBySedeIdAndTipoAndEstado(sedeId, tipo, EstadoCancha.HABILITADA);
        }
        if (sedeId != null) {
            return repo.findBySedeIdAndEstado(sedeId, EstadoCancha.HABILITADA);
        }
        if (tipo != null) {
            validarTipo(tipo);
            return repo.findByTipo(tipo);
        }
        return repo.findAll();
    }

    // ── Detalle ───────────────────────────────────────────────────────────────

    public Cancha obtenerPorId(Long id) {
        return repo.findById(id)
                .orElseThrow(() -> new UsuarioNoEncontradoException("Cancha no encontrada."));
    }

    // ── Crear ─────────────────────────────────────────────────────────────────

    public Cancha crear(Long sedeId, Cancha cancha) {
        validarTipo(cancha.getTipo());
        validarHorario(cancha.getHoraApertura(), cancha.getHoraCierre());

        Sede sede = sedeService.obtenerPorId(sedeId);
        cancha.setSede(sede);
        cancha.setEstado(EstadoCancha.NO_HABILITADA);

        return repo.save(cancha);
    }

    // ── Editar ────────────────────────────────────────────────────────────────

    public Cancha editar(Long id, String nuevoNombre, Integer nuevoTipo, Double nuevoPrecio,
                         String horaApertura, String horaCierre, Integer duracionTurnoMin, String diasSemana) {
        Cancha cancha = obtenerPorId(id);

        // El horario resultante (el nuevo o, si no se manda, el que ya tenía) tiene que ser coherente.
        validarHorario(
                horaApertura != null && !horaApertura.isBlank() ? horaApertura : cancha.getHoraApertura(),
                horaCierre   != null && !horaCierre.isBlank()   ? horaCierre   : cancha.getHoraCierre());

        if (nuevoNombre != null && !nuevoNombre.isBlank()) {
            cancha.setNombre(nuevoNombre);
        }
        if (nuevoTipo != null) {
            validarTipo(nuevoTipo);
            cancha.setTipo(nuevoTipo);
        }
        if (nuevoPrecio != null && nuevoPrecio > 0) {
            cancha.setPrecioBase(nuevoPrecio);
        }
        if (horaApertura != null && !horaApertura.isBlank()) cancha.setHoraApertura(horaApertura);
        if (horaCierre != null && !horaCierre.isBlank())     cancha.setHoraCierre(horaCierre);
        if (duracionTurnoMin != null && duracionTurnoMin > 0) cancha.setDuracionTurnoMin(duracionTurnoMin);
        if (diasSemana != null && !diasSemana.isBlank())     cancha.setDiasSemana(diasSemana);

        return repo.save(cancha);
    }

    // ── Cambiar estado ────────────────────────────────────────────────────────

    public Cancha cambiarEstado(Long id, EstadoCancha nuevoEstado) {
        Cancha cancha = obtenerPorId(id);
        cancha.setEstado(nuevoEstado);
        return repo.save(cancha);
    }

    // ── Eliminar ──────────────────────────────────────────────────────────────

    public void eliminar(Long id) {
        if (!repo.existsById(id)) {
            throw new UsuarioNoEncontradoException("Cancha no encontrada.");
        }
        repo.deleteById(id);
    }

    // ── Validación horario ────────────────────────────────────────────────────

    /** La cancha abre y cierra el mismo día: el cierre tiene que ser posterior a la apertura. */
    static void validarHorario(String apertura, String cierre) {
        java.time.LocalTime abre;
        java.time.LocalTime cierra;
        try {
            abre = java.time.LocalTime.parse(apertura);
            cierra = java.time.LocalTime.parse(cierre);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Horario inválido: usá el formato HH:mm (por ejemplo 08:00).");
        }
        if (!cierra.isAfter(abre)) {
            throw new IllegalArgumentException("El horario de cierre debe ser posterior al de apertura.");
        }
    }

    // ── Validación tipo ───────────────────────────────────────────────────────

    private void validarTipo(int tipo) {
        if (tipo != 5 && tipo != 7 && tipo != 11) {
            throw new IllegalArgumentException("Tipo de cancha inválido. Debe ser 5, 7 u 11.");
        }
    }
}