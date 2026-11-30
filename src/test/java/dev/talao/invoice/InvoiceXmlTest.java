package dev.talao.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import dev.talao.fiscal.AccessKey;
import dev.talao.fiscal.ItemInput;
import dev.talao.fiscal.ItemTaxes;
import dev.talao.fiscal.TaxCalculator;
import dev.talao.fiscal.TaxId;
import dev.talao.fiscal.TaxRegime;
import dev.talao.fiscal.Uf;
import dev.talao.invoice.IssueInvoiceRequest.Item;
import dev.talao.issuer.Issuer;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

class InvoiceXmlTest {

    private static final String NS = "urn:talao:nfe-sandbox:1";
    private static final Issuer ISSUER = new Issuer(UUID.randomUUID(), TaxId.parse("11222333000181").orElseThrow(),
            "Ação & Cia <Ltda> \"x\"", "110042490114", Uf.SP, TaxRegime.LUCRO_REAL);

    private static InvoiceDraft draft(String description) {
        String key = AccessKey.build(Uf.SP, YearMonth.of(2026, 11), "11222333000181", 1, 7, "45678901");
        Item item = new Item("PAR-001", description, "73181500", "5102", 3, 1990, 0);
        ItemTaxes taxes = TaxCalculator.item(TaxRegime.LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(3, 1990, 0));
        return new InvoiceDraft(ISSUER, key, 1, 7, Instant.parse("2026-11-30T15:04:05Z"), "52998224725",
                "Maria & Filhos", Uf.SP, List.of(new InvoiceDraft.Line(1, item, taxes)), TaxCalculator.totals(List.of(taxes)));
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static String text(Document doc, String localName) {
        return doc.getElementsByTagNameNS(NS, localName).item(0).getTextContent();
    }

    @Test
    void rootIsNfeInTheSandboxNamespaceWithTheKeyAsId() throws Exception {
        InvoiceDraft draft = draft("Parafuso");
        Document doc = parse(InvoiceXml.render(draft));

        assertThat(doc.getDocumentElement().getLocalName()).isEqualTo("NFe");
        assertThat(doc.getDocumentElement().getNamespaceURI()).isEqualTo(NS);
        Element inf = (Element) doc.getElementsByTagNameNS(NS, "infNFe").item(0);
        assertThat(inf.getAttribute("Id")).isEqualTo("NFe" + draft.accessKey());
        assertThat(text(doc, "nNF")).isEqualTo("7");
        assertThat(text(doc, "cNF")).isEqualTo("45678901");
        assertThat(text(doc, "tpAmb")).isEqualTo("2");
        assertThat(text(doc, "dhEmi")).isEqualTo("2026-11-30T12:04:05-03:00");
        assertThat(text(doc, "CPF")).isEqualTo("52998224725");
    }

    @Test
    void specialCharactersRoundTrip() throws Exception {
        String description = "Ação & Cia <Ltda> \"x\" 'y'";
        Document doc = parse(InvoiceXml.render(draft(description)));

        assertThat(text(doc, "xProd")).isEqualTo(description);
        assertThat(doc.getElementsByTagNameNS(NS, "xNome").item(0).getTextContent()).isEqualTo(ISSUER.legalName());
        assertThat(doc.getElementsByTagNameNS(NS, "xNome").item(1).getTextContent()).isEqualTo("Maria & Filhos");
    }

    @Test
    void amountsAreDecimalStringsFromCents() throws Exception {
        Document doc = parse(InvoiceXml.render(draft("Parafuso")));

        assertThat(text(doc, "vUnCom")).isEqualTo("19.90");
        assertThat(text(doc, "vProd")).isEqualTo("59.70");
        assertThat(text(doc, "pICMS")).isEqualTo("18.00");
        assertThat(text(doc, "vICMS")).isEqualTo("10.75");
        assertThat(text(doc, "vPIS")).isEqualTo("0.99");
        assertThat(text(doc, "vNF")).isEqualTo("59.70");
    }

    @Test
    void digestIsStableAndHex() {
        String xml = InvoiceXml.render(draft("Parafuso"));

        assertThat(InvoiceXml.sha256(xml)).isEqualTo(InvoiceXml.sha256(InvoiceXml.render(draft("Parafuso"))));
        assertThat(InvoiceXml.sha256(xml)).matches("[0-9a-f]{64}");
        assertThat(InvoiceXml.sha256(xml)).isNotEqualTo(InvoiceXml.sha256(InvoiceXml.render(draft("Porca"))));
    }
}
