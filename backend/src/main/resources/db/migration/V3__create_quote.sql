CREATE TABLE port (
    code      VARCHAR(5)   PRIMARY KEY,
    name      VARCHAR(100) NOT NULL,
    country   VARCHAR(2)   NOT NULL,
    latitude  NUMERIC(9, 6) NOT NULL,
    longitude NUMERIC(9, 6) NOT NULL
);

CREATE TABLE rate_card (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    pol            VARCHAR(5)  NOT NULL REFERENCES port (code),
    pod            VARCHAR(5)  NOT NULL REFERENCES port (code),
    mode           VARCHAR(3)  NOT NULL CHECK (mode IN ('FCL', 'LCL')),
    container_type VARCHAR(4)  CHECK (container_type IN ('20GP', '40GP', '40HC')),
    basis          VARCHAR(20) NOT NULL,
    amount         NUMERIC(14, 2) NOT NULL CHECK (amount > 0),
    currency       VARCHAR(3)  NOT NULL,
    transit_days   INT         NOT NULL CHECK (transit_days > 0),
    valid_from     DATE        NOT NULL,
    valid_to       DATE        NOT NULL,
    CHECK (pol <> pod),
    CHECK (valid_from <= valid_to),
    -- FCL은 컨테이너당, LCL은 W/M당 운임
    CHECK ((mode = 'FCL' AND container_type IS NOT NULL AND basis = 'PER_CONTAINER')
        OR (mode = 'LCL' AND container_type IS NULL AND basis = 'PER_WM'))
);
CREATE INDEX rate_card_lane_idx ON rate_card (pol, pod, mode);

CREATE TABLE surcharge (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code           VARCHAR(10) NOT NULL,
    mode           VARCHAR(3)  NOT NULL CHECK (mode IN ('FCL', 'LCL')),
    container_type VARCHAR(4)  CHECK (container_type IN ('20GP', '40GP', '40HC')),
    port_code      VARCHAR(5)  REFERENCES port (code),
    side           VARCHAR(11) CHECK (side IN ('ORIGIN', 'DESTINATION')),
    basis          VARCHAR(20) NOT NULL,
    amount         NUMERIC(14, 2) NOT NULL CHECK (amount > 0),
    currency       VARCHAR(3)  NOT NULL,
    valid_from     DATE        NOT NULL,
    valid_to       DATE        NOT NULL,
    CHECK (valid_from <= valid_to),
    -- 항구와 구간은 함께 지정하거나 함께 비운다(비우면 모든 항구에 적용)
    CHECK ((port_code IS NULL) = (side IS NULL)),
    CHECK ((mode = 'FCL' AND basis IN ('PER_CONTAINER', 'PER_BL'))
        OR (mode = 'LCL' AND container_type IS NULL AND basis IN ('PER_WM', 'PER_BL')))
);

CREATE TABLE quote (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipper_id   BIGINT      NOT NULL REFERENCES users (id),
    pol          VARCHAR(5)  NOT NULL REFERENCES port (code),
    pod          VARCHAR(5)  NOT NULL REFERENCES port (code),
    mode         VARCHAR(3)  NOT NULL CHECK (mode IN ('FCL', 'LCL')),
    cbm          NUMERIC(12, 3),
    weight_kg    NUMERIC(12, 3),
    etd          DATE        NOT NULL,
    transit_days INT         NOT NULL,
    valid_until  TIMESTAMPTZ NOT NULL,
    status       VARCHAR(10) NOT NULL CHECK (status IN ('ISSUED', 'ACCEPTED')),
    created_at   TIMESTAMPTZ NOT NULL,
    accepted_at  TIMESTAMPTZ,
    version      BIGINT      NOT NULL DEFAULT 0,
    CHECK (pol <> pod),
    CHECK ((mode = 'LCL' AND cbm > 0 AND weight_kg > 0) OR (mode = 'FCL' AND cbm IS NULL AND weight_kg IS NULL))
);
CREATE INDEX quote_shipper_idx ON quote (shipper_id, id DESC);

CREATE TABLE quote_container (
    quote_id       BIGINT     NOT NULL REFERENCES quote (id),
    seq            INT        NOT NULL,
    container_type VARCHAR(4) NOT NULL CHECK (container_type IN ('20GP', '40GP', '40HC')),
    quantity       INT        NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (quote_id, seq),
    UNIQUE (quote_id, container_type)
);

CREATE TABLE quote_line (
    quote_id       BIGINT      NOT NULL REFERENCES quote (id),
    line_no        INT         NOT NULL,
    code           VARCHAR(10) NOT NULL,
    container_type VARCHAR(4),
    basis          VARCHAR(20) NOT NULL,
    unit_amount    NUMERIC(14, 2) NOT NULL,
    quantity       NUMERIC(12, 3) NOT NULL,
    currency       VARCHAR(3)  NOT NULL,
    amount         NUMERIC(16, 2) NOT NULL,
    PRIMARY KEY (quote_id, line_no)
);
