# 0003 — Taxes in integer cents, rounded per item, from a sandbox rate table

- Status: accepted
- Date: 2026-11-30

## Context and problem

An invoice shows taxes per item and in the totals, and the two must agree. Floating point drifts,
and rounding the total separately from the items produces totals that differ from the sum of the
lines by a cent. Brazilian tax rates also depend on state, product, regime and special cases,
far more than a sandbox can model.

## Considered options

1. `BigDecimal` with scale 2.
2. `long` cents and `int` basis points, half-up rounding per item, totals as sums.

## Decision

Option 2. For each item: `gross = quantity × unit price`, `net = gross − discount`, and each tax
is `(net × rate_bp + 5000) / 10000`, which is half-up to the cent. Totals add the item values;
nothing is recomputed on the total. Three items of 10 cents at 18% show 2 cents of ICMS each and
6 in the total, where 18% of 30 would be 5. Every multiplication and sum uses `Math.*Exact`, so
an overflow is a 422, never a wrapped number.

Rates (sandbox values, not tax advice):

| Tax | Rule |
|---|---|
| ICMS, same state | 18% flat (real rates are roughly 17% to 23% depending on the state, and vary per product) |
| ICMS, between states | 7% from South/Southeast (except ES) to North, Northeast, Center-West and ES; 12% otherwise (Senate Resolution 22/1989) |
| PIS | 1.65% (non-cumulative regime) |
| COFINS | 7.6% (non-cumulative regime) |
| Simples Nacional issuer | no tax on the item (CSOSN 102): Simples is paid in one monthly amount |

Taxes are "inside" the price, as ICMS is on a real NF-e, so the invoice value is products minus
discount. IPI, ICMS-ST, DIFAL and the 2026 tax reform (CBS/IBS) are out of scope.

## Consequences

- Same input, same cents, on any machine. Item lines always add up to the totals.
- `BigDecimal` would also be exact, but mixes scales easily, and the rest of the portfolio
  (Vintém, Balaio) already stores money as `long` minor units.
- Changing a rate is a code change in `TaxRates`. A real module would load rates per state, NCM
  and date from a table.
