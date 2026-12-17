package io.github.oussamasghaer.labs.l16;

import java.time.LocalDate;

/**
 * The only search the service can run. Every field but accountId is optional (null = no filter). Provided.
 * counterparty matches case-insensitively as a substring; amounts are inclusive bounds in minor units.
 */
public record TransactionQuery(
        String accountId, LocalDate fromDate, LocalDate toDate, Transaction.Direction direction,
        Transaction.Category category, String counterparty, Long minAmountMinor, Long maxAmountMinor) {

    public TransactionQuery withAccountId(String newAccountId) {
        return new TransactionQuery(newAccountId, fromDate, toDate, direction, category, counterparty,
                minAmountMinor, maxAmountMinor);
    }
}
