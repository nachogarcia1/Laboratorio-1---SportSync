package com.sportsync.backend.repository;

import com.sportsync.backend.model.reserva.PagoMembresia;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PagoMembresiaRepository extends JpaRepository<PagoMembresia, Long> {
}
