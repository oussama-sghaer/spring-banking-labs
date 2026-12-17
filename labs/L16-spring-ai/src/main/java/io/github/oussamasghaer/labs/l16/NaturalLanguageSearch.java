package io.github.oussamasghaer.labs.l16;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

/**
 * Natural-language search over one account's transactions. Yours to complete (EXERCISE steps 2-5).
 */
@Service
public class NaturalLanguageSearch {

    private final ChatClient chatClient;
    private final TransactionRepository repository;

    public NaturalLanguageSearch(ChatClient.Builder chatClientBuilder, TransactionRepository repository) {
        this.chatClient = chatClientBuilder.build();
        this.repository = repository;
    }

    public SearchResult search(String accountId, String question) {
        // TODO(L16): 1. refuse requests that ask to move money or change data, before calling the model;
        //            2. give the model exactly one read-only tool, findTransactions, whose parameters are the
        //               TransactionQuery filters WITHOUT accountId (the account is the caller's, never the model's);
        //            3. tell the model today's date (Clock bean) so "last month" resolves;
        //            4. return the model's answer and the rows the tool returned (at most 50).
        throw new UnsupportedOperationException("TODO(L16): natural-language search");
    }
}
