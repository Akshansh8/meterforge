package dev.meterforge.invoice;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InvoiceLineRepository extends JpaRepository<InvoiceLine, UUID> {

    List<InvoiceLine> findByInvoiceIdOrderByUsagePeriodStartAscKindAsc(UUID invoiceId);

    /** What has already been billed, per meter, for one customer's usage month across all invoices. */
    @Query(nativeQuery = true, value = """
            select l.meter_id as meterId, cast(sum(l.quantity) as bigint) as quantity,
                   cast(sum(l.amount_minor) as bigint) as amountMinor
            from invoice_lines l
            join invoices i on i.id = l.invoice_id
            where i.customer_id = :customerId and l.usage_period_start = :usagePeriodStart
            group by l.meter_id
            """)
    List<BilledRow> billedForPeriod(@Param("customerId") UUID customerId,
                                    @Param("usagePeriodStart") LocalDate usagePeriodStart);

    interface BilledRow {
        UUID getMeterId();

        long getQuantity();

        long getAmountMinor();
    }
}
