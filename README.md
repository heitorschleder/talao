# Talão

A fiscal invoice module for a small ERP, running as a sandbox. It takes a sale, computes item
taxes in integer cents, gives it the next number in its series, builds the 44-digit NF-e access
key and an NF-e-like XML, gets it authorized or rejected by an in-process tax authority, and
cancels authorized invoices within 24 hours.

It does not talk to any government system and the XML is not a valid NF-e: no signature, own
namespace, sandbox rates. [ADR 0001](docs/adr/0001-sandbox-scope.md) lists exactly what is real
and what is a stand-in.

"Talão" is the Portuguese word for the pad of numbered paper invoices that shops used before NF-e.

## Architecture

One Spring Boot service with Postgres.

```
POST /invoices ─► InvoiceService
                   ├─ shape + tax checks (422, no number used)
                   └─ one transaction:
                        SeriesCounter.next ── SELECT … FOR UPDATE on (issuer, series)
                        AccessKey.build    ── cUF·AAMM·CNPJ·55·series·number·1·cNF·DV
                        SandboxAuthority   ── AUTHORIZED + protocol | REJECTED + code
                        InvoiceXml.render  ── StAX, SHA-256 stored
                        insert invoice + items
```

| Package | What it holds |
|---|---|
| `fiscal` | Pure code, no Spring: `TaxId` (CPF, numeric and alphanumeric CNPJ), `Uf`, `AccessKey`, `TaxCalculator`, `TaxRates` |
| `issuer` | Issuers and `SeriesCounter` |
| `invoice` | Issuance, idempotency, sandbox authority, XML, cancellation, queries |

Decisions:

- [0001 — What the sandbox simulates](docs/adr/0001-sandbox-scope.md)
- [0002 — Gap-free numbering with a locked counter row](docs/adr/0002-gap-free-numbering.md)
- [0003 — Taxes in integer cents, rounded per item](docs/adr/0003-tax-rounding-and-rates.md)
- [0004 — Access key layout and XML rendering](docs/adr/0004-access-key-and-xml.md)

A study guide in Portuguese is in [`docs/how-it-works.pt-BR.md`](docs/how-it-works.pt-BR.md).

## Run locally

Needs Docker.

```bash
docker compose up -d --build --wait
```

