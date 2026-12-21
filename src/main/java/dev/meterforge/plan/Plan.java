package dev.meterforge.plan;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

@Entity
@Table(name = "plans")
public class Plan {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String name;

    @Column(nullable = false, updatable = false)
    private String currency;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "plan", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("meterId ASC, fromQty ASC")
    private List<PlanTier> tiers = new ArrayList<>();

    protected Plan() {
    }

    public Plan(String name, String currency) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.currency = currency;
        this.createdAt = Instant.now();
    }

    public PlanTier addTier(UUID meterId, long fromQty, Long toQty, long unitPriceMinor) {
        PlanTier tier = new PlanTier(this, meterId, fromQty, toQty, unitPriceMinor);
        tiers.add(tier);
        return tier;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** Read-only view: tiers are added through {@link #addTier} so the plan stays consistent. */
    public List<PlanTier> getTiers() {
        return Collections.unmodifiableList(tiers);
    }
}
