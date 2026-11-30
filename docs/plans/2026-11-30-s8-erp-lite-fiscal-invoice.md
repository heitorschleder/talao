# S8 Talão: ERP-lite Fiscal Invoice Module Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Spring Boot service, `talao`, that issues NF-e-like electronic invoices for a sandbox: computes item taxes in integer cents, numbers invoices per issuer and series with no gaps or duplicates, builds the 44-digit access key, renders an XML document, gets it authorized or rejected by an in-process sandbox tax authority, and cancels authorized invoices inside the 24-hour window.

**Architecture:** One Gradle project, package `dev.talao`. Pure fiscal code (`fiscal/`: tax IDs, UFs, access key, tax calculation) has no Spring and is unit-tested. `issuer/` holds issuers and the series counter (`SELECT … FOR UPDATE`). `invoice/` holds issuance (idempotent), the sandbox authority, XML rendering, cancellation and queries. Postgres 16 + Flyway; JDBC (`JdbcClient`), no JPA, same as Vintém.

**Tech Stack:** Java 21 toolchain, Spring Boot 3.5.x, Gradle Kotlin DSL (wrapper 9.5.1, foojay resolver), Postgres 16, Flyway, Testcontainers, JUnit 5, AssertJ. JDK StAX for XML (no extra XML libraries). Toolchain copied from `vintem/services/ledger`.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (satellite "módulo ERP-lite de emissão fiscal simulada (referência Sankhya)"); backlog S8: "ERP-lite: simulated fiscal invoice (NF-e-like) module".

## Global Constraints

