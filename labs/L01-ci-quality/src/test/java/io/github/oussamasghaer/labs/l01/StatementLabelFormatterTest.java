package io.github.oussamasghaer.labs.l01;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class StatementLabelFormatterTest {

    private final Account account = new Account("ACC-000001", "CUS-00001", "LU259992710947775204",
            "EUR", "CURRENT", "Céline Schmitt current");

    @Test
    void should_fill_known_placeholders() {
        assertThat(new StatementLabelFormatter().format("${type} - ${iban}", account))
                .isEqualTo("CURRENT - LU259992710947775204");
    }
}
