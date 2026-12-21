package dev.meterforge.pricing;

import java.util.Comparator;
import java.util.List;

/**
 * Prices a quantity of usage against a meter's tiers. Plain Java: no Spring, no database, no clock.
 *
 * <p><b>Model: graduated tiers.</b> Units are numbered 1, 2, 3, ... A tier with {@code fromQty = a} and
 * {@code toQty = b} prices units {@code a+1} through {@code b} (units above {@code a}, up to and including
 * {@code b}); a {@code null} {@code toQty} means "and above". Each unit is charged at the price of the tier it
 * falls in, so crossing a boundary changes the price only of the units beyond it. Example with tiers
 * {@code (0, 1000, 0)} and {@code (1000, null, 10)}: 1000 units cost 0, 1001 units cost 10.
 *
 * <p><b>Valid tier lists</b> (checked by {@link #validate}) for one meter: the first tier starts at 0, each
 * tier's {@code toQty} equals the next tier's {@code fromQty} (no gaps, no overlaps), and the last tier is
 * open-ended, so every quantity has exactly one price.
 *
 * <p><b>Money.</b> Prices and results are whole minor units (paise, cents) as {@code long}. There is no
 * rounding because there is no division. Arithmetic is exact: an overflow throws {@link ArithmeticException}
 * instead of silently wrapping to a wrong amount.
 */
public final class PricingEngine {

    private PricingEngine() {
    }

    /** One price band. See the class documentation for the meaning of the bounds. */
    public record Tier(long fromQty, Long toQty, long unitPriceMinor) {
    }

    /** @throws IllegalArgumentException if the tiers do not form a valid price schedule */
    public static void validate(List<Tier> tiers) {
        if (tiers == null || tiers.isEmpty()) {
            throw new IllegalArgumentException("at least one tier is required");
        }
        List<Tier> sorted = sorted(tiers);
        for (Tier t : sorted) {
            if (t.fromQty() < 0) {
                throw new IllegalArgumentException("fromQty must not be negative");
            }
            if (t.unitPriceMinor() < 0) {
                throw new IllegalArgumentException("unitPriceMinor must not be negative");
            }
            if (t.toQty() != null && t.toQty() <= t.fromQty()) {
                throw new IllegalArgumentException("toQty must be greater than fromQty");
            }
        }
        if (sorted.get(0).fromQty() != 0) {
            throw new IllegalArgumentException("the first tier must start at fromQty 0");
        }
        for (int i = 0; i < sorted.size() - 1; i++) {
            Tier current = sorted.get(i);
            Tier next = sorted.get(i + 1);
            if (current.toQty() == null) {
                throw new IllegalArgumentException("only the last tier may be open-ended");
            }
            if (current.toQty() < next.fromQty()) {
                throw new IllegalArgumentException("gap between tiers: nothing prices units "
                        + (current.toQty() + 1) + " to " + next.fromQty());
            }
            if (current.toQty() > next.fromQty()) {
                throw new IllegalArgumentException("tiers overlap at quantity " + next.fromQty());
            }
        }
        if (sorted.get(sorted.size() - 1).toQty() != null) {
            throw new IllegalArgumentException("the last tier must be open-ended (toQty empty)");
        }
    }

    /**
     * @return the total price in minor units for {@code quantity} units
     * @throws IllegalArgumentException if the tiers are invalid or the quantity is negative
     * @throws ArithmeticException      if the total does not fit in a long
     */
    public static long price(List<Tier> tiers, long quantity) {
        if (quantity < 0) {
            throw new IllegalArgumentException("quantity must not be negative");
        }
        validate(tiers);

        long total = 0;
        for (Tier tier : sorted(tiers)) {
            long upper = tier.toQty() == null ? quantity : Math.min(quantity, tier.toQty());
            long units = upper - tier.fromQty();
            if (units <= 0) {
                break; // tiers are sorted, so no later tier is reached either
            }
            total = Math.addExact(total, Math.multiplyExact(units, tier.unitPriceMinor()));
        }
        return total;
    }

    private static List<Tier> sorted(List<Tier> tiers) {
        return tiers.stream().sorted(Comparator.comparingLong(Tier::fromQty)).toList();
    }
}
