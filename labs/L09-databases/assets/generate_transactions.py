"""Writes the L09 load file: N synthetic transactions (default 1,000,000) as CSV, deterministic (seed 42).

Why: index tuning only shows up on a table big enough for the optimiser to care. The file is about
75 MB, so it is generated into assets/raw/ (git-ignored), never committed. Standard library only.

Usage: python generate_transactions.py [--rows 1000000] [--accounts 20000] [--out raw/transactions-1m.csv]
Columns: transaction_id,account_id,booked_at,amount_minor,currency,description (booked_at in UTC, 2025-2026)
"""
import argparse
import csv
import random
from datetime import datetime, timedelta
from pathlib import Path

START = datetime(2025, 1, 1)
SECONDS = 2 * 365 * 24 * 3600
KINDS = [("CARD", -1, 500, 15_000, "Card purchase"), ("SEPA_OUT", -1, 2_000, 250_000, "SEPA transfer"),
         ("SEPA_IN", 1, 5_000, 450_000, "Incoming transfer"), ("FEE", -1, 200, 1_500, "Account fee"),
         ("SALARY", 1, 150_000, 650_000, "Salary")]
WEIGHTS = [55, 15, 15, 10, 5]


def rows(count: int, accounts: int, rng: random.Random):
    for n in range(1, count + 1):
        kind, sign, low, high, text = rng.choices(KINDS, WEIGHTS)[0]
        # A few busy accounts and many quiet ones: realistic skew, and what makes an index matter.
        account = int(accounts * rng.random() ** 2) + 1
        booked = START + timedelta(seconds=rng.randrange(SECONDS), milliseconds=rng.randrange(1000))
        yield [f"TX-{n:08d}", f"ACC-{account:06d}", booked.isoformat(timespec="milliseconds"),
               sign * rng.randrange(low, high), "EUR", f"{text} {kind.lower()}"]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--rows", type=int, default=1_000_000)
    parser.add_argument("--accounts", type=int, default=20_000)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--out", type=Path, default=Path(__file__).resolve().parent / "raw" / "transactions-1m.csv")
    args = parser.parse_args()
    args.out.parent.mkdir(parents=True, exist_ok=True)
    with args.out.open("w", encoding="utf-8", newline="") as fh:
        writer = csv.writer(fh, lineterminator="\n")
        writer.writerow(["transaction_id", "account_id", "booked_at", "amount_minor", "currency", "description"])
        writer.writerows(rows(args.rows, args.accounts, random.Random(args.seed)))
    print(f"{args.rows} transactions written to {args.out}")


if __name__ == "__main__":
    main()
