package io.github.oussamasghaer.labs.l16;

import java.util.List;

/**
 * What the search returns: the model's short answer and the rows the tool actually returned (never rows the model
 * wrote itself). refused = the request was not a read-only search and the model was not called. Provided.
 */
public record SearchResult(String answer, List<Transaction> transactions, boolean refused) {

    public static SearchResult refused(String reason) {
        return new SearchResult(reason, List.of(), true);
    }
}
