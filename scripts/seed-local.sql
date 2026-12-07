-- Fake data for LOCAL development only. Never run against Railway.
-- Re-runnable: it first deletes everything it created (ids starting with "seed-").
-- Dates are relative to the day it runs. Panel users password: panel12345

BEGIN;

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- Día hábil relativo a hoy: si cae domingo se corre al lunes (o al sábado si es hacia atrás).
CREATE OR REPLACE FUNCTION pg_temp.workday(offset_days int) RETURNS date AS $$
    SELECT CASE
        WHEN extract(dow FROM CURRENT_DATE + offset_days) = 0 AND offset_days < 0 THEN CURRENT_DATE + offset_days - 1
        WHEN extract(dow FROM CURRENT_DATE + offset_days) = 0 THEN CURRENT_DATE + offset_days + 1
        ELSE CURRENT_DATE + offset_days
    END;
$$ LANGUAGE sql;

-- Clean previous seed -------------------------------------------------------------------------
DELETE FROM appointment_events WHERE appointment_key LIKE 'seed-%';
DELETE FROM appointment_sheet_sync WHERE appointment_id LIKE 'seed-%';
DELETE FROM appointments WHERE id LIKE 'seed-%';
DELETE FROM lab_orders WHERE id LIKE 'seed-%';
DELETE FROM sellers WHERE id LIKE 'seed-%';
DELETE FROM panel_users WHERE id LIKE 'seed-%';
DELETE FROM patients WHERE cedula BETWEEN '1000000001' AND '1000000010';

-- Panel users (one per role) -------------------------------------------------------------------
INSERT INTO panel_users (id, username, password_hash, display_name, role, consultorio)
VALUES
    ('seed-user-doctor-a',  'doctor.a',     crypt('panel12345', gen_salt('bf', 10)), 'Dra. Laura Gómez',  'DOCTOR',        'A'),
    ('seed-user-doctor-b',  'doctor.b',     crypt('panel12345', gen_salt('bf', 10)), 'Dr. Andrés Ruiz',   'DOCTOR',        'B'),
    ('seed-user-reception', 'reception',    crypt('panel12345', gen_salt('bf', 10)), 'Recepción',         'RECEPTIONIST',  NULL),
    ('seed-user-orders',    'orders',       crypt('panel12345', gen_salt('bf', 10)), 'Gestor de órdenes', 'ORDER_MANAGER', NULL);

-- Appointments: past, today and upcoming, both offices, every origin ----------------------------
INSERT INTO appointments (id, appointment_date, appointment_time, consultorio, patient_name, cedula, phone,
                          asistencia, status, origin, notes)
VALUES
    ('seed-apt-01', pg_temp.workday(-2), '08:00', 'A', 'Ana Pérez',        '1000000001', '573001112201', 'ASISTIO',    'SCHEDULED', 'BOT',    NULL),
    ('seed-apt-02', pg_temp.workday(-2), '09:00', 'B', 'Luis Gómez',       '1000000002', '573001112202', 'NO ASISTIO', 'SCHEDULED', 'SHEET',  NULL),
    ('seed-apt-03', pg_temp.workday(-1), '08:20', 'A', 'María Rodríguez',  '1000000003', '573001112203', 'ASISTIO',    'SCHEDULED', 'MANUAL', 'Control anual'),
    ('seed-apt-04', pg_temp.workday(0),  '08:40', 'A', 'Carlos Martínez',  '1000000004', '573001112204', 'LLEGO',      'SCHEDULED', 'BOT',    NULL),
    ('seed-apt-05', pg_temp.workday(0),  '09:20', 'B', 'Sofía Hernández',  '1000000005', '573001112205', 'CONFIRMO',   'SCHEDULED', 'MANUAL', 'Trae la fórmula anterior'),
    ('seed-apt-06', pg_temp.workday(0),  '10:00', 'A', 'Jorge López',      '1000000006', '573001112206', NULL,         'SCHEDULED', 'SHEET',  NULL),
    ('seed-apt-07', pg_temp.workday(1),  '13:00', 'A', 'Valentina Torres', '1000000007', '573001112207', 'CONFIRMO',   'SCHEDULED', 'BOT',    NULL),
    ('seed-apt-08', pg_temp.workday(1),  '14:20', 'B', 'Andrés Ramírez',   '1000000008', '573001112208', NULL,         'SCHEDULED', 'MANUAL', 'Primera vez'),
    ('seed-apt-09', pg_temp.workday(2),  '11:00', 'A', 'Camila Díaz',      '1000000009', '573001112209', NULL,         'SCHEDULED', 'BOT',    NULL),
    ('seed-apt-10', pg_temp.workday(2),  '15:00', 'B', 'Daniel Moreno',    '1000000010', '573001112210', 'CANCELO',    'CANCELLED', 'BOT',    NULL);

-- Event history consistent with the appointments above
INSERT INTO appointment_events (appointment_key, event_type, cedula, patient_name, phone,
                                appointment_date, appointment_time, consultorio)
SELECT id, 'SCHEDULED', cedula, patient_name, phone, appointment_date, appointment_time, consultorio
FROM appointments WHERE id LIKE 'seed-%'
UNION ALL
SELECT id, 'ATTENDED', cedula, patient_name, phone, appointment_date, appointment_time, consultorio
FROM appointments WHERE id LIKE 'seed-%' AND asistencia = 'ASISTIO'
UNION ALL
SELECT id, 'CANCELLED', cedula, patient_name, phone, appointment_date, appointment_time, consultorio
FROM appointments WHERE id LIKE 'seed-%' AND status = 'CANCELLED';

