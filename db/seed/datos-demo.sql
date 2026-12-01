-- =============================================================================
-- SportSync — datos de demostración (T-37)
--
-- Carga: 5 sedes de Buenos Aires con dirección y coordenadas, 14 canchas (fútbol 5/7/11),
-- equipamiento por sede, 1 admin + 4 socios + 4 no socios, reservas pasadas y futuras
-- (relativas a la fecha en que se ejecuta), pagos, críticas y un evento de socios.
--
-- Requisito: el backend tiene que haber arrancado al menos una vez (Hibernate crea las tablas)
-- y la migración 10 aplicada. Es seguro correrlo una sola vez: si ya hay datos demo, aborta.
-- Para volver a cargarlo, correr antes db/seed/datos-demo_limpiar.sql.
--
-- Cuentas (clave de todas: Demo1234):
--   admin@sportsync.demo                      ADMIN
--   socio1..socio4@sportsync.demo             SOCIO (socio4 con la membresía vencida)
--   user1..user4@sportsync.demo               NO_SOCIO
--
-- Uso:  psql "<URL>" -v ON_ERROR_STOP=1 -f db/seed/datos-demo.sql
-- =============================================================================

BEGIN;

DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM usuario WHERE email LIKE '%@sportsync.demo') THEN
    RAISE EXCEPTION 'Los datos demo ya están cargados. Corré db/seed/datos-demo_limpiar.sql antes de volver a cargarlos.';
  END IF;
END $$;

-- ── Sedes ────────────────────────────────────────────────────────────────────
INSERT INTO sede (nombre, direccion, hora_apertura, hora_cierre, activa, zona_horaria, latitud, longitud, ubicacion)
SELECT v.nombre, v.direccion, v.apertura, v.cierre, true, 'America/Argentina/Buenos_Aires', v.lat, v.lng,
       ST_SetSRID(ST_MakePoint(v.lng, v.lat), 4326)
FROM (VALUES
  ('SportSync Saavedra',   'Av. Ricardo Balbín 4750, Saavedra, CABA',          '08:00', '23:00', -34.5703, -58.4870),
  ('SportSync Chacabuco',  'Av. Eva Perón 1200, Parque Chacabuco, CABA',       '08:00', '23:00', -34.6352, -58.4395),
  ('SportSync Avellaneda', 'Av. Directorio 4800, Parque Avellaneda, CABA',     '09:00', '22:00', -34.6488, -58.4764),
  ('SportSync Costanera',  'Av. Int. Cantilo y Av. Sarmiento, Palermo, CABA',  '08:00', '23:00', -34.5455, -58.4455),
  ('SportSync Belgrano',   'Av. Cabildo 2150, Belgrano, CABA',                 '10:00', '23:00', -34.5617, -58.4565)
) AS v(nombre, direccion, apertura, cierre, lat, lng);

-- ── Canchas ──────────────────────────────────────────────────────────────────
INSERT INTO cancha (nombre, tipo, precio_base, estado, hora_apertura, hora_cierre, duracion_turno_min, dias_semana, sede_id)
SELECT v.nombre, v.tipo, v.precio, 'HABILITADA', v.apertura, v.cierre, 60, '1,2,3,4,5,6,7', s.id
FROM (VALUES
  ('SportSync Saavedra',   'Cancha 1 - Fútbol 5',  5,  18000, '08:00', '23:00'),
  ('SportSync Saavedra',   'Cancha 2 - Fútbol 5',  5,  18000, '08:00', '23:00'),
  ('SportSync Saavedra',   'Cancha 3 - Fútbol 7',  7,  26000, '08:00', '23:00'),
  ('SportSync Chacabuco',  'Cancha A - Fútbol 5',  5,  16000, '08:00', '23:00'),
  ('SportSync Chacabuco',  'Cancha B - Fútbol 7',  7,  24000, '08:00', '23:00'),
  ('SportSync Chacabuco',  'Cancha C - Fútbol 11', 11, 48000, '09:00', '22:00'),
  ('SportSync Avellaneda', 'Cancha 1 - Fútbol 5',  5,  15000, '09:00', '22:00'),
  ('SportSync Avellaneda', 'Cancha 2 - Fútbol 7',  7,  22000, '09:00', '22:00'),
  ('SportSync Avellaneda', 'Cancha 3 - Fútbol 11', 11, 45000, '09:00', '22:00'),
  ('SportSync Costanera',  'Cancha Río - Fútbol 5',5,  20000, '08:00', '23:00'),
  ('SportSync Costanera',  'Cancha Parque - Fútbol 7', 7, 29000, '08:00', '23:00'),
  ('SportSync Belgrano',   'Cancha 1 - Fútbol 5',  5,  21000, '10:00', '23:00'),
  ('SportSync Belgrano',   'Cancha 2 - Fútbol 5',  5,  21000, '10:00', '23:00'),
  ('SportSync Belgrano',   'Cancha 3 - Fútbol 7',  7,  30000, '10:00', '23:00')
) AS v(sede, nombre, tipo, precio, apertura, cierre)
JOIN sede s ON s.nombre = v.sede;

