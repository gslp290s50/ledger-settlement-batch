package ro.andrei.settlement.config;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.ItemWriteListener;
import org.springframework.batch.core.SkipListener;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.item.database.JdbcPagingItemReader;
import org.springframework.batch.item.database.Order;
import org.springframework.batch.item.database.builder.JdbcPagingItemReaderBuilder;
import org.springframework.batch.item.database.support.PostgresPagingQueryProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import ro.andrei.settlement.batch.SettlementProcessor;
import ro.andrei.settlement.batch.SettlementProcessor.Settlement;
import ro.andrei.settlement.domain.LedgerEntry;
import ro.andrei.settlement.metrics.SettlementMetrics;
import ro.andrei.settlement.metrics.SettlementThroughputListener;

/**
 * Wires the settlement job: paged read of NEW ledger entries, fee calculation, idempotent
 * write of the settlement and the entry status flip.
 *
 * <p>Restart safety relies on two things: the paging reader checkpoints the last read id in
 * the step execution context, and the writer upserts on {@code settlement.entry_id} so a
 * chunk replayed after a crash produces the same rows.
 */
@Configuration
public class SettlementJobConfig {

    private static final Logger log = LoggerFactory.getLogger(SettlementJobConfig.class);

    static final int CHUNK_SIZE = 100;
    static final int SKIP_LIMIT = 10;
    static final int START_LIMIT = 5;

    private static final String INSERT_SETTLEMENT = """
            insert into settlement (entry_id, iban, net_amount, fee, currency)
            values (?, ?, ?, ?, ?)
            on conflict (entry_id) do update
              set net_amount = excluded.net_amount,
                  fee = excluded.fee,
                  booked_at = now()
            """;

    private static final String BOOK_ENTRY = """
            update ledger_entry
               set status = 'BOOKED', version = version + 1
             where id = ?
            """;

    @Bean
    Job settlementJob(JobRepository jobRepository, Step settleStep) {
        return new JobBuilder("settlementJob", jobRepository)
                .start(settleStep)
                .build();
    }

    @Bean
    Step settleStep(JobRepository jobRepository,
                    PlatformTransactionManager transactionManager,
                    ItemReader<LedgerEntry> ledgerReader,
                    SettlementProcessor settlementProcessor,
                    ItemWriter<Settlement> settlementWriter,
                    SettlementThroughputListener throughputListener) {
        return new StepBuilder("settleStep", jobRepository)
                .<LedgerEntry, Settlement>chunk(CHUNK_SIZE, transactionManager)
                .reader(ledgerReader)
                .processor(settlementProcessor)
                .writer(settlementWriter)
                .faultTolerant()
                .skip(IllegalArgumentException.class)
                .skipLimit(SKIP_LIMIT)
                .listener(skipLogger())
                .listener((StepExecutionListener) throughputListener)
                .listener((ItemWriteListener<Settlement>) throughputListener)
                .startLimit(START_LIMIT)
                .build();
    }

    @Bean
    JdbcPagingItemReader<LedgerEntry> ledgerReader(DataSource dataSource) {
        PostgresPagingQueryProvider query = new PostgresPagingQueryProvider();
        query.setSelectClause("id, iban, amount, currency, booking_date");
        query.setFromClause("ledger_entry");
        query.setWhereClause("status = 'NEW'");
        Map<String, Order> sortKeys = new LinkedHashMap<>();
        sortKeys.put("id", Order.ASCENDING);
        query.setSortKeys(sortKeys);

        return new JdbcPagingItemReaderBuilder<LedgerEntry>()
                .name("ledgerReader")
                .dataSource(dataSource)
                .queryProvider(query)
                .pageSize(CHUNK_SIZE)
                .saveState(true)
                .rowMapper((rs, rowNum) -> new LedgerEntry(
                        rs.getLong("id"),
                        rs.getString("iban"),
                        rs.getBigDecimal("amount"),
                        rs.getString("currency"),
                        rs.getObject("booking_date", LocalDate.class),
                        LedgerEntry.Status.NEW))
                .build();
    }

    @Bean
    ItemWriter<Settlement> settlementWriter(JdbcTemplate jdbc) {
        return chunk -> {
            List<? extends Settlement> items = chunk.getItems();
            if (items.isEmpty()) {
                return;
            }
            jdbc.batchUpdate(INSERT_SETTLEMENT, items, items.size(), (ps, settlement) -> {
                ps.setLong(1, settlement.entryId());
                ps.setString(2, settlement.iban());
                ps.setBigDecimal(3, settlement.netAmount());
                ps.setBigDecimal(4, settlement.fee());
                ps.setString(5, settlement.currency());
            });
            jdbc.batchUpdate(BOOK_ENTRY, items, items.size(),
                    (ps, settlement) -> ps.setLong(1, settlement.entryId()));
        };
    }

    @Bean
    SettlementThroughputListener throughputListener(SettlementMetrics metrics) {
        return new SettlementThroughputListener(metrics);
    }

    private SkipListener<LedgerEntry, Settlement> skipLogger() {
        return new SkipListener<>() {
            @Override
            public void onSkipInProcess(LedgerEntry item, Throwable throwable) {
                log.warn("skipping entry {}: {}", item.getId(), throwable.getMessage());
            }
        };
    }
}
