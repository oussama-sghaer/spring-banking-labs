# Chapter 5: What are you allowed to do? Spring Security

> 45 minutes. Chapter 4 explained the key card. Now we build the door.

## 5.1 The surprise of the first minute

You add one line to the build file, a security starter, and change nothing else. You start the app and call an
endpoint that worked yesterday:

```http
HTTP/1.1 401
WWW-Authenticate: Basic realm="Realm", charset="UTF-8"
```

Everything is locked. This is not a bug, it is the philosophy: **closed by default**. A door you forgot to open
annoys a colleague for five minutes. A door you forgot to close is on the news.

## 5.2 The filter chain

A request does not go directly to your controller. It walks through a line of guards first:

```mermaid
flowchart LR
    R["Request"] --> F1["Is there a Bearer token?"]
    F1 --> F2["Is the token valid? Who is it?"]
    F2 --> F3["May this person use this URL?"]
    F3 --> D["DispatcherServlet"] --> M["@PreAuthorize on the method?"] --> C["Your code"]
    F2 -. "bad token" .-> E401["401"]
    F3 -. "nobody logged in" .-> E401
    F3 -. "wrong role" .-> E403["403"]
    M -. "wrong role" .-> E403
```

The guards are called **filters**, and the line is the **filter chain**. They stand *in front of* the
DispatcherServlet. So when a filter answers 401, your controller never runs, and your `@RestControllerAdvice`
is not asked either. That explains a question every beginner has: "why does my error handler not format the
401?" Because it lives behind the door.

## 5.3 Configure the door

A café where everyone can read the menu, but only baristas can change it:

```java
@Configuration
@EnableMethodSecurity                                             // switches on @PreAuthorize (5.5)
class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http
            .authorizeHttpRequests(auth -> auth                   // (1)
                .requestMatchers(HttpMethod.GET, "/api/v1/drinks/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/drinks").hasRole("BARISTA")
                .anyRequest().authenticated())                    // (2)
            .oauth2ResourceServer(o -> o                          // (3)
                .jwt(jwt -> jwt.jwtAuthenticationConverter(cafeRoles())))
            .sessionManagement(s -> s                             // (4)
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable())                         // (5)
            .build();
    }
}
```

1. **Rules are read from top to bottom, and the first match wins.** Put the specific ones first. If
   `anyRequest()` came first, nothing after it would count (Spring refuses to start if you try).
2. **The safety net.** Every URL you forgot needs at least a valid token. Never end with `permitAll()`.
3. **"I accept Bearer tokens, and they are JWTs."** Spring reads the header, checks the signature and the
   expiry date, and answers 401 when something is wrong. You write none of that.
4. **No sessions.** The server remembers nobody. Every request brings its own card. So you can run ten copies
   of the service, and any of them can answer.
5. **CSRF off, and you must know why.** CSRF is an attack where another website makes *your browser* send a
   request, and the browser adds your cookies **automatically**. A Bearer token is never added automatically:
   the app's code has to do it. No automatic credentials, no CSRF. If your app logs in with a **cookie**, do not
   copy this line.

And where is Keycloak?

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: http://localhost:8180/realms/cafe
```

One address. From it, Spring finds the public keys by itself, and it accepts only tokens whose `iss` is exactly
this text. *Exactly* means exactly: `127.0.0.1` instead of `localhost` gives 401, and hours of confusion.

## 5.4 Roles: the translation nobody tells you about

You write `hasRole("BARISTA")`. Mia's token says she is a barista. Mia gets **403**. Why?

Because Spring does not know where *your* login server writes its roles. The standard says nothing about it. By
default, Spring reads the claim `scope` and creates authorities such as `SCOPE_profile`. It never looks at
roles. So Mia has none.

You must translate. Suppose the café's tokens have a simple list:

```json
{ "sub": "mia", "cafe_roles": ["barista"] }
```

```java
static JwtAuthenticationConverter cafeRoles() {
    var converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(SecurityConfig::toAuthorities);
    return converter;
}

