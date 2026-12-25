package de.bankdesk.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Eine Amazon-Bestellung eines Amazon-Zugangs, wie zuletzt aus „Meine Bestellungen“ gelesen (Migration V22). Die
 * Zahlungen dazu sind Umsätze des Amazon-Kontos mit der Bestellnummer als Bankreferenz; der Import-Filter
 * {@code AmazonOrderFilter} setzt die Artikel als aufbereiteten Verwendungszweck.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class AmazonOrder {

    @Id
    @GeneratedValue
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @ToString.Exclude
    private BankAccess bankAccess;

    /** Bestellnummer, z. B. 302-1234567-1234567 (digital D01-…); eindeutig je Zugang. */
    @Column(nullable = false, length = 40)
    private String orderId;
    private LocalDate orderDate;
    /** Summe der Bestellung laut „Meine Bestellungen“ (Einzelpreise zeigt die Seite nicht). */
    private BigDecimal total;
    @Column(length = 3)
    private String currency;
    /** z. B. „Zugestellt: 3. Dezember“, „Erstattet“. */
    private String status;
    @Column(nullable = false)
    private LocalDateTime fetchedAt;

    @ElementCollection
    @CollectionTable(name = "amazon_order_item", joinColumns = @JoinColumn(name = "amazon_order_id"))
    @OrderColumn(name = "position")
    @ToString.Exclude
    private List<AmazonOrderItem> items = new ArrayList<>();

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof AmazonOrder other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return AmazonOrder.class.hashCode();
    }
}
