# 0004 — Access key layout and XML rendering

- Status: accepted
- Date: 2026-11-30

## Context and problem

Every NF-e is identified by a 44-digit access key printed on the DANFE and used to look the
document up. The document itself is XML. We need both to be right enough that someone who knows
NF-e recognizes them, and safe against any text a client sends.

## Decision

**Access key.** `AccessKey.build` lays out cUF (IBGE state code, 2), year and month (4), issuer
CNPJ (14), model `55` (2), series (3), number (9), emission type `1` (1), a random code cNF (8),
and a check digit: mod 11 with weights 2 to 9 cycling from the rightmost digit, where 10 and 11
become 0. The random code comes from `SecureRandom` and is redrawn if it equals the invoice
number, which the NF-e manual asks for. Year and month are taken in Brasília time.

This module builds numeric keys only. The alphanumeric CNPJ (IN RFB 2.229/2024) is accepted for
recipients, but an issuer must have a numeric CNPJ: carrying letters in the key changes how the
check digit is computed, and the sandbox does not model that layout yet. Refusing at issuer
registration is clearer than issuing keys nobody else would accept.

**XML.** Written with the JDK's StAX `XMLStreamWriter`, which escapes `<`, `&` and quotes but
does not reject characters XML 1.0 forbids (control characters, unpaired surrogates). The
`@CleanText` constraint on every free-text request field rejects those with a 422 before the
invoice is numbered, so a stored document is always well-formed. No
string concatenation of XML, no extra library. Amounts are formatted from cents with integer
division (`5970 → "59.70"`). The SHA-256 of the stored XML is kept in `xml_sha256`, so a later
change to the stored document would be detectable.

## Consequences

- A description such as `Ação & Cia <Ltda>` comes back intact after parsing (`InvoiceXmlTest`).
- The XML is rendered once at issuance and stored. A bug fix in rendering does not rewrite old
  invoices, which matches how issued fiscal documents behave.
