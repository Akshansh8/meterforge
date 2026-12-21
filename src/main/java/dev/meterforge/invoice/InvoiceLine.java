package dev.meterforge.invoice;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "invoice_lines")
public class InvoiceLine {

    public enum Kind { USAGE, ADJUSTMENT }

    @Id
    private UUID id;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "meter_id", nullable = false, updatable = false)
    private UUID meterId;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Kind kind;

    @Column(name = "usage_period_start", nullable = false, updatable = false)
    private LocalDate usagePeriodStart;

    @Column(nullable = false, updatable = false)
    private long quantity;

    @Column(name = "amount_minor", nullable = false, updatable = false)
    private long amountMinor;

    protected InvoiceLine() {
    }

    public InvoiceLine(UUID invoiceId, UUID meterId, Kind kind, LocalDate usagePeriodStart, long quantity,
                       long amountMinor) {
        this.id = UUID.randomUUID();
        this.invoiceId = invoiceId;
        this.meterId = meterId;
        this.kind = kind;
        this.usagePeriodStart = usagePeriodStart;
        this.quantity = quantity;
        this.amountMinor = amountMinor;
    }

    public UUID getId() {
        return id;
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public UUID getMeterId() {
        return meterId;
    }

    public Kind getKind() {
        return kind;
    }

    public LocalDate getUsagePeriodStart() {
        return usagePeriodStart;
    }

    public long getQuantity() {
        return quantity;
    }

    public long getAmountMinor() {
        return amountMinor;
    }
}
