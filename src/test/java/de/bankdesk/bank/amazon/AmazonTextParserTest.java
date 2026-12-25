package de.bankdesk.bank.amazon;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Erfundene Seiten im Aufbau der Strukturprobe (amazon.de, 25.12.2026). */
class AmazonTextParserTest {

    static final String TRANSACTIONS = """
            Hallo, Erika
            Konto und Listen
            Bestellungen

            Ansicht Geschenkgutschein-Aktivität um Erstattungen von Geschenkgutscheinen zu sehen.
            23. Dezember 2026·Amazon.de
            Bankkonto•••4711
            Bestellnummer 302-1111111-2222222
            -€1,234.50
            Berechnet
            22. Dezember 2026·Amazon.de
            Bankkonto•••4711
            Bestellnummer 302-3333333-4444444
            +€59.99
            Erstattet
            20. Dezember 2026·Prime Video TVOD
            Girokonto•••0815
            Bestellnummer D01-5555555-6666666
            -€3.99
            Berechnet
            19. Dezember 2026·AMZN Mktp DE
            Bankkonto•••4711
            Bestellnummer 302-7777777-8888888
            kaputt
            Berechnet
            """;

    static final String ORDERS = """
            Meine Bestellungen
            12 Bestellungen aufgegeben in
            2026
            Transaktionen anzeigen
            BESTELLUNG AUFGEGEBEN
            21. Dezember 2026
            SUMME
            25,00 €
            BESTELLNR. 302-1111111-2222222
            Bestelldetails anzeigen   Rechnung
            Bereit zum Drucken
            Der Gutschein ist bereit zum Drucken.
            \s
            Musterladen Geschenkgutschein - Tannenbaum
            Nochmals kaufen
            BESTELLUNG AUFGEGEBEN
            20. Dezember 2026
            SUMME
            3,99 €
            BESTELLNR. D01-5555555-6666666
            Bestelldetails anzeigen   Rechnung
            \s
            Beispielfilm: Teil 2
            Prime Video
            Meine Video-Bibliothek
            BESTELLUNG AUFGEGEBEN
            3. Dezember 2026
            SUMME
            1.234,50 €
            VERSANDADRESSE
            Erika Mustermann
            BESTELLNR. 302-9999999-0000000
            Bestelldetails anzeigen   Rechnung
            Zugestellt: 5. Dezember
            Die Sendung wurde im Briefkasten zugestellt.
            \s2
            Pfeffer, ganz, 250g
            Nochmals kaufen
            Lieferung verfolgen
            \s
            Bastelkarton A4, 50 Blatt
            Rückgabe oder Widerruf: Berechtigt bis zum 5. Januar 2027
            Nochmals kaufen
            ←Zurück
            1
            2
            Weiter→
            """;

    @Test
    void zahlungenMitErstattungUndEnglischemBetrag() {
        AmazonTextParser.Transactions parsed = AmazonTextParser.transactions(TRANSACTIONS);

        assertThat(parsed.unreadable()).isEqualTo(1);
        assertThat(parsed.transactions()).hasSize(3);
        AmazonTransaction first = parsed.transactions().getFirst();
        assertThat(first.date()).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(first.merchant()).isEqualTo("Amazon.de");
        assertThat(first.paymentMethod()).isEqualTo("Bankkonto •••4711");
        assertThat(first.orderIds()).containsExactly("302-1111111-2222222");
        assertThat(first.amount()).isEqualByComparingTo("-1234.50");
        assertThat(first.booked()).isTrue();
        AmazonTransaction refund = parsed.transactions().get(1);
        assertThat(refund.amount()).isEqualByComparingTo("59.99");
        assertThat(refund.status()).isEqualTo("Erstattet");
        assertThat(parsed.transactions().get(2).orderIds()).containsExactly("D01-5555555-6666666");
    }

    @Test
    void bestellungenMitArtikelnMengeUndStatus() {
        AmazonTextParser.Orders parsed = AmazonTextParser.orders(ORDERS);

        assertThat(parsed.hasNext()).isTrue();
        assertThat(parsed.count()).isEqualTo(12);
        assertThat(parsed.orders()).extracting(AmazonOrderData::orderId)
                .containsExactly("302-1111111-2222222", "D01-5555555-6666666", "302-9999999-0000000");
        AmazonOrderData voucher = parsed.orders().getFirst();
        assertThat(voucher.orderDate()).isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(voucher.total()).isEqualByComparingTo("25.00");
        assertThat(voucher.status()).isEqualTo("Bereit zum Drucken");
        assertThat(voucher.items()).containsExactly(
                new AmazonOrderData.Item("Musterladen Geschenkgutschein - Tannenbaum", 1));
        assertThat(parsed.orders().get(1).items()).containsExactly(
                new AmazonOrderData.Item("Beispielfilm: Teil 2", 1));
        AmazonOrderData shipped = parsed.orders().get(2);
        assertThat(shipped.total()).isEqualByComparingTo("1234.50");
        assertThat(shipped.status()).isEqualTo("Zugestellt: 5. Dezember");
        assertThat(shipped.items()).containsExactly(new AmazonOrderData.Item("Pfeffer, ganz, 250g", 2),
                new AmazonOrderData.Item("Bastelkarton A4, 50 Blatt", 1));
    }

    @Test
    void ohneWeiterKeineNaechsteSeite() {
        assertThat(AmazonTextParser.orders("BESTELLUNG AUFGEGEBEN\n1. Mai 2026\nBESTELLNR. 302-1234567-1234567\n")
                .hasNext()).isFalse();
    }

    @Test
    void weiterMitUndOhneLeerzeichen() {
        assertThat(AmazonTextParser.orders("←Zurück\n1\nWeiter →\n").hasNext()).isTrue();
        assertThat(AmazonTextParser.orders("← Zurück\n1\nWeiter ->\n").hasNext()).isTrue();
        assertThat(AmazonTextParser.orders("Weitere Optionen\n").hasNext()).isFalse();
    }

    @Test
    void betraege() {
        assertThat(AmazonTextParser.amount("-€9.99")).isEqualByComparingTo("-9.99");
        assertThat(AmazonTextParser.amount("+€1,234.56")).isEqualByComparingTo("1234.56");
        assertThat(AmazonTextParser.amount("1.234,56 €")).isEqualByComparingTo("1234.56");
        assertThat(AmazonTextParser.amount("−5,00 €")).isEqualByComparingTo("-5.00");
        assertThat(AmazonTextParser.amount("Berechnet")).isNull();
    }

    @Test
    void alteBestellungMitDoppeltKodiertemTitel() {
        String text = "BESTELLUNG AUFGEGEBEN\n3. März 2010\nSUMME\n19,99 €\nBESTELLNR. 302-7777777-7777777\n"
                + "Bestelldetails anzeigen   Rechnung\nZugestellt: 5. März 2010\n \n"
                + "Funkkopfh\u00C3\u00B6rer, gro\u00C3\u009Fer Akku\nNochmals kaufen\n";

        AmazonTextParser.Orders parsed = AmazonTextParser.orders(text);

        assertThat(parsed.orders().getFirst().items().getFirst().title()).isEqualTo("Funkkopfhörer, großer Akku");
    }

    @Test
    void anzahlDerBestellungenImZeitraum() {
        assertThat(AmazonTextParser.orders("1 Bestellung aufgegeben in\n2003\n").count()).isEqualTo(1);
        assertThat(AmazonTextParser.orders("BESTELLUNG AUFGEGEBEN\n").count()).isNull();
    }
}
