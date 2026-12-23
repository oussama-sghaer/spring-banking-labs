# L02 — API-first and security with Keycloak: exercise

## Goal

Generate the accounts API from `openapi/accounts.yaml`, implement it over the 20 sample accounts, and
protect it with Keycloak: customers read only their own accounts, back-office staff read everything,
and every response matches the contract.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Ports: this lab and the LedgerFlow stack use the same host ports (8180, 9092). Run
  `docker compose down` in the other one first, or `up` fails with "port is already allocated".
- Read `COURSE.md` and chapters 1 to 3 (`course/`). Chapters 4 and 5 belong to steps 3 to 6. Delete your `cafe` package first.
- Docker Desktop running. `docker compose up -d` here starts Keycloak on http://localhost:8180
  (admin console login admin/admin, local only). Look at realm `ledgerflow`: roles, client
  `ledgerflow-portal`, users and the `customer_id` mapper.
- Test users (dummy passwords for this local lab only): `celine` (customer CUS-00001, accounts
  ACC-000001 and ACC-000002), `alexandre` (customer CUS-00002, ACC-000003), `agent` (back-office).
  Password for all three: `lab02-password`.
- Get a token (paste it into a local JWT decoder, never an online one for real tokens):
  `curl -d "grant_type=password&client_id=ledgerflow-portal&username=celine&password=lab02-password" http://localhost:8180/realms/ledgerflow/protocol/openid-connect/token`
- Run the checks: `./gradlew :L02-api-first-security:test`. 10 checks fail. The checks start their
  own Keycloak with Testcontainers, so the compose one is only for you to explore.

## Steps

1. **Generate the API.** Add the `org.openapi.generator` plugin (7.28.0) to this lab's
   `build.gradle.kts`, `interfaceOnly`, `apiPackage = io.github.oussamasghaer.labs.l02.api`,
   `modelPackage = io.github.oussamasghaer.labs.l02.api.model`, `useTags = true` (so the interface is
   `AccountsApi`). Wire the generated sources into `main` and make `compileJava` depend on generation.
2. **Implement it.** A repository reading `src/main/resources/accounts.csv` (already provided) and a
   controller implementing `AccountsApi`. Pagination: `page` is zero-based, sorted by `accountId`.
   Errors as RFC 9457 problem details (404 unknown account, 400 bad `page`/`size`).
3. **Resource server.** Add `spring-boot-starter-oauth2-resource-server` (and
   `spring-boot-starter-security` if needed), set `issuer-uri` in `application.yml` to the compose
   Keycloak, stateless, no sessions. Missing or invalid token → 401.
4. **Roles and ownership.** Map `realm_access.roles` to `ROLE_CUSTOMER` / `ROLE_BACK_OFFICE`.
   `/me/accounts` is for customers; `GET /accounts` (list) for back-office; `GET /accounts/{id}` for
   back-office or the owning customer (compare with the `customer_id` claim) → otherwise 403.
5. **Contract.** Make sure every response passes the contract (no extra fields!).
6. **Try it by hand** with curl and the compose Keycloak, and write the results in `README.md`.

## Done when

- [ ] `./gradlew :L02-api-first-security:test` passes: 10 checks, 0 failures.
- [ ] `README.md` explains your 403-or-404 choice for customers asking for unknown accounts.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Token size in bytes and its claims | decode a token from the compose Keycloak |
| First request vs next requests latency (JWKS fetch is cached) | `curl -w "%{time_total}"` three times |
| Number of generated files and lines | `build/generated/openapi` |

## Stretch goals

- Generate a TypeScript Angular client from the same contract (`typescript-angular` generator) for M02.
- Add `aud` validation: create an audience mapper for `ledgerflow-api` and reject tokens without it.
- Add a `springdoc-openapi` Swagger UI that serves the contract file itself (not a regenerated one).

## How to verify

The checks start red. Expected first failures include:
`ContractCheck > controller_should_implement_the_generated_interface() FAILED ... ClassNotFoundException: io.github.oussamasghaer.labs.l02.api.AccountsApi`
and `SecurityCheck > should_reject_requests_without_a_token() FAILED ... expected: 401 but was: 404`.
