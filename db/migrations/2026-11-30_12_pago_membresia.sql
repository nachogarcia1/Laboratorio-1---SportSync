-- =============================================================================
-- Migración 12 — pago_membresia: pagos de la cuota de socio con Mercado Pago
-- =============================================================================
-- Hibernate (ddl-auto=update) crea la tabla sola al arrancar; este script sirve para
-- aplicarla antes de desplegar. Es idempotente y no toca datos existentes.
-- =============================================================================

CREATE TABLE IF NOT EXISTS pago_membresia (
    id             bigserial PRIMARY KEY,
    usuario_id     bigint           NOT NULL REFERENCES usuario(id) ON DELETE CASCADE,
    monto          double precision NOT NULL,
    metodo         varchar(255)     NOT NULL,
    estado         varchar(255)     NOT NULL,
    preferencia_id varchar(255),
    proveedor_id   varchar(255),
    created_at     timestamp        NOT NULL,
    updated_at     timestamp        NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_pago_membresia_usuario ON pago_membresia (usuario_id);
