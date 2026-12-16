package io.github.oussamasghaer.labs.l01;

/** One customer account from the LedgerFlow sample dataset. */
public record Account(String accountId, String customerId, String iban, String currency, String type, String name) {
}
