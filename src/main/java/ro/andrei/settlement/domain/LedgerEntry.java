package ro.andrei.settlement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A posted ledger movement waiting to be settled.
 *
 * <p>The batch reads these rows over JDBC so that the paging reader can checkpoint the
 * last committed id in the execution context; Hibernate maps the same table for the
 * query side of the service.
 */
@Entity
@Table(name = "ledger_entry")
public class LedgerEntry {

    public enum Status {
        NEW,
        BOOKED
    }

    @Id
    private Long id;

    @Column(nullable = false, length = 34)
    private String iban;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "booking_date", nullable = false)
    private LocalDate bookingDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    @Version
    private long version;

    protected LedgerEntry() {
    }

    public LedgerEntry(Long id, String iban, BigDecimal amount, String currency,
                       LocalDate bookingDate, Status status) {
        this.id = id;
        this.iban = iban;
        this.amount = amount;
        this.currency = currency;
        this.bookingDate = bookingDate;
        this.status = status;
    }

    public Long getId() {
        return id;
    }

    public String getIban() {
        return iban;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDate getBookingDate() {
        return bookingDate;
    }

    public Status getStatus() {
        return status;
    }

    public long getVersion() {
        return version;
    }
}
