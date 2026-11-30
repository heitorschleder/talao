package dev.talao.invoice;

import dev.talao.fiscal.InvoiceTotals;
import dev.talao.fiscal.TaxId;
import dev.talao.fiscal.Uf;
import dev.talao.invoice.InvoiceView.Cancellation;
import dev.talao.invoice.InvoiceView.IssuerRef;
import dev.talao.invoice.InvoiceView.ItemView;
import dev.talao.invoice.InvoiceView.RecipientView;
import dev.talao.invoice.InvoiceView.Rejection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class InvoiceRepository {

    /** The idempotency record of an earlier request. */
    record KeyedInvoice(UUID id, String fingerprint) {
    }

    private static final String SELECT_VIEW = """
            SELECT i.*, s.cnpj AS issuer_cnpj, s.legal_name AS issuer_legal_name
            FROM invoices i JOIN issuers s ON s.id = i.issuer_id
            """;

    private final JdbcClient jdbc;

    InvoiceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<KeyedInvoice> findByKey(UUID issuerId, String idempotencyKey) {
        return jdbc.sql("SELECT id, request_fingerprint FROM invoices WHERE issuer_id = :issuer AND idempotency_key = :key")
                .param("issuer", issuerId)
                .param("key", idempotencyKey)
                .query((rs, row) -> new KeyedInvoice(rs.getObject("id", UUID.class), rs.getString("request_fingerprint")))
                .optional();
    }

    void insert(UUID id, String idempotencyKey, String fingerprint, InvoiceDraft draft, String xml,
            SandboxAuthority.Decision decision) {
        String protocol = decision instanceof SandboxAuthority.Decision.Authorized a ? a.protocol() : null;
        SandboxAuthority.Decision.Rejected rejected = decision instanceof SandboxAuthority.Decision.Rejected r ? r : null;
        InvoiceTotals totals = draft.totals();
        jdbc.sql("""
                INSERT INTO invoices (id, issuer_id, idempotency_key, request_fingerprint, status, series, number, access_key,
                    recipient_tax_id, recipient_name, recipient_uf, products_cents, discount_cents, icms_cents, pis_cents,
                    cofins_cents, invoice_cents, xml, xml_sha256, protocol, rejection_code, rejection_reason, issued_at, authorized_at)
                VALUES (:id, :issuer, :key, :fingerprint, :status, :series, :number, :accessKey,
                    :recipientTaxId, :recipientName, :recipientUf, :products, :discount, :icms, :pis,
                    :cofins, :invoice, :xml, :sha, :protocol, :rejectionCode, :rejectionReason, :issuedAt, :authorizedAt)
                """)
                .param("id", id)
                .param("issuer", draft.issuer().id())
                .param("key", idempotencyKey)
                .param("fingerprint", fingerprint)
                .param("status", (protocol != null ? InvoiceStatus.AUTHORIZED : InvoiceStatus.REJECTED).name())
                .param("series", draft.series())
                .param("number", draft.number())
                .param("accessKey", draft.accessKey())
                .param("recipientTaxId", draft.recipientTaxId())
                .param("recipientName", draft.recipientName())
                .param("recipientUf", draft.recipientUf().name())
                .param("products", totals.productsCents())
                .param("discount", totals.discountCents())
                .param("icms", totals.icmsCents())
                .param("pis", totals.pisCents())
                .param("cofins", totals.cofinsCents())
                .param("invoice", totals.invoiceCents())
                .param("xml", xml)
                .param("sha", InvoiceXml.sha256(xml))
                .param("protocol", protocol)
                .param("rejectionCode", rejected != null ? rejected.code() : null)
                .param("rejectionReason", rejected != null ? rejected.reason() : null)
                .param("issuedAt", Timestamp.from(draft.issuedAt()))
                .param("authorizedAt", protocol != null ? Timestamp.from(draft.issuedAt()) : null)
                .update();
        for (InvoiceDraft.Line line : draft.lines()) {
            jdbc.sql("""
                    INSERT INTO invoice_items (invoice_id, line, sku, description, ncm, cfop, quantity, unit_price_cents,
                        discount_cents, net_cents, icms_rate_bp, icms_cents, pis_cents, cofins_cents)
                    VALUES (:id, :line, :sku, :description, :ncm, :cfop, :quantity, :unitPrice,
                        :discount, :net, :icmsRate, :icms, :pis, :cofins)
                    """)
                    .param("id", id)
                    .param("line", line.number())
                    .param("sku", line.item().sku())
                    .param("description", line.item().description())
                    .param("ncm", line.item().ncm())
                    .param("cfop", line.item().cfop())
                    .param("quantity", line.item().quantity())
                    .param("unitPrice", line.item().unitPriceCents())
                    .param("discount", line.item().discountCents())
                    .param("net", line.taxes().netCents())
                    .param("icmsRate", line.taxes().icmsRateBp())
                    .param("icms", line.taxes().icmsCents())
                    .param("pis", line.taxes().pisCents())
                    .param("cofins", line.taxes().cofinsCents())
                    .update();
        }
    }

    /** The facts cancellation needs, with the invoice row locked until the transaction ends. */
    record CancellationTarget(InvoiceStatus status, Instant authorizedAt, Uf issuerUf) {
    }

    Optional<CancellationTarget> lockForCancellation(UUID id) {
        return jdbc.sql("""
                SELECT i.status, i.authorized_at, s.uf FROM invoices i JOIN issuers s ON s.id = i.issuer_id
                WHERE i.id = :id FOR UPDATE OF i
                """)
                .param("id", id)
                .query((rs, row) -> new CancellationTarget(InvoiceStatus.valueOf(rs.getString("status")),
                        instant(rs, "authorized_at"), Uf.valueOf(rs.getString("uf"))))
                .optional();
    }

    void markCancelled(UUID id, Instant at, String reason, String protocol) {
        jdbc.sql("""
                UPDATE invoices SET status = 'CANCELLED', cancelled_at = :at, cancellation_reason = :reason,
                    cancellation_protocol = :protocol
                WHERE id = :id AND status = 'AUTHORIZED'
                """)
                .param("id", id)
                .param("at", Timestamp.from(at))
                .param("reason", reason)
                .param("protocol", protocol)
                .update();
    }

    Optional<InvoiceView> find(UUID id) {
        return jdbc.sql(SELECT_VIEW + " WHERE i.id = :id")
                .param("id", id)
                .query(InvoiceRepository::mapHeader)
                .optional()
                .map(header -> withItems(List.of(header)).getFirst());
    }

    Optional<String> findXml(UUID id) {
        return jdbc.sql("SELECT xml FROM invoices WHERE id = :id").param("id", id).query(String.class).optional();
    }

    long count(UUID issuerId, InvoiceStatus status) {
        return jdbc.sql("SELECT count(*) FROM invoices WHERE issuer_id = :issuer AND (CAST(:status AS varchar) IS NULL OR status = :status)")
                .param("issuer", issuerId)
                .param("status", status != null ? status.name() : null)
                .query(Long.class)
                .single();
    }

    List<InvoiceView> list(UUID issuerId, InvoiceStatus status, int page, int size) {
        List<InvoiceView> headers = jdbc.sql(SELECT_VIEW + """
                 WHERE i.issuer_id = :issuer AND (CAST(:status AS varchar) IS NULL OR i.status = :status)
                 ORDER BY i.issued_at DESC, i.series DESC, i.number DESC
                 LIMIT :size OFFSET :offset
                """)
                .param("issuer", issuerId)
                .param("status", status != null ? status.name() : null)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(InvoiceRepository::mapHeader)
                .list();
        return withItems(headers);
    }

    /** Loads the item lines of every invoice in one query. */
    private List<InvoiceView> withItems(List<InvoiceView> headers) {
        if (headers.isEmpty()) {
            return headers;
        }
        List<UUID> ids = headers.stream().map(InvoiceView::id).toList();
        Map<UUID, List<ItemView>> items = jdbc.sql("SELECT * FROM invoice_items WHERE invoice_id IN (:ids) ORDER BY invoice_id, line")
                .param("ids", ids)
                .query((rs, row) -> Map.entry(rs.getObject("invoice_id", UUID.class), mapItem(rs)))
                .list()
                .stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
        List<InvoiceView> views = new ArrayList<>(headers.size());
        for (InvoiceView h : headers) {
            views.add(new InvoiceView(h.id(), h.status(), h.series(), h.number(), h.accessKey(), h.issuer(), h.recipient(),
                    items.getOrDefault(h.id(), List.of()), h.totals(), h.protocol(), h.rejection(), h.issuedAt(),
                    h.authorizedAt(), h.cancellation()));
        }
        return views;
    }

    private static InvoiceView mapHeader(ResultSet rs, int row) throws SQLException {
        String recipientTaxId = rs.getString("recipient_tax_id");
        int rejectionCode = rs.getInt("rejection_code");
        Rejection rejection = rs.wasNull() ? null : new Rejection(rejectionCode, rs.getString("rejection_reason"));
        Instant cancelledAt = instant(rs, "cancelled_at");
        Cancellation cancellation = cancelledAt == null ? null
                : new Cancellation(cancelledAt, rs.getString("cancellation_reason"), rs.getString("cancellation_protocol"));
        return new InvoiceView(
                rs.getObject("id", UUID.class),
                InvoiceStatus.valueOf(rs.getString("status")),
                rs.getInt("series"),
                rs.getLong("number"),
                rs.getString("access_key"),
                new IssuerRef(rs.getObject("issuer_id", UUID.class),
                        TaxId.parse(rs.getString("issuer_cnpj")).map(TaxId::formatted).orElseThrow(),
                        rs.getString("issuer_legal_name")),
                new RecipientView(TaxId.parse(recipientTaxId).map(TaxId::formatted).orElse(recipientTaxId),
                        rs.getString("recipient_name"), Uf.valueOf(rs.getString("recipient_uf"))),
                List.of(),
                new InvoiceTotals(rs.getLong("products_cents"), rs.getLong("discount_cents"), rs.getLong("icms_cents"),
                        rs.getLong("pis_cents"), rs.getLong("cofins_cents"), rs.getLong("invoice_cents")),
                rs.getString("protocol"),
                rejection,
                instant(rs, "issued_at"),
                instant(rs, "authorized_at"),
                cancellation);
    }

    private static ItemView mapItem(ResultSet rs) throws SQLException {
        return new ItemView(rs.getInt("line"), rs.getString("sku"), rs.getString("description"), rs.getString("ncm"),
                rs.getString("cfop"), rs.getLong("quantity"), rs.getLong("unit_price_cents"), rs.getLong("discount_cents"),
                rs.getLong("net_cents"), rs.getInt("icms_rate_bp"), rs.getLong("icms_cents"), rs.getLong("pis_cents"),
                rs.getLong("cofins_cents"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