The API is on `http://127.0.0.1:8430` (change it with `TALAO_PORT`; 8420–8423 belong to Balaio, which
issues its orders' invoices here). There is no authentication,
so the port is bound to localhost only. Compose seeds one issuer, `Oficina Exemplo Ltda (sample
data)`, CNPJ `11.222.333/0001-81`, in São Paulo, under the regular regime (Lucro Real). It is not a
real company.

The service has a 512 MB memory limit and sizes its heap from it (`-XX:MaxRAMPercentage=60`); with
Postgres the stack uses about 0.3 GB.

### Walkthrough

Issue an invoice from São Paulo to a customer in Rio de Janeiro (CFOP 6102, interstate sale):

```bash
curl -s -X POST http://127.0.0.1:8430/invoices \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: order-1001' \
  -d '{
    "issuerId": "00000000-0000-0000-0000-00000000a001",
    "series": 1,
    "recipient": { "taxId": "529.982.247-25", "name": "Maria Souza", "uf": "RJ" },
    "items": [
      { "sku": "PAR-M8", "description": "Parafuso sextavado M8", "ncm": "73181500", "cfop": "6102",
        "quantity": 100, "unitPriceCents": 45, "discountCents": 0 },
      { "sku": "CHV-13", "description": "Chave combinada 13 mm", "ncm": "82041100", "cfop": "6102",
        "quantity": 2, "unitPriceCents": 3290, "discountCents": 500 }
    ]
  }'
```

`201 Created`, abridged (your access key, protocol and dates will differ):

```json
{
  "id": "21806c60-d098-42d6-8663-670eef6764b8",
  "status": "AUTHORIZED",
  "series": 1,
  "number": 1,
  "accessKey": "35261111222333000181550010000000011643788200",
  "items": [
    { "line": 1, "netCents": 4500, "icmsRateBp": 1200, "icmsCents": 540, "pisCents": 74, "cofinsCents": 342 },
    { "line": 2, "netCents": 6080, "icmsRateBp": 1200, "icmsCents": 730, "pisCents": 100, "cofinsCents": 462 }
  ],
  "totals": { "productsCents": 11080, "discountCents": 500, "icmsCents": 1270,
              "pisCents": 174, "cofinsCents": 804, "invoiceCents": 10580 },
  "protocol": "135260000000001",
  "rejection": null
}
```

Sending the same request with the same `Idempotency-Key` again returns `200` and the same
invoice. Nothing new is numbered.

Read it back, get the XML, list the issuer's invoices:

```bash
curl -s http://127.0.0.1:8430/invoices/<id>
curl -s http://127.0.0.1:8430/invoices/<id>/xml
curl -s 'http://127.0.0.1:8430/invoices?issuerId=00000000-0000-0000-0000-00000000a001&status=AUTHORIZED&page=0&size=20'
```

Cancel it (allowed for 24 hours after authorization):

```bash
curl -s -X POST http://127.0.0.1:8430/invoices/<id>/cancellation \
  -H 'Content-Type: application/json' -d '{"reason": "Pedido cancelado pelo cliente"}'
```

The same request with CFOP `5102` (a same-state CFOP) for the Rio customer is still numbered, but
comes back `REJECTED` with `{"code": 204, "reason": "item 1: CFOP 5102 is for sales inside SP,
recipient is in RJ"}`.

Stop with `docker compose down` (add `-v` to drop the database).

## API

| Method and path | Answer |
|---|---|
| `POST /issuers` | `201` issuer. Body: `cnpj`, `legalName`, `stateRegistration`, `uf`, `regime` (`SIMPLES_NACIONAL` or `LUCRO_REAL`) |
| `GET /issuers/{id}` | `200` issuer |
| `GET /issuers?cnpj=` | `200` the issuer with that CNPJ (formatted or digits only), `404` when none. A client whose `POST /issuers` got `409` finds the existing issuer this way |
| `POST /invoices` | `201` new invoice (authorized or rejected), `200` replay of the same `Idempotency-Key` for the same issuer. Body: `issuerId`, `series` (1–999), `recipient` {`taxId`, `name`, `uf`}, `items` (1–99) of {`sku`, `description`, `ncm`, `cfop`, `quantity`, `unitPriceCents`, `discountCents`}, all required |
| `GET /invoices/{id}` | `200` invoice |
| `GET /invoices/{id}/xml` | `200 application/xml` |
| `GET /invoices?issuerId=&status=&page=&size=` | `200` `{items, page, size, total}`, newest first, `size` up to 100 |
| `POST /invoices/{id}/cancellation` | `200` cancelled invoice. Body: `reason`, 15 to 255 characters |

Money is always integer cents (`unitPriceCents: 19.9` is a 422). Rates are basis points
(`1800` = 18%). Text fields must have visible characters and no control characters other than tab
and line breaks, because they end up in the XML. A field that does not bind is named in the
error, e.g. `items[0].discountCents is required (a whole number)`.

### Errors

Errors are `application/problem+json` with `type` `https://talao.dev/problems/<slug>`.

| Status | Slug | When |
|---|---|---|
| 400 | `validation` | `Idempotency-Key` missing, blank or over 64 characters |
| 404 | `issuer-not-found`, `invoice-not-found` | Unknown id |
| 409 | `duplicate-issuer` | CNPJ already registered |
| 409 | `idempotency-conflict` | Key reused for the same issuer with a different body (keys are scoped per issuer) |
| 409 | `invoice-not-cancellable` | Invoice is `REJECTED` or already `CANCELLED` |
| 422 | `validation` | Missing or mistyped fields, control characters in text, invalid issuer CNPJ, impossible quantity, price or discount, value overflow |
| 422 | `cancellation-window-closed` | More than 24 hours since authorization |

### Sandbox authority rejections

Returned inside a `201` with `status: REJECTED`. The invoice keeps its number
([ADR 0002](docs/adr/0002-gap-free-numbering.md)). Codes are this sandbox's own.

| Code | Rule |
|---|---|
| 201 | Recipient CPF/CNPJ check digits are wrong |
| 202 | NCM is not 8 digits |
| 203 | CFOP is not 4 digits starting with 5, 6 or 7 |
| 204 | Same-state CFOP (5xxx) for a recipient in another state |
| 205 | Interstate CFOP (6xxx) for a recipient in the issuer's state |
| 206 | Export CFOP (7xxx), not supported |
| 207 | Recipient is the issuer |

## Tests

```bash
./gradlew build
```

Needs Docker: integration tests start Postgres 16 with Testcontainers. The suite covers 30
parallel callers asking for a number (they get exactly 1..30), 10 concurrent requests with one idempotency key
(one invoice, one number), the 24-hour cancellation boundary to the second, rounding and
overflow, and XML escaping. CI also runs `docker compose up --wait` and checks health.

---

Built with AI under the direction and review of Heitor Schleder.
