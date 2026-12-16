# L02 assets

- `../openapi/accounts.yaml`: the contract (source of truth for code and checks).
- `../keycloak/ledgerflow-realm.json`: realm export with roles `customer` and `back-office`, public
  client `ledgerflow-portal` (PKCE; password grant enabled for tests only), a `customer_id` claim
  mapper, and three test users with the dummy password `lab02-password`.
- `../src/main/resources/accounts.csv`: the same 20 sample accounts as L01 (seed 42 dataset).
