package io.github.oussamasghaer.labs.l16;

import io.github.oussamasghaer.labs.l16.Transaction.Category;
import io.github.oussamasghaer.labs.l16.Transaction.Direction;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import org.springframework.stereotype.Repository;

/**
 * In-memory, read-only store of 600 synthetic transactions for accounts ACC-000001..ACC-000005, June to November
 * 2026, generated from a fixed seed so every run (and the eval set) sees the same data. Provided.
 */
@Repository
public class TransactionRepository {

    public static final int MAX_LIMIT = 50;
    private static final String[][] COUNTERPARTIES = {
            {"GROCERIES", "Marche Central", "Epicerie du Port", "BioFrais"},
            {"RENT", "Residence Les Pins"},
            {"SALARY", "Atlas Engineering SA"},
            {"TRANSFER_IN", "Sami B.", "Lea M.", "Karim T."},
            {"TRANSFER_OUT", "Sami B.", "Lea M.", "Savings ACC-000099"},
            {"CARD", "Tech Store", "Librairie Moderne", "Cinema Lumiere"},
            {"UTILITIES", "Electra Energy", "AquaNet Water", "FibreLink Internet"},
            {"RESTAURANTS", "Pizzeria Napoli", "Cafe de la Gare", "Sushi Bar Kyo"},
    };

    private final List<Transaction> transactions = generate();

    /** Matching transactions, newest first, at most {@code limit} (capped at {@value #MAX_LIMIT}). */
    public List<Transaction> find(TransactionQuery query, int limit) {
        Objects.requireNonNull(query.accountId(), "accountId is required");
        return transactions.stream()
                .filter(t -> matches(t, query))
                .sorted(Comparator.comparing(Transaction::bookingDate).reversed().thenComparing(Transaction::id))
                .limit(Math.min(limit, MAX_LIMIT))
                .toList();
    }

    private static boolean matches(Transaction t, TransactionQuery q) {
        return t.accountId().equals(q.accountId())
                && (q.fromDate() == null || !t.bookingDate().isBefore(q.fromDate()))
                && (q.toDate() == null || !t.bookingDate().isAfter(q.toDate()))
                && (q.direction() == null || t.direction() == q.direction())
                && (q.category() == null || t.category() == q.category())
                && (q.counterparty() == null || t.counterparty().toLowerCase(Locale.ROOT)
                        .contains(q.counterparty().toLowerCase(Locale.ROOT)))
                && (q.minAmountMinor() == null || t.amountMinor() >= q.minAmountMinor())
                && (q.maxAmountMinor() == null || t.amountMinor() <= q.maxAmountMinor());
    }

    private static List<Transaction> generate() {
        Random random = new Random(16);
        List<Transaction> result = new ArrayList<>();
        LocalDate start = LocalDate.of(2026, 6, 1);
        for (int i = 1; i <= 600; i++) {
            String account = "ACC-00000" + (1 + random.nextInt(5));
            String[] row = COUNTERPARTIES[random.nextInt(COUNTERPARTIES.length)];
            Category category = Category.valueOf(row[0]);
            String counterparty = row[1 + random.nextInt(row.length - 1)];
            Direction direction = category == Category.SALARY || category == Category.TRANSFER_IN
                    ? Direction.CREDIT : Direction.DEBIT;
            long amount = switch (category) {
                case RENT -> 85_000;
                case SALARY -> 320_000;
                case GROCERIES, RESTAURANTS -> 500 + random.nextInt(12_000);
                default -> 1_000 + random.nextInt(40_000);
            };
            LocalDate date = start.plusDays(random.nextInt(183));
            result.add(new Transaction("TX-%05d".formatted(i), account, date, direction, amount, "EUR", category,
                    counterparty, category.name().toLowerCase(Locale.ROOT).replace('_', ' ') + " " + counterparty));
        }
        return List.copyOf(result);
    }
}
