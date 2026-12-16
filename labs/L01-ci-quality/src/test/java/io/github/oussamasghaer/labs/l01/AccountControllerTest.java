package io.github.oussamasghaer.labs.l01;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AccountController.class)
@Import(AccountRepository.class)
class AccountControllerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void should_return_account_as_json() throws Exception {
        mvc.perform(get("/accounts/ACC-000001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.iban").value("LU259992710947775204"));
    }

    @Test
    void should_return_404_for_unknown_iban() throws Exception {
        mvc.perform(get("/accounts").param("iban", "FR7600000000000000000000000"))
                .andExpect(status().isNotFound());
    }
}