private static Collection<GrantedAuthority> toAuthorities(Jwt jwt) {
    List<String> roles = jwt.getClaimAsStringList("cafe_roles");
    if (roles == null) {
        return List.of();                                        // no claim: no roles, and no crash
    }
    return roles.stream()
            .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role.toUpperCase()))
            .toList();
}
```

**Where does `ROLE_` come from?** `hasRole("BARISTA")` really means "has the authority `ROLE_BARISTA`". Spring
adds the prefix when it *asks*, so you must add it when you *answer*. `hasAuthority("BARISTA")` adds nothing.
Mixing the two is a classic way to get a 403 that makes no sense.

**For the exercise, look carefully at a Keycloak token** (chapter 4). The roles are not in a simple list at the
top. They are one level deeper, and one of the names contains a dash. The idea is the same, but the code is not.

## 5.5 Security on the method

URL rules are good for big decisions. For finer ones, put the rule next to the code it protects:

```java
@PreAuthorize("hasRole('MANAGER')")
public BigDecimal moneyInTheTill() { … }
```

The text inside is a small expression language, checked **before** the method runs. It works in services too, so
the rule stays even when somebody adds a second controller next year.

Two warnings:

- Without `@EnableMethodSecurity`, the annotation is **silently ignored**. Test it.
- The check is done by a wrapper Spring puts around your bean. If a method calls `this.moneyInTheTill()` in the
  same class, the call never passes through the wrapper, and **nothing is checked**.

And remember trap 1 in chapter 2: a catch-all error handler turns this 403 into a 500.

## 5.6 The hole that roles cannot close

Mia and Tom are both customers with a loyalty card. The endpoint needs the role `CUSTOMER`:

```
GET /api/v1/loyalty-cards/501        Mia's own card: 200
GET /api/v1/loyalty-cards/502        Tom's card, requested by Mia: ???
```

With roles only, the answer is **200**. Mia *is* a customer, so the door opens. She changes one number in the
URL and reads Tom's data. No hacking tools needed.

This hole has a name, **Broken Object Level Authorization**, and it is **number 1** in the OWASP API Security
Top 10. It is number 1 because it is easy to make and invisible in a demo: everything works, for everybody.

A role says what *kind* of user you are. Whether this card is **yours** depends on the data, so only code that
has the data can decide:

```java
@GetMapping("/api/v1/loyalty-cards/{id}")
LoyaltyCard card(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
    return cards.findFor(id, jwt.getSubject());         // "card 502, for Mia"
}
```

```java
LoyaltyCard findFor(long id, String userId) {
    LoyaltyCard card = cards.find(id);
    if (!card.ownerId().equals(userId)) {
        throw new AccessDeniedException("not your card");            // becomes 403
    }
    return card;
}
```

`@AuthenticationPrincipal Jwt jwt` gives you the token Spring already verified. The user id comes from **there**.
Never from a parameter such as `?userId=tom`: the client writes parameters, but it cannot write the token.

### 403 or 404?

Mia asks for card 502 and gets 403: "exists, but not yours". She asks for 999 and gets 404: "does not exist". She
has just learned which card numbers are real. With a loop, she can list them all.

Some APIs therefore answer 404 in both cases. Others prefer an honest 403, because it is easier to support. Both
are defensible. Having no opinion is not. The exercise fixes part of this choice and asks you to argue the rest.

## 5.7 When it does not work: read the header

Spring Security tells you what is wrong, but in a header, not in the body. **Always use `curl -i`:**

```bash
curl -i http://localhost:8080/me -H "Authorization: Bearer $TOKEN"
```

| You get | The header says | Meaning |
|---|---|---|
| 401 | `WWW-Authenticate: Bearer`, without `error=` | You sent no token at all |
| 401 | `error="invalid_token"` … `Jwt expired at …` | Too old. Get a new one (they live 5 minutes here) |
| 401 | `error="invalid_token"` … `Malformed token` | Damaged: usually a copy and paste mistake |
| 401 | `error="invalid_token"` … `iss` | Another issuer. Compare with `issuer-uri`, letter by letter |
| 403 | `error="insufficient_scope"` | The token is good, the role is missing (5.4) |

Is it a 403, and you are sure about the role? Look at what Spring *thinks* you are:

```java
@GetMapping("/me")
Map<String, Object> me(Authentication auth) {
    return Map.of("name", auth.getName(), "authorities", auth.getAuthorities().toString());
}
```

If you see `SCOPE_…`, your converter is not used at all. If you see neither `SCOPE_…` nor `ROLE_…`, it runs but
finds no roles: it is looking in the wrong place in the token. You may also see `FACTOR_BEARER`: Spring
Security adds it to remember *how* the user logged in. Delete this endpoint when you are done.

For everything else, let Spring explain itself in the log:

```yaml
logging:
  level:
    org.springframework.security: DEBUG
```

## 5.8 Testing without Keycloak

You do not need a running Keycloak to test a rule. `spring-security-test` can pretend:

```java
mvc.perform(post("/api/v1/drinks").contentType(MediaType.APPLICATION_JSON).content(tea)
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_GUEST"))))
        .andExpect(status().isForbidden());
```

It is fast, but notice what it skips: **your role converter never runs**, because you hand over the finished
authorities. The exercise's checks use a real Keycloak in Docker for exactly this reason. Use the fast tests for
rules, and at least one real token for the translation.

The four tests every protected endpoint deserves:

| Who | Expected |
|---|---|
| Nobody (no token) | 401 |
| The wrong role | 403 |
| The right role, **somebody else's data** | 403 (or 404) |
| The right role, own data | 200 |

Most teams write the last one. The third one is the one that ends up in the newspaper.

## Say it in your own words

1. Why does `@RestControllerAdvice` not format the 401 of a missing token? (5.2)
2. When is it safe to disable CSRF, and when not? (5.3)
3. The token contains the role, and you still get 403. What do you check first? (5.4)
4. Why can a role not protect Tom's card from Mia? (5.6)
5. What does a test with `jwt().authorities(...)` **not** prove? (5.8)

Now do **steps 3 to 6** of [EXERCISE.md](../EXERCISE.md). Then go back to [COURSE.md](../COURSE.md) for the
interview questions.
