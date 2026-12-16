package io.github.oussamasghaer.labs.l01;

import java.util.Map;

import org.apache.commons.text.StringSubstitutor;
import org.springframework.stereotype.Component;

/**
 * Builds the label shown on a statement line from a template such as "${type} ${name}".
 * It uses commons-text, whose old versions evaluate dangerous lookups (Text4Shell): see Lab 01.
 */
@Component
public class StatementLabelFormatter {

    public String format(String template, Account account) {
        var values = Map.of("type", account.type(), "name", account.name(), "iban", account.iban());
        return new StringSubstitutor(values).replace(template);
    }
}
