package ro.andrei.settlement.metrics;

import java.time.Duration;
import org.springframework.batch.item.Chunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.ItemWriteListener;
import org.springframework.batch.core.SkipListener;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import ro.andrei.settlement.batch.SettlementProcessor.Settlement;
import ro.andrei.settlement.domain.LedgerEntry;

/**
 * Publishes per-step throughput and duration. Listener order matters for the log line: it is
 * added after the skip logger so both run in registration order.
 */
public class SettlementThroughputListener
        implements StepExecutionListener, ItemWriteListener<Settlement>,
        SkipListener<LedgerEntry, Settlement> {

    private static final Logger log = LoggerFactory.getLogger(SettlementThroughputListener.class);

    private final SettlementMetrics metrics;
    private long startedAtNanos;

    public SettlementThroughputListener(SettlementMetrics metrics) {
        this.metrics = metrics;
    }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        startedAtNanos = System.nanoTime();
    }

    @Override
    public ExitStatus afterStep(StepExecution stepExecution) {
        Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAtNanos);
        metrics.recordDuration(elapsed);

        long written = stepExecution.getWriteCount();
        double perSecond = elapsed.toMillis() == 0 ? written : written * 1000.0 / elapsed.toMillis();
        log.info("settle step wrote {} entries in {} ms ({} rows/s), skipped {}",
                written, elapsed.toMillis(), String.format("%.1f", perSecond),
                stepExecution.getProcessSkipCount());
        return stepExecution.getExitStatus();
    }

    @Override
    public void afterWrite(Chunk<? extends Settlement> items) {
        metrics.recordWritten(items.size());
    }

    @Override
    public void onSkipInProcess(LedgerEntry item, Throwable throwable) {
        metrics.recordSkipped();
    }
}
