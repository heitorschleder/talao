CREATE TABLE issuers (
    id                 uuid PRIMARY KEY,
    cnpj               varchar(14) NOT NULL UNIQUE,
    legal_name         varchar(60) NOT NULL,
    state_registration varchar(14) NOT NULL,
    uf                 char(2)     NOT NULL,
    regime             varchar(20) NOT NULL CHECK (regime IN ('SIMPLES_NACIONAL', 'LUCRO_REAL')),
    created_at         timestamptz NOT NULL DEFAULT now()
);

-- One row per issuer and series, locked while an invoice takes its number (see ADR 0002).
CREATE TABLE series_counters (
    issuer_id   uuid    NOT NULL REFERENCES issuers (id),
    series      int     NOT NULL CHECK (series BETWEEN 1 AND 999),
    next_number bigint  NOT NULL DEFAULT 1 CHECK (next_number BETWEEN 1 AND 1000000000),
    PRIMARY KEY (issuer_id, series)
);

CREATE TABLE invoices (
    id                    uuid PRIMARY KEY,
    issuer_id             uuid        NOT NULL REFERENCES issuers (id),
    idempotency_key       varchar(64) NOT NULL,
    request_fingerprint   char(64)    NOT NULL,
    status                varchar(12) NOT NULL CHECK (status IN ('AUTHORIZED', 'REJECTED', 'CANCELLED')),
    series                int         NOT NULL,
    number                bigint      NOT NULL,
    access_key            char(44)    NOT NULL UNIQUE,
    recipient_tax_id      varchar(14) NOT NULL,
    recipient_name        varchar(60) NOT NULL,
    recipient_uf          char(2)     NOT NULL,
    products_cents        bigint      NOT NULL,
    discount_cents        bigint      NOT NULL,
    icms_cents            bigint      NOT NULL,
    pis_cents             bigint      NOT NULL,
    cofins_cents          bigint      NOT NULL,
    invoice_cents         bigint      NOT NULL,
    xml                   text        NOT NULL,
    xml_sha256            char(64)    NOT NULL,
    protocol              varchar(15),
    rejection_code        int,
    rejection_reason      text,
    issued_at             timestamptz NOT NULL,
    authorized_at         timestamptz,
    cancelled_at          timestamptz,
    cancellation_reason   varchar(255),
    cancellation_protocol varchar(15),
    UNIQUE (issuer_id, idempotency_key),
    UNIQUE (issuer_id, series, number)
);

CREATE INDEX invoices_issuer_issued_at ON invoices (issuer_id, issued_at DESC, number DESC);

CREATE TABLE invoice_items (
    invoice_id       uuid         NOT NULL REFERENCES invoices (id),
    line             int          NOT NULL,
    sku              varchar(60)  NOT NULL,
    description      varchar(120) NOT NULL,
    ncm              char(8)      NOT NULL,
    cfop             char(4)      NOT NULL,
    quantity         bigint       NOT NULL,
    unit_price_cents bigint       NOT NULL,
    discount_cents   bigint       NOT NULL,
    net_cents        bigint       NOT NULL,
    icms_rate_bp     int          NOT NULL,
    icms_cents       bigint       NOT NULL,
    pis_cents        bigint       NOT NULL,
    cofins_cents     bigint       NOT NULL,
    PRIMARY KEY (invoice_id, line)
);

-- Protocol numbers handed out by the sandbox tax authority.
CREATE SEQUENCE authority_protocol_seq;
