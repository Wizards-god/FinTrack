#!/usr/bin/env python3
"""FinTrack database validator.

Usage:  python3 validate.py <folder with meta.json and txns-YYYY-MM.json files> [--strict]

Checks every rule the web app relies on before anything is uploaded to Drive.
Exit code 0 means safe to upload; 1 means errors, so do NOT upload.
Warnings are printed but never block, unless --strict is given.

The nightly sync writes this file out and runs it before every upload. The copy in the
FinTrack repo (sync/validate.py) is the original; the runbook embeds it word for word.
"""
import json
import os
import re
import sys
from collections import Counter, defaultdict

KINDS = {"spend", "refund", "family", "income", "tuition", "transfer", "card_payment", "invest", "void", "one_off"}

# The kind of category each transaction kind may use. Refunds use spending categories. A one-time purchase
# (one_off) uses the One-time category and is kept out of regular spending; it may go either way (a refund of
# one is money in), so it has no required sign below.
CATEGORY_KIND_FOR = {"spend": "spend", "refund": "spend", "family": "family", "income": "income",
                     "tuition": "tuition", "transfer": "transfer", "card_payment": "card_payment",
                     "invest": "invest", "void": "void", "one_off": "one_off"}

# Which way the money must move, seen from the transaction's own account. Other kinds can go either way.
REQUIRED_SIGN = {"spend": -1, "refund": +1, "family": +1, "income": +1}

FLAG_TYPES = {"needs_receipt", "unclear", "check", "unmatched"}
STATUSES = {"posted", "pending", "reversed"}
SOURCES = {"cashflow", "zolve_screenshot", "manual", "override"}
SORTED_BY = {"rule", "claude", "override", "receipt", "user"}
MOVE_KINDS = {"transfer", "card_payment", "invest"}
REQUIRED_FIELDS = ("id", "acct", "date", "amt", "merchant", "kind", "cat")

DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
TIME = re.compile(r"^\d{2}:\d{2}$")
MONTH_FILE = re.compile(r"^txns-\d{4}-\d{2}\.json$")


class Report:
    """Collects problems. Errors block the upload; warnings are worth a look."""

    def __init__(self):
        self.errors, self.warnings = [], []

    def error(self, message):
        self.errors.append(message)

    def warn(self, message):
        self.warnings.append(message)


def is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def check_meta(meta, report):
    """meta.json: accounts, categories, the card's screenshots and gaps, and the lists the app reads."""
    if meta.get("schema") != 1:
        report.error("meta.schema must be 1")

    accounts = {account.get("id"): account for account in meta.get("accounts", [])}
    if len(accounts) != len(meta.get("accounts", [])):
        report.error("meta.accounts has duplicate ids")
    for account in accounts.values():
        for field in ("id", "name", "type", "bal"):
            if field not in account:
                report.error(f"account {account.get('id')} missing {field}")
        if account.get("type") == "credit" and account.get("bal", 0) > 0:
            report.warn(f"credit account {account['id']} has a positive bal (what you owe should be negative)")
        if "avail" in account and not is_number(account["avail"]):
            report.error(f"account {account.get('id')}: avail must be a number")
        if "synced" in account and not isinstance(account["synced"], str):
            report.error(f"account {account.get('id')}: synced must be an ISO timestamp string")

    categories = {}
    for category in meta.get("categories", []):
        if category.get("kind") not in KINDS - {"refund"}:
            report.error(f"category {category.get('name')} has bad kind {category.get('kind')}")
        categories[category.get("name")] = category.get("kind")
    if not categories:
        report.error("meta.categories is empty")

    card = meta.get("card") or {}
    for snapshot in card.get("snapshots", []):
        owed_from_screenshot = round(card.get("limit", 0) - snapshot.get("avail", 0), 2)
        if abs(owed_from_screenshot - snapshot.get("owed", -1)) > 0.005:
            report.error(f"card snapshot {snapshot.get('at')}: owed {snapshot.get('owed')} != limit - avail")
    for gap in card.get("gaps", []):
        if not (isinstance(gap, dict) and DATE.match(str(gap.get("from", ""))) and DATE.match(str(gap.get("to", "")))):
            report.error(f"card gap {gap} must be {{from: YYYY-MM-DD, to: YYYY-MM-DD, note}}")
        elif gap["from"] > gap["to"]:
            report.error(f"card gap {gap['from']} – {gap['to']} ends before it starts")

    for field in ("rules", "receipts_pending", "processed", "log", "alerts"):
        if not isinstance(meta.get(field, []), list):
            report.error(f"meta.{field} must be a list")
    for alert in meta.get("alerts", []) or []:
        if not (isinstance(alert, dict) and alert.get("msg")):
            report.error(f"alert {alert} must be {{msg}}")
    if "owner" in meta and not isinstance(meta["owner"], str):
        report.error("meta.owner must be a string")

    return accounts, categories, set((meta.get("external") or {}).keys())


