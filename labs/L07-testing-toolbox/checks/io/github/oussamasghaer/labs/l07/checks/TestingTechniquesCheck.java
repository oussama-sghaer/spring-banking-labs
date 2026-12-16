package io.github.oussamasghaer.labs.l07.checks;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Proves you used each technique: these checks read your compiled test classes (src/test/java,
 * outside this checks package). Your tests also run in the same Gradle task, so they must pass too.
 */
@DisplayName("L07: your tests use Mockito, Testcontainers and Cucumber with Spring")
class TestingTechniquesCheck {

    private static final List<JavaClass> YOUR_TEST_CLASSES = importYourTests();

    private static List<JavaClass> importYourTests() {
        JavaClasses all = new ClassFileImporter().importPackages("io.github.oussamasghaer.labs.l07");
        return all.stream()
                .filter(c -> !c.getPackageName().startsWith("io.github.oussamasghaer.labs.l07.checks"))
                .filter(c -> c.getSource().map(s -> s.getUri().toString().contains("/test/")).orElse(false))
                .toList();
    }

    private static boolean annotatedWith(JavaClass type, Set<String> simpleNames) {
        return type.getAnnotations().stream().anyMatch(a -> simpleNames.contains(a.getRawType().getSimpleName()));
    }

    private static long testMethods(JavaClass type) {
        return type.getMethods().stream()
                .filter(m -> m.isAnnotatedWith("org.junit.jupiter.api.Test")
                        || m.isAnnotatedWith("org.junit.jupiter.params.ParameterizedTest"))
                .count();
    }

    @Test
    void a_pure_mockito_unit_test_covers_the_fee_and_limit_service() {
        var mockitoTests = YOUR_TEST_CLASSES.stream()
                .filter(c -> c.getFields().stream().anyMatch(f -> f.isAnnotatedWith("org.mockito.Mock")))
                .filter(c -> !annotatedWith(c, Set.of("SpringBootTest", "WebMvcTest", "DataJdbcTest", "DataJpaTest")))
                .filter(c -> testMethods(c) >= 4)
                .toList();
        assertThat(mockitoTests)
                .as("a test class with a @Mock field, no Spring context, and at least 4 @Test/@ParameterizedTest methods")
                .isNotEmpty();
    }

    @Test
    void a_repository_test_runs_against_a_real_postgresql_container() {
        var repositoryTests = YOUR_TEST_CLASSES.stream()
                .filter(c -> annotatedWith(c, Set.of("DataJdbcTest", "DataJpaTest", "JdbcTest")))
                .filter(c -> c.isAssignableTo(PostgresTestBase.class)
                        || c.getAllFields().stream().anyMatch(f -> f.getRawType().isAssignableTo("org.testcontainers.postgresql.PostgreSQLContainer")))
                .filter(c -> testMethods(c) >= 2)
                .toList();
        assertThat(repositoryTests)
                .as("a @DataJdbcTest/@DataJpaTest/@JdbcTest class that extends PostgresTestBase (or owns a PostgreSQLContainer) with at least 2 tests")
                .isNotEmpty();
    }

    @Test
    void cucumber_step_definitions_run_inside_a_spring_boot_context() {
        var springGlue = YOUR_TEST_CLASSES.stream()
                .filter(c -> c.isAnnotatedWith("io.cucumber.spring.CucumberContextConfiguration"))
                .filter(c -> annotatedWith(c, Set.of("SpringBootTest")))
                .toList();
        assertThat(springGlue).as("one class annotated @CucumberContextConfiguration and @SpringBootTest").hasSize(1);

        var stepAnnotations = Set.of("io.cucumber.java.en.Given", "io.cucumber.java.en.When", "io.cucumber.java.en.Then");
        var steps = YOUR_TEST_CLASSES.stream().flatMap(c -> c.getMethods().stream())
                .filter(m -> stepAnnotations.stream().anyMatch(m::isAnnotatedWith))
                .toList();
        assertThat(steps).as("step definitions (@Given/@When/@Then methods) for features/payments").hasSizeGreaterThanOrEqualTo(5);
    }
}
