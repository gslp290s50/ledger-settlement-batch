# ledger-settlement-batch

Settlement is the step where a posted ledger movement becomes a real, fee-bearing booking.
It runs overnight, touches every pending row in the batch window, and has to survive the
two things that actually happen in production: bad rows and a JVM that dies mid-run.

This is a small Spring Batch job that does that with explicit, boring restart semantics.
Each run is identified by a business date (`run.date`). The paging reader checkpoints the
last committed id in the step execution context, and the writer upserts on
`settlement.entry_id`, so replaying a chunk after a crash produces the same rows instead of
duplicates. A completed date is a no-op; a failed one resumes where it stopped. After five
failed attempts the step refuses to start again and someone looks at it.

Fee is 0.1% of the amount, rounded half-up to two decimals, subtracted from the gross.

## Requirements

- Java 21
- PostgreSQL 14+
- Maven 3.9+

## Configuration

| Property | Meaning |
| --- | --- |
| `run.date` | Business date, `yyyy-MM-dd`. Identifying job parameter. Defaults to today. |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Data source, read from the environment. |
| `spring.datasource.hikari.maximum-pool-size` | Pool size; 4 in `prod`. |

Profiles:

- `local` - throwaway database. Creates the batch metadata tables and the two domain tables
  and seeds sample ledger rows (`schema.sql`, `data.sql`). Entry `1006` has amount `0.00`
  and is skipped on purpose.
- `prod` - schema comes from the migration pipeline; nothing is created at boot.

## Usage

```bash
docker run --rm -d --name settlement-db -p 5432:5432 \
  -e POSTGRES_DB=settlement -e POSTGRES_USER=settlement -e POSTGRES_PASSWORD=settlement \
  postgres:16

mvn spring-boot:run -Dspring-boot.run.profiles=local \
  -Dspring-boot.run.arguments=--run.date=2026-11-30
```

The process exits `0` on `COMPLETED`. Any other status throws, so the scheduler sees a
non-zero exit and can alert. Run it again with the same `--run.date` to resume a failure:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=local \
  -Dspring-boot.run.arguments=--run.date=2026-11-30
```

Rerunning a date that already completed prints the previous execution id and does nothing.
Pass a new date to settle a new window.

## Failure handling

| Failure | Behaviour |
| --- | --- |
| Non-positive amount, blank IBAN | `IllegalArgumentException` from the processor, skipped. After 10 skipped rows the step stops. |
| Database down | Not skipped. The chunk rolls back and the step fails. |
| Crash mid-chunk | Last commit survives; the restart continues from the checkpointed id. |
| Five failed attempts on one date | Step start limit reached; the date needs manual review. |

Skipped entries stay `NEW` and are picked up by the next run for the same date, so a bad
row does not disappear silently: it shows up in the log with its id.

## Metrics

The step publishes `settlement.entries{outcome=written}`, `settlement.entries{outcome=skipped}`
and a `settlement.step.duration` timer through Micrometer, plus one log line per step with
row throughput. With `spring-boot-starter-actuator` on the classpath the meters are also
available on `/actuator/metrics` when the application runs as a web process.

## Layout

```
src/main/java/ro/andrei/settlement/
  LedgerSettlementBatchApplication.java   run date parsing, restart lookup, exit status
  batch/SettlementProcessor.java          fee calculation, validation
  metrics/SettlementMetrics.java          Micrometer counters and timer
  metrics/SettlementThroughputListener.java  per-step counters and throughput log
  config/SettlementJobConfig.java         job, step, paged reader, idempotent writer
  domain/LedgerEntry.java                 JPA mapping of ledger_entry
src/main/resources/
  application.yml, application-local.yml, application-prod.yml
  schema.sql, data.sql                    local profile only
```

## Known limits

- `settlement.currency` is a `char(3)`; non-ISO codes are not validated yet.
- The writer batches two statements in one chunk transaction; a very large chunk means a
  long-held row lock range on `ledger_entry`.

## License

MIT, see [LICENSE](LICENSE).
