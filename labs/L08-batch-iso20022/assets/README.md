# L08 assets

Synthetic, derived from the LedgerFlow sample dataset (`data/sample/transactions.csv` and
`accounts.csv`, seed 42) by `make_assets.py` (Python 3, standard library only, `random.Random(42)`).
Fake people and accounts. Nothing here is real data. The ISO 20022 XSD is **not** included (see
EXERCISE.md "Before you start").

| File | Rows | What |
|---|---|---|
| `statements/camt053-<account>-<yyyymm>.xml` | 60 files, 502 `Ntry` | camt.053.001.14 statements of 20 current accounts (ACC-000012 … ACC-000038, the 9th to 28th current accounts) for Jan, Feb, Mar 2026, with the breaks below planted. Each file is valid against the official XSD and opening + entries = closing |
| `ledger-extract.csv` | 500 | The internal ledger for the same accounts and months: `account_id,iban,end_to_end_id,value_date,signed_amount_minor,currency` (credit to the customer > 0) |
| `expected-breaks.csv` | 39 | The known answer: `break_type,iban,end_to_end_id,bank_amount_minor,ledger_amount_minor,bank_value_date,ledger_value_date`, sorted by IBAN then EndToEndId; the missing side is empty |
| `malformed/camt053-ACC-000017-202602-resend.xml` | 1 file | A re-sent February statement cut at 60 % of its bytes: not well-formed XML |
| `make_assets.py` | | The script that wrote all of the above |

Planted breaks (39):

| Break | Count | How it was planted |
|---|---|---|
| `MISSING_IN_LEDGER` | 12 | A bank charge `BANKFEE-<account>-<yyyymm>` (1.50–14.99 EUR debit) added to the statement only |
| `MISSING_IN_BANK` | 10 | A ledger line left out of the statement |
| `AMOUNT_MISMATCH` | 9 | Statement amount 0.01–9.99 EUR larger in absolute value; includes `E2E-0000005148` (ACC-000038, March, the last file), which the restart check uses |
| `DATE_MISMATCH` | 8 | Statement value date 1 or 2 days later, same amount |

Counts to expect: 502 statement entries = 500 ledger lines − 10 missing in bank + 12 bank charges;
463 entries match exactly.

Regenerate (same bytes):

```bash
python labs/L08-batch-iso20022/assets/make_assets.py --data ../ledgerflow/data/sample --out labs/L08-batch-iso20022/assets
```
