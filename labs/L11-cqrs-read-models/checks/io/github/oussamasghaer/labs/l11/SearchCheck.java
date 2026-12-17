package io.github.oussamasghaer.labs.l11;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Search over the Elasticsearch read model: assets/expected-search.csv, and new events showing up in both stores. */
@SpringBootTest(classes = ReadModelApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class SearchCheck {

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

    static Stream<Arguments> cases() throws Exception {
        return ReadModelLab.csv("expected-search.csv").stream()
                .map(f -> Arguments.of(f[0], f[1], f[2], Integer.parseInt(f[3]), f[4].isEmpty() ? List.of() : Arrays.asList(f[4].split(";"))));
    }

    @ParameterizedTest(name = "{0}: q=\"{1}\" accountId={2}")
    @MethodSource("cases")
    void search_returns_the_expected_hits(String caseId, String q, String accountId, int total, List<String> lineIds) throws Exception {
        String json = ReadModelLab.search(port, q, accountId);

        assertThat((Integer) JsonPath.read(json, "$.total")).as("total").isEqualTo(total);
        List<String> ids = JsonPath.read(json, "$.hits[*].lineId");
        assertThat(ids).containsExactlyInAnyOrderElementsOf(lineIds);
    }

    @Test
    void new_events_reach_mongodb_and_search() throws Exception {
        var before = ReadModelLab.accountViews();

        assertThat(ReadModelLab.apply(port, "new-events.jsonl")).isEqualTo(2);

        var after = ReadModelLab.accountViews();
        assertThat(balance(after.get("ACC-000042"))).isEqualTo(balance(before.get("ACC-000042")) + 15000);
        assertThat(count(after.get("ACC-000042"))).isEqualTo(count(before.get("ACC-000042")) + 1);
        assertThat(balance(after.get("ACC-000051"))).as("reversal of a 23.51 EUR card payment").isEqualTo(balance(before.get("ACC-000051")) + 2351);
        assertThat(count(after.get("ACC-000051"))).isEqualTo(count(before.get("ACC-000051")) - 1);

        List<String> gift = JsonPath.read(ReadModelLab.search(port, "wedding gift", ""), "$.hits[*].lineId");
        assertThat(gift).containsExactly("PAY-L11-NEW-1:ACC-000042");
        List<String> restaurants = JsonPath.read(ReadModelLab.search(port, "restaurants", "ACC-000051"), "$.hits[*].lineId");
        assertThat(restaurants).as("the reversed payment no longer shows up").doesNotContain("PAY-0000701:ACC-000051").hasSize(2);
        assertThat(ReadModelLab.apply(port, "new-events.jsonl")).as("the same two events again").isZero();
    }

    private static long balance(String view) {
        return Long.parseLong(view.split(",")[2]);
    }

    private static int count(String view) {
        return Integer.parseInt(view.split(",")[3]);
    }
}
