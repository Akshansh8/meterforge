package dev.meterforge.invoice;

import java.util.List;
import java.util.UUID;

import dev.meterforge.invoice.InvoiceDtos.GenerateInvoiceRequest;
import dev.meterforge.invoice.InvoiceDtos.InvoiceResponse;
import dev.meterforge.invoice.InvoiceDtos.RunInvoicesRequest;
import dev.meterforge.invoice.InvoiceDtos.RunResponse;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InvoiceController {

    private final InvoiceService invoices;
    private final InvoiceRunService runs;

    public InvoiceController(InvoiceService invoices, InvoiceRunService runs) {
        this.invoices = invoices;
        this.runs = runs;
    }

    /** 201 when this call created the invoice, 200 with the same invoice when it already existed. */
    @PostMapping("/invoices")
    public ResponseEntity<InvoiceResponse> generate(@Valid @RequestBody GenerateInvoiceRequest request) {
        var result = invoices.generate(request.customerId(), InvoiceService.parsePeriod(request.period()));
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.invoice());
    }

    /** The invoice job for every customer with a subscription in the month. Safe to call repeatedly. */
    @PostMapping("/invoice-runs")
    public RunResponse run(@Valid @RequestBody RunInvoicesRequest request) {
        return runs.run(InvoiceService.parsePeriod(request.period()));
    }

    @GetMapping("/invoices/{id}")
    public InvoiceResponse get(@PathVariable UUID id) {
        return invoices.get(id);
    }

    @GetMapping("/customers/{customerId}/invoices")
    public List<InvoiceResponse> forCustomer(@PathVariable UUID customerId) {
        return invoices.listForCustomer(customerId);
    }
}
