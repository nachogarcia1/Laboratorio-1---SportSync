package com.sportsync.backend.repository;

import com.sportsync.backend.model.admin.EstadoMembresia;
import com.sportsync.backend.model.admin.Membresia;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface MembresiaRepository extends JpaRepository<Membresia, Long> {
    Optional<Membresia> findByUsuarioIdAndEstado(Long usuarioId, EstadoMembresia estado);

    /** La membresía más reciente del usuario (vigente, vencida o cancelada). */
    Optional<Membresia> findFirstByUsuarioIdOrderByIdDesc(Long usuarioId);

    /** Membresías ACTIVAS ya vencidas cuyo usuario todavía figura como socio (T-32). */
    @org.springframework.data.jpa.repository.Query("""
        SELECT m FROM Membresia m
        WHERE m.estado = com.sportsync.backend.model.admin.EstadoMembresia.ACTIVA
        AND m.fechaVencimiento < :hoy
        AND m.usuario.rol = com.sportsync.backend.model.entidades.Rol.SOCIO
    """)
    java.util.List<Membresia> findVencidasConUsuarioSocio(
            @org.springframework.data.repository.query.Param("hoy") java.time.LocalDate hoy);
}