-- ── Equipamiento (por sede) ──────────────────────────────────────────────────
INSERT INTO item_equipamiento (nombre, precio_por_unidad, stock, disponible, sede_id)
SELECT v.nombre, v.precio, v.stock, true, s.id
FROM sede s
CROSS JOIN (VALUES
  ('Pelota',                  1500, 10),
  ('Juego de pecheras',       2000, 8),
  ('Guantes de arquero',      2500, 4),
  ('Botines de alquiler',     3500, 6)
) AS v(nombre, precio, stock)
WHERE s.nombre LIKE 'SportSync %';

-- ── Usuarios (clave: Demo1234) ───────────────────────────────────────────────
INSERT INTO usuario (nombre, email, password, dni, telefono, rol, estado, activo, verificado,
                     recibir_recordatorios, recibir_promociones, auth_provider)
SELECT v.nombre, v.email, '$2y$10$5.MiCpD5I8ukQOx2gCyir.JjOH8cOUadY50uiuXnpnCGI72jtjJ7W',
       v.dni, v.tel, v.rol, 'ACTIVO', true, true, true, true, 'LOCAL'
FROM (VALUES
  ('Administrador SportSync', 'admin@sportsync.demo',  '30111222', '1150010001', 'ADMIN'),
  ('Martín Gómez',            'socio1@sportsync.demo', '33222111', '1150020001', 'SOCIO'),
  ('Lucía Fernández',         'socio2@sportsync.demo', '34333222', '1150020002', 'SOCIO'),
  ('Joaquín Rodríguez',       'socio3@sportsync.demo', '35444333', '1150020003', 'SOCIO'),
  ('Carolina Méndez',         'socio4@sportsync.demo', '36555444', '1150020004', 'SOCIO'),
  ('Tomás Álvarez',           'user1@sportsync.demo',  '38666555', '1150030001', 'NO_SOCIO'),
  ('Valentina Ríos',          'user2@sportsync.demo',  '39777666', '1150030002', 'NO_SOCIO'),
  ('Facundo Silva',           'user3@sportsync.demo',  '40888777', '1150030003', 'NO_SOCIO'),
  ('Camila Torres',           'user4@sportsync.demo',  '41999888', '1150030004', 'NO_SOCIO')
) AS v(nombre, email, dni, tel, rol);

-- ── Membresías (socio4 vencida, para mostrar el caso de membresía expirada) ──
-- El rol de socio4 queda en NO_SOCIO: es lo que hace el sistema al detectar el vencimiento.
UPDATE usuario SET rol = 'NO_SOCIO' WHERE email = 'socio4@sportsync.demo';

INSERT INTO membresia (usuario_id, fecha_inicio, fecha_vencimiento, estado)
SELECT u.id, v.inicio, v.vence, 'ACTIVA'
FROM (VALUES
  ('socio1@sportsync.demo', CURRENT_DATE - 60,  CURRENT_DATE + 305),
  ('socio2@sportsync.demo', CURRENT_DATE - 120, CURRENT_DATE + 245),
  ('socio3@sportsync.demo', CURRENT_DATE - 10,  CURRENT_DATE + 355),
  ('socio4@sportsync.demo', CURRENT_DATE - 400, CURRENT_DATE - 35)
) AS v(email, inicio, vence)
JOIN usuario u ON u.email = v.email;

