CREATE TABLE purchase_order (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    po_number        VARCHAR(30)  NOT NULL,
    shipper_id       BIGINT       NOT NULL REFERENCES users (id),
    supplier_name    VARCHAR(100) NOT NULL,
    status           VARCHAR(12)  NOT NULL CHECK (status IN ('OPEN', 'CARGO_READY', 'CANCELLED')),
    cargo_ready_date DATE,
    created_at       TIMESTAMPTZ  NOT NULL,
    version          BIGINT       NOT NULL DEFAULT 0,
    -- 발주번호는 화주 ERP 번호라 화주별로만 유일
    CONSTRAINT purchase_order_number_key UNIQUE (shipper_id, po_number),
    CHECK (status <> 'CARGO_READY' OR cargo_ready_date IS NOT NULL)
);
CREATE INDEX purchase_order_shipper_idx ON purchase_order (shipper_id, id DESC);

CREATE TABLE po_line (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    po_id       BIGINT       NOT NULL REFERENCES purchase_order (id),
    line_no     INT          NOT NULL,
    sku         VARCHAR(40)  NOT NULL,
    description VARCHAR(200) NOT NULL,
    quantity    INT          NOT NULL CHECK (quantity > 0),
    UNIQUE (po_id, line_no)
);

CREATE TABLE po_allocation (
    booking_id        BIGINT      NOT NULL REFERENCES booking (id),
    po_line_id        BIGINT      NOT NULL REFERENCES po_line (id),
    quantity          INT         NOT NULL CHECK (quantity > 0),
    -- 이 부킹 배정을 마지막으로 저장한 사람(PUT이 부킹 단위로 행을 다시 쓰므로 부킹 내 모든 행이 같다)
    allocated_by      BIGINT      NOT NULL REFERENCES users (id),
    allocated_by_role VARCHAR(10) NOT NULL CHECK (allocated_by_role IN ('SHIPPER', 'OPERATOR')),
    allocated_at      TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (booking_id, po_line_id)
);
-- 라인별 배정 합계 계산용
CREATE INDEX po_allocation_line_idx ON po_allocation (po_line_id);
