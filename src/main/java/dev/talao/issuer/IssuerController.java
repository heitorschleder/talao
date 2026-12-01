package dev.talao.issuer;

import dev.talao.error.TalaoException;
import dev.talao.fiscal.TaxId;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/issuers")
class IssuerController {

    private final IssuerRepository issuers;

    IssuerController(IssuerRepository issuers) {
        this.issuers = issuers;
    }

    @PostMapping
    ResponseEntity<IssuerView> create(@Valid @RequestBody CreateIssuerRequest request) {
        TaxId cnpj = parseCnpj(request.cnpj());
        if (!cnpj.isNumeric()) {
            throw TalaoException.validation(
                    "cnpj must be numeric: the 44-digit NF-e access key cannot carry an alphanumeric CNPJ yet");
        }
        Issuer issuer = issuers.insert(cnpj, request.legalName().strip(), request.stateRegistration(), request.uf(), request.regime());
        return ResponseEntity.created(URI.create("/issuers/" + issuer.id())).body(IssuerView.of(issuer));
    }

    /** Lets a client that lost the id of an issuer it registered (a 409 on create) find it again. */
    @GetMapping(params = "cnpj")
    IssuerView findByCnpj(@RequestParam String cnpj) {
        TaxId taxId = parseCnpj(cnpj);
        return issuers.findByCnpj(taxId).map(IssuerView::of)
                .orElseThrow(() -> TalaoException.issuerNotFound(taxId.formatted()));
    }

    @GetMapping("/{id}")
    IssuerView get(@PathVariable UUID id) {
        return issuers.find(id).map(IssuerView::of).orElseThrow(() -> TalaoException.issuerNotFound(id));
    }

    private static TaxId parseCnpj(String value) {
        return TaxId.parse(value)
                .filter(id -> id.kind() == TaxId.Kind.CNPJ)
                .orElseThrow(() -> TalaoException.validation("cnpj is not a valid CNPJ"));
    }
}