-- ── Reservas ─────────────────────────────────────────────────────────────────
-- (usuario, sede, cancha, desplazamiento en días respecto de hoy, hora de inicio, estado)
-- Los días negativos son turnos ya jugados (sirven para críticas e historial); los positivos, próximos.
CREATE TEMP TABLE seed_reserva (
  email text, sede text, cancha text, dias int, hora time, estado text, metodo text
) ON COMMIT DROP;

INSERT INTO seed_reserva VALUES
  -- pasadas (ACTIVA, ya jugadas)
  ('socio1@sportsync.demo', 'SportSync Saavedra',   'Cancha 1 - Fútbol 5',  -28, '20:00', 'ACTIVA', 'MERCADO_PAGO'),
  ('socio1@sportsync.demo', 'SportSync Saavedra',   'Cancha 3 - Fútbol 7',  -21, '21:00', 'ACTIVA', 'TARJETA_CREDITO'),
  ('socio2@sportsync.demo', 'SportSync Chacabuco',  'Cancha B - Fútbol 7',  -26, '19:00', 'ACTIVA', 'MERCADO_PAGO'),
  ('socio2@sportsync.demo', 'SportSync Costanera',  'Cancha Río - Fútbol 5',-14, '20:00', 'ACTIVA', 'TARJETA_DEBITO'),
  ('socio3@sportsync.demo', 'SportSync Belgrano',   'Cancha 1 - Fútbol 5',  -19, '21:00', 'ACTIVA', 'MERCADO_PAGO'),
  ('socio3@sportsync.demo', 'SportSync Avellaneda', 'Cancha 2 - Fútbol 7',  -12, '18:00', 'ACTIVA', 'TARJETA_CREDITO'),
  ('socio4@sportsync.demo', 'SportSync Saavedra',   'Cancha 2 - Fútbol 5',  -45, '20:00', 'ACTIVA', 'MERCADO_PAGO'),
  ('user1@sportsync.demo',  'SportSync Chacabuco',  'Cancha A - Fútbol 5',  -24, '19:00', 'ACTIVA', 'TARJETA_CREDITO'),
  ('user1@sportsync.demo',  'SportSync Avellaneda', 'Cancha 1 - Fútbol 5',  -9,  '17:00', 'ACTIVA', 'MERCADO_PAGO'),
  ('user2@sportsync.demo',  'SportSync Belgrano',   'Cancha 2 - Fútbol 5',  -17, '22:00', 'ACTIVA', 'TARJETA_DEBITO'),
  ('user2@sportsync.demo',  'SportSync Costanera',  'Cancha Parque - Fútbol 7', -7, '20:00', 'ACTIVA', 'MERCADO_PAGO'),
  ('user3@sportsync.demo',  'SportSync Saavedra',   'Cancha 1 - Fútbol 5',  -5,  '18:00', 'ACTIVA', 'TARJETA_CREDITO'),
  ('user4@sportsync.demo',  'SportSync Chacabuco',  'Cancha A - Fútbol 5',  -3,  '21:00', 'ACTIVA', 'MERCADO_PAGO'),
  -- canceladas (historial)
  ('user3@sportsync.demo',  'SportSync Belgrano',   'Cancha 1 - Fútbol 5',  -10, '20:00', 'CANCELADA', 'TARJETA_CREDITO'),
  ('user4@sportsync.demo',  'SportSync Avellaneda', 'Cancha 1 - Fútbol 5',  -6,  '19:00', 'CANCELADA', 'MERCADO_PAGO'),
  -- próximas (ACTIVA)
  ('socio1@sportsync.demo', 'SportSync Saavedra',   'Cancha 1 - Fútbol 5',   2,  '20:00', 'ACTIVA', 'MERCADO_PAGO'),
  ('socio2@sportsync.demo', 'SportSync Chacabuco',  'Cancha B - Fútbol 7',   3,  '21:00', 'ACTIVA', 'TARJETA_CREDITO'),
  ('socio3@sportsync.demo', 'SportSync Belgrano',   'Cancha 3 - Fútbol 7',   4,  '20:00', 'ACTIVA', 'MERCADO_PAGO'),
  ('user1@sportsync.demo',  'SportSync Avellaneda', 'Cancha 1 - Fútbol 5',   2,  '18:00', 'ACTIVA', 'TARJETA_DEBITO'),
  ('user2@sportsync.demo',  'SportSync Costanera',  'Cancha Río - Fútbol 5', 5,  '19:00', 'ACTIVA', 'MERCADO_PAGO'),
  ('user3@sportsync.demo',  'SportSync Chacabuco',  'Cancha A - Fútbol 5',   6,  '20:00', 'ACTIVA', 'TARJETA_CREDITO'),
  -- una pendiente de pago (se libera sola a los 15 minutos si la sede la deja vencer)
  ('user4@sportsync.demo',  'SportSync Saavedra',   'Cancha 2 - Fútbol 5',   7,  '19:00', 'PENDIENTE_PAGO', 'MERCADO_PAGO');

