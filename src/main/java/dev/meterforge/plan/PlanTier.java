package dev.meterforge.plan;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One price band for one meter inside a plan. Prices are in minor units (paise, cents). */
@Entity
@Table(name = "plan_tiers")
public class PlanTier {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_id", nullable = false, updatable = false)
    private Plan plan;

    @Column(name = "meter_id", nullable = false, updatable = false)
    private UUID meterId;

    @Column(name = "from_qty", nullable = false)
    private long fromQty;

    @Column(name = "to_qty")
    private Long toQty;

    @Column(name = "unit_price_minor", nullable = false)
    private long unitPriceMinor;

    protected PlanTier() {
    }

    PlanTier(Plan plan, UUID meterId, long fromQty, Long toQty, long unitPriceMinor) {
        this.id = UUID.randomUUID();
        this.plan = plan;
        this.meterId = meterId;
        this.fromQty = fromQty;
        this.toQty = toQty;
        this.unitPriceMinor = unitPriceMinor;
    }

    public UUID getId() {
        return id;
    }

    public UUID getMeterId() {
        return meterId;
    }

    public long getFromQty() {
        return fromQty;
    }

    public Long getToQty() {
        return toQty;
    }

    public long getUnitPriceMinor() {
        return unitPriceMinor;
    }
}