def check_transaction(transaction, where, month, accounts, categories, external_accounts, report):
    """One transaction. Returns False when it is too broken to count toward the totals."""
    for field in REQUIRED_FIELDS:
        if field not in transaction or transaction[field] in (None, ""):
            report.error(f"{where}: missing {field}")

    date = str(transaction.get("date", ""))
    if not DATE.match(date) or not date.startswith(month):
        report.error(f"{where}: date {transaction.get('date')} not in {month}")
    if "time" in transaction and not TIME.match(str(transaction["time"])):
        report.error(f"{where}: bad time {transaction['time']}")
    if transaction.get("acct") not in accounts:
        report.error(f"{where}: unknown acct {transaction.get('acct')}")

    amount = transaction.get("amt")
    if not is_number(amount) or amount == 0:
        report.error(f"{where}: amt must be a non-zero number")
        return False
    if round(amount, 2) != amount:
        report.error(f"{where}: amt has more than 2 decimals")

    kind = transaction.get("kind")
    if kind not in KINDS:
        report.error(f"{where}: bad kind {kind}")
        return False

    required_sign = REQUIRED_SIGN.get(kind)
    if required_sign and (amount > 0) != (required_sign > 0) and not transaction.get("split"):
        report.error(f"{where}: kind {kind} needs amt {'>' if required_sign > 0 else '<'} 0, got {amount}")

    category_kind = categories.get(transaction.get("cat"))
    if category_kind is None:
        report.error(f"{where}: unknown category {transaction.get('cat')!r}")
    elif category_kind != CATEGORY_KIND_FOR[kind]:
        report.error(f"{where}: category {transaction.get('cat')} is a {category_kind} category but kind is {kind}")

    # "was" remembers the spending category a one-time purchase came from. It means nothing on any other kind.
    if "was" in transaction:
        if kind != "one_off":
            report.error(f"{where}: was is only for kind one_off")
        elif not isinstance(transaction["was"], str) or not transaction["was"]:
            report.error(f"{where}: was must be a category name")
        elif categories.get(transaction["was"]) != "spend":
            report.warn(f"{where}: was {transaction['was']!r} is not a spending category")

    if transaction.get("status") and transaction["status"] not in STATUSES:
        report.error(f"{where}: bad status {transaction['status']}")
    if transaction.get("src") and transaction["src"] not in SOURCES:
        report.warn(f"{where}: unusual src {transaction['src']}")
    if transaction.get("by") and transaction["by"] not in SORTED_BY:
        report.warn(f"{where}: unusual by {transaction['by']}")

    counterparty = transaction.get("cp")
    if kind in MOVE_KINDS and not counterparty:
        report.warn(f"{where}: {kind} without cp (counterparty account)")
    if counterparty and counterparty not in accounts and counterparty not in external_accounts:
        report.error(f"{where}: cp {counterparty} is not an account or meta.external key")

    flag = transaction.get("flag")
    if flag is not None and (not isinstance(flag, dict) or flag.get("type") not in FLAG_TYPES or not flag.get("msg")):
        report.error(f"{where}: flag must be {{type in {sorted(FLAG_TYPES)}, msg}}")

    receipt = transaction.get("receipt")
    if receipt is not None and (not isinstance(receipt, dict) or not receipt.get("file")):
        report.error(f"{where}: receipt must be {{file, name, summary}}")

    split = transaction.get("split")
    if split:
        split_total = round(sum(part.get("amt", 0) for part in split), 2)
        if abs(split_total - abs(amount)) > 0.005:
            report.error(f"{where}: split parts sum to {split_total}, expected {abs(amount)}")
        for part in split:
            part_kind = part.get("kind")
            if part_kind not in KINDS:
                report.error(f"{where}: split part bad kind {part_kind}")
            elif categories.get(part.get("cat")) != CATEGORY_KIND_FOR[part_kind]:
                report.error(f"{where}: split part cat {part.get('cat')} doesn't fit kind {part_kind}")
            if not is_number(part.get("amt")) or part["amt"] <= 0:
                report.error(f"{where}: split amounts are positive sizes")
    return True


