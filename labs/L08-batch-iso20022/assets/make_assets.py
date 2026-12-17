"""Builds the L08 assets: camt.053.001.14 statements with planted breaks, the internal ledger
extract they must be reconciled against, the known-answer expected-breaks.csv and one truncated
statement.

Why: a reconciliation job is only testable against a known answer. The breaks are planted here,
with a fixed seed, so the expected result is known before any Java code exists.

Input: the LedgerFlow sample dataset (seed 42), i.e. ledgerflow/data/sample. Standard library only.
Usage: python make_assets.py --data ../../../../ledgerflow/data/sample --out .
"""
import argparse
import csv
import random
import shutil
import xml.etree.ElementTree as ET
from datetime import date, timedelta
from pathlib import Path

SEED = 42
NS = "urn:iso:std:iso:20022:tech:xsd:camt.053.001.14"
HOME_BIC = "LDGFFRPPXXX"
MONTHS = [(date(2026, 1, 1), date(2026, 1, 31)), (date(2026, 2, 1), date(2026, 2, 28)), (date(2026, 3, 1), date(2026, 3, 31))]
FIRST_ACCOUNT, ACCOUNTS = 8, 20      # LedgerFlow M06 uses the first 8 current accounts; the lab takes the next 20
PLANTS = {"MISSING_IN_BANK": 10, "AMOUNT_MISMATCH": 9, "DATE_MISMATCH": 8, "MISSING_IN_LEDGER": 12}


def read_csv(path: Path) -> list[dict]:
    with path.open(encoding="utf-8", newline="") as fh:
        return list(csv.DictReader(fh))


def write_csv(path: Path, header: list[str], rows: list[list]) -> None:
    with path.open("w", encoding="utf-8", newline="") as fh:
        writer = csv.writer(fh, lineterminator="\n")
        writer.writerow(header)
        writer.writerows(rows)


def sub(parent: ET.Element, path: str, text: str | None = None, **attrs) -> ET.Element:
    node = parent
    for tag in path.split("/"):
        node = ET.SubElement(node, tag)
    if text is not None:
        node.text = text
    node.attrib.update(attrs)
    return node


def amount(minor: int) -> str:
    return f"{abs(minor) / 100:.2f}"


def balance(stmt: ET.Element, code: str, minor: int, day: date) -> None:
    bal = sub(stmt, "Bal")
    sub(bal, "Tp/CdOrPrtry/Cd", code)
    sub(bal, "Amt", amount(minor), Ccy="EUR")
    sub(bal, "CdtDbtInd", "CRDT" if minor >= 0 else "DBIT")
    sub(bal, "Dt/Dt", day.isoformat())


def statement_xml(acc: dict, first: date, last: date, opening: int, entries: list[dict]) -> bytes:
    created = f"{(last + timedelta(days=1)).isoformat()}T00:00:00"
    doc = ET.Element("Document", xmlns=NS)
    root = sub(doc, "BkToCstmrStmt")
    hdr = sub(root, "GrpHdr")
    sub(hdr, "MsgId", f"STMT-{acc['account_id']}-{first:%Y%m}")
    sub(hdr, "CreDtTm", created)
    stmt = sub(root, "Stmt")
    sub(stmt, "Id", f"{acc['account_id']}-{first:%Y%m}")
    sub(stmt, "CreDtTm", created)
    period = sub(stmt, "FrToDt")
    sub(period, "FrDtTm", f"{first.isoformat()}T00:00:00")
    sub(period, "ToDtTm", f"{last.isoformat()}T23:59:59")
    acct = sub(stmt, "Acct")
    sub(acct, "Id/IBAN", acc["iban"])
    sub(acct, "Ccy", "EUR")
    sub(acct, "Svcr/FinInstnId/BICFI", HOME_BIC)
    balance(stmt, "OPBD", opening, first)
    balance(stmt, "CLBD", opening + sum(e["amount"] for e in entries), last)
    for e in entries:
        ntry = sub(stmt, "Ntry")
        sub(ntry, "Amt", amount(e["amount"]), Ccy="EUR")
        sub(ntry, "CdtDbtInd", "CRDT" if e["amount"] > 0 else "DBIT")
        sub(ntry, "Sts/Cd", "BOOK")
        sub(ntry, "BookgDt/Dt", e["booking_date"])
        sub(ntry, "ValDt/Dt", e["value_date"])
        sub(ntry, "BkTxCd/Prtry/Cd", e["type"])
        details = sub(ntry, "NtryDtls/TxDtls")
        sub(details, "Refs/EndToEndId", e["e2e"])
        if e["description"]:
            sub(details, "RmtInf/Ustrd", e["description"][:140])
    ET.indent(doc)
    return ET.tostring(doc, encoding="utf-8", xml_declaration=True)


def ledger_lines(data: Path) -> tuple[list[dict], dict]:
    """Every booked movement of the chosen accounts, signed from the customer's view (credit > 0)."""
    current = [a for a in read_csv(data / "accounts.csv") if a["account_type"] == "CURRENT"]
    chosen = current[FIRST_ACCOUNT:FIRST_ACCOUNT + ACCOUNTS]
    ids = {a["account_id"]: a for a in chosen}
    lines = {a["account_id"]: [] for a in chosen}
    for tx in read_csv(data / "transactions.csv"):
        for side, sign in (("credit_account", 1), ("debit_account", -1)):
            if tx[side] in ids and tx["status"] == "BOOKED":
                lines[tx[side]].append({"e2e": tx["end_to_end_id"], "amount": sign * int(tx["amount_minor"]),
                                        "value_date": tx["value_date"], "booking_date": tx["value_date"],
                                        "type": tx["type"], "description": tx["description"]})
    return chosen, lines


