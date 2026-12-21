package dev.meterforge.meter;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MeterRepository extends JpaRepository<Meter, UUID> {
}
