CREATE SEQUENCE booking_no_seq;

CREATE TABLE booking (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    booking_no    VARCHAR(20)  NOT NULL UNIQUE DEFAULT 'BK-' || lpad(nextval('booking_no_seq')::text, 6, '0'),
    -- 견적당 부킹 하나(동시 수락 방어)
    quote_id      BIGINT       NOT NULL UNIQUE REFERENCES quote (id),
    shipper_id    BIGINT       NOT NULL REFERENCES users (id),
    status        VARCHAR(10)  NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    decided_by    BIGINT       REFERENCES users (id),
    decided_at    TIMESTAMPTZ,
    reject_reason VARCHAR(500),
    created_at    TIMESTAMPTZ  NOT NULL,
    version       BIGINT       NOT NULL DEFAULT 0,
    CHECK ((status = 'PENDING') = (decided_at IS NULL)),
    CHECK ((status = 'REJECTED') = (reject_reason IS NOT NULL))
);
CREATE INDEX booking_shipper_idx ON booking (shipper_id, id DESC);
CREATE INDEX booking_status_idx ON booking (status, id DESC);

CREATE SEQUENCE shipment_no_seq;
CREATE SEQUENCE carrier_booking_ref_seq;

CREATE TABLE shipment (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_no         VARCHAR(20) NOT NULL UNIQUE DEFAULT 'SH-' || lpad(nextval('shipment_no_seq')::text, 6, '0'),
    -- 부킹당 선적 하나(동시 승인 방어)
    booking_id          BIGINT      NOT NULL UNIQUE REFERENCES booking (id),
    shipper_id          BIGINT      NOT NULL REFERENCES users (id),
    carrier_booking_ref VARCHAR(20) NOT NULL UNIQUE DEFAULT 'PLC' || lpad(nextval('carrier_booking_ref_seq')::text, 7, '0'),
    pol                 VARCHAR(5)  NOT NULL REFERENCES port (code),
    pod                 VARCHAR(5)  NOT NULL REFERENCES port (code),
    planned_etd         DATE        NOT NULL,
    original_eta        TIMESTAMPTZ NOT NULL,
    latest_eta          TIMESTAMPTZ NOT NULL,
    latest_eta_as_of    TIMESTAMPTZ,
    status              VARCHAR(10) NOT NULL CHECK (status IN ('BOOKED', 'DEPARTED', 'ARRIVED', 'CANCELLED')),
    delayed             BOOLEAN     NOT NULL DEFAULT false,
    last_latitude       NUMERIC(9, 6),
    last_longitude      NUMERIC(9, 6),
    position_as_of      TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL,
    version             BIGINT      NOT NULL DEFAULT 0
);
CREATE INDEX shipment_shipper_idx ON shipment (shipper_id, id DESC);

CREATE TABLE outbox_event (
    -- 메시지의 messageId와 같다
    id           UUID         PRIMARY KEY,
    -- 같은 트랜잭션에서 기록한 메시지의 발행 순서
    seq          BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    topic        VARCHAR(100) NOT NULL,
    message_key  VARCHAR(100) NOT NULL,
    payload      JSONB        NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ
);
CREATE INDEX outbox_unpublished_idx ON outbox_event (seq) WHERE published_at IS NULL;