- Repo `heitorschleder/talao` ("talão" = invoice book), private, from `repo-template`. Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- README ends with "Built with AI under the direction and review of Heitor Schleder".
- Money is `long` cents (BRL only); rates are `int` basis points; no `double`/`float`/`BigDecimal` in tax math. Jackson rejects floats for integer fields (copy ledger's `accept-float-as-int: false`, `allow-coercion-of-scalars: false`).
- Not an official NF-e: own XML namespace `urn:talao:nfe-sandbox:1`, no SEFAZ communication, no digital signature, rate table labelled "sandbox rates, not tax advice". README and ADR 0001 say so.
- No brand/visual of reference companies. No auth (local sandbox module); compose binds the app port to `127.0.0.1`.
- `docker compose up` brings Postgres + app with a seeded sample issuer (labelled sample data); no manual DB setup.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- No UI, so no screenshots; DESIGN-RULES §10 applies to API, errors and code.

## Review Focus

1. 30 concurrent issuances on one issuer/series → numbers exactly 1..30, no gap, no duplicate. Test: Task 4 (`NumberingConcurrencyTest`).
2. Same Idempotency-Key retried, including 10 concurrent requests → one invoice, one number consumed; same key with a different body → 409 `idempotency-conflict`. Test: Task 5.
3. Rounding: per-item tax rounded half-up to the cent, invoice totals are sums of item values (never recomputed on the total); quantity × price overflowing `long` → 422, never a wrapped value. Test: Task 3.
4. Cancellation edge: exactly at 24h → allowed; 24h + 1s → 422 `cancellation-window-closed`; cancel twice → 409 `invoice-not-cancellable`; cancel a REJECTED invoice → 409. Reason under 15 or over 255 chars → 422. Test: Task 6.
5. Descriptions/names with `<`, `&`, `"` and accents (`Ação & Cia <Ltda>`) → well-formed XML that parses back to the same text. Test: Task 5 (`InvoiceXmlTest`).

---

## File Structure

```
build.gradle.kts, settings.gradle.kts, gradlew, gradle/, Dockerfile, compose.yaml, .github/workflows/ci.yml
src/main/java/dev/talao/TalaoApplication.java
  config/ClockConfig.java              Clock bean (tests override)
  error/TalaoException.java, ProblemHandler.java   RFC 7807 (ledger pattern, type base https://talao.dev/problems/)
  fiscal/TaxId.java                    CPF + CNPJ (numeric and alphanumeric) normalize/validate
  fiscal/Uf.java                       27 UFs: IBGE code, region
  fiscal/AccessKey.java                44-digit key build/validate (mod 11)
  fiscal/TaxRegime.java, TaxRates.java, TaxCalculator.java, ItemTaxes.java, InvoiceTotals.java
  issuer/Issuer*.java                  create/get issuers, SeriesCounter (numbering)
  invoice/IssueInvoiceRequest.java, InvoiceService.java, InvoiceRepository.java, InvoiceController.java
  invoice/SandboxAuthority.java        fiscal rules → Authorized(protocol) | Rejected(code, reason)
  invoice/InvoiceXml.java              StAX rendering + SHA-256 digest
  invoice/CancellationService.java
src/main/resources/application.yml, db/migration/V1__schema.sql, db/seed/R__sample_issuer.sql
src/test/java/dev/talao/...            mirrors main; PostgresTestBase (ledger pattern)
docs/adr/0001-0004, docs/how-it-works.pt-BR.md, README.md
```

## Task 1: Scaffold, CI, compose

**Files:** everything in the first line of File Structure, `TalaoApplication`, `application.yml` (datasource `TALAO_DB_URL/USER/PASSWORD`, defaults `jdbc:postgresql://localhost:5432/talao` / `talao` / `talao`; problemdetails on; Jackson strictness; actuator `health`), `PostgresTestBase` (no migrations yet; the schema arrives in Task 4), `TalaoApplicationTest`.

- [ ] From `~/projects/portfolio`: `gh repo create heitorschleder/talao --private --template heitorschleder/repo-template --clone`; branch `s8-erp-lite-fiscal-invoice`.
- [ ] Copy gradle wrapper and `settings.gradle.kts` pattern from vintem (foojay plugin, `rootProject.name = "talao"`); `build.gradle.kts` = ledger's dependencies minus tracing/prometheus; `bootJar` named `talao.jar`.
- [ ] Failing test `TalaoApplicationTest.healthIsUp`: GET `/actuator/health` → 200, body contains `"UP"`.
- [ ] Make it pass. CI: ledger's job (`setup-java` 21, `setup-gradle`, `./gradlew build`) plus a `compose` job: `docker compose up -d --build --wait` then `curl -fsS 127.0.0.1:8420/actuator/health`, `docker compose down -v`.
- [ ] `compose.yaml`: `postgres:16-alpine` (healthcheck `pg_isready`), `talao` (build from `Dockerfile` — two-stage like ledger's, non-root user), ports `"127.0.0.1:${TALAO_PORT:-8420}:8080"`, `SPRING_FLYWAY_LOCATIONS: classpath:db/migration,classpath:db/seed`, healthcheck like ledger's.
- [ ] `./gradlew build` green; commit `chore: Spring Boot service, CI and compose`.

## Task 2: Fiscal primitives — TaxId, Uf, AccessKey

**Files:** `fiscal/TaxId.java`, `fiscal/Uf.java`, `fiscal/AccessKey.java`, tests.

**Interfaces — Produces:**
```java
public record TaxId(Kind kind, String value) {   // value normalized: no mask, upper-case
  public enum Kind { CPF, CNPJ }
  public static Optional<TaxId> parse(String raw); // strips . / - and spaces; empty when invalid
  public String formatted();                        // 000.000.000-00 | 00.000.000/0000-00
}
public enum Uf { AC(12, Region.NORTH), ..., TO(17, Region.NORTH);  // all 27, real IBGE codes
  public int ibgeCode(); public Region region();
  public enum Region { NORTH, NORTHEAST, CENTER_WEST, SOUTHEAST, SOUTH } }
public final class AccessKey {
  public static String build(Uf uf, YearMonth issued, String issuerCnpj, int series, long number, String randomCode8);
  public static boolean isValid(String key);        // 44 chars, digits, DV ok
  static int checkDigit(String first43);            // weights 2..9 cycling from the right; 11 - sum%11, ≥10 → 0
}
```
Access key layout: cUF(2) AAMM(4) CNPJ(14) model `55`(2) series(3) number(9) tpEmis `1`(1) cNF(8) DV(1). Alphanumeric CNPJs are rejected by `build` (`IllegalArgumentException`: the 44-digit numeric key cannot carry them; ADR 0004 notes the 2026 layout change is out of scope).

- [ ] Failing tests `TaxIdTest`: `529.982.247-25` valid CPF; `111.111.111-11` and `00000000000000` invalid; `11.222.333/0001-81` valid CNPJ; alphanumeric `12.ABC.345/01DE-35` valid and lower-case `12abc34501de35` parses to `12ABC34501DE35`; wrong check digit → empty; `formatted()` both kinds.
- [ ] Failing tests `AccessKeyTest`: `build(SP, 2026-11, "11222333000181", 1, 123, "45678901")` → exactly `35261111222333000181550010000001231456789012` (DV 2, computed independently when the plan was written), `isValid` true; flipping any one digit → `isValid` false; `series` 1000 or `number` 1_000_000_000 → `IllegalArgumentException`.
- [ ] `UfTest`: 27 values, `SP.ibgeCode()==35`, `RS.region()==SOUTH`, `DF.region()==CENTER_WEST`.
- [ ] Implement; tests pass; commit `feat: tax IDs, UFs and NF-e access key`.

## Task 3: Tax calculation

**Files:** `fiscal/TaxRegime.java`, `TaxRates.java`, `TaxCalculator.java`, `ItemTaxes.java`, `InvoiceTotals.java`, `TaxCalculatorTest.java`.

**Interfaces — Produces:**
```java
public enum TaxRegime { SIMPLES_NACIONAL, LUCRO_REAL }
public record ItemInput(long quantity, long unitPriceCents, long discountCents) {}
public record ItemTaxes(long grossCents, long netCents, int icmsRateBp, long icmsCents, long pisCents, long cofinsCents) {}
public record InvoiceTotals(long productsCents, long discountCents, long icmsCents, long pisCents, long cofinsCents, long invoiceCents) {}
public final class TaxRates { static int icmsRateBp(Uf origin, Uf destination); /* sandbox table */ }
public final class TaxCalculator {
  public static ItemTaxes item(TaxRegime regime, Uf origin, Uf destination, ItemInput in);  // throws TaxCalculationException
  public static InvoiceTotals totals(List<ItemTaxes> items);
}
```
Rules (sandbox, ADR 0003): `gross = quantity × unitPrice` (`Math.multiplyExact`), `net = gross − discount` (discount 0..gross). SIMPLES_NACIONAL: ICMS/PIS/COFINS all 0 (CSOSN 102, tax not highlighted). LUCRO_REAL: ICMS on `net` — same UF → internal rate 1800 bp (one flat sandbox rate); interstate → 700 bp when origin is SOUTH/SOUTHEAST except ES and destination is NORTH/NORTHEAST/CENTER_WEST/ES, else 1200 bp; PIS 165 bp; COFINS 760 bp, both on `net`. `tax = (base × bp + 5000) / 10000` (half-up, `multiplyExact`). `invoiceCents = productsCents − discountCents` (taxes are included in price, as in NF-e for ICMS; ADR explains).

- [ ] Failing tests: SIMPLES → all taxes 0; LUCRO_REAL SP→SP 3 × 1990 → gross 5970, ICMS 1075 (5970×1800/10000=1074.6→1075), PIS 99 (98.5→99), COFINS 454 (453.72→454); SP→BA 700 bp; SP→RJ 1200 bp; ES→BA 1200 bp; RS→SP 1200 bp; three items of 1×10 cents each → item ICMS 2 each, total ICMS 6 (sum of items, not 30×18%=5); quantity `Long.MAX_VALUE/2` × 3 → `TaxCalculationException`; discount > gross or negative → `TaxCalculationException`; quantity ≤ 0 → exception.
- [ ] Implement; pass; commit `feat: sandbox tax calculation in integer cents`.

## Task 4: Schema, issuers, series numbering

**Files:** `V1__schema.sql` (full schema), `db/seed/R__sample_issuer.sql`, `issuer/Issuer.java`, `IssuerRepository.java`, `IssuerController.java`, `CreateIssuerRequest.java`, `SeriesCounter.java`, tests `IssuerApiTest`, `NumberingConcurrencyTest`; `error/TalaoException.java`, `error/ProblemHandler.java` (ledger copy, own slugs).

Schema:
```sql
issuers(id uuid pk, cnpj varchar(14) unique not null, legal_name varchar(60) not null, state_registration varchar(14) not null,
        uf char(2) not null, regime varchar(20) not null, created_at timestamptz not null default now())
series_counters(issuer_id uuid references issuers, series int check (series between 1 and 999), next_number bigint not null default 1,
        primary key (issuer_id, series))
invoices(id uuid pk, issuer_id uuid not null references issuers, idempotency_key varchar(64) not null, request_fingerprint char(64) not null,
        status varchar(12) not null check (status in ('AUTHORIZED','REJECTED','CANCELLED')), series int not null, number bigint not null,
        access_key char(44) not null unique, recipient_tax_id varchar(14) not null, recipient_name varchar(60) not null, recipient_uf char(2) not null,
        products_cents bigint, discount_cents bigint, icms_cents bigint, pis_cents bigint, cofins_cents bigint, invoice_cents bigint, (all not null)
        xml text not null, xml_sha256 char(64) not null, protocol varchar(15), rejection_code int, rejection_reason text,
        issued_at timestamptz not null, authorized_at timestamptz, cancelled_at timestamptz, cancellation_reason varchar(255), cancellation_protocol varchar(15),
        unique (issuer_id, idempotency_key), unique (issuer_id, series, number))
invoice_items(invoice_id uuid references invoices, line int, sku varchar(60), description varchar(120), ncm char(8), cfop char(4),
        quantity bigint, unit_price_cents bigint, discount_cents bigint, net_cents bigint, icms_rate_bp int, icms_cents bigint, pis_cents bigint, cofins_cents bigint,
        primary key (invoice_id, line))
```
Seed: sample issuer `Oficina Exemplo Ltda (sample data)`, CNPJ `11222333000181`, SP, LUCRO_REAL, fixed UUID `00000000-0000-0000-0000-00000000a001`, `ON CONFLICT DO NOTHING`.

**Interfaces — Produces:**
```java
public record Issuer(UUID id, TaxId cnpj, String legalName, String stateRegistration, Uf uf, TaxRegime regime) {}
IssuerRepository: Optional<Issuer> find(UUID id); Issuer insert(...)   // duplicate CNPJ → TalaoException 409 duplicate-issuer
SeriesCounter: long next(UUID issuerId, int series)  // must run inside the caller's transaction (Propagation.MANDATORY);
   INSERT … ON CONFLICT DO NOTHING, then SELECT next_number … FOR UPDATE, then UPDATE next_number+1
POST /issuers {cnpj, legalName, stateRegistration, uf, regime} → 201 + Location; GET /issuers/{id} → 200 | 404 issuer-not-found
```
- [ ] Failing `IssuerApiTest`: create → 201, GET returns it with masked `cnpj` formatted; invalid CNPJ → 422 `validation`; alphanumeric CNPJ → 422 (detail mentions the numeric access key); duplicate → 409; unknown id → 404 problem.
- [ ] Failing `NumberingConcurrencyTest`: 30 threads (latch start) each call `next(issuer, 1)` in its own `TransactionTemplate` → sorted results equal 1..30; series 2 starts at 1 independently.
- [ ] Implement; pass; commit `feat: issuers and gap-free series numbering`.

## Task 5: Issuance — idempotency, sandbox authority, XML, queries

**Files:** `invoice/IssueInvoiceRequest.java`, `InvoiceService.java`, `InvoiceRepository.java`, `InvoiceController.java`, `SandboxAuthority.java`, `InvoiceXml.java`, `InvoiceView.java`, `config/ClockConfig.java`; tests `SandboxAuthorityTest`, `InvoiceXmlTest`, `InvoiceApiTest`, `IdempotencyTest`.

**Interfaces — Produces:**
```java
public record IssueInvoiceRequest(@NotNull UUID issuerId, @Min(1) @Max(999) int series, @Valid @NotNull Recipient recipient,
    @NotEmpty @Size(max = 99) List<@Valid Item> items) {
  public record Recipient(@NotBlank String taxId, @NotBlank @Size(max = 60) String name, @NotNull Uf uf) {}
  public record Item(@NotBlank @Size(max = 60) String sku, @NotBlank @Size(max = 120) String description, @NotBlank String ncm,
      @NotBlank String cfop, long quantity, long unitPriceCents, long discountCents) {}
}
SandboxAuthority: Decision decide(Issuer issuer, IssueInvoiceRequest req)
  sealed interface Decision { record Authorized(String protocol) ; record Rejected(int code, String reason) }
InvoiceXml: static String render(InvoiceDraft d); static String sha256(String xml)
POST /invoices  (header Idempotency-Key, 1..64 chars, required) → 201 new | 200 replay; body InvoiceView
GET /invoices/{id} → InvoiceView; GET /invoices/{id}/xml → application/xml
GET /invoices?issuerId=&status=&page=0&size=20 (size ≤ 100) → {items:[InvoiceView], page, size, total}, newest first
InvoiceView: id, status, series, number, accessKey, issuer{id,cnpj,legalName}, recipient{taxId(formatted),name,uf},
  items[...], totals{...}, protocol, rejection{code,reason}|null, issuedAt, authorizedAt, cancellation{at,reason,protocol}|null
```
Flow in one transaction: 422 checks first (bean validation; unknown issuer → 404; tax calc exceptions → 422) — nothing consumed. Then `SeriesCounter.next`, access key (cNF from `SecureRandom`, 8 digits, re-drawn while equal to the zero-padded number's last 8 digits), `SandboxAuthority.decide`, XML render, insert invoice + items. Rejected invoices keep their number (status REJECTED) so the sequence has no gaps (ADR 0002).

Sandbox authority rules (own codes, ADR 0001), checked in this order, first failure wins:
- `201` recipient tax ID check digits invalid; `202` NCM not 8 digits; `203` CFOP not 4 digits starting 5/6/7; `204` CFOP 5xxx with recipient UF ≠ issuer UF; `205` CFOP 6xxx with same UF; `206` CFOP 7xxx (export) not supported in sandbox; `207` recipient tax ID equals issuer CNPJ.
- Authorized → protocol = `1` + issuer UF IBGE code (2) + 2-digit year + 10 digits from a sequence `authority_protocol_seq` (add to V1 or V2 migration) zero-padded = 15 chars.

Idempotency: fingerprint = SHA-256 hex of the request re-serialized by Jackson with `ORDER_MAP_ENTRIES_BY_KEYS` + `SORT_PROPERTIES_ALPHABETICALLY`. Before work: look up `(issuer_id, key)`; same fingerprint → 200 with stored view; different → 409 `idempotency-conflict`. Concurrent duplicates: the unique constraint violation (`DuplicateKeyException`) rolls back the loser's transaction (its number is released with the rollback since the counter update was in the same transaction), then re-read and answer as replay.

- [ ] Failing `SandboxAuthorityTest`: one test per code 201–207; valid SP→SP 5102 → Authorized with 15-char protocol starting `135`.
- [ ] Failing `InvoiceXmlTest`: rendered XML parses with `DocumentBuilderFactory` (namespace-aware), root `NFe` in `urn:talao:nfe-sandbox:1`, `infNFe@Id == "NFe" + accessKey`; description `Ação & Cia <Ltda> "x"` round-trips exactly; amounts rendered as `59.70` from 5970 cents (string formatting from long, no floating point); `sha256` stable for the same input.
- [ ] Failing `InvoiceApiTest`: authorized issue → 201, number 1 then 2, access key valid and contains issuer CNPJ, totals match Task 3 example, `GET /xml` content-type `application/xml`; CFOP 6102 to SP recipient → 201 with status `REJECTED`, `rejection.code == 205`, and the next invoice still gets the next number; missing Idempotency-Key → 400; unknown issuer → 404; `unitPriceCents: 19.9` → 422; overflow quantity → 422 and the next issued invoice's number shows no gap; list by status returns newest first with `total`.
- [ ] Failing `IdempotencyTest`: same key twice → 201 then 200, same id; same key different body → 409; 10 concurrent requests same key → exactly one 201, others 200, one row, counter advanced by exactly 1.
- [ ] Implement; pass; commit `feat: idempotent invoice issuance with sandbox authority and XML`.

## Task 6: Cancellation

**Files:** `invoice/CancellationService.java`, `CancelInvoiceRequest.java` (`@NotBlank @Size(min = 15, max = 255) reason`), controller method, `CancellationTest`.

`POST /invoices/{id}/cancellation {reason}` → 200 InvoiceView with `status CANCELLED`, `cancellation.protocol` from the same protocol scheme. Row locked with `SELECT … FOR UPDATE`. Only AUTHORIZED → else 409 `invoice-not-cancellable` (detail names the current status). `now − authorized_at > 24h` → 422 `cancellation-window-closed`. Reason trimmed before length check. The XML is not changed (a cancellation is a separate event in real NF-e; ADR 0001).

- [ ] Failing tests with a mutable test `Clock` bean (`@TestConfiguration` replacing `ClockConfig`): cancel at +1h → 200; exactly +24h → 200; +24h+1s → 422; cancel twice → 409; cancel REJECTED → 409; reason 14 chars (after trim) → 422; 255 ok, 256 → 422; unknown id → 404; two concurrent cancels → one 200, one 409.
- [ ] Implement; pass; commit `feat: invoice cancellation within 24 hours`.

## Task 7: Docs and verification

**Files:** `README.md` (what it is, what is simulated vs real, run with compose, curl walkthrough using the seeded issuer: issue → get XML → cancel, error catalogue table of slugs and authority codes, tests, "Built with AI…"), `docs/adr/0001-sandbox-scope.md`, `0002-gap-free-numbering.md`, `0003-tax-rounding-and-rates.md`, `0004-access-key-and-xml.md`, `docs/how-it-works.pt-BR.md`.

- [ ] Run the README walkthrough against `docker compose up -d --build --wait` verbatim; fix any drift; `docker compose down -v`.
- [ ] `./gradlew build` green. Commit `docs: README, ADRs and study guide`.
