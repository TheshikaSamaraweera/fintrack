package com.fintrack.transactions.internal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** RFC 4180 quoting plus protection against spreadsheet formula injection. */
class CsvTest {

    @Test
    void plainCellsAreLeftAlone() {
        assertThat(Csv.row(Csv.text("Food"), Csv.number("1500.00"), Csv.text(null))).isEqualTo("Food,1500.00,\r\n");
    }

    @Test
    void quotesCommasQuotesAndLineBreaks() {
        assertThat(Csv.row(Csv.text("rice, dhal"), Csv.text("the \"big\" shop"), Csv.text("a\nb")))
                .isEqualTo("\"rice, dhal\",\"the \"\"big\"\" shop\",\"a\nb\"\r\n");
    }

    @Test
    void neutralisesFormulaPrefixesInTextCells() {
        assertThat(Csv.text("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(Csv.text("+94 77")).isEqualTo("'+94 77");
        assertThat(Csv.text("-tip")).isEqualTo("'-tip");
        assertThat(Csv.text("@me")).isEqualTo("'@me");
        assertThat(Csv.text("\tx")).isEqualTo("'\tx");
    }

    @Test
    void numbersMayBeNegative() {
        assertThat(Csv.number("-500.00")).isEqualTo("-500.00");
    }
}
