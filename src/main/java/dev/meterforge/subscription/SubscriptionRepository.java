package dev.meterforge.subscription;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {

    /** Subscriptions of a customer that cover at least one day of [first, last], latest start first. */
    @Query("""
            select s from Subscription s
            where s.customerId = :customerId and s.startDate <= :last
              and (s.endDate is null or s.endDate >= :first)
            order by s.startDate desc, s.createdAt desc
            """)
    List<Subscription> findOverlapping(@Param("customerId") UUID customerId, @Param("first") LocalDate first,
                                       @Param("last") LocalDate last);

    /** Customers that have a subscription covering at least one day of [first, last]. */
    @Query("""
            select distinct s.customerId from Subscription s
            where s.startDate <= :last and (s.endDate is null or s.endDate >= :first)
            """)
    List<UUID> findCustomerIdsWithSubscription(@Param("first") LocalDate first, @Param("last") LocalDate last);
}
