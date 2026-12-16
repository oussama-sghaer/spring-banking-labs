package io.github.oussamasghaer.labs.l01;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Two read endpoints: by account id and by IBAN. */
@RestController
public class AccountController {

    private final AccountRepository repository;

    public AccountController(AccountRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/accounts/{accountId}")
    public ResponseEntity<Account> byId(@PathVariable String accountId) {
        return ResponseEntity.of(repository.findById(accountId));
    }

    @GetMapping("/accounts")
    public ResponseEntity<Account> byIban(@RequestParam String iban) {
        return ResponseEntity.of(repository.findByIban(iban));
    }
}
