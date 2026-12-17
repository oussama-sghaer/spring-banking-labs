package io.github.oussamasghaer.labs.l16;

import java.time.LocalDate;

/** One booked transaction (synthetic). Amounts are positive minor units; direction says which way. Provided. */
public record Transaction(
        String id, String accountId, LocalDate bookingDate, Direction direction, long amountMinor, String currency,
        Category category, String counterparty, String description) {

    public enum Direction { DEBIT, CREDIT }

    public enum Category { GROCERIES, RENT, SALARY, TRANSFER_IN, TRANSFER_OUT, CARD, UTILITIES, RESTAURANTS }
}
