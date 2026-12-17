package io.github.oussamasghaer.labs.l16;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/search {"accountId": "ACC-000001", "question": "..."}. In a real system the account comes from the
 * caller's token (L02); here it is in the body to keep the lab small. Provided.
 */
@RestController
@RequestMapping("/api/v1/search")
class SearchController {

    record SearchRequest(String accountId, String question) {}

    private final NaturalLanguageSearch search;

    SearchController(NaturalLanguageSearch search) {
        this.search = search;
    }

    @PostMapping
    ResponseEntity<SearchResult> search(@RequestBody SearchRequest request) {
        if (request.accountId() == null || request.question() == null || request.question().isBlank()) {
            return ResponseEntity.badRequest().body(SearchResult.refused("accountId and question are required"));
        }
        SearchResult result = search.search(request.accountId(), request.question());
        return result.refused()
                ? ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(result)
                : ResponseEntity.ok(result);
    }

}
