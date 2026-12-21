package dev.meterforge.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import dev.meterforge.pricing.PricingEngine.Tier;

import org.junit.jupiter.api.Test;

/** Pure unit tests: no Spring, no database. */
class PricingEngineTest {

    /** "First 1,000 free, then 10 minor units each" (the plan's own example). */
    private static final List<Tier> FREE_THEN_PAID = List.of(
            new Tier(0, 1000L, 0),
            new Tier(1000, null, 10));

    /** Three slabs: 0-100 at 5, 100-1000 at 3, above 1000 at 1. */
    private static final List<Tier> THREE_SLABS = List.of(
            new Tier(0, 100L, 5),
            new Tier(100, 1000L, 3),
            new Tier(1000, null, 1));

    // ---- boundaries of the free-then-paid schedule

    @Test
    void zeroUnitsCostNothing() {
        assertThat(PricingEngine.price(FREE_THEN_PAID, 0)).isZero();
    }

    @Test
    void firstFreeUnitIsFree() {
        assertThat(PricingEngine.price(FREE_THEN_PAID, 1)).isZero();
    }

    @Test
    void lastFreeUnitIsFree() {
        assertThat(PricingEngine.price(FREE_THEN_PAID, 1000)).isZero();
    }

    @Test
    void firstPaidUnitCostsOneUnitPrice() {
        assertThat(PricingEngine.price(FREE_THEN_PAID, 1001)).isEqualTo(10);
    }

    @Test
    void unitsAfterTheBoundaryAreChargedIndividually() {
        assertThat(PricingEngine.price(FREE_THEN_PAID, 1002)).isEqualTo(20);
        assertThat(PricingEngine.price(FREE_THEN_PAID, 2000)).isEqualTo(10_000);
    }

    // ---- boundaries between paid slabs

    @Test
    void slabEdgesAreChargedAtTheCorrectRate() {
        assertThat(PricingEngine.price(THREE_SLABS, 99)).isEqualTo(495);
        assertThat(PricingEngine.price(THREE_SLABS, 100)).as("last unit of slab 1").isEqualTo(500);
        assertThat(PricingEngine.price(THREE_SLABS, 101)).as("first unit of slab 2").isEqualTo(503);
        assertThat(PricingEngine.price(THREE_SLABS, 999)).isEqualTo(500 + 899 * 3);
        assertThat(PricingEngine.price(THREE_SLABS, 1000)).as("last unit of slab 2").isEqualTo(500 + 900 * 3);
        assertThat(PricingEngine.price(THREE_SLABS, 1001)).as("first unit of slab 3").isEqualTo(500 + 2700 + 1);
    }

    @Test
    void tierOrderInTheInputDoesNotMatter() {
        List<Tier> shuffled = List.of(THREE_SLABS.get(2), THREE_SLABS.get(0), THREE_SLABS.get(1));

        assertThat(PricingEngine.price(shuffled, 1001)).isEqualTo(PricingEngine.price(THREE_SLABS, 1001));
    }

    @Test
    void singleFlatTierPricesEveryUnitTheSame() {
        List<Tier> flat = List.of(new Tier(0, null, 7));

        assertThat(PricingEngine.price(flat, 0)).isZero();
        assertThat(PricingEngine.price(flat, 1)).isEqualTo(7);
        assertThat(PricingEngine.price(flat, 1_000)).isEqualTo(7_000);
    }

    @Test
    void aFreeOnlyScheduleAlwaysCostsZero() {
        assertThat(PricingEngine.price(List.of(new Tier(0, null, 0)), 123_456)).isZero();
    }

    @Test
    void aZeroPricedMiddleTierIsSupported() {
        List<Tier> tiers = List.of(new Tier(0, 10L, 4), new Tier(10, 20L, 0), new Tier(20, null, 2));

        assertThat(PricingEngine.price(tiers, 20)).isEqualTo(40);
        assertThat(PricingEngine.price(tiers, 25)).isEqualTo(50);
    }