INSERT INTO reserva (usuario_id, cancha_id, fecha, hora_inicio, hora_fin, estado,
                     precio_total, iluminacion, precio_base, descuento_aplicado)
SELECT u.id, c.id, CURRENT_DATE + r.dias, r.hora, r.hora + interval '1 hour', r.estado,
       c.precio_base * (1 - CASE WHEN u.rol = 'SOCIO' THEN 0.10 ELSE 0 END),
       false, c.precio_base, CASE WHEN u.rol = 'SOCIO' THEN 0.10 ELSE 0 END
FROM seed_reserva r
JOIN usuario u ON u.email = r.email
JOIN sede s ON s.nombre = r.sede
JOIN cancha c ON c.sede_id = s.id AND c.nombre = r.cancha;

-- socio4 era socio cuando hizo su reserva (hace 45 días): se corrige el precio aplicado
UPDATE reserva SET precio_total = precio_base * 0.90, descuento_aplicado = 0.10
WHERE usuario_id = (SELECT id FROM usuario WHERE email = 'socio4@sportsync.demo');

-- ── Evento de socios: 3 canchas de la misma sede, mismo horario, un solo grupo ─
INSERT INTO reserva (usuario_id, cancha_id, fecha, hora_inicio, hora_fin, estado,
                     precio_total, iluminacion, precio_base, descuento_aplicado, grupo_evento)
SELECT u.id, c.id, CURRENT_DATE + 10, '19:00', '20:00', 'ACTIVA',
       c.precio_base * 0.90, false, c.precio_base, 0.10, 'a1b2c3d4-0000-4000-8000-00000000e001'
FROM usuario u
JOIN sede s ON s.nombre = 'SportSync Chacabuco'
JOIN cancha c ON c.sede_id = s.id
WHERE u.email = 'socio1@sportsync.demo';

-- ── Equipamiento alquilado en algunas reservas ───────────────────────────────
INSERT INTO reserva_equipamiento (reserva_id, item_id, cantidad, precio_unitario)
SELECT r.id, i.id, v.cant, i.precio_por_unidad
FROM (VALUES
  ('socio1@sportsync.demo', -28, 'Pelota', 1),
  ('socio1@sportsync.demo', -28, 'Juego de pecheras', 2),
  ('socio1@sportsync.demo', 2,   'Pelota', 1),
  ('user1@sportsync.demo',  2,   'Guantes de arquero', 1),
  ('user2@sportsync.demo',  5,   'Botines de alquiler', 2)
) AS v(email, dias, item, cant)
JOIN usuario u ON u.email = v.email
JOIN reserva r ON r.usuario_id = u.id AND r.fecha = CURRENT_DATE + v.dias
JOIN cancha c ON c.id = r.cancha_id
JOIN item_equipamiento i ON i.sede_id = c.sede_id AND i.nombre = v.item;

-- Se suma el alquiler al total de esas reservas
UPDATE reserva r
SET precio_total = r.precio_total + COALESCE((
      SELECT SUM(re.cantidad * re.precio_unitario) FROM reserva_equipamiento re WHERE re.reserva_id = r.id), 0)
WHERE r.usuario_id IN (SELECT id FROM usuario WHERE email LIKE '%@sportsync.demo')
  AND EXISTS (SELECT 1 FROM reserva_equipamiento re WHERE re.reserva_id = r.id);

