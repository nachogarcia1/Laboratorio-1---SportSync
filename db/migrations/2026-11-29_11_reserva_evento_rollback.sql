-- =============================================================================
-- Rollback Migración 11 — reserva: grupo de evento
-- =============================================================================
-- AVISO: se pierde qué reservas formaban parte de un mismo evento (las reservas
-- en sí no se borran). Solo tiene sentido si también se revierte el código.
-- =============================================================================

DROP INDEX IF EXISTS idx_reserva_grupo_evento;
ALTER TABLE reserva DROP COLUMN IF EXISTS grupo_evento;