def plant(chosen: list[dict], lines: dict, rng: random.Random) -> tuple[dict, list[list]]:
    """Copies the ledger lines into bank entries and plants the breaks. Returns entries and breaks."""
    bank = {a: [dict(l) for l in ls] for a, ls in lines.items()}
    iban = {a["account_id"]: a["iban"] for a in chosen}
    breaks = []
    candidates = [(a, i) for a in bank for i in range(len(bank[a]))]
    # The restart check needs a bank-side break late in the run: the last file read (last account, March).
    last = chosen[-1]["account_id"]
    march = [i for i, e in enumerate(bank[last]) if e["value_date"] >= "2026-03-01"]
    forced = (last, march[len(march) // 2])
    picked = [forced] + rng.sample([c for c in candidates if c != forced], sum(PLANTS.values()) - PLANTS["MISSING_IN_LEDGER"] - 1)
    kinds = ["AMOUNT_MISMATCH"] * PLANTS["AMOUNT_MISMATCH"] + ["DATE_MISMATCH"] * PLANTS["DATE_MISMATCH"] + ["MISSING_IN_BANK"] * PLANTS["MISSING_IN_BANK"]
    removed = set()
    for (acc, i), kind in zip(picked, kinds):
        e = bank[acc][i]
        ledger = lines[acc][i]
        if kind == "AMOUNT_MISMATCH":
            delta = rng.randrange(1, 1000)
            e["amount"] = e["amount"] + delta if e["amount"] > 0 else e["amount"] - delta
            breaks.append([kind, iban[acc], e["e2e"], e["amount"], ledger["amount"], e["value_date"], ledger["value_date"]])
        elif kind == "DATE_MISMATCH":
            e["value_date"] = (date.fromisoformat(e["value_date"]) + timedelta(days=rng.choice([1, 2]))).isoformat()
            breaks.append([kind, iban[acc], e["e2e"], e["amount"], ledger["amount"], e["value_date"], ledger["value_date"]])
        else:
            removed.add((acc, i))
            breaks.append([kind, iban[acc], e["e2e"], "", ledger["amount"], "", ledger["value_date"]])
    bank = {a: [e for i, e in enumerate(es) if (a, i) not in removed] for a, es in bank.items()}
    fee_months = rng.sample([(a, m) for a in bank for m in range(len(MONTHS))], PLANTS["MISSING_IN_LEDGER"])
    for acc, m in fee_months:
        first, _ = MONTHS[m]
        day = (first + timedelta(days=rng.randrange(0, 27))).isoformat()
        fee = {"e2e": f"BANKFEE-{acc}-{first:%Y%m}", "amount": -rng.randrange(150, 1500), "value_date": day,
               "booking_date": day, "type": "ACCOUNT_FEE", "description": "Bank charge not booked internally"}
        bank[acc].append(fee)
        breaks.append(["MISSING_IN_LEDGER", iban[acc], fee["e2e"], fee["amount"], "", day, ""])
    return bank, breaks


def in_month(e: dict, first: date, last: date) -> bool:
    return first.isoformat() <= e["booking_date"] <= last.isoformat()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--data", type=Path, required=True, help="ledgerflow/data/sample")
    parser.add_argument("--out", type=Path, default=Path(__file__).resolve().parent)
    args = parser.parse_args()
    rng = random.Random(SEED)
    chosen, lines = ledger_lines(args.data)
    bank, breaks = plant(chosen, lines, rng)

    folder = args.out / "statements"
    shutil.rmtree(folder, ignore_errors=True)
    folder.mkdir(parents=True)
    entries = 0
    for acc in chosen:
        opening = 0
        for first, last in MONTHS:
            month = sorted((e for e in bank[acc["account_id"]] if in_month(e, first, last)), key=lambda e: e["booking_date"])
            entries += len(month)
            (folder / f"camt053-{acc['account_id']}-{first:%Y%m}.xml").write_bytes(statement_xml(acc, first, last, opening, month))
            opening += sum(e["amount"] for e in month)

    write_csv(args.out / "ledger-extract.csv", ["account_id", "iban", "end_to_end_id", "value_date", "signed_amount_minor", "currency"],
              [[a["account_id"], a["iban"], l["e2e"], l["value_date"], l["amount"], "EUR"] for a in chosen for l in lines[a["account_id"]]])
    write_csv(args.out / "expected-breaks.csv",
              ["break_type", "iban", "end_to_end_id", "bank_amount_minor", "ledger_amount_minor", "bank_value_date", "ledger_value_date"],
              sorted(breaks, key=lambda b: (b[1], b[2])))

    # A statement the bank sent again and that arrived cut in half: not well-formed XML.
    malformed = args.out / "malformed"
    malformed.mkdir(exist_ok=True)
    source = (folder / f"camt053-{chosen[4]['account_id']}-202602.xml").read_bytes()
    (malformed / f"camt053-{chosen[4]['account_id']}-202602-resend.xml").write_bytes(source[: int(len(source) * 0.6)])
    print(f"{len(chosen) * len(MONTHS)} statements, {entries} entries, "
          f"{sum(len(v) for v in lines.values())} ledger lines, {len(breaks)} breaks {breaks_by_kind(breaks)}, restart trigger {breaks[0][2]}")


def breaks_by_kind(breaks: list[list]) -> dict:
    counts = {}
    for b in breaks:
        counts[b[0]] = counts.get(b[0], 0) + 1
    return counts


if __name__ == "__main__":
    main()
