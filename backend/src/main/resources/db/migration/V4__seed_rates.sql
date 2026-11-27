-- 데모 운임표. 금액은 가상의 값이다.
INSERT INTO port (code, name, country, latitude, longitude) VALUES
    ('KRPUS', 'Busan',       'KR', 35.102000, 129.040000),
    ('KRINC', 'Incheon',     'KR', 37.456000, 126.598000),
    ('USLAX', 'Los Angeles', 'US', 33.740000, -118.260000),
    ('NLRTM', 'Rotterdam',   'NL', 51.950000,   4.140000),
    ('CNSHA', 'Shanghai',    'CN', 31.230000, 121.490000),
    ('SGSIN', 'Singapore',   'SG',  1.264000, 103.840000);

-- KRINC → CNSHA는 40HC 운임이 없다(RATE_NOT_FOUND 시연용)
INSERT INTO rate_card (pol, pod, mode, container_type, basis, amount, currency, transit_days, valid_from, valid_to) VALUES
    ('KRPUS', 'USLAX', 'FCL', '20GP', 'PER_CONTAINER', 1800, 'USD', 14, '2026-01-01', '2030-12-31'),
    ('KRPUS', 'USLAX', 'FCL', '40GP', 'PER_CONTAINER', 2600, 'USD', 14, '2026-01-01', '2030-12-31'),
    ('KRPUS', 'USLAX', 'FCL', '40HC', 'PER_CONTAINER', 2700, 'USD', 14, '2026-01-01', '2030-12-31'),
    ('KRPUS', 'USLAX', 'LCL', NULL,   'PER_WM',          45, 'USD', 18, '2026-01-01', '2030-12-31'),
    ('KRPUS', 'NLRTM', 'FCL', '20GP', 'PER_CONTAINER', 2100, 'USD', 32, '2026-01-01', '2030-12-31'),
    ('KRPUS', 'NLRTM', 'FCL', '40GP', 'PER_CONTAINER', 3500, 'USD', 32, '2026-01-01', '2030-12-31'),
    ('KRPUS', 'NLRTM', 'FCL', '40HC', 'PER_CONTAINER', 3600, 'USD', 32, '2026-01-01', '2030-12-31'),
    ('KRPUS', 'NLRTM', 'LCL', NULL,   'PER_WM',          60, 'USD', 38, '2026-01-01', '2030-12-31'),
    ('KRPUS', 'SGSIN', 'FCL', '20GP', 'PER_CONTAINER',  700, 'USD',  7, '2026-01-01', '2030-12-31'),
    ('KRPUS', 'SGSIN', 'FCL', '40GP', 'PER_CONTAINER', 1200, 'USD',  7, '2026-01-01', '2030-12-31'),
    ('KRPUS', 'SGSIN', 'FCL', '40HC', 'PER_CONTAINER', 1250, 'USD',  7, '2026-01-01', '2030-12-31'),
    ('KRINC', 'CNSHA', 'FCL', '20GP', 'PER_CONTAINER',  350, 'USD',  3, '2026-01-01', '2030-12-31'),
    ('KRINC', 'CNSHA', 'FCL', '40GP', 'PER_CONTAINER',  600, 'USD',  3, '2026-01-01', '2030-12-31');

INSERT INTO surcharge (code, mode, container_type, port_code, side, basis, amount, currency, valid_from, valid_to) VALUES
    ('THC', 'FCL', '20GP', 'KRPUS', 'ORIGIN',      'PER_CONTAINER', 150000, 'KRW', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '40GP', 'KRPUS', 'ORIGIN',      'PER_CONTAINER', 210000, 'KRW', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '40HC', 'KRPUS', 'ORIGIN',      'PER_CONTAINER', 210000, 'KRW', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '20GP', 'KRINC', 'ORIGIN',      'PER_CONTAINER', 140000, 'KRW', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '40GP', 'KRINC', 'ORIGIN',      'PER_CONTAINER', 200000, 'KRW', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '40HC', 'KRINC', 'ORIGIN',      'PER_CONTAINER', 200000, 'KRW', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '20GP', 'USLAX', 'DESTINATION', 'PER_CONTAINER',    450, 'USD', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '40GP', 'USLAX', 'DESTINATION', 'PER_CONTAINER',    600, 'USD', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '40HC', 'USLAX', 'DESTINATION', 'PER_CONTAINER',    600, 'USD', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '20GP', 'NLRTM', 'DESTINATION', 'PER_CONTAINER',    250, 'EUR', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '40GP', 'NLRTM', 'DESTINATION', 'PER_CONTAINER',    350, 'EUR', '2026-01-01', '2030-12-31'),
    ('THC', 'FCL', '40HC', 'NLRTM', 'DESTINATION', 'PER_CONTAINER',    350, 'EUR', '2026-01-01', '2030-12-31'),
    ('BAF', 'FCL', NULL,   NULL,    NULL,          'PER_CONTAINER',    120, 'USD', '2026-01-01', '2030-12-31'),
    ('DOC', 'FCL', NULL,   NULL,    NULL,          'PER_BL',         50000, 'KRW', '2026-01-01', '2030-12-31'),
    ('CFS', 'LCL', NULL,   'KRPUS', 'ORIGIN',      'PER_WM',         25000, 'KRW', '2026-01-01', '2030-12-31'),
    ('CFS', 'LCL', NULL,   'USLAX', 'DESTINATION', 'PER_WM',            35, 'USD', '2026-01-01', '2030-12-31'),
    ('CFS', 'LCL', NULL,   'NLRTM', 'DESTINATION', 'PER_WM',            30, 'EUR', '2026-01-01', '2030-12-31'),
    ('BAF', 'LCL', NULL,   NULL,    NULL,          'PER_WM',            15, 'USD', '2026-01-01', '2030-12-31'),
    ('DOC', 'LCL', NULL,   NULL,    NULL,          'PER_BL',         50000, 'KRW', '2026-01-01', '2030-12-31');