    // ---- an independent check of every quantity around the boundaries

    @Test
    void matchesAUnitByUnitReferenceForEveryQuantity() {
        for (long q = 0; q <= 1500; q++) {
            assertThat(PricingEngine.price(THREE_SLABS, q)).as("quantity %d", q).isEqualTo(referencePrice(THREE_SLABS, q));
            assertThat(PricingEngine.price(FREE_THEN_PAID, q)).as("quantity %d", q)
                    .isEqualTo(referencePrice(FREE_THEN_PAID, q));
        }
    }

    @Test
    void priceNeverDecreasesAsQuantityGrows() {
        long previous = 0;
        for (long q = 0; q <= 1500; q++) {
            long current = PricingEngine.price(THREE_SLABS, q);
            assertThat(current).as("quantity %d", q).isGreaterThanOrEqualTo(previous);
            previous = current;
        }
    }

    /** Charges unit 1, 2, 3 ... one at a time by looking up the tier each unit falls in. */
    private static long referencePrice(List<Tier> tiers, long quantity) {
        long total = 0;
        for (long unit = 1; unit <= quantity; unit++) {
            for (Tier t : tiers) {
                boolean aboveFrom = unit > t.fromQty();
                boolean withinTo = t.toQty() == null || unit <= t.toQty();
                if (aboveFrom && withinTo) {
                    total += t.unitPriceMinor();
                }
            }
        }
        return total;
    }

    // ---- exact arithmetic

    @Test
    void overflowThrowsInsteadOfWrappingToAWrongAmount() {
        List<Tier> expensive = List.of(new Tier(0, null, 4_000_000_000_000_000_000L));

        assertThatThrownBy(() -> PricingEngine.price(expensive, 3)).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void largeButRepresentableAmountsAreExact() {
        List<Tier> tiers = List.of(new Tier(0, null, 1_000_000_000L));

        assertThat(PricingEngine.price(tiers, 9_000_000_000L)).isEqualTo(9_000_000_000_000_000_000L);
    }

    @Test
    void negativeQuantityIsRejected() {
        assertThatThrownBy(() -> PricingEngine.price(FREE_THEN_PAID, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- tier validation

    @Test
    void validSchedulesAreAccepted() {
        PricingEngine.validate(FREE_THEN_PAID);
        PricingEngine.validate(THREE_SLABS);
        PricingEngine.validate(List.of(new Tier(0, null, 1)));
    }

    @Test
    void invalidSchedulesAreRejectedWithAReason() {
        assertInvalid(List.of(), "at least one");
        assertInvalid(List.of(new Tier(5, null, 1)), "start at fromQty 0");
        assertInvalid(List.of(new Tier(0, 100L, 1)), "last tier must be open-ended");
        assertInvalid(List.of(new Tier(0, 100L, 1), new Tier(101, null, 1)), "gap");
        assertInvalid(List.of(new Tier(0, 100L, 1), new Tier(50, null, 1)), "overlap");
        assertInvalid(List.of(new Tier(0, null, 1), new Tier(100, null, 1)), "only the last tier may be open-ended");
        assertInvalid(List.of(new Tier(0, 0L, 1), new Tier(0, null, 1)), "toQty must be greater");
        assertInvalid(List.of(new Tier(0, 100L, 1), new Tier(100, 50L, 1)), "toQty must be greater");
        assertInvalid(List.of(new Tier(0, null, -1)), "unitPriceMinor");
        assertInvalid(List.of(new Tier(-1, null, 1)), "fromQty must not be negative");
    }

    @Test
    void twoTiersStartingAtTheSameQuantityOverlap() {
        assertInvalid(List.of(new Tier(0, 100L, 1), new Tier(0, null, 2)), "overlap");
    }

    private static void assertInvalid(List<Tier> tiers, String reasonFragment) {
        assertThatThrownBy(() -> PricingEngine.validate(tiers))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(reasonFragment);
    }
}
