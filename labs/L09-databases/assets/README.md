# L09 assets

Synthetic. Nothing here is real data. The checks create their own rows; this folder only holds the
generator for the 1-million-row tuning load.

| File | What |
|---|---|
| `generate_transactions.py` | Python 3, standard library only, seed 42. Writes `raw/transactions-1m.csv` (git-ignored, ~78 MB, ~8 s) |
| `raw/transactions-1m.csv` | **Not committed.** `transaction_id,account_id,booked_at,amount_minor,currency,description`; `booked_at` is UTC without a zone suffix, milliseconds included |

```bash
python labs/L09-databases/assets/generate_transactions.py            # 1,000,000 rows, 20,000 accounts
python labs/L09-databases/assets/generate_transactions.py --rows 1000 --out labs/L09-databases/assets/raw/small.csv
```

Known numbers for the default file (seed 42):

| What | Value |
|---|---|
| Rows / accounts | 1,000,000 / 20,000 (skewed: low account numbers are busy) |
| Busiest account | `ACC-000001`: 7,071 transactions |
| Quiet account used in EXERCISE | `ACC-000042`: 531 transactions |
| Sum of `amount_minor` | 30,896,587,547 |
| Period | 2025-01-01 to 2026-12-31 |

## Loading it (compose mounts `assets/raw` at `/load` in every database container)

Create the table first (your `V1__transactions.sql`, without the index for the "before" numbers).
In Git Bash run `export MSYS_NO_PATHCONV=1` first.

```bash
# PostgreSQL (~11 s, checked 2026-12-17)
docker compose exec -T postgres psql -U lab -d bank -c "\copy transactions from '/load/transactions-1m.csv' with (format csv, header true)"

# MySQL (~9 s, checked 2026-12-17; the compose server runs with --local-infile=1)
docker compose exec -T mysql mysql --local-infile=1 -ulab -plab-local bank -e "load data local infile '/load/transactions-1m.csv' into table transactions fields terminated by ',' lines terminated by '\n' ignore 1 lines"

# Oracle (external table + insert /*+ append */, ~9 s, checked 2026-12-17). Once, as SYSTEM:
docker compose exec -T oracle bash -c "echo \"create directory load_dir as '/load'; grant read, write on directory load_dir to lab;\" | sqlplus -s system/lab-local@FREEPDB1"
#   then as lab (sqlplus lab/lab-local@FREEPDB1):
#   create table transactions_ext (transaction_id varchar2(64), account_id varchar2(20), booked_at varchar2(30),
#     amount_minor number(19), currency varchar2(3), description varchar2(140))
#     organization external (type oracle_loader default directory load_dir
#       access parameters (records delimited by newline skip 1 nologfile nobadfile fields terminated by ',' missing field values are null)
#       location ('transactions-1m.csv'));
#   insert /*+ append */ into transactions select transaction_id, account_id,
#     to_timestamp(booked_at, 'YYYY-MM-DD"T"HH24:MI:SS.FF3'), amount_minor, currency, description from transactions_ext;
#   commit;

# SQL Server (only after you accepted the licence; not run by the builder, see EXERCISE.md)
#   /opt/mssql-tools18/bin/sqlcmd -C -S localhost -U sa -P Lab-local-1 -Q "create database bank"
#   bulk insert bank.dbo.transactions from '/load/transactions-1m.csv'
#     with (format = 'CSV', firstrow = 2, fieldterminator = ',', rowterminator = '0x0a', codepage = '65001');
#   (booked_at is ISO 8601 with a 'T': datetime2 accepts it in bulk insert; if not, load into a staging table of nvarchar and convert)
```
