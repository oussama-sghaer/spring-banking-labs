# L06 assets

Synthetic, derived from the LedgerFlow sample dataset (`data/sample/transactions.csv`, seed 42).
Fake people and accounts. Nothing here is real data.

| File | Rows | What |
|---|---|---|
| `accounts.csv` | 326 | `account_id,balance_minor`: every customer EUR account with its booked balance (sum of credits minus debits) |
| `deposits.csv` | 1,000 | `line,accountId,idempotencyKey,amountMinor,expectedReplay`: 900 distinct deposits plus 100 planted retries that reuse an earlier `Idempotency-Key` with the same body |

Load the accounts into the compose PostgreSQL after your Flyway migration ran:

```bash
docker compose exec -T postgres psql -U lab -d accounts -c "\copy account(id, balance_minor) from stdin with csv header" < assets/accounts.csv
```

Replay `deposits.csv` in order (each row: `POST /api/v1/accounts/{accountId}/deposits` with header
`Idempotency-Key: {idempotencyKey}` and body `{"amountMinor": amountMinor}`), one client id per
row or slower than 20 requests a minute per client, or the rate limiter answers 429.

Expected results on a fresh database:

| What | Expected |
|---|---|
| Rows answered with `Idempotent-Replayed: true` | 100 (the rows with `expectedReplay = true`) |
| Rows in table `deposit` | 900 |
| `select sum(balance_minor) from account` before the replay | 721,130,631 |
| same, after the replay | 813,303,019 (900 deposits = 92,172,388) |
| Redis keys `idem:*` after the replay | 900, each with a TTL of about 86,400 s |
