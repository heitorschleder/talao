# 0002 — Gap-free numbering with a locked counter row

- Status: accepted
- Date: 2026-11-30

## Context and problem

NF-e numbers run per issuer and series, from 1 to 999,999,999. A skipped number has to be
formally voided (inutilização), and a duplicate is rejected by the authority. Two cashiers
issuing at the same moment must get consecutive numbers, and a request that fails halfway must
not burn one.

## Considered options

1. A Postgres sequence per issuer and series.
2. `max(number) + 1` read from `invoices`.
3. A counter row per issuer and series, locked with `SELECT … FOR UPDATE` in the issuing
   transaction.

## Decision

Option 3. `SeriesCounter.next` inserts the row if missing (`ON CONFLICT DO NOTHING`, so there is
always a row to lock), locks it, reads `next_number` and increments it, all inside the caller's
transaction (`Propagation.MANDATORY`). The invoice insert happens in the same transaction, so if
anything fails after numbering, the rollback returns the number.

Sequences never roll back, so option 1 leaves gaps on every failure. Option 2 races: two
transactions read the same max, and one fails on the unique constraint.

A rejected invoice keeps its number and is stored as `REJECTED`. In real life the issuer fixes
the data and resends under the same number, or voids it. The sandbox records the rejection
instead, so the sequence in the table has no holes and the history shows what happened.

## Consequences

- Issuance for one issuer and series is serialized on one row. The lock is held for the length
  of one transaction with no network calls in it (the authority is in-process), which is a few
  milliseconds. `NumberingConcurrencyTest` checks 30 parallel callers get exactly 1..30.
- With a remote authority the lock must not span the network call. The flow would become: take
  the number and store the invoice as `PENDING` in one short transaction, call the authority
  outside it, then record the answer.
- Validation and tax errors are answered before numbering, so they never consume a number.
