package dev.meterforge.usage;

import java.time.Instant;
import java.util.UUID;

import dev.meterforge.usage.UsageDtos.UsageResponse;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/customers/{customerId}/usage")
public class UsageController {

    private final UsageService service;

    public UsageController(UsageService service) {
        this.service = service;
    }

    /** Both bounds are ISO-8601 instants (UTC); the range is half-open: from inclusive, to exclusive. */
    @GetMapping
    public UsageResponse usage(@PathVariable UUID customerId, @RequestParam Instant from, @RequestParam Instant to) {
        return service.usage(customerId, from, to);
    }
}
