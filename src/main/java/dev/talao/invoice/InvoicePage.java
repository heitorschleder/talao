package dev.talao.invoice;

import java.util.List;

public record InvoicePage(List<InvoiceView> items, int page, int size, long total) {
}
