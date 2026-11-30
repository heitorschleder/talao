package dev.talao.invoice;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import dev.talao.error.TalaoException;
import dev.talao.fiscal.AccessKey;
import dev.talao.fiscal.ItemInput;
import dev.talao.fiscal.ItemTaxes;
import dev.talao.fiscal.TaxCalculationException;
import dev.talao.fiscal.TaxCalculator;
import dev.talao.issuer.Issuer;
import dev.talao.issuer.IssuerRepository;
import dev.talao.issuer.SeriesCounter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Issues invoices. Shape and tax errors are answered before anything is numbered. Numbering, the
 * authority's decision and the insert share one transaction, so a failed insert gives its number back.
 */
@Service
public class InvoiceService {

    public record IssueResult(InvoiceView invoice, boolean created) {
    }

    static final int MAX_KEY_LENGTH = 64;
    private static final Pattern MASK = Pattern.compile("[.\\-/\\s]");
    private static final ObjectMapper CANONICAL = JsonMapper.builder()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private final IssuerRepository issuers;
    private final SeriesCounter counter;
    private final SandboxAuthority authority;
    private final InvoiceRepository invoices;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    InvoiceService(IssuerRepository issuers, SeriesCounter counter, SandboxAuthority authority, InvoiceRepository invoices,
            TransactionTemplate tx, Clock clock) {
        this.issuers = issuers;
        this.counter = counter;
        this.authority = authority;
        this.invoices = invoices;
        this.tx = tx;
        this.clock = clock;
    }

    public IssueResult issue(String idempotencyKey, IssueInvoiceRequest request) {
        if (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_KEY_LENGTH) {
            throw TalaoException.invalidIdempotencyKey(MAX_KEY_LENGTH);
        }
        String fingerprint = fingerprint(request);
        Optional<IssueResult> replay = replay(request.issuerId(), idempotencyKey, fingerprint);
        if (replay.isPresent()) {
            return replay.get();
        }
        Issuer issuer = issuers.find(request.issuerId()).orElseThrow(() -> TalaoException.issuerNotFound(request.issuerId()));
        String recipientTaxId = MASK.matcher(request.recipient().taxId()).replaceAll("").toUpperCase(Locale.ROOT);
        if (recipientTaxId.isEmpty() || recipientTaxId.length() > 14) {
            throw TalaoException.validation("recipient.taxId must have at most 14 characters without the mask");
        }
        List<ItemTaxes> taxes = taxes(issuer, request);
        UUID id = UUID.randomUUID();
        try {
            tx.executeWithoutResult(status -> {
                Instant issuedAt = clock.instant().truncatedTo(ChronoUnit.MILLIS);
                long number = counter.next(issuer.id(), request.series());
                String accessKey = AccessKey.build(issuer.uf(), YearMonth.from(issuedAt.atZone(InvoiceXml.ZONE)),
                        issuer.cnpj().value(), request.series(), number, randomCode(number));
                List<InvoiceDraft.Line> lines = new ArrayList<>();
                for (int i = 0; i < taxes.size(); i++) {
                    lines.add(new InvoiceDraft.Line(i + 1, request.items().get(i), taxes.get(i)));
                }
                InvoiceDraft draft = new InvoiceDraft(issuer, accessKey, request.series(), number, issuedAt, recipientTaxId,
                        request.recipient().name().strip(), request.recipient().uf(), lines, TaxCalculator.totals(taxes));
                invoices.insert(id, idempotencyKey, fingerprint, draft, InvoiceXml.render(draft), authority.decide(issuer, request));
            });
        } catch (DuplicateKeyException e) {
            // A concurrent request with the same key won; our transaction (and its number) rolled back.
            return replay(request.issuerId(), idempotencyKey, fingerprint).orElseThrow(() -> e);
        }
        return new IssueResult(get(id), true);
    }

    public InvoiceView get(UUID id) {
        return invoices.find(id).orElseThrow(() -> TalaoException.invoiceNotFound(id));
    }

    public String xml(UUID id) {
        return invoices.findXml(id).orElseThrow(() -> TalaoException.invoiceNotFound(id));
    }

    public InvoicePage list(UUID issuerId, InvoiceStatus status, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw TalaoException.validation("page must be 0 or more and size 1 to 100");
        }
        return new InvoicePage(invoices.list(issuerId, status, page, size), page, size, invoices.count(issuerId, status));
    }

    private Optional<IssueResult> replay(UUID issuerId, String key, String fingerprint) {
        return invoices.findByKey(issuerId, key).map(earlier -> {
            if (!earlier.fingerprint().equals(fingerprint)) {
                throw TalaoException.idempotencyConflict(key);
            }
            return new IssueResult(get(earlier.id()), false);
        });
    }

    private static List<ItemTaxes> taxes(Issuer issuer, IssueInvoiceRequest request) {
        List<ItemTaxes> taxes = new ArrayList<>();
        for (int i = 0; i < request.items().size(); i++) {
            IssueInvoiceRequest.Item item = request.items().get(i);
            try {
                taxes.add(TaxCalculator.item(issuer.regime(), issuer.uf(), request.recipient().uf(),
                        new ItemInput(item.quantity(), item.unitPriceCents(), item.discountCents())));
            } catch (TaxCalculationException e) {
                throw TalaoException.validation("items[" + i + "]: " + e.getMessage());
            }
        }
        try {
            TaxCalculator.totals(taxes);
        } catch (TaxCalculationException e) {
            throw TalaoException.validation(e.getMessage());
        }
        return taxes;
    }

    /** The access key's 8-digit random code; it must not repeat the invoice number. */
    private String randomCode(long number) {
        String numberDigits = "%08d".formatted(number % 100_000_000);
        String code;
        do {
            code = "%08d".formatted(random.nextInt(100_000_000));
        } while (code.equals(numberDigits));
        return code;
    }

    private static String fingerprint(IssueInvoiceRequest request) {
        try {
            byte[] canonical = CANONICAL.writeValueAsString(request).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("could not fingerprint the request", e);
        }
    }
}
