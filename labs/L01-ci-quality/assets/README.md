# L01 assets

- `accounts-sample.csv`: the 20 customer accounts the `account-lookup` service serves (copied from
  `ledgerflow/data/sample/accounts.csv`, seed 42). The service reads its own copy in `src/main/resources`.
- The planted vulnerability is a dependency, not a file: `commons-text:1.9` in `build.gradle.kts`.
