-- Rollback de la migración 12: borra la tabla pago_membresia (se pierde el registro de pagos de membresías).
DROP TABLE IF EXISTS pago_membresia;