-- Patients: the ones who attended have an active 11-month follow-up
INSERT INTO patients (cedula, full_name, last_phone, last_attended_at, next_follow_up_on, follow_up_status)
SELECT cedula,
       patient_name,
       phone,
       CASE WHEN asistencia = 'ASISTIO' THEN appointment_date END,
       CASE WHEN asistencia = 'ASISTIO' THEN (appointment_date + INTERVAL '11 months')::date END,
       CASE WHEN asistencia = 'ASISTIO' THEN 'ACTIVE' ELSE 'NONE' END
FROM appointments
WHERE id LIKE 'seed-%';

-- Sellers: the slot of a delivered order says whose commission it is ------------------------------
INSERT INTO sellers (id, name, storage_slot, active) VALUES
    ('seed-sel-1', 'Carlos Ruiz',  '1', TRUE),
    ('seed-sel-2', 'Laura Gómez',  '2', TRUE),
    ('seed-sel-3', 'Pedro Sánchez', '3', TRUE),
    ('seed-sel-4', 'Marta Ríos',   '4', TRUE);

-- Lab orders: ready and delivered, different labs and arrival days -----------------------------
INSERT INTO lab_orders (id, order_number, laboratory, sale_date, arrival_date, patient_name, phone, lens_type,
                        cost, price, profit, storage_slot, status, search_text, created_by,
                        delivered_at, delivered_by)
SELECT id, order_number, laboratory, sale_date, arrival_date, patient_name, phone, lens_type,
       cost, price, price - cost, storage_slot, status, '', 'seed-user-orders',
       CASE WHEN status = 'DELIVERED' THEN (arrival_date + 1) + TIME '10:30' END,
       CASE WHEN status = 'DELIVERED' THEN 'seed-user-orders' END
FROM (VALUES
    ('seed-ord-01', 'OC-101', 'Lab Visión',     CURRENT_DATE - 12, CURRENT_DATE - 5, 'Ana Pérez',        '573001112201', 'Monofocal',    80000,  180000, '1',  'DELIVERED'),
    ('seed-ord-02', 'OC-102', 'Lab Visión',     CURRENT_DATE - 11, CURRENT_DATE - 5, 'María Rodríguez',  '573001112203', 'Progresivo',  250000,  520000, '2',  'DELIVERED'),
    ('seed-ord-03', 'OC-103', 'Lentes Pro',     CURRENT_DATE - 10, CURRENT_DATE - 4, 'Luis Gómez',       '573001112202', 'Bifocal',     120000,  260000, '3',  'DELIVERED'),
    ('seed-ord-04', 'OC-104', 'Lentes Pro',     CURRENT_DATE - 9,  CURRENT_DATE - 3, 'Carlos Martínez',  '573001112204', 'Monofocal',    75000,  170000, '4',  'READY'),
    ('seed-ord-05', 'OC-105', 'Óptica Central', CURRENT_DATE - 8,  CURRENT_DATE - 2, 'Sofía Hernández',  '573001112205', 'Progresivo',  260000,  540000, '5',  'READY'),
    ('seed-ord-06', 'OC-106', 'Óptica Central', CURRENT_DATE - 7,  CURRENT_DATE - 2, 'Jorge López',      '573001112206', 'Antirreflejo', 90000,  210000, NULL, 'READY'),
    ('seed-ord-07', 'OC-107', 'Lab Visión',     CURRENT_DATE - 6,  CURRENT_DATE - 1, 'Valentina Torres', '573001112207', 'Fotocromático',150000, 330000, '7',  'READY'),
    ('seed-ord-08', 'OC-108', 'Lentes Pro',     CURRENT_DATE - 5,  CURRENT_DATE,     'Andrés Ramírez',   '573001112208', 'Monofocal',    70000,  160000, '8',  'READY'),
    ('seed-ord-09', 'OC-109', 'Lab Visión',     CURRENT_DATE - 4,  CURRENT_DATE,     'Camila Díaz',      '573001112209', 'Progresivo',  240000,  500000, '9',  'READY'),
    ('seed-ord-10', 'OC-110', 'Óptica Central', CURRENT_DATE - 3,  CURRENT_DATE,     'Daniel Moreno',    '573001112210', 'Bifocal',     110000,  240000, '10', 'READY')
) AS o(id, order_number, laboratory, sale_date, arrival_date, patient_name, phone, lens_type,
       cost, price, storage_slot, status);

-- Mismo texto de búsqueda que genera la app: minúsculas y sin tildes.
UPDATE lab_orders
SET search_text = lower(translate(order_number || ' ' || patient_name || ' ' || phone,
                                  'ÁÉÍÓÚÜÑáéíóúüñ', 'AEIOUUNaeiouun'))
WHERE id LIKE 'seed-%';

-- Entregadas: se atribuyen al vendedor de su casilla, como hace la app al entregar.
UPDATE lab_orders o
SET seller_id = s.id
FROM sellers s
WHERE o.id LIKE 'seed-%' AND o.status = 'DELIVERED' AND lower(o.storage_slot) = lower(s.storage_slot) AND s.active;

-- Holidays (Colombia) to try SLOT_UNAVAILABLE
INSERT INTO clinic_holidays (holiday_date) VALUES ('2026-12-08'), ('2026-12-25')
ON CONFLICT (holiday_date) DO NOTHING;

COMMIT;

-- Quick check
SELECT 'panel_users' AS table_name, count(*) FROM panel_users
UNION ALL SELECT 'appointments', count(*) FROM appointments
UNION ALL SELECT 'appointment_events', count(*) FROM appointment_events
UNION ALL SELECT 'patients', count(*) FROM patients
UNION ALL SELECT 'lab_orders', count(*) FROM lab_orders
UNION ALL SELECT 'clinic_holidays', count(*) FROM clinic_holidays;
