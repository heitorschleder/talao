package dev.talao.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import dev.talao.fiscal.TaxId;
import dev.talao.fiscal.TaxRegime;
import dev.talao.fiscal.Uf;
import dev.talao.invoice.IssueInvoiceRequest.Item;
import dev.talao.invoice.IssueInvoiceRequest.Recipient;
import dev.talao.invoice.SandboxAuthority.Decision;
import dev.talao.issuer.Issuer;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class SandboxAuthorityTest {

    private static final Issuer ISSUER = new Issuer(UUID.randomUUID(), TaxId.parse("11222333000181").orElseThrow(),
            "Oficina Exemplo Ltda", "110042490114", Uf.SP, TaxRegime.LUCRO_REAL);

    private final AtomicLong sequence = new AtomicLong(41);
    private final SandboxAuthority authority = new SandboxAuthority(sequence::incrementAndGet,
            Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC));

    private static IssueInvoiceRequest request(String recipientTaxId, Uf recipientUf, String ncm, String cfop) {
        return new IssueInvoiceRequest(ISSUER.id(), 1, new Recipient(recipientTaxId, "Cliente Teste", recipientUf),
                List.of(new Item("PAR-001", "Parafuso sextavado", "73181500", "5102", 1, 100, 0),
                        new Item("POR-002", "Porca", ncm, cfop, 1, 100, 0)));
    }

    private Decision decide(String recipientTaxId, Uf recipientUf, String ncm, String cfop) {
        return authority.decide(ISSUER, request(recipientTaxId, recipientUf, ncm, cfop));
    }

    @Test
    void authorizesAValidSameStateSale() {
        Decision decision = decide("529.982.247-25", Uf.SP, "73181600", "5102");

        assertThat(decision).isEqualTo(new Decision.Authorized("135260000000042"));
    }

    @Test
    void rejectsAnInvalidRecipientTaxId() {
        assertThat(decide("529.982.247-24", Uf.SP, "73181600", "5102")).isInstanceOfSatisfying(Decision.Rejected.class,
                rejected -> assertThat(rejected.code()).isEqualTo(201));
    }

    @Test
    void rejectsAnNcmThatIsNotEightDigits() {
        Decision decision = decide("52998224725", Uf.SP, "7318160", "5102");

        assertThat(decision).isInstanceOfSatisfying(Decision.Rejected.class, rejected -> {
            assertThat(rejected.code()).isEqualTo(202);
            assertThat(rejected.reason()).contains("item 2");
        });
        assertThat(decide("52998224725", Uf.SP, "7318160A", "5102")).extracting("code").isEqualTo(202);
    }

    @Test
    void rejectsACfopOutsideTheOutgoingGroups() {
        assertThat(decide("52998224725", Uf.SP, "73181600", "1102")).extracting("code").isEqualTo(203);
        assertThat(decide("52998224725", Uf.SP, "73181600", "510")).extracting("code").isEqualTo(203);
    }

    @Test
    void rejectsAnIntrastateCfopToAnotherState() {
        assertThat(decide("52998224725", Uf.RJ, "73181600", "5102")).extracting("code").isEqualTo(204);
    }

    @Test
    void rejectsAnInterstateCfopInsideTheState() {
        assertThat(decide("52998224725", Uf.SP, "73181600", "6102")).extracting("code").isEqualTo(205);
    }

    @Test
    void acceptsAnInterstateCfopToAnotherState() {
        Decision decision = authority.decide(ISSUER, new IssueInvoiceRequest(ISSUER.id(), 1,
                new Recipient("52998224725", "Cliente", Uf.RJ),
                List.of(new Item("PAR-001", "Parafuso", "73181500", "6102", 1, 100, 0))));

        assertThat(decision).isInstanceOf(Decision.Authorized.class);
    }

    @Test
    void rejectsExports() {
        assertThat(decide("52998224725", Uf.SP, "73181600", "7102")).extracting("code").isEqualTo(206);
    }

    @Test
    void rejectsAnInvoiceToTheIssuerItself() {
        assertThat(decide("11.222.333/0001-81", Uf.SP, "73181600", "5102")).extracting("code").isEqualTo(207);
    }

    @Test
    void theFirstFailingRuleWins() {
        assertThat(decide("52998224724", Uf.RJ, "1", "6102")).extracting("code").isEqualTo(201);
    }
}
