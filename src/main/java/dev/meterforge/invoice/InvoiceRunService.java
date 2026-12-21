package dev.meterforge.invoice;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import dev.meterforge.common.BadRequestException;
import dev.meterforge.invoice.InvoiceDtos.RunItem;
import dev.meterforge.invoice.InvoiceDtos.RunResponse;
import dev.meterforge.invoice.InvoiceDtos.RunStatus;
import dev.meterforge.subscription.SubscriptionRepository;

import org.springframework.stereotype.Service;

/**
 * The invoice job: generates the invoice for every customer with a subscription in the month. Each customer is
 * its own transaction, so one customer's failure (for example a plan with no price for a meter) is reported and
 * does not stop or roll back the others. Running it again is safe: existing invoices are returned untouched and
 * only the customers that failed or are new get work done.
 */
@Service
public class InvoiceRunService {

    private final InvoiceService invoices;
    private final SubscriptionRepository subscriptions;

    public InvoiceRunService(InvoiceService invoices, SubscriptionRepository subscriptions) {
        this.invoices = invoices;
        this.subscriptions = subscriptions;
    }

    public RunResponse run(YearMonth period) {
        InvoiceService.requireEnded(period); // 400 even when no customer has a subscription in the month
        List<UUID> customerIds = subscriptions.findCustomerIdsWithSubscription(period.atDay(1), period.atEndOfMonth())
                .stream().sorted().toList();
        List<RunItem> items = customerIds.stream().map(id -> runOne(id, period)).toList();
        return new RunResponse(period.toString(),
                count(items, RunStatus.CREATED), count(items, RunStatus.EXISTING), count(items, RunStatus.FAILED),
                items);
    }

    private RunItem runOne(UUID customerId, YearMonth period) {
        try {
            var result = invoices.generate(customerId, period);
            return new RunItem(customerId, result.created() ? RunStatus.CREATED : RunStatus.EXISTING,
                    result.invoice().id(), null);
        } catch (BadRequestException e) {
            throw e; // the whole request is wrong (for example the period has not ended): fail fast
        } catch (RuntimeException e) {
            return new RunItem(customerId, RunStatus.FAILED, null, e.getMessage());
        }
    }

    private static int count(List<RunItem> items, RunStatus status) {
        return (int) items.stream().filter(i -> i.status() == status).count();
    }
}
