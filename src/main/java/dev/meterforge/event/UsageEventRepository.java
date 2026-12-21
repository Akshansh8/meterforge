package dev.meterforge.event;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UsageEventRepository extends JpaRepository<UsageEvent, UUID> {
}
