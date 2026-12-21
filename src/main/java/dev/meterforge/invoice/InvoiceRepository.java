package dev.meterforge.invoice;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {

    Optional<Invoice> findByCustomerIdAndPeriodStart(UUID customerId, LocalDate periodStart);

    List<Invoice> findByCustomerIdOrderByPeriodStartDesc(UUID customerId);

    /** Earlier invoices of this customer: the months that may need a late-usage adjustment. */
    List<Invoice> findByCustomerIdAndPeriodStartLessThanOrderByPeriodStart(UUID customerId, LocalDate before);

    /**
     * Serialises invoice generation per customer until the current transaction ends. Needed because generating
     * one month also bills late usage of earlier months (ADJUSTMENT lines): without it, two different months
     * generated at the same time both see the same unbilled late usage and both bill it. Different customers
     * never wait for each other (a hash collision only costs some waiting, never correctness).
     */
    @Query(nativeQuery = true, value = """
            select count(*) from (select pg_advisory_xact_lock(hashtextextended(cast(:customerId as text), 0))) l
            """)
    long lockCustomerForInvoicing(@Param("customerId") UUID customerId);

    /**
     * Atomic "create if absent". If another run already created (or is creating) this customer's invoice for
     * the period, nothing is inserted and 0 is returned; the caller then reads the existing invoice.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            insert into invoices (id, customer_id, period_start, period_end, currency, total_minor, generated_at)
            values (:id, :customerId, :periodStart, :periodEnd, :currency, :totalMinor, :generatedAt)
            on conflict (customer_id, period_start) do nothing
            """)
    int insertIfAbsent(@Param("id") UUID id, @Param("customerId") UUID customerId,
                       @Param("periodStart") LocalDate periodStart, @Param("periodEnd") LocalDate periodEnd,
                       @Param("currency") String currency, @Param("totalMinor") long totalMinor,
                       @Param("generatedAt") Instant generatedAt);
}
