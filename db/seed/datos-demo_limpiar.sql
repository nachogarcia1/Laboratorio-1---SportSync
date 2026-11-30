-- Borra los datos demo cargados por datos-demo.sql (sedes "SportSync ..." y usuarios @sportsync.demo).
-- No toca cuentas reales (por ejemplo tu admin o tu usuario de Google).
-- Uso:  psql "<URL>" -v ON_ERROR_STOP=1 -f db/seed/datos-demo_limpiar.sql

BEGIN;

DELETE FROM critica_cancha
 WHERE usuario_id IN (SELECT id FROM usuario WHERE email LIKE '%@sportsync.demo')
    OR cancha_id IN (SELECT c.id FROM cancha c JOIN sede s ON s.id = c.sede_id WHERE s.nombre LIKE 'SportSync %');

DELETE FROM pago
 WHERE reserva_id IN (SELECT r.id FROM reserva r
                       WHERE r.usuario_id IN (SELECT id FROM usuario WHERE email LIKE '%@sportsync.demo')
                          OR r.cancha_id IN (SELECT c.id FROM cancha c JOIN sede s ON s.id = c.sede_id WHERE s.nombre LIKE 'SportSync %'));

DELETE FROM reserva_equipamiento
 WHERE reserva_id IN (SELECT r.id FROM reserva r
                       WHERE r.usuario_id IN (SELECT id FROM usuario WHERE email LIKE '%@sportsync.demo')
                          OR r.cancha_id IN (SELECT c.id FROM cancha c JOIN sede s ON s.id = c.sede_id WHERE s.nombre LIKE 'SportSync %'));

DELETE FROM reserva
 WHERE usuario_id IN (SELECT id FROM usuario WHERE email LIKE '%@sportsync.demo')
    OR cancha_id IN (SELECT c.id FROM cancha c JOIN sede s ON s.id = c.sede_id WHERE s.nombre LIKE 'SportSync %');

DELETE FROM descuento_horario
 WHERE cancha_id IN (SELECT c.id FROM cancha c JOIN sede s ON s.id = c.sede_id WHERE s.nombre LIKE 'SportSync %');

DELETE FROM item_equipamiento WHERE sede_id IN (SELECT id FROM sede WHERE nombre LIKE 'SportSync %');
DELETE FROM cancha            WHERE sede_id IN (SELECT id FROM sede WHERE nombre LIKE 'SportSync %');
DELETE FROM sede              WHERE nombre LIKE 'SportSync %';

DELETE FROM membresia WHERE usuario_id IN (SELECT id FROM usuario WHERE email LIKE '%@sportsync.demo');
DELETE FROM usuario   WHERE email LIKE '%@sportsync.demo';

COMMIT;