def add_to_totals(transaction, month_totals):
    """Adds a transaction to its month's running sums by kind (a split adds each part with the transaction's sign)."""
    split = transaction.get("split")
    if split:
        sign = 1 if transaction["amt"] > 0 else -1
        for part in split:
            month_totals[part.get("kind")] += part.get("amt", 0) * sign
    else:
        month_totals[transaction["kind"]] += transaction["amt"]


def check_pairs(transactions_by_id, report):
    """Paired transactions (two halves of a transfer, a charge and its reversal…) should point at each other."""
    for transaction in transactions_by_id.values():
        pair = transaction.get("pair")
        if not pair:
            continue
        if pair not in transactions_by_id:
            report.warn(f"{transaction['id']}: pair {pair} not in the validated files (ok if it lives in an older month)")
        elif transactions_by_id[pair].get("pair") not in (None, transaction["id"]):
            report.warn(f"{transaction['id']}: pair is not mutual ({pair} points to {transactions_by_id[pair].get('pair')})")


def print_report(report, totals_by_month, transactions_by_id):
    for warning in report.warnings:
        print("WARN ", warning)
    for error in report.errors:
        print("ERROR", error)
    print("---")
    for month in sorted(totals_by_month):
        totals = totals_by_month[month]
        spent = -totals.get("spend", 0) - totals.get("refund", 0)
        money_in = totals.get("family", 0) + totals.get("income", 0)
        one_time = -totals.get("one_off", 0)
        one_time_text = f" | one-time ${one_time:,.2f}" if one_time else ""
        print(f"{month}: spent ${spent:,.2f}{one_time_text} | money in ${money_in:,.2f} (family ${totals.get('family', 0):,.2f})"
              f" | net ${money_in - spent:,.2f} | invested ${-totals.get('invest', 0):,.2f}")
    flagged = sum(1 for transaction in transactions_by_id.values() if transaction.get("flag"))
    print(f"{len(transactions_by_id)} transactions, {flagged} flagged, {len(report.errors)} errors, {len(report.warnings)} warnings")


def main(folder, strict=False):
    report = Report()

    meta_path = os.path.join(folder, "meta.json")
    if not os.path.exists(meta_path):
        print("ERROR meta.json missing")
        return 1
    try:
        with open(meta_path, encoding="utf-8") as meta_file:
            meta = json.load(meta_file)
    except Exception as problem:
        print(f"ERROR meta.json does not parse: {problem}")
        return 1

    accounts, categories, external_accounts = check_meta(meta, report)

    month_files = sorted(name for name in os.listdir(folder) if MONTH_FILE.match(name))
    months_present = [name[5:12] for name in month_files]
    if sorted(meta.get("months", [])) != months_present:
        report.warn(f"meta.months {sorted(meta.get('months', []))} != files present {months_present} (fine if you only validated changed months)")

    id_counts = Counter()
    transactions_by_id = {}
    totals_by_month = defaultdict(lambda: defaultdict(float))

    for file_name in month_files:
        month = file_name[5:12]
        try:
            with open(os.path.join(folder, file_name), encoding="utf-8") as month_file:
                document = json.load(month_file)
        except Exception as problem:
            report.error(f"{file_name} does not parse: {problem}")
            continue

        if document.get("month") != month:
            report.error(f"{file_name}: month field {document.get('month')} != {month}")
        transactions = document.get("txns", [])
        if document.get("n") != len(transactions):
            report.error(f"{file_name}: n={document.get('n')} but {len(transactions)} txns")

        for index, transaction in enumerate(transactions):
            where = f"{file_name}#{index} ({transaction.get('id')})"
            id_counts[transaction.get("id")] += 1
            transactions_by_id[transaction.get("id")] = transaction
            if check_transaction(transaction, where, month, accounts, categories, external_accounts, report):
                add_to_totals(transaction, totals_by_month[month])

    for transaction_id, count in id_counts.items():
        if count > 1:
            report.error(f"duplicate transaction id {transaction_id} ({count}x)")
    check_pairs(transactions_by_id, report)

    print_report(report, totals_by_month, transactions_by_id)
    return 1 if report.errors or (strict and report.warnings) else 0


if __name__ == "__main__":
    folders = [argument for argument in sys.argv[1:] if not argument.startswith("--")]
    sys.exit(main(folders[0] if folders else ".", strict="--strict" in sys.argv))
