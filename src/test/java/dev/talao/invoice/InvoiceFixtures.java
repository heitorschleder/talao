package dev.talao.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import dev.talao.TestData;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

/** Builds request bodies and issues invoices over HTTP. */
final class InvoiceFixtures {

    private final TestRestTemplate http;

    InvoiceFixtures(TestRestTemplate http) {
        this.http = http;
    }

    String newIssuer(String uf) {
        JsonNode issuer = http.postForObject("/issuers", Map.of("cnpj", TestData.cnpj(), "legalName", "Distribuidora Teste Ltda",
                "stateRegistration", "110042490114", "uf", uf, "regime", "LUCRO_REAL"), JsonNode.class);
        return issuer.get("id").asText();
    }

    static Map<String, Object> item(String cfop, long quantity, long unitPriceCents, long discountCents) {
        Map<String, Object> item = new HashMap<>();
        item.put("sku", "PAR-001");
        item.put("description", "Parafuso sextavado M8");
        item.put("ncm", "73181500");
        item.put("cfop", cfop);
        item.put("quantity", quantity);
        item.put("unitPriceCents", unitPriceCents);
        item.put("discountCents", discountCents);
        return item;
    }

    static Map<String, Object> body(String issuerId, String recipientUf, List<Map<String, Object>> items) {
        Map<String, Object> body = new HashMap<>();
        body.put("issuerId", issuerId);
        body.put("series", 1);
        body.put("recipient", Map.of("taxId", "529.982.247-25", "name", "Maria Souza", "uf", recipientUf));
        body.put("items", items);
        return body;
    }

    /** A same-state sale from an SP issuer: 3 × R$ 19,90 and 1 × R$ 100,00 with R$ 20,00 off. */
    static Map<String, Object> sale(String issuerId) {
        return body(issuerId, "SP", List.of(item("5102", 3, 1990, 0), item("5102", 1, 10000, 2000)));
    }

    ResponseEntity<JsonNode> issue(String idempotencyKey, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return http.postForEntity("/invoices", new HttpEntity<>(body, headers), JsonNode.class);
    }

    ResponseEntity<JsonNode> issue(Object body) {
        return issue(UUID.randomUUID().toString(), body);
    }
}
