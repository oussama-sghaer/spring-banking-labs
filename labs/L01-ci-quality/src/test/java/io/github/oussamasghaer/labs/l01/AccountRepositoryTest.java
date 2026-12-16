package io.github.oussamasghaer.labs.l01;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AccountRepositoryTest {

    private final AccountRepository repository = new AccountRepository();

    @Test
    void should_find_account_by_id() {
        assertThat(repository.findById("ACC-000001")).get()
                .extracting(Account::iban).isEqualTo("LU259992710947775204");
    }

    @Test
    void should_find_account_by_iban_ignoring_spaces_and_case() {
        assertThat(repository.findByIban("lu25 9992 7109 4777 5204")).get()
                .extracting(Account::accountId).isEqualTo("ACC-000001");
    }

    @Test
    void should_return_empty_for_unknown_account() {
        assertThat(repository.findById("ACC-999999")).isEmpty();
    }
}
