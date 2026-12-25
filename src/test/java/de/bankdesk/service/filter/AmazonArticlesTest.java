package de.bankdesk.service.filter;

import de.bankdesk.domain.AmazonOrder;
import de.bankdesk.domain.AmazonOrderItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AmazonArticlesTest {

    @Test
    void bestellnummernImZweck() {
        assertThat(AmazonArticles.orderIds("302-1234567-7654321 AMZN Mktp DE 1A2B3C4D5E6F"))
                .containsExactly("302-1234567-7654321");
        assertThat(AmazonArticles.orderIds("EREF+028-1111111-2222222 SVWZ+Amazon.de 306-3333333-4444444"))
                .containsExactly("028-1111111-2222222", "306-3333333-4444444");
        assertThat(AmazonArticles.orderIds("Prime Video D01-1234567-1234567")).containsExactly("D01-1234567-1234567");
    }

    @Test
    void zerrisseneNummerUeberEineZeilengrenze() {
        assertThat(AmazonArticles.orderIds("AMAZON PAYMENTS EUROPE 302-12345 67-1234567 AMZN"))
                .containsExactly("302-1234567-1234567");
    }

    @Test
    void keineTrefferInLaengerenZiffernfolgen() {
        assertThat(AmazonArticles.orderIds("1302-1234567-1234567")).isEmpty();
        assertThat(AmazonArticles.orderIds("302-1234567-12345678")).isEmpty();
        assertThat(AmazonArticles.orderIds("DE02-1234567-1234567")).isEmpty();
        assertThat(AmazonArticles.orderIds(null)).isEmpty();
    }

    @Test
    void beschreibungMitMengeUndErstattung() {
        AmazonOrder order = new AmazonOrder();
        order.setOrderId("302-1234567-1234567");
        order.getItems().add(new AmazonOrderItem("USB-C-Ladekabel", 2));
        order.getItems().add(new AmazonOrderItem("FunkkopfhÃ¶rer", 1));
        Map<String, AmazonOrder> orders = Map.of(order.getOrderId(), order);

        assertThat(AmazonArticles.describe(List.of("302-1234567-1234567", "999-0000000-0000000"), orders,
                new BigDecimal("-30.00"))).isEqualTo("2× USB-C-Ladekabel; Funkkopfhörer");
        assertThat(AmazonArticles.describe(List.of("302-1234567-1234567"), orders, new BigDecimal("12.00")))
                .startsWith("Erstattung: 2× USB-C-Ladekabel");
        assertThat(AmazonArticles.describe(List.of("999-0000000-0000000"), orders, BigDecimal.ONE)).isEmpty();
    }
}
