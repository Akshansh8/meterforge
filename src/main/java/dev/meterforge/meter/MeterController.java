package dev.meterforge.meter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.meterforge.common.NotFoundException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/meters")
public class MeterController {

    /** Code and unit are immutable once created: changing them would reinterpret ingested usage. */
    public record CreateMeterRequest(
            @NotBlank @Pattern(regexp = "[a-z][a-z0-9_]{1,63}", message = "must be lower_snake_case, 2-64 chars") String code,
            @NotBlank @Size(max = 32) String unit,
            @Size(max = 500) String description) {
    }

    public record MeterResponse(UUID id, String code, String unit, String description, Instant createdAt) {
        static MeterResponse of(Meter m) {
            return new MeterResponse(m.getId(), m.getCode(), m.getUnit(), m.getDescription(), m.getCreatedAt());
        }
    }

    private final MeterRepository meters;

    public MeterController(MeterRepository meters) {
        this.meters = meters;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MeterResponse create(@Valid @RequestBody CreateMeterRequest request) {
        return MeterResponse.of(meters.saveAndFlush(
                new Meter(request.code(), request.unit(), request.description())));
    }

    @GetMapping("/{id}")
    public MeterResponse get(@PathVariable UUID id) {
        return meters.findById(id).map(MeterResponse::of).orElseThrow(() -> new NotFoundException("meter not found"));
    }

    @GetMapping
    public List<MeterResponse> list() {
        return meters.findAll().stream().map(MeterResponse::of).toList();
    }
}
