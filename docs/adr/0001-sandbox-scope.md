# 0001 — What the sandbox simulates and what it does not

- Status: accepted
- Date: 2026-11-30

## Context and problem

An ERP's fiscal module turns a sale into an NF-e: it computes taxes, numbers the document, builds
the access key, sends a signed XML to the state tax authority (SEFAZ) and stores the answer.
This repo shows that flow without talking to any government system and without pretending to
issue real invoices. We need to decide which parts are real code and which are stand-ins.

## Considered options

1. Generate the official NF-e 4.00 XML, sign it with a test certificate, and call the SEFAZ
   homologation web services.
2. Model the flow end to end with an in-process authority, an NF-e-like XML in our own namespace,
   and no signature.

## Decision

Option 2. Real code: tax ID validation (CPF, numeric and alphanumeric CNPJ), per-item tax math in
cents, gap-free numbering per issuer and series, the 44-digit access key with its mod-11 check
digit, idempotent issuance, cancellation rules (only authorized invoices, within 24 hours,
reason of 15 to 255 characters).

Stand-ins:

- **`SandboxAuthority`** runs in the same process and checks rules a real authority rejects on:
  recipient check digits, NCM shape, CFOP group versus destination state, exports, issuer billing
  itself. Its rejection codes (201–207) are this sandbox's own, not the official table.
- **XML** uses NF-e element names (`infNFe`, `ide`, `emit`, `det`, `ICMSTot`) so the structure
  is familiar, but the namespace is `urn:talao:nfe-sandbox:1` and `tpAmb` is always `2`
  (homologation). It is not signed and does not validate against the official schema.
- **Cancellation** is stored on the invoice row. A real cancellation is a separate signed event
  (`procEventoNFe`) sent to the authority; the original XML never changes, and that part holds here.

Option 1 needs an A1 certificate, a CNPJ registered with SEFAZ homologation and a SOAP client for
each state, which is not something a local `docker compose up` can provide.

## Consequences

- Anyone can run the whole flow offline. The README and API say "sandbox" wherever it matters.
- Swapping the authority for a real client would mean signing the XML (XMLDSig over `infNFe`),
  mapping to the official schema, and treating the authority as remote: timeouts, retries and
  the "pending" state an invoice sits in while the answer is unknown. ADR 0002 notes where the
  numbering would change.
