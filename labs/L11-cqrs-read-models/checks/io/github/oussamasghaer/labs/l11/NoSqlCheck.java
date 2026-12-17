package io.github.oussamasghaer.labs.l11;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Sorts.descending;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import com.mongodb.MongoWriteException;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * MongoDB beyond "store a projection": an index that serves the statement query, a schema validator that guards
 * the view, and an aggregation pipeline (EXERCISE.md "MongoDB features", COURSE.md 3.3 to 3.5).
 */
@SpringBootTest(classes = ReadModelApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class NoSqlCheck {

    static final int DOCUMENT_VALIDATION_FAILURE = 121;

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        ReadModelLab.register(registry);
    }

    @BeforeEach
    void rebuild() throws Exception {
        ReadModelLab.rebuild(port);
    }

    @Test
    void statement_query_uses_an_index_and_needs_no_in_memory_sort() {
        Document plan = ReadModelLab.db().getCollection("statement_line")
                .find(eq("accountId", "ACC-000048")).sort(descending("bookedAt")).explain();

        String winningPlan = plan.get("queryPlanner", Document.class).get("winningPlan", Document.class).toJson();
        assertThat(winningPlan).as("winning plan of find({accountId}).sort({bookedAt: -1}):\n" + winningPlan)
                .contains("IXSCAN")
                .doesNotContain("COLLSCAN")
                .doesNotContain("\"stage\": \"SORT\"");
    }

    @Test
    void account_view_rejects_documents_that_break_its_json_schema() {
        var views = ReadModelLab.db().getCollection("account_view");
        Document amountAsText = new Document("_id", "ACC-BAD-1").append("customerId", "CUS-00000").append("iban", "XX00")
                .append("balanceMinor", "12.50").append("transactionCount", 0);
        Document noIban = new Document("_id", "ACC-BAD-2").append("customerId", "CUS-00000")
                .append("balanceMinor", 0L).append("transactionCount", 0);
        try {
            assertThatThrownBy(() -> views.insertOne(amountAsText)).as("balanceMinor as a string")
                    .isInstanceOfSatisfying(MongoWriteException.class,
                            e -> assertThat(e.getError().getCode()).isEqualTo(DOCUMENT_VALIDATION_FAILURE));
            assertThatThrownBy(() -> views.insertOne(noIban)).as("missing iban")
                    .isInstanceOfSatisfying(MongoWriteException.class,
                            e -> assertThat(e.getError().getCode()).isEqualTo(DOCUMENT_VALIDATION_FAILURE));
        } finally {
            views.deleteMany(new Document("_id", new Document("$in", List.of("ACC-BAD-1", "ACC-BAD-2"))));
        }
    }

    @Test
    void monthly_summary_matches_the_known_answers() throws Exception {
        for (String accountId : List.of("ACC-000048", "ACC-000051")) {
            List<String> expected = new ArrayList<>();
            for (String[] f : ReadModelLab.csv("expected-monthly.csv")) {
                if (f[0].equals(accountId)) {
                    expected.add(f[1] + "," + f[2] + "," + f[3] + "," + f[4]);
                }
            }
            String json = ReadModelLab.getJson(port, "/api/v1/accounts/" + accountId + "/monthly-summary", 200);
            List<Map<String, Object>> months = JsonPath.read(json, "$");
            List<String> actual = months.stream().map(m -> m.get("month") + "," + ((Number) m.get("inMinor")).longValue() + ","
                    + ((Number) m.get("outMinor")).longValue() + "," + ((Number) m.get("count")).intValue()).toList();
            assertThat(actual).as(accountId + " month,inMinor,outMinor,count (reversed lines excluded)")
                    .containsExactlyElementsOf(expected);
        }
        ReadModelLab.getJson(port, "/api/v1/accounts/ACC-999999/monthly-summary", 404);
    }
}
