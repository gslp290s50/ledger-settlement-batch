package ro.andrei.settlement.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Micrometer meters for the settlement step. Registries that are scraped in production see
 * the same counter names, so the dashboard works across environments.
 */
@Component
public class SettlementMetrics {

    private final Counter written;
    private final Counter skipped;
    private final Timer duration;

    public SettlementMetrics(MeterRegistry registry) {
        this.written = Counter.builder("settlement.entries")
                .description("Ledger entries settled")
                .tag("outcome", "written")
                .register(registry);
        this.skipped = Counter.builder("settlement.entries")
                .description("Ledger entries skipped during settlement")
                .tag("outcome", "skipped")
                .register(registry);
        this.duration = Timer.builder("settlement.step.duration")
                .description("Wall time spent in the settlement step")
                .register(registry);
    }

    public void recordWritten(int count) {
        written.increment(count);
    }

    public void recordSkipped() {
        skipped.increment();
    }

    public void recordDuration(Duration elapsed) {
        duration.record(elapsed);
    }
}
