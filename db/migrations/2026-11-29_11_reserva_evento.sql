-- =============================================================================
-- Migración 11 — reserva: grupo de evento (reservas en bloque para socios)
-- =============================================================================
-- Un socio puede reservar varias canchas de una sede para el mismo día y horario
-- (un "evento"). Cada cancha es una reserva normal; las del mismo evento comparten
-- el valor de grupo_evento (un UUID). NULL = reserva común.
--
-- Hibernate (ddl-auto=update) agrega la columna sola al arrancar; este script sirve
-- para aplicarla antes de desplegar y para crear el índice, que Hibernate no crea.
-- Es idempotente y no toca datos: las reservas existentes quedan con grupo_evento NULL.
-- =============================================================================

ALTER TABLE reserva ADD COLUMN IF NOT EXISTS grupo_evento varchar(36);

CREATE INDEX IF NOT EXISTS idx_reserva_grupo_evento
    ON reserva (grupo_evento)
    WHERE grupo_evento IS NOT NULL;
