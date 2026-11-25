package de.bankdesk.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BookingEntry {

    @Id
    @GeneratedValue
    private Long id;

    @ManyToOne(optional = false)
    private Account account;

    private LocalDate bookingDate;
    private String counterparty;
    private String purpose;
    private BigDecimal amount;
    private String currency;

}
