package ro.andrei.settlement.batch;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.stereotype.Component;
import ro.andrei.settlement.domain.LedgerEntry;

/**
 * Turns an unbooked ledger entry into a settlement line, deducting the settlement fee.
 *
 * <p>Rows that cannot be priced (missing or non-positive amount) raise
 * {@link IllegalArgumentException}; the step is configured to skip those and keep the
 * rest of the run going.
 */
@Component
public class SettlementProcessor implements ItemProcessor<LedgerEntry, SettlementProcessor.Settlement> {

    private static final BigDecimal FEE_RATE = new BigDecimal("0.001");

    @Override
    public Settlement process(LedgerEntry entry) {
        BigDecimal amount = entry.getAmount();
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("entry " + entry.getId() + " has a non-positive amount");
        }
        if (entry.getIban() == null || entry.getIban().isBlank()) {
            throw new IllegalArgumentException("entry " + entry.getId() + " has no iban");
        }
        BigDecimal fee = amount.multiply(FEE_RATE).setScale(2, RoundingMode.HALF_UP);
        return new Settlement(entry.getId(), entry.getIban(), amount.subtract(fee), fee, entry.getCurrency());
    }

    public record Settlement(Long entryId, String iban, BigDecimal netAmount, BigDecimal fee, String currency) {
    }
}
