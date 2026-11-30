package dev.talao.invoice;

import dev.talao.fiscal.InvoiceTotals;
import dev.talao.fiscal.Uf;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An issued invoice as the API shows it. */
public record InvoiceView(UUID id, InvoiceStatus status, int series, long number, String accessKey, IssuerRef issuer,
        RecipientView recipient, List<ItemView> items, InvoiceTotals totals, String protocol, Rejection rejection,
        Instant issuedAt, Instant authorizedAt, Cancellation cancellation) {

    public record IssuerRef(UUID id, String cnpj, String legalName) {
    }

    /** @param taxId formatted when valid, otherwise as stored (rejected invoices may carry an invalid one) */
    public record RecipientView(String taxId, String name, Uf uf) {
    }

    public record ItemView(int line, String sku, String description, String ncm, String cfop, long quantity,
            long unitPriceCents, long discountCents, long netCents, int icmsRateBp, long icmsCents, long pisCents,
            long cofinsCents) {
    }

    public record Rejection(int code, String reason) {
    }

    public record Cancellation(Instant at, String reason, String protocol) {
    }
}
