package dev.talao.invoice;

import dev.talao.fiscal.InvoiceTotals;
import dev.talao.fiscal.ItemTaxes;
import dev.talao.fiscal.Uf;
import dev.talao.issuer.Issuer;
import java.time.Instant;
import java.util.List;

/**
 * Everything an invoice document carries, after numbering and tax calculation.
 *
 * @param recipientTaxId normalized (no mask, upper case); may be invalid on an invoice the authority rejects
 */
public record InvoiceDraft(Issuer issuer, String accessKey, int series, long number, Instant issuedAt,
        String recipientTaxId, String recipientName, Uf recipientUf, List<Line> lines, InvoiceTotals totals) {

    public record Line(int number, IssueInvoiceRequest.Item item, ItemTaxes taxes) {
    }

    /** The 8-digit random code (cNF) inside the access key. */
    public String randomCode() {
        return accessKey.substring(35, 43);
    }
}
