# L02 — API-first and security with Keycloak: course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the small examples.
> Tools: OpenAPI 3.1, OpenAPI Generator, Spring Security (OAuth2 resource server), Keycloak,
> contract testing.

## 1. Why it exists

**API-first** means the API contract (an OpenAPI file) is written and agreed *before* the code. In a
bank, the same account API is used by the mobile app, the web portal, partners (PSD2 open banking)
and other internal teams. If each team reads the Java code to guess the JSON, they break each other.
With API-first:

- front-end and back-end teams work in parallel from the same file;
- server interfaces and client code are **generated**, so the code cannot drift from the contract;
- **contract tests** prove every response still matches the file, in CI, on every change.

**Security** in banking is not optional: a customer must see only their own accounts, staff only what
their role allows, and every request must carry a token the bank can verify. The standard is
**OAuth 2.0 + OpenID Connect (OIDC)**, with an identity provider such as **Keycloak** (open source,
very common in European banks and public sector) issuing signed **JWT** access tokens. Your Spring
service is a **resource server**: it never sees passwords, it only checks tokens.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| OpenAPI | A YAML/JSON description of an HTTP API: paths, parameters, request/response schemas, security. Version 3.1 uses JSON Schema |
| `operationId` | Unique name of an operation; the generator turns it into a Java method name |
| `$ref` | A reference to a reusable schema or response, e.g. `#/components/schemas/Account` |
| OpenAPI Generator | Tool that creates server interfaces (`interfaceOnly`) or clients from the contract |
| Contract test | A test that checks real requests/responses against the contract |
| OAuth 2.0 | Protocol for delegated access: a client gets an **access token** from an **authorization server** to call a **resource server** |
| OIDC | Identity layer on top of OAuth 2.0: adds the ID token and user info (who the user is) |
| JWT | JSON Web Token: `header.payload.signature`, base64url. The payload holds **claims** (`iss`, `sub`, `exp`, roles…) |
| JWK / JWKS | The public keys of the issuer, at a well-known URL, used to verify the token signature |
| Realm | A Keycloak tenant: its own users, roles and clients. Here: `ledgerflow` |
| Client | An application registered in Keycloak. Here: `ledgerflow-portal` (the Angular app, public client) |
| Realm role | A role such as `customer` or `back-office`, put in the token under `realm_access.roles` |
| Authorization Code + PKCE | The secure login flow for browser apps (used in M02). The password grant used by the checks is for tests only |
| 401 vs 403 | 401 Unauthorized = no valid token (who are you?). 403 Forbidden = valid token, not allowed (I know you, no) |
| Problem details | RFC 9457 error body `application/problem+json` with `type`, `title`, `status`, `detail` |

## 3. How it works

```mermaid
sequenceDiagram
    participant U as Céline (browser)
    participant P as Portal (Angular)
    participant K as Keycloak (realm ledgerflow)
    participant A as Accounts API (Spring resource server)
    U->>P: open portal
    P->>K: Authorization Code + PKCE login
    K-->>P: access token (JWT, signed, roles + customer_id)
    P->>A: GET /api/v1/me/accounts  Authorization: Bearer <JWT>
    A->>K: (first time) fetch JWKS public keys
    A->>A: verify signature, issuer, expiry; map roles; check ownership
    A-->>P: 200 [ACC-000001, ACC-000002]
```

A decoded access token from the lab realm looks like this (shortened):

```json
{
  "iss": "http://localhost:8180/realms/ledgerflow",
  "sub": "4c1f…",
  "exp": 1766400000,
  "preferred_username": "celine",
  "realm_access": { "roles": ["customer", "default-roles-ledgerflow"] },
  "customer_id": "CUS-00001"
}
```

Spring does **not** understand `realm_access.roles` by default: it maps the `scope` claim to
`SCOPE_…` authorities. You write a converter that turns Keycloak roles into `ROLE_CUSTOMER` and
`ROLE_BACK_OFFICE`. Ownership ("is ACC-000003 Céline's account?") is not a role: it is a rule on
data, checked in your service using the `customer_id` claim.

## 4. Annotated examples

### 4.1 Generating the server interface (Gradle)

```kotlin
plugins {
    id("org.openapi.generator") version "7.28.0"
}

openApiGenerate {
    generatorName = "spring"
    inputSpec = layout.projectDirectory.file("openapi/accounts.yaml")
    outputDir = layout.buildDirectory.dir("generated/openapi")
    apiPackage = "io.github.oussamasghaer.labs.l02.api"
    modelPackage = "io.github.oussamasghaer.labs.l02.api.model"
    configOptions = mapOf(
        "interfaceOnly" to "true",        // you implement it; no generated controller
        "useSpringBoot3" to "true",       // jakarta.* imports (also right for Boot 4)
        "useTags" to "true",              // tag "Accounts" -> AccountsApi
        "openApiNullable" to "false",
        "skipDefaultInterface" to "true"
    )
}
sourceSets { main { java.srcDir(layout.buildDirectory.dir("generated/openapi/src/main/java")) } }
tasks.compileJava { dependsOn(tasks.openApiGenerate) }
```

