package dev.talao.invoice;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/invoices")
class InvoiceController {

    private final InvoiceService service;
    private final CancellationService cancellations;

    InvoiceController(InvoiceService service, CancellationService cancellations) {
        this.service = service;
        this.cancellations = cancellations;
    }

    /** 201 for a new invoice, authorized or rejected; 200 when the Idempotency-Key replays an earlier one. */
    @PostMapping
    ResponseEntity<InvoiceView> issue(@RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody IssueInvoiceRequest request) {
        InvoiceService.IssueResult result = service.issue(idempotencyKey, request);
        URI location = URI.create("/invoices/" + result.invoice().id());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).location(location).body(result.invoice());
    }

    @GetMapping("/{id}")
    InvoiceView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping(value = "/{id}/xml", produces = MediaType.APPLICATION_XML_VALUE)
    ResponseEntity<String> xml(@PathVariable UUID id) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(service.xml(id));
    }

    @PostMapping("/{id}/cancellation")
    InvoiceView cancel(@PathVariable UUID id, @Valid @RequestBody CancelInvoiceRequest request) {
        return cancellations.cancel(id, request.reason());
    }

    @GetMapping
    InvoicePage list(@RequestParam UUID issuerId, @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.list(issuerId, status, page, size);
    }
}
