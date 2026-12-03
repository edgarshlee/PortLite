-- 지연 데모 선적 2건(docs/milestone-tracking/plan.md 13장). 테스트는 이 시드에 의존하지 않는다.
-- 시각은 마이그레이션 실행 시각 기준 상대값이라 새 DB로 띄우면 언제 시연해도 같은 모습이다.
-- shortcut: 데모 전용 데이터가 모든 환경에 생성됨, 운영 배포 시 V2·V9 시드와 함께 프로파일별 location으로 분리
DO $$
DECLARE
    shipper   BIGINT := (SELECT id FROM users WHERE email = 'shipper1@portlite.dev');
    operator  BIGINT := (SELECT id FROM users WHERE email = 'operator@portlite.dev');
    t0        TIMESTAMPTZ := date_trunc('hour', now());
    q         BIGINT;
    b         BIGINT;
    s         BIGINT;
    created   TIMESTAMPTZ;
    etd       DATE;
    etd_at    TIMESTAMPTZ;
    eta       TIMESTAMPTZ;
    cr_plan   TIMESTAMPTZ;
    cr_orig   TIMESTAMPTZ;
    gi_plan   TIMESTAMPTZ;
    dep_at    TIMESTAMPTZ;
BEGIN
    IF shipper IS NULL OR operator IS NULL THEN
        RETURN;
    END IF;

    -- 1. 출항 전 지연: 공급사 출고 OVERDUE + 도착 예정 3일 밀림(ETA 지연), 마감 임박
    created := t0 - INTERVAL '10 days';
    etd := (t0 + INTERVAL '3 days')::date;
    etd_at := etd::timestamp AT TIME ZONE 'UTC';
    eta := etd_at + INTERVAL '14 days';
    cr_orig := (t0 - INTERVAL '5 days')::date::timestamp AT TIME ZONE 'UTC';
    cr_plan := (t0 - INTERVAL '3 days')::date::timestamp AT TIME ZONE 'UTC';

    INSERT INTO quote (shipper_id, pol, pod, mode, etd, transit_days, valid_until, status, created_at, accepted_at)
    VALUES (shipper, 'KRPUS', 'USLAX', 'FCL', etd, 14, created + INTERVAL '7 days', 'ACCEPTED', created - INTERVAL '1 hour', created - INTERVAL '30 minutes')
    RETURNING id INTO q;
    INSERT INTO quote_container (quote_id, seq, container_type, quantity) VALUES (q, 0, '40GP', 1);
    INSERT INTO quote_line (quote_id, line_no, code, container_type, basis, unit_amount, quantity, currency, amount)
    VALUES (q, 0, 'OFR', '40GP', 'PER_CONTAINER', 2600, 1, 'USD', 2600);
    INSERT INTO booking (quote_id, shipper_id, status, decided_by, decided_at, created_at)
    VALUES (q, shipper, 'APPROVED', operator, created, created - INTERVAL '30 minutes')
    RETURNING id INTO b;
    INSERT INTO shipment (booking_id, shipper_id, pol, pod, planned_etd, original_eta, latest_eta, latest_eta_as_of,
                          status, delayed, created_at, doc_cutoff_at, cargo_cutoff_at)
    VALUES (b, shipper, 'KRPUS', 'USLAX', etd, eta, eta + INTERVAL '3 days', t0 - INTERVAL '2 days',
            'BOOKED', true, created, t0 + INTERVAL '1 day', t0 + INTERVAL '2 days')
    RETURNING id INTO s;

    INSERT INTO shipment_milestone (shipment_id, code, original_planned_at, planned_at, actual_at,
                                    updated_source, updated_by, updated_by_role, updated_at, reason_code, note) VALUES
        (s, 'BOOKING_CONFIRMED', created, created, created, 'SYSTEM', NULL, NULL, created, NULL, NULL),
        (s, 'CARGO_READY', cr_orig, cr_plan, NULL, 'MANUAL', operator, 'OPERATOR', t0 - INTERVAL '4 days',
            'SUPPLIER_DELAY', '원자재 입고 지연, 공급사 회신 대기'),
        (s, 'GATE_IN', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
        (s, 'DEPARTURE', etd_at, etd_at, NULL, 'SYSTEM', NULL, NULL, created, NULL, NULL),
        (s, 'ARRIVAL', eta, eta + INTERVAL '3 days', NULL, 'MANUAL', operator, 'OPERATOR', t0 - INTERVAL '2 days',
            'PORT_CONGESTION', 'LA항 선석 대기 3일'),
        (s, 'DELIVERY', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL);

    INSERT INTO shipment_milestone_change (shipment_id, subject, change_type, before_at, after_at, reason_code, note,
                                           source, changed_by, changed_by_role, changed_at) VALUES
        (s, 'BOOKING_CONFIRMED', 'ACTUAL', NULL, created, NULL, NULL, 'SYSTEM', NULL, NULL, created),
        (s, 'DEPARTURE', 'PLAN', NULL, etd_at, NULL, NULL, 'SYSTEM', NULL, NULL, created),
        (s, 'ARRIVAL', 'PLAN', NULL, eta, NULL, NULL, 'SYSTEM', NULL, NULL, created),
        (s, 'DOC_CUTOFF', 'PLAN', NULL, t0 + INTERVAL '1 day', NULL, NULL, 'MANUAL', operator, 'OPERATOR', t0 - INTERVAL '8 days'),
        (s, 'CARGO_CUTOFF', 'PLAN', NULL, t0 + INTERVAL '2 days', NULL, NULL, 'MANUAL', operator, 'OPERATOR', t0 - INTERVAL '8 days'),
        (s, 'CARGO_READY', 'PLAN', NULL, cr_orig, NULL, NULL, 'MANUAL', operator, 'OPERATOR', t0 - INTERVAL '8 days'),
        (s, 'CARGO_READY', 'PLAN', cr_orig, cr_plan, 'SUPPLIER_DELAY', '원자재 입고 지연, 공급사 회신 대기', 'MANUAL',
            operator, 'OPERATOR', t0 - INTERVAL '4 days'),
        (s, 'ARRIVAL', 'PLAN', eta, eta + INTERVAL '3 days', 'PORT_CONGESTION', 'LA항 선석 대기 3일', 'MANUAL',
            operator, 'OPERATOR', t0 - INTERVAL '2 days');

    -- 2. 늦은 출항: 출고·반입은 정시, 출항이 예정보다 2일 6시간 늦음(late) → DEPARTED, 배정 잠금
    created := t0 - INTERVAL '20 days';
    etd := (t0 - INTERVAL '7 days')::date;
    etd_at := etd::timestamp AT TIME ZONE 'UTC';
    eta := etd_at + INTERVAL '32 days';
    cr_plan := etd_at - INTERVAL '5 days';
    gi_plan := etd_at - INTERVAL '2 days';
    dep_at := etd_at + INTERVAL '2 days 6 hours 30 minutes';

    INSERT INTO quote (shipper_id, pol, pod, mode, etd, transit_days, valid_until, status, created_at, accepted_at)
    VALUES (shipper, 'KRPUS', 'NLRTM', 'FCL', etd, 32, created + INTERVAL '7 days', 'ACCEPTED', created - INTERVAL '1 hour', created - INTERVAL '30 minutes')
    RETURNING id INTO q;
    INSERT INTO quote_container (quote_id, seq, container_type, quantity) VALUES (q, 0, '40HC', 2);
    INSERT INTO quote_line (quote_id, line_no, code, container_type, basis, unit_amount, quantity, currency, amount)
    VALUES (q, 0, 'OFR', '40HC', 'PER_CONTAINER', 3600, 2, 'USD', 7200);
    INSERT INTO booking (quote_id, shipper_id, status, decided_by, decided_at, created_at)
    VALUES (q, shipper, 'APPROVED', operator, created, created - INTERVAL '30 minutes')
    RETURNING id INTO b;
    INSERT INTO shipment (booking_id, shipper_id, pol, pod, planned_etd, original_eta, latest_eta,
                          status, delayed, created_at, doc_cutoff_at, cargo_cutoff_at)
    VALUES (b, shipper, 'KRPUS', 'NLRTM', etd, eta, eta,
            'DEPARTED', false, created, etd_at - INTERVAL '2 days' + INTERVAL '8 hours', etd_at - INTERVAL '1 day' + INTERVAL '3 hours')
    RETURNING id INTO s;

    INSERT INTO shipment_milestone (shipment_id, code, original_planned_at, planned_at, actual_at,
                                    updated_source, updated_by, updated_by_role, updated_at, reason_code, note) VALUES
        (s, 'BOOKING_CONFIRMED', created, created, created, 'SYSTEM', NULL, NULL, created, NULL, NULL),
        (s, 'CARGO_READY', cr_plan, cr_plan, cr_plan + INTERVAL '10 hours', 'MANUAL', operator, 'OPERATOR',
            cr_plan + INTERVAL '11 hours', NULL, NULL),
        (s, 'GATE_IN', gi_plan, gi_plan, gi_plan + INTERVAL '14 hours', 'MANUAL', operator, 'OPERATOR',
            gi_plan + INTERVAL '15 hours', NULL, NULL),
        (s, 'DEPARTURE', etd_at, etd_at, dep_at, 'MANUAL', operator, 'OPERATOR', dep_at + INTERVAL '2 hours',
            'VESSEL_SCHEDULE', '모선 입항 지연으로 이틀 늦게 출항'),
        (s, 'ARRIVAL', eta, eta, NULL, 'SYSTEM', NULL, NULL, created, NULL, NULL),
        (s, 'DELIVERY', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL);

    INSERT INTO shipment_milestone_change (shipment_id, subject, change_type, before_at, after_at, reason_code, note,
                                           source, changed_by, changed_by_role, changed_at) VALUES
        (s, 'BOOKING_CONFIRMED', 'ACTUAL', NULL, created, NULL, NULL, 'SYSTEM', NULL, NULL, created),
        (s, 'DEPARTURE', 'PLAN', NULL, etd_at, NULL, NULL, 'SYSTEM', NULL, NULL, created),
        (s, 'ARRIVAL', 'PLAN', NULL, eta, NULL, NULL, 'SYSTEM', NULL, NULL, created),
        (s, 'CARGO_READY', 'PLAN', NULL, cr_plan, NULL, NULL, 'MANUAL', operator, 'OPERATOR', created + INTERVAL '1 day'),
        (s, 'GATE_IN', 'PLAN', NULL, gi_plan, NULL, NULL, 'MANUAL', operator, 'OPERATOR', created + INTERVAL '1 day'),
        (s, 'DOC_CUTOFF', 'PLAN', NULL, etd_at - INTERVAL '2 days' + INTERVAL '8 hours', NULL, NULL, 'MANUAL',
            operator, 'OPERATOR', created + INTERVAL '1 day'),
        (s, 'CARGO_CUTOFF', 'PLAN', NULL, etd_at - INTERVAL '1 day' + INTERVAL '3 hours', NULL, NULL, 'MANUAL',
            operator, 'OPERATOR', created + INTERVAL '1 day'),
        (s, 'CARGO_READY', 'ACTUAL', NULL, cr_plan + INTERVAL '10 hours', NULL, NULL, 'MANUAL', operator, 'OPERATOR',
            cr_plan + INTERVAL '11 hours'),
        (s, 'GATE_IN', 'ACTUAL', NULL, gi_plan + INTERVAL '14 hours', NULL, NULL, 'MANUAL', operator, 'OPERATOR',
            gi_plan + INTERVAL '15 hours'),
        (s, 'DEPARTURE', 'ACTUAL', NULL, dep_at, 'VESSEL_SCHEDULE', '모선 입항 지연으로 이틀 늦게 출항', 'MANUAL',
            operator, 'OPERATOR', dep_at + INTERVAL '2 hours');
END
$$;