Then your controller only implements the interface; mappings come from the contract:

```java
@RestController
class AccountsController implements AccountsApi {
    @Override
    public ResponseEntity<Account> getAccount(String accountId) { … }
}
```

Generated code may need `jakarta.validation`, `swagger-annotations` and Jackson nullable
dependencies: read the compile errors, add exactly what is missing, pin versions.

### 4.2 Resource server configuration

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: http://localhost:8180/realms/ledgerflow   # discovery + JWKS + iss check
```

```java
@Configuration
@EnableMethodSecurity
class SecurityConfig {
    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/api/v1/me/**").hasRole("CUSTOMER")
                .anyRequest().authenticated())
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(keycloakRoles())))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable())   // stateless bearer-token API, no cookies
            .build();
    }
}
```

Your `keycloakRoles()` converter reads `jwt.getClaimAsMap("realm_access").get("roles")` and maps
`back-office` → `ROLE_BACK_OFFICE`. Watch the dash: authority names are yours to choose, be consistent.

### 4.3 Method security and ownership

```java
@PreAuthorize("hasRole('BACK_OFFICE')")
public AccountPage listAccounts(int page, int size) { … }

public Account getAccount(String accountId, Jwt jwt) {
    Account account = repository.findById(accountId).orElseThrow(AccountNotFound::new);
    boolean staff = hasRole(jwt, "back-office");
    if (!staff && !account.customerId().equals(jwt.getClaimAsString("customer_id"))) {
        throw new AccessDeniedException("not your account");   // -> 403
    }
    return account;
}
```

Design question for the README: should a customer asking for an account that does not exist get 403
or 404? (Hint: 404 tells an attacker which account ids exist.)

### 4.4 Errors as problem details

```java
@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(AccountNotFound.class)
    ProblemDetail notFound(AccountNotFound e) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        p.setTitle("Account not found");
        return p;   // Content-Type: application/problem+json
    }
}
```

Also set `spring.mvc.problemdetails.enabled=true` so Spring's own errors (bad parameters) use the
same format.

### 4.5 A contract test

```java
var contract = OpenApiInteractionValidator.createForSpecificationUrl("openapi/accounts.yaml").build();
var report = contract.validateResponse("/api/v1/me/accounts", Request.Method.GET,
        SimpleResponse.Builder.status(200).withContentType("application/json").withBody(json).build());
assertThat(report.getMessages()).isEmpty();   // extra field, wrong type, bad pattern -> message
```

`additionalProperties: false` in the contract means an extra field in your JSON fails the test: the
contract is the truth, not your Java class.

## 5. Common mistakes

- **Editing generated code.** It is overwritten on the next build. Change the contract instead.
- **Trusting the token without checking the issuer.** `issuer-uri` checks `iss`; never accept tokens from any realm.
- **Roles not mapped.** `hasRole('CUSTOMER')` silently fails (403 for everyone) because Spring only sees `SCOPE_…` authorities.
- **Using roles for ownership.** "customer" says what kind of user; whether this account is theirs is a data rule.
- **401 vs 403 mixed up.** Missing/invalid token → 401 with `WWW-Authenticate: Bearer`. Valid but forbidden → 403.
- **CSRF disabled on a cookie-based app.** Fine for a stateless bearer API, wrong for server sessions with cookies.
- **Validation errors returned as 500.** The generator puts `@Validated` on `AccountsApi`, so a bad
  `size` throws `ConstraintViolationException`, which Spring turns into 500. Map it to a 400 problem
  detail in your `@RestControllerAdvice`.
- **Password grant in a real front end.** Deprecated by OAuth 2.1. Browser apps use Authorization Code + PKCE.

## 6. Interview questions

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

## 7. Further reading (in this order)

1. OpenAPI Specification 3.1: https://spec.openapis.org/oas/v3.1.0
2. OpenAPI Generator, Spring generator options: https://openapi-generator.tech/docs/generators/spring
3. Spring Security, OAuth2 resource server with JWT: https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html
4. Keycloak server administration guide (realms, clients, roles, mappers): https://www.keycloak.org/docs/latest/server_admin/
5. OWASP API Security Top 10 (2023): https://owasp.org/API-Security/editions/2023/en/0x11-t10/
6. RFC 9457 Problem Details: https://www.rfc-editor.org/rfc/rfc9457
