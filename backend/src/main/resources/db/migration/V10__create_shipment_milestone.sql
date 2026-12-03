-- 화물 마일스톤 추적·지연 감지. docs/milestone-tracking/plan.md 2·8장
ALTER TABLE shipment
    ADD COLUMN doc_cutoff_at   TIMESTAMPTZ,
    ADD COLUMN cargo_cutoff_at TIMESTAMPTZ;

CREATE TABLE shipment_milestone (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_id         BIGINT      NOT NULL REFERENCES shipment (id),
    code                VARCHAR(20) NOT NULL CHECK (code IN ('BOOKING_CONFIRMED', 'CARGO_READY', 'GATE_IN',
                                                             'DEPARTURE', 'ARRIVAL', 'DELIVERY')),
    -- 처음 들어간 예정일(기준선). 한 번 정해지면 바뀌지 않는다
    original_planned_at TIMESTAMPTZ,
    planned_at          TIMESTAMPTZ,
    actual_at           TIMESTAMPTZ,
    -- 마지막 변경 요약(화면 표시용). 전체 기록은 shipment_milestone_change
    updated_source      VARCHAR(10) CHECK (updated_source IN ('SYSTEM', 'MANUAL', 'CARRIER')),
    updated_by          BIGINT      REFERENCES users (id),
    updated_by_role     VARCHAR(10) CHECK (updated_by_role IN ('SHIPPER', 'OPERATOR')),
    updated_at          TIMESTAMPTZ,
    reason_code         VARCHAR(20),
    note                VARCHAR(500),
    UNIQUE (shipment_id, code),
    CHECK ((original_planned_at IS NULL) = (planned_at IS NULL)),
    -- 수기 입력이면 입력자가 있다
    CHECK (updated_source IS DISTINCT FROM 'MANUAL' OR updated_by IS NOT NULL)
);

CREATE TABLE shipment_milestone_change (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_id     BIGINT       NOT NULL REFERENCES shipment (id),
    -- 마일스톤 코드 또는 마감(DOC_CUTOFF, CARGO_CUTOFF)
    subject         VARCHAR(20)  NOT NULL,
    change_type     VARCHAR(10)  NOT NULL CHECK (change_type IN ('PLAN', 'ACTUAL', 'UNDO')),
    before_at       TIMESTAMPTZ,
    after_at        TIMESTAMPTZ,
    reason_code     VARCHAR(20),
    note            VARCHAR(500),
    source          VARCHAR(10)  NOT NULL CHECK (source IN ('SYSTEM', 'MANUAL', 'CARRIER')),
    changed_by      BIGINT       REFERENCES users (id),
    changed_by_role VARCHAR(10)  CHECK (changed_by_role IN ('SHIPPER', 'OPERATOR')),
    changed_at      TIMESTAMPTZ  NOT NULL,
    CHECK (source <> 'MANUAL' OR changed_by IS NOT NULL)
);
CREATE INDEX shipment_milestone_change_idx ON shipment_milestone_change (shipment_id, id DESC);

-- 기존 선적 backfill(plan.md 8장). 실제일을 모르는 출항·도착은 예정일로 채운다. 이력은 만들지 않는다
INSERT INTO shipment_milestone (shipment_id, code, original_planned_at, planned_at, actual_at, updated_source, updated_at)
SELECT s.id, m.code, m.original_at, m.planned_at, m.actual_at, CASE WHEN m.planned_at IS NULL THEN NULL ELSE 'SYSTEM' END,
       CASE WHEN m.planned_at IS NULL THEN NULL ELSE s.created_at END
FROM shipment s
CROSS JOIN LATERAL (VALUES
    (1, 'BOOKING_CONFIRMED', s.created_at, s.created_at, s.created_at),
    (2, 'CARGO_READY', NULL::timestamptz, NULL::timestamptz, NULL::timestamptz),
    (3, 'GATE_IN', NULL, NULL, NULL),
    (4, 'DEPARTURE', s.planned_etd::timestamp AT TIME ZONE 'UTC', s.planned_etd::timestamp AT TIME ZONE 'UTC',
        CASE WHEN s.status IN ('DEPARTED', 'ARRIVED') THEN s.planned_etd::timestamp AT TIME ZONE 'UTC' END),
    (5, 'ARRIVAL', s.original_eta, s.latest_eta, CASE WHEN s.status = 'ARRIVED' THEN s.latest_eta END),
    (6, 'DELIVERY', NULL, NULL, NULL)
) AS m (seq, code, original_at, planned_at, actual_at)
ORDER BY s.id, m.seq;
