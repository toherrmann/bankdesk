package de.bankdesk.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Ein Artikel einer {@link AmazonOrder} mit Menge. */
@Embeddable
public record AmazonOrderItem(@Column(nullable = false, length = 1000) String title,
                              @Column(nullable = false) int quantity) {
}
