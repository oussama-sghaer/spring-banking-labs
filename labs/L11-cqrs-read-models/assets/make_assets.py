"""Builds the L11 event stream fixture from the LedgerFlow sample dataset (standard library only).

    python labs/L11-cqrs-read-models/assets/make_assets.py --data ../ledgerflow/data/sample --out labs/L11-cqrs-read-models/assets

Deterministic (random.Random(42)): same input, same bytes. Accounts ACC-000041 ... ACC-000060.
"""
import argparse
import csv
import json
import random
import re
import uuid
from datetime import datetime
from pathlib import Path

ACCOUNTS = [f"ACC-{i:06d}" for i in range(41, 61)]
DUPLICATE_RATE = 0.03      # at-least-once delivery: some events arrive twice
REVERSALS = 12
MONTHLY_ACCOUNTS = ["ACC-000048", "ACC-000051"]   # expected-monthly.csv (aggregation check)
SEARCH_CASES = [           # (case_id, q, accountId or "")
    ("rent-one-account", "rent", "ACC-000048"),
    ("salary-february", "salary 02/2026", ""),
    ("restaurants-one-account", "restaurants", "ACC-000051"),
    ("counterparty", "morel", ""),
    ("loan-repayment", "loan repayment", ""),
    ("nothing", "bitcoin", ""),
]


def tokens(text: str) -> set[str]:
    """What Elasticsearch's standard analyzer keeps for these strings: lower-case word characters."""
    return set(re.findall(r"\w+", text.lower()))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--data", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    rng = random.Random(42)

    with open(args.data / "accounts.csv", encoding="utf-8", newline="") as f:
        accounts = [a for a in csv.DictReader(f) if a["account_id"] in ACCOUNTS]
    with open(args.data / "transactions.csv", encoding="utf-8", newline="") as f:
        transactions = [t for t in csv.DictReader(f)
                        if t["debit_account"] in ACCOUNTS or t["credit_account"] in ACCOUNTS]

    events = []
    for a in accounts:
        events.append(("AccountOpened", a["opened_on"] + "T00:00:00Z", {
            "accountId": a["account_id"], "customerId": a["customer_id"], "iban": a["iban"],
            "currency": a["currency"], "name": a["name"]}))
    booked = []
    for t in transactions:
        data = {"paymentId": "PAY-" + t["transaction_id"][3:], "entryId": str(uuid.UUID(int=rng.getrandbits(128), version=4)),
                "debitAccount": t["debit_account"], "creditAccount": t["credit_account"],
                "amountMinor": int(t["amount_minor"]), "currency": t["currency"], "bookedAt": t["booked_at"] + "Z",
                "description": t["description"], "counterpartyName": t["counterparty_name"]}
        booked.append(data)
        events.append(("PaymentBooked", data["bookedAt"], data))
    reversed_ids = set()
    for data in sorted(rng.sample(booked[len(booked) // 4:], REVERSALS), key=lambda d: d["bookedAt"]):
        reversed_ids.add(data["paymentId"])
        events.append(("PaymentReversed", data["bookedAt"].replace("Z", ".500Z"), {
            "paymentId": data["paymentId"], "reversalEntryId": str(uuid.UUID(int=rng.getrandbits(128), version=4)),
            "reason": "clearing rejected"}))
    # Sort on the parsed instant: as strings, "...:24.500Z" sorts before "...:24Z" and a reversal would precede its booking.
    events.sort(key=lambda e: (datetime.fromisoformat(e[1].replace("Z", "+00:00")), e[0] != "AccountOpened"))

    stream = []
    for seq, (etype, at, data) in enumerate(events, start=1):
        stream.append({"eventId": f"EVT-{seq:06d}", "sequence": seq, "type": etype, "occurredAt": at, "data": data})
    delivered = []
    for e in stream:
        delivered.append(e)
        if e["type"] != "AccountOpened" and rng.random() < DUPLICATE_RATE:
            delivered.append(e)                     # redelivered right after (consumer crashed before commit)
    replay = rng.sample(stream, 50)

    def write_jsonl(name, rows):
        with open(args.out / name, "w", encoding="utf-8", newline="\n") as f:
            for r in rows:
                f.write(json.dumps(r, ensure_ascii=False, separators=(",", ":")) + "\n")

    write_jsonl("events.jsonl", delivered)
    write_jsonl("replay-batch.jsonl", sorted(replay, key=lambda e: e["sequence"]))

    lines = []                                      # statement lines of the 20 accounts
    for d in booked:
        for account_id, sign in ((d["creditAccount"], 1), (d["debitAccount"], -1)):
            if account_id in ACCOUNTS:
                lines.append({"lineId": f'{d["paymentId"]}:{account_id}', "accountId": account_id, "amountMinor": sign * d["amountMinor"],
                              "reversed": d["paymentId"] in reversed_ids, "month": d["bookedAt"][:7], "text": d["description"] + " " + d["counterpartyName"]})

    with open(args.out / "expected-accounts.csv", "w", encoding="utf-8", newline="\n") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["account_id", "customer_id", "iban", "balance_minor", "transaction_count", "reversed_count"])
        for a in accounts:
            mine = [x for x in lines if x["accountId"] == a["account_id"]]
            live = [x for x in mine if not x["reversed"]]
            w.writerow([a["account_id"], a["customer_id"], a["iban"], sum(x["amountMinor"] for x in live), len(live),
                        len(mine) - len(live)])

    with open(args.out / "expected-search.csv", "w", encoding="utf-8", newline="\n") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["case_id", "q", "account_id", "total", "line_ids"])
        for case_id, q, account_id in SEARCH_CASES:
            hits = sorted(x["lineId"] for x in lines if not x["reversed"] and tokens(q) <= tokens(x["text"])
                          and (not account_id or x["accountId"] == account_id))
            w.writerow([case_id, q, account_id, len(hits), ";".join(hits)])

    with open(args.out / "expected-monthly.csv", "w", encoding="utf-8", newline="\n") as f:
        w = csv.writer(f, lineterminator="\n")             # aggregation pipeline answer, reversed lines excluded
        w.writerow(["account_id", "month", "in_minor", "out_minor", "count"])
        for account_id in MONTHLY_ACCOUNTS:
            live = [x for x in lines if x["accountId"] == account_id and not x["reversed"]]
            for month in sorted({x["month"] for x in live}):
                m = [x["amountMinor"] for x in live if x["month"] == month]
                w.writerow([account_id, month, sum(a for a in m if a > 0), -sum(a for a in m if a < 0), len(m)])

    with open(args.out / "fixture-stats.txt", "w", encoding="utf-8", newline="\n") as f:
        f.write(f"events (unique) {len(stream)}\nevents delivered (with duplicates) {len(delivered)}\n"
                f"duplicates {len(delivered) - len(stream)}\naccounts {len(accounts)}\npayments booked {len(booked)}\n"
                f"payments reversed {len(reversed_ids)}\nstatement lines {len(lines)}\n"
                f"statement lines not reversed {sum(1 for x in lines if not x['reversed'])}\nreplay batch {len(replay)}\n")


if __name__ == "__main__":
    main()
