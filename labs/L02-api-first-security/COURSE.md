# L02 — API-first and security with Keycloak: course

> Start here. About 3 h 30 in total, with a lot of typing. You need basic Java and
> [L01, chapters 1 and 2](../L01-ci-quality/COURSE.md) (beans, injection, `@RestController`).

## The story

The bank wants to open its account API to a mobile app, a website and partner companies. Three things must be
true. Everybody agrees on what the API looks like. When something goes wrong, the answer helps. And Céline can
never, ever see Alexandre's accounts.

You learn all of it first in a café, where a mistake costs a coffee. Then you build the bank's version alone.

## The chapters

| # | Chapter | After it you can | Time |
|---|---|---|---|
| 1 | [Build a small REST API, properly](course/01-build-a-small-rest-api.md) | Design URLs, DTOs, layers and pages | 45 min |
| 2 | [When things go wrong: validation and the error API](course/02-validation-and-errors.md) | Turn any failure into a clear, standard answer | 50 min |
| 3 | [The contract comes first](course/03-the-contract-comes-first.md) | Read OpenAPI, generate code, test the promise | 35 min |
| | *Do steps 1 and 2 of [EXERCISE.md](EXERCISE.md)* | | |
| 4 | [Who are you? Tokens, OAuth 2.0 and Keycloak](course/04-who-are-you.md) | Explain a JWT and a login without hand-waving | 40 min |
| 5 | [What are you allowed to do? Spring Security](course/05-what-are-you-allowed-to-do.md) | Protect an API, and find out why you get a 403 | 45 min |
| | *Do steps 3 to 6 of [EXERCISE.md](EXERCISE.md)* | | |

## How to use it

- **Type the café code**, do not copy it. Your fingers remember things your eyes skip.
- **Predict first.** Answer every question before you open the hidden part.
- **Delete the `cafe` package before the exercise.** Its error handler would also act on your bank code.
- The café never shows the bank's solution. Where the bank is different, the chapter tells you *what* is
  different and leaves the *how* to you.

## When you are stuck in the exercise

| Symptom | Go to |
|---|---|
| 500 where you expected 400 for a bad `size` | Chapter 2, trap 2 |
| 500 where you expected 403 | Chapter 2, trap 1 |
| `DrinksApi` or `AccountsApi` cannot be found | Chapter 3, section 3.4 |
| The contract check complains about an extra or missing field | Chapter 3, section 3.2 |
| 401 with a token that looks fine | Chapter 5, section 5.7 |
| 403 for everybody | Chapter 5, section 5.4 |
| A customer can read somebody else's account | Chapter 5, section 5.6 |

## Interview questions

1. **What does API-first give a team?** One agreed contract, parallel work, generated code that cannot drift, contract tests in CI, documentation for free.
2. **What is the difference between OAuth 2.0 and OpenID Connect?** OAuth 2.0 is delegated authorization (access tokens); OIDC adds authentication: ID token and user info.
3. **How does a resource server validate a JWT?** Verifies the signature with the issuer's JWKS public key, then `iss`, `exp`/`nbf`, optionally `aud`; then maps claims to authorities.
4. **Why Authorization Code + PKCE for an Angular app?** The app cannot keep a secret; PKCE binds the code to the app instance so a stolen code is useless.
5. **401 or 403?** 401: not authenticated (no or bad token). 403: authenticated, not authorised.
6. **How do you map Keycloak roles in Spring Security?** A `JwtAuthenticationConverter` with a custom authorities converter reading `realm_access.roles` (or `resource_access.<client>.roles`).
7. **How do you stop customers reading other customers' accounts?** Ownership check in the service with a claim from the token (`customer_id`), tested explicitly (this is OWASP API Security #1: Broken Object Level Authorization).
8. **What is a contract test and how is it different from an integration test?** It checks the shape and rules of messages against the agreed contract, not the business result.
9. **How do you version an API?** In the path (`/api/v1`) or a header; never break v1, add v2 next to it, deprecate with dates.
10. **What is RFC 9457?** The standard JSON error format `application/problem+json` (replaces RFC 7807).

## Further reading (in this order)

1. OpenAPI Specification 3.1: https://spec.openapis.org/oas/v3.1.0
2. OpenAPI Generator, Spring generator options: https://openapi-generator.tech/docs/generators/spring
3. Spring Security, OAuth2 resource server with JWT: https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html
4. Keycloak server administration guide (realms, clients, roles, mappers): https://www.keycloak.org/docs/latest/server_admin/
5. OWASP API Security Top 10 (2023): https://owasp.org/API-Security/editions/2023/en/0x11-t10/
6. RFC 9457 Problem Details: https://www.rfc-editor.org/rfc/rfc9457
