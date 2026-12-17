"""Builds the L10 assets from the LedgerFlow sample dataset (seed 42 output, standard library only).

    python labs/L10-api-styles/assets/make_assets.py --data ../ledgerflow/data/sample --out labs/L10-api-styles/assets

Deterministic: same input, same bytes. Accounts ACC-000001 ... ACC-000010 and every transaction that
touches one of them. Amounts are signed from the account's point of view (money in > 0).
"""
import argparse
import csv
from pathlib import Path

ACCOUNTS = [f"ACC-{i:06d}" for i in range(1, 11)]


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--data", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()

    with open(args.data / "accounts.csv", encoding="utf-8", newline="") as f:
        accounts = [a for a in csv.DictReader(f) if a["account_id"] in ACCOUNTS]
    with open(args.data / "transactions.csv", encoding="utf-8", newline="") as f:
        transactions = list(csv.DictReader(f))

    lines = []
    for t in transactions:
        for account_id, sign in ((t["credit_account"], 1), (t["debit_account"], -1)):
            if account_id in ACCOUNTS:
                lines.append([t["transaction_id"], account_id, t["booked_at"], t["value_date"], t["type"],
                              sign * int(t["amount_minor"]), t["currency"], t["counterparty_name"], t["description"]])
    lines.sort(key=lambda line: (line[1], line[2], line[0]))

    with open(args.out / "accounts.csv", "w", encoding="utf-8", newline="\n") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["account_id", "customer_id", "iban", "currency", "account_type", "name"])
        for a in accounts:
            w.writerow([a["account_id"], a["customer_id"], a["iban"], a["currency"], a["account_type"], a["name"]])

    with open(args.out / "transactions.csv", "w", encoding="utf-8", newline="\n") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["transaction_id", "account_id", "booked_at", "value_date", "type", "amount_minor", "currency",
                    "counterparty_name", "description"])
        w.writerows(lines)

    with open(args.out / "expected.csv", "w", encoding="utf-8", newline="\n") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["account_id", "customer_id", "transaction_count", "balance_minor", "first_transaction_id",
                    "last_transaction_id"])
        for a in accounts:
            mine = [line for line in lines if line[1] == a["account_id"]]
            w.writerow([a["account_id"], a["customer_id"], len(mine), sum(line[5] for line in mine),
                        mine[0][0], mine[-1][0]])


if __name__ == "__main__":
    main()
