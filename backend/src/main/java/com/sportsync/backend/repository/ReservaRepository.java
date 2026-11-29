package com.sportsync.backend.repository;

import com.sportsync.backend.model.admin.EstadoReserva;
import com.sportsync.backend.model.reserva.Reserva;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

public interface ReservaRepository extends JpaRepository<Reserva, Long> {

    // Historial de un usuario
    List<Reserva> findByUsuarioId(Long usuarioId);

    // Reservas pasadas sin calificación de admin
    @Query("""
        SELECT r FROM Reserva r
        WHERE r.usuario.id = :usuarioId
        AND (r.fecha < :hoy OR (r.fecha = :hoy AND r.horaFin < :ahora))
        AND NOT EXISTS (
            SELECT cu FROM CriticaUsuario cu WHERE cu.reserva.id = r.id
        )
    """)
    List<Reserva> findReservasSinCalificarAdmin(
            @Param("usuarioId") Long usuarioId,
            @Param("hoy") LocalDate hoy,
            @Param("ahora") LocalTime ahora
    );

    // Reservas activas de una cancha en una fecha
    List<Reserva> findByCanchaIdAndFechaAndEstado(Long canchaId, LocalDate fecha, EstadoReserva estado);

    // Reservas que ocupan el turno (confirmadas o con pago en curso)
    List<Reserva> findByCanchaIdAndFechaAndEstadoIn(Long canchaId, LocalDate fecha, java.util.Collection<EstadoReserva> estados);

    // Reporte mensual: trae todo lo necesario en una sola query (sin N+1).
    @Query("""
        SELECT DISTINCT r FROM Reserva r
        JOIN FETCH r.cancha c
        JOIN FETCH c.sede
        JOIN FETCH r.usuario
        LEFT JOIN FETCH r.equipamiento e
        LEFT JOIN FETCH e.item
        WHERE r.fecha BETWEEN :desde AND :hasta
        ORDER BY r.fecha, r.horaInicio
    """)
    List<Reserva> findParaReporte(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    // Validación anti-solapamiento (UC-31)
    @Query("""
        SELECT COUNT(r) > 0 FROM Reserva r
        WHERE r.cancha.id = :canchaId
        AND r.fecha = :fecha
        AND r.estado IN (com.sportsync.backend.model.admin.EstadoReserva.ACTIVA,
                         com.sportsync.backend.model.admin.EstadoReserva.PENDIENTE_PAGO)
        AND r.horaInicio < :horaFin
        AND r.horaFin > :horaInicio
    """)
    boolean existeSolapamiento(
            @Param("canchaId") Long canchaId,
            @Param("fecha") LocalDate fecha,
            @Param("horaInicio") LocalTime horaInicio,
            @Param("horaFin") LocalTime horaFin
    );

    /** Igual que {@link #existeSolapamiento} pero ignorando una reserva (para revalidar una que ya existe). */
    @Query("""
        SELECT COUNT(r) > 0 FROM Reserva r
        WHERE r.cancha.id = :canchaId
        AND r.id <> :reservaId
        AND r.fecha = :fecha
        AND r.estado IN (com.sportsync.backend.model.admin.EstadoReserva.ACTIVA,
                         com.sportsync.backend.model.admin.EstadoReserva.PENDIENTE_PAGO)
        AND r.horaInicio < :horaFin
        AND r.horaFin > :horaInicio
    """)
    boolean existeSolapamientoExcluyendo(
            @Param("reservaId") Long reservaId,
            @Param("canchaId") Long canchaId,
            @Param("fecha") LocalDate fecha,
            @Param("horaInicio") LocalTime horaInicio,
            @Param("horaFin") LocalTime horaFin
    );

    @Query("""
    SELECT r.horaInicio, COUNT(r)
    FROM Reserva r
    WHERE r.cancha.id = :canchaId
    AND r.fecha >= :desde
    AND r.estado <> com.sportsync.backend.model.admin.EstadoReserva.CANCELADA
    GROUP BY r.horaInicio
""")
    List<Object[]> contarReservasPorSlot(
            @Param("canchaId") Long canchaId,
            @Param("desde") LocalDate desde
    );

    long countByUsuarioIdAndEstado(Long usuarioId, EstadoReserva estado);

    /** Todas las reservas de un evento de socios. */
    List<Reserva> findByGrupoEventoOrderByCanchaIdAsc(String grupoEvento);

    /**
     * Reservas que cuentan contra el límite del usuario (T-29): solo las ACTIVAS cuyo turno todavía no terminó.
     * Las de un evento de socios (T-35) no cuentan.
     * Las canceladas, las rechazadas, las pendientes de pago y las que ya pasaron no cuentan. Una hora de fin
     * menor o igual a la de inicio significa que el turno termina a medianoche (del día siguiente).
     */
    @Query("""
    SELECT COUNT(r) FROM Reserva r
    WHERE r.usuario.id = :usuarioId
    AND r.estado = com.sportsync.backend.model.admin.EstadoReserva.ACTIVA
    AND r.grupoEvento IS NULL
    AND (r.fecha > :hoy
         OR (r.fecha = :hoy AND (r.horaFin > :ahora OR r.horaFin <= r.horaInicio)))
""")
    long contarVigentesDelUsuario(@Param("usuarioId") Long usuarioId,
                                  @Param("hoy") LocalDate hoy,
                                  @Param("ahora") java.time.LocalTime ahora);

    List<Reserva> findByFechaAndEstado(LocalDate fecha, EstadoReserva estado);

    @Query("SELECT DISTINCT r.cancha.sede.id FROM Reserva r WHERE r.usuario.id = :usuarioId AND r.estado <> com.sportsync.backend.model.admin.EstadoReserva.CANCELADA")
    Set<Long> findSedesConHistorialDeUsuario(@Param("usuarioId") Long usuarioId);
}