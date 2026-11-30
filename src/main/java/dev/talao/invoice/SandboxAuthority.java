package dev.talao.invoice;

import dev.talao.fiscal.TaxId;
import dev.talao.fiscal.Uf;
import dev.talao.invoice.IssueInvoiceRequest.Item;
import dev.talao.issuer.Issuer;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Stands in for the state tax authority. It checks the fiscal rules a real authority would reject on
 * and answers with a protocol number or a rejection code. Codes are this sandbox's own (ADR 0001).
 */
@Component
public class SandboxAuthority {

    public sealed interface Decision {
        record Authorized(String protocol) implements Decision {
        }

        record Rejected(int code, String reason) implements Decision {
        }
    }

    private static final Pattern NCM = Pattern.compile("\\d{8}");
    private static final Pattern CFOP = Pattern.compile("[567]\\d{3}");

    private final LongSupplier protocolSequence;
    private final Clock clock;

    SandboxAuthority(@Qualifier("protocolSequence") LongSupplier protocolSequence, Clock clock) {
        this.protocolSequence = protocolSequence;
        this.clock = clock;
    }

    public Decision decide(Issuer issuer, IssueInvoiceRequest request) {
        return rejection(issuer, request).<Decision>map(r -> r).orElseGet(() -> new Decision.Authorized(protocol(issuer.uf())));
    }

    /** Protocol: 1, the issuer's UF code, two-digit year, then a 10-digit sequence (15 digits). */
    String protocol(Uf issuerUf) {
        int year = LocalDate.now(clock.withZone(InvoiceXml.ZONE)).getYear() % 100;
        return "1%02d%02d%010d".formatted(issuerUf.ibgeCode(), year, protocolSequence.getAsLong());
    }

    private static Optional<Decision.Rejected> rejection(Issuer issuer, IssueInvoiceRequest request) {
        Optional<TaxId> recipient = TaxId.parse(request.recipient().taxId());
        if (recipient.isEmpty()) {
            return reject(201, "recipient tax ID " + request.recipient().taxId() + " has invalid check digits or length");
        }
        List<Item> items = request.items();
        for (int i = 0; i < items.size(); i++) {
            if (!NCM.matcher(items.get(i).ncm()).matches()) {
                return reject(202, "item " + (i + 1) + ": NCM " + items.get(i).ncm() + " must be 8 digits");
            }
        }
        for (int i = 0; i < items.size(); i++) {
            if (!CFOP.matcher(items.get(i).cfop()).matches()) {
                return reject(203, "item " + (i + 1) + ": CFOP " + items.get(i).cfop()
                        + " must be 4 digits starting with 5, 6 or 7 (outgoing operations)");
            }
        }
        boolean sameState = request.recipient().uf() == issuer.uf();
        for (int i = 0; i < items.size(); i++) {
            char group = items.get(i).cfop().charAt(0);
            if (group == '5' && !sameState) {
                return reject(204, "item " + (i + 1) + ": CFOP " + items.get(i).cfop()
                        + " is for sales inside " + issuer.uf() + ", recipient is in " + request.recipient().uf());
            }
            if (group == '6' && sameState) {
                return reject(205, "item " + (i + 1) + ": CFOP " + items.get(i).cfop()
                        + " is for sales to another state, recipient is in " + issuer.uf());
            }
            if (group == '7') {
                return reject(206, "item " + (i + 1) + ": CFOP " + items.get(i).cfop() + " is an export, not supported in the sandbox");
            }
        }
        if (recipient.get().equals(issuer.cnpj())) {
            return reject(207, "recipient is the issuer itself");
        }
        return Optional.empty();
    }

    private static Optional<Decision.Rejected> reject(int code, String reason) {
        return Optional.of(new Decision.Rejected(code, reason));
    }
}
