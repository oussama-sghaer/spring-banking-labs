package io.github.oussamasghaer.labs.l01;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Repository;

/** Read-only accounts loaded from accounts.csv on the classpath (no database in this lab). */
@Repository
public class AccountRepository {

    private final List<Account> accounts;

    public AccountRepository() {
        this.accounts = load();
    }

    public Optional<Account> findById(String accountId) {
        return accounts.stream().filter(a -> a.accountId().equals(accountId)).findFirst();
    }

    public Optional<Account> findByIban(String iban) {
        String normalised = iban.replace(" ", "").toUpperCase();
        return accounts.stream().filter(a -> a.iban().equals(normalised)).findFirst();
    }

    private static List<Account> load() {
        try (var reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("accounts.csv").getInputStream(), StandardCharsets.UTF_8))) {
            return reader.lines().skip(1).map(line -> line.split(",", -1))
                    .map(c -> new Account(c[0], c[1], c[3], c[5], c[6], c[8])).toList();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read accounts.csv", e);
        }
    }
}
