package dev.talao.invoice;

import dev.talao.fiscal.TaxRegime;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/**
 * Renders an NF-e-like document. Element names follow the NF-e layout so the structure is familiar,
 * but the namespace is this sandbox's own and the document is not signed (ADR 0004).
 */
public final class InvoiceXml {

    public static final String NAMESPACE = "urn:talao:nfe-sandbox:1";
    /** Invoice dates are shown in Brasília time, as on a real NF-e. */
    public static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private static final String HOMOLOGATION_ENVIRONMENT = "2";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private InvoiceXml() {
    }

    public static String render(InvoiceDraft d) {
        StringWriter out = new StringWriter();
        try {
            XMLStreamWriter xml = XMLOutputFactory.newFactory().createXMLStreamWriter(out);
            xml.writeStartDocument("UTF-8", "1.0");
            xml.setDefaultNamespace(NAMESPACE);
            xml.writeStartElement(NAMESPACE, "NFe");
            xml.writeDefaultNamespace(NAMESPACE);
            xml.writeStartElement(NAMESPACE, "infNFe");
            xml.writeAttribute("Id", "NFe" + d.accessKey());
            xml.writeAttribute("versao", "sandbox-1");

            xml.writeStartElement(NAMESPACE, "ide");
            leaf(xml, "cUF", String.valueOf(d.issuer().uf().ibgeCode()));
            leaf(xml, "cNF", d.randomCode());
            leaf(xml, "mod", "55");
            leaf(xml, "serie", String.valueOf(d.series()));
            leaf(xml, "nNF", String.valueOf(d.number()));
            leaf(xml, "dhEmi", OffsetDateTime.ofInstant(d.issuedAt(), ZONE).format(DATE_TIME));
            leaf(xml, "tpAmb", HOMOLOGATION_ENVIRONMENT);
            xml.writeEndElement();

            xml.writeStartElement(NAMESPACE, "emit");
            leaf(xml, "CNPJ", d.issuer().cnpj().value());
            leaf(xml, "xNome", d.issuer().legalName());
            leaf(xml, "IE", d.issuer().stateRegistration());
            leaf(xml, "UF", d.issuer().uf().name());
            // CRT: 1 = Simples Nacional, 3 = regular regime.
            leaf(xml, "CRT", d.issuer().regime() == TaxRegime.SIMPLES_NACIONAL ? "1" : "3");
            xml.writeEndElement();

            xml.writeStartElement(NAMESPACE, "dest");
            leaf(xml, d.recipientTaxId().length() == 11 ? "CPF" : "CNPJ", d.recipientTaxId());
            leaf(xml, "xNome", d.recipientName());
            leaf(xml, "UF", d.recipientUf().name());
            xml.writeEndElement();

            for (InvoiceDraft.Line line : d.lines()) {
                xml.writeStartElement(NAMESPACE, "det");
                xml.writeAttribute("nItem", String.valueOf(line.number()));
                xml.writeStartElement(NAMESPACE, "prod");
                leaf(xml, "cProd", line.item().sku());
                leaf(xml, "xProd", line.item().description());
                leaf(xml, "NCM", line.item().ncm());
                leaf(xml, "CFOP", line.item().cfop());
                leaf(xml, "qCom", String.valueOf(line.item().quantity()));
                leaf(xml, "vUnCom", decimal(line.item().unitPriceCents()));
                leaf(xml, "vProd", decimal(line.taxes().grossCents()));
                leaf(xml, "vDesc", decimal(line.item().discountCents()));
                xml.writeEndElement();
                xml.writeStartElement(NAMESPACE, "imposto");
                xml.writeStartElement(NAMESPACE, "ICMS");
                leaf(xml, "pICMS", decimal(line.taxes().icmsRateBp()));
                leaf(xml, "vICMS", decimal(line.taxes().icmsCents()));
                xml.writeEndElement();
                xml.writeStartElement(NAMESPACE, "PIS");
                leaf(xml, "vPIS", decimal(line.taxes().pisCents()));
                xml.writeEndElement();
                xml.writeStartElement(NAMESPACE, "COFINS");
                leaf(xml, "vCOFINS", decimal(line.taxes().cofinsCents()));
                xml.writeEndElement();
                xml.writeEndElement();
                xml.writeEndElement();
            }

            xml.writeStartElement(NAMESPACE, "total");
            xml.writeStartElement(NAMESPACE, "ICMSTot");
            leaf(xml, "vProd", decimal(d.totals().productsCents()));
            leaf(xml, "vDesc", decimal(d.totals().discountCents()));
            leaf(xml, "vICMS", decimal(d.totals().icmsCents()));
            leaf(xml, "vPIS", decimal(d.totals().pisCents()));
            leaf(xml, "vCOFINS", decimal(d.totals().cofinsCents()));
            leaf(xml, "vNF", decimal(d.totals().invoiceCents()));
            xml.writeEndElement();
            xml.writeEndElement();

            xml.writeEndElement();
            xml.writeEndElement();
            xml.writeEndDocument();
            xml.close();
        } catch (XMLStreamException e) {
            throw new IllegalStateException("could not render invoice XML", e);
        }
        return out.toString();
    }

    public static String sha256(String xml) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    /** Hundredths as a decimal string: 5970 → 59.70, 1800 basis points → 18.00. Values are never negative. */
    static String decimal(long hundredths) {
        return "%d.%02d".formatted(hundredths / 100, hundredths % 100);
    }

    private static void leaf(XMLStreamWriter xml, String name, String value) throws XMLStreamException {
        xml.writeStartElement(NAMESPACE, name);
        xml.writeCharacters(value);
        xml.writeEndElement();
    }
}