-- ── Pagos: uno por reserva ───────────────────────────────────────────────────
INSERT INTO pago (reserva_id, monto, metodo, estado, preferencia_id, proveedor_id, created_at, updated_at)
SELECT r.id, r.precio_total, sr.metodo,
       CASE r.estado WHEN 'ACTIVA' THEN 'APROBADO'
                     WHEN 'CANCELADA' THEN 'REEMBOLSADO'
                     ELSE 'PENDIENTE' END,
       CASE WHEN sr.metodo = 'MERCADO_PAGO' THEN 'DEMO-PREF-' || r.id END,
       CASE WHEN r.estado <> 'PENDIENTE_PAGO' THEN 'DEMO-' || r.id END,
       (r.fecha - 1) + time '12:00', (r.fecha - 1) + time '12:00'
FROM reserva r
JOIN usuario u ON u.id = r.usuario_id
JOIN seed_reserva sr ON sr.email = u.email AND r.fecha = CURRENT_DATE + sr.dias AND r.hora_inicio = sr.hora
WHERE r.grupo_evento IS NULL AND u.email LIKE '%@sportsync.demo';

-- El evento: un pago por reserva, aprobado con tarjeta
INSERT INTO pago (reserva_id, monto, metodo, estado, proveedor_id, created_at, updated_at)
SELECT r.id, r.precio_total, 'TARJETA_CREDITO', 'APROBADO', 'DEMO-EVT-' || r.id, now() - interval '2 days', now() - interval '2 days'
FROM reserva r WHERE r.grupo_evento = 'a1b2c3d4-0000-4000-8000-00000000e001';

-- ── Críticas de canchas (sobre reservas ya jugadas) ──────────────────────────
INSERT INTO critica_cancha (usuario_id, cancha_id, reserva_id, nota_cancha, nota_staff, nota_servicios, comentario, fecha)
SELECT r.usuario_id, r.cancha_id, r.id, v.nc, v.ns, v.nv, v.comentario, (r.fecha + 1) + time '10:00'
FROM (VALUES
  ('socio1@sportsync.demo', -28, 5, 5, 4, 'Césped sintético impecable y muy buena iluminación.'),
  ('socio1@sportsync.demo', -21, 4, 5, 4, 'Excelente atención. Los vestuarios podrían estar más limpios.'),
  ('socio2@sportsync.demo', -26, 5, 4, 5, 'La mejor cancha de 7 que probamos. Volvemos seguro.'),
  ('socio2@sportsync.demo', -14, 4, 4, 4, 'Lindo lugar frente al río, se llena rápido los fines de semana.'),
  ('socio3@sportsync.demo', -19, 4, 5, 5, 'Personal muy amable y turno puntual.'),
  ('socio3@sportsync.demo', -12, 3, 4, 3, 'Está bien, pero la cancha tenía algunos pozos.'),
  ('user1@sportsync.demo',  -24, 5, 4, 4, 'Buen precio para la zona.'),
  ('user1@sportsync.demo',  -9,  4, 3, 3, 'Cumple, aunque tardaron en abrirnos.'),
  ('user2@sportsync.demo',  -17, 4, 5, 4, 'Muy cómodo para salir tarde del trabajo.'),
  ('user2@sportsync.demo',  -7,  5, 5, 5, 'Perfecta. Alquilamos botines y pecheras sin problemas.'),
  ('user3@sportsync.demo',  -5,  3, 3, 4, 'Normal, nada del otro mundo.'),
  ('user4@sportsync.demo',  -3,  4, 4, 4, 'Todo bien, repetimos la semana próxima.')
) AS v(email, dias, nc, ns, nv, comentario)
JOIN usuario u ON u.email = v.email
JOIN reserva r ON r.usuario_id = u.id AND r.fecha = CURRENT_DATE + v.dias AND r.estado = 'ACTIVA';

COMMIT;

-- Resumen de lo cargado
SELECT 'sedes' AS tabla, count(*) FROM sede
UNION ALL SELECT 'canchas', count(*) FROM cancha
UNION ALL SELECT 'equipamiento', count(*) FROM item_equipamiento
UNION ALL SELECT 'usuarios demo', count(*) FROM usuario WHERE email LIKE '%@sportsync.demo'
UNION ALL SELECT 'reservas', count(*) FROM reserva
UNION ALL SELECT 'pagos', count(*) FROM pago
UNION ALL SELECT 'críticas', count(*) FROM critica_cancha;
