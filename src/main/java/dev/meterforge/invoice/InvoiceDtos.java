package dev.meterforge.invoice;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** The API contract for invoices. Money is whole minor units (paise, cents). */
public final class InvoiceDtos {

    private InvoiceDtos() {
    }

    /** period is a UTC calendar month, e.g. "2026-03". */
    public record GenerateInvoiceRequest(
            @NotNull UUID customerId,
            @NotNull @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])", message = "must look like 2026-03") String period) {
    }

    public record RunInvoicesRequest(
            @NotNull @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])", message = "must look like 2026-03") String period) {
    }

    public record LineResponse(UUID meterId, String meterCode, InvoiceLine.Kind kind, LocalDate usagePeriodStart,
                               long quantity, long amountMinor) {
    }

    /** periodEnd is exclusive (the first day of the next month). */
    public record InvoiceResponse(UUID id, UUID customerId, LocalDate periodStart, LocalDate periodEnd,
                                  String currency, long totalMinor, Instant generatedAt, List<LineResponse> lines) {
    }

    public enum RunStatus { CREATED, EXISTING, FAILED }

    public record RunItem(UUID customerId, RunStatus status, UUID invoiceId, String error) {
    }

    public record RunResponse(String period, int created, int existing, int failed, List<RunItem> items) {
    }
}
