#!/usr/bin/env python3
"""FinTrack database validator.

Usage:  python3 validate.py <folder with meta.json and txns-YYYY-MM.json files> [--strict] [--previous <folder>]

Checks every rule the web app relies on before anything is uploaded to Drive.
Exit code 0 means safe to upload; 1 means errors, so do NOT upload.
Warnings are printed but never block, unless --strict is given.

--previous <folder> also compares the database with last night's copy (a pristine copy of what the run
downloaded) and catches a run that quietly lost data: a month whose count dropped by more than 3, a
transaction carrying a note, receipt or your own sorting that disappeared, an account balance that moved
by more than $1 with nothing to explain it. A shrunken month is only a warning when the run's own log
line says it removed things on purpose ("removed 4", "deleted 2", "merged", "dedup"). A lost note, receipt
or sorting of yours is never excused that way: only a look-alike row (same account and amount, within 5
days: a pending item that posted under a new id) or a log line naming its id turns it into a warning.
Two rows that look identical under different ids are only a note.
Without --previous nothing about the checks changes.

The nightly sync writes this file out and runs it before every upload. The copy in the
FinTrack repo (sync/validate.py) is the original; the runbook embeds it word for word.
"""
import datetime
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

# --previous: how much change counts as suspicious, and the words in a log line that explain a removal.
MONTH_COUNT_DROP_ALLOWED = 3
BALANCE_MOVE_ALLOWED = 1.00
# Kept strict on purpose: ordinary log lines say "flagged a possible duplicate" or "dropped receipt into Processed",
# and those must not excuse a loss.
REMOVAL_WORDS = re.compile(r"\bremoved\s+\d+|\bdeleted\s+\d+|\bmerged\b|\bdedup", re.IGNORECASE)
# A pending transaction that posts gets a new id, so a lost row with a look-alike (same account and amount, a
# similar merchant, a date within this many days) is taken to be that, not a loss.
REPLACEMENT_DAYS = 5


class Report:
    """Collects problems. Errors block the upload; warnings are worth a look; notes are only for information
    and never count against --strict (a first night has no previous copy, and two identical coffees are normal)."""

    def __init__(self):
        self.errors, self.warnings, self.notes = [], [], []

    def note(self, message):
        self.notes.append(message)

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


def read_database(folder):
    """(meta, {month: [transactions]}) for a folder, or (None, {}) when it has no readable meta.json. Broken month files are skipped:
    the main checks already report those for the folder being validated."""
    try:
        with open(os.path.join(folder, "meta.json"), encoding="utf-8") as meta_file:
            meta = json.load(meta_file)
    except Exception:
        return None, {}
    months = {}
    for file_name in sorted(name for name in os.listdir(folder) if MONTH_FILE.match(name)):
        try:
            with open(os.path.join(folder, file_name), encoding="utf-8") as month_file:
                months[file_name[5:12]] = json.load(month_file).get("txns", [])
        except Exception:
            continue
    return meta, months


def new_log_summaries(meta, previous_meta):
    """The summary text of every log entry this run added."""
    old_entries = {json.dumps(entry, sort_keys=True) for entry in previous_meta.get("log", []) or []}
    return [str(entry.get("summary", "")) for entry in meta.get("log", []) or []
            if json.dumps(entry, sort_keys=True) not in old_entries]


def run_explains_removals(summaries):
    """True when a log entry added by this run says it removed or merged things on purpose. Only the month count rule trusts this."""
    return any(REMOVAL_WORDS.search(summary) for summary in summaries)


def days_apart(first, second):
    """Whole days between two YYYY-MM-DD dates, or None when either one doesn't parse."""
    try:
        return abs((datetime.date.fromisoformat(str(first)) - datetime.date.fromisoformat(str(second))).days)
    except ValueError:
        return None


def merchants_alike(first, second):
    """True when two merchant names are the same, one holds the other, or they start with the same word."""
    first, second = str(first).strip().lower(), str(second).strip().lower()
    if not first or not second:
        return False
    return first in second or second in first or first.split()[0] == second.split()[0]


def has_replacement(old, current_transactions):
    """True when some current row looks like `old` under a new id (same account and amount, close date, similar merchant)."""
    for candidate in current_transactions:
        gap = days_apart(old.get("date"), candidate.get("date"))
        if (candidate.get("acct") == old.get("acct") and candidate.get("amt") == old.get("amt")
                and gap is not None and gap <= REPLACEMENT_DAYS
                and merchants_alike(old.get("merchant", ""), candidate.get("merchant", ""))):
            return True
    return False


def has_human_touch(transaction):
    """A note, a receipt, or a category the owner chose: work a nightly run must never lose."""
    return bool(transaction.get("note") or transaction.get("receipt") or transaction.get("by") in ("user", "override"))


def check_against_previous(meta, months, previous_meta, previous_months, report):
    """What changed since last night, and whether it looks like lost data."""
    summaries = new_log_summaries(meta, previous_meta)
    explained = run_explains_removals(summaries)
    # When the log says it was on purpose we still say so, but as a warning a person can read.
    complain = report.warn if explained else report.error
    why_ok = " (the run's log says it removed things on purpose)" if explained else ""

    # 1. A month shrinking, or a whole month file going missing.
    for month, old_transactions in sorted(previous_months.items()):
        drop = len(old_transactions) - len(months.get(month, []))
        if drop > MONTH_COUNT_DROP_ALLOWED:
            complain(f"{month}: {len(old_transactions)} transactions last night, {len(months.get(month, []))} now (-{drop}){why_ok}")

    # 2. Transactions you touched that vanished. This is your own work, so a general "removed duplicates" log line
    # doesn't excuse it: only a look-alike row (a pending item that posted under a new id) or a log line that names
    # the id itself turns it into a warning.
    current_transactions = [transaction for transactions in months.values() for transaction in transactions]
    current_ids = {transaction.get("id") for transaction in current_transactions}
    for month, old_transactions in sorted(previous_months.items()):
        for old in old_transactions:
            if old.get("id") in current_ids or not has_human_touch(old):
                continue
            message = f"{old.get('id')} ({old.get('merchant')}, {old.get('date')}) had a note, receipt or your own sorting and is gone"
            if has_replacement(old, current_transactions):
                report.warn(message + ", but a look-alike row is there (a pending item that posted?)")
            elif any(str(old.get("id")) in summary for summary in summaries):
                report.warn(message + " (the run's log names it)")
            else:
                report.error(message)

    # 3. Account balances that moved without transactions to explain it.
    old_by_id = {old.get("id"): old for transactions in previous_months.values() for old in transactions}
    new_by_id = {new.get("id"): new for transactions in months.values() for new in transactions}
    previous_accounts = {account.get("id"): account for account in previous_meta.get("accounts", [])}
    for account in meta.get("accounts", []):
        old_account = previous_accounts.get(account.get("id"))
        if not old_account or not is_number(account.get("bal")) or not is_number(old_account.get("bal")):
            continue
        moved = round(account["bal"] - old_account["bal"], 2)
        if abs(moved) <= BALANCE_MOVE_ALLOWED:
            continue
        added = sum(new["amt"] for tid, new in new_by_id.items() if tid not in old_by_id and new.get("acct") == account["id"] and is_number(new.get("amt")))
        removed = sum(old["amt"] for tid, old in old_by_id.items() if tid not in new_by_id and old.get("acct") == account["id"] and is_number(old.get("amt")))
        explained_by_transactions = round(added - removed, 2)
        nothing_changed = added == 0 and removed == 0
        refreshed = account.get("as_of") != old_account.get("as_of") or account.get("synced") != old_account.get("synced")
        name = account.get("name") or account.get("id")
        if abs(moved - explained_by_transactions) <= BALANCE_MOVE_ALLOWED:
            continue
        if nothing_changed and not refreshed:
            report.error(f"account {name}: balance moved ${moved:+,.2f} with no new transactions and no fresh as_of")
        else:
            # A refreshed balance with unmatched transactions is common (pending items, timing), so only warn.
            report.warn(f"account {name}: balance moved ${moved:+,.2f} but its transaction changes add up to ${explained_by_transactions:+,.2f}")

    # 4. Look-alike rows under different ids: usually a transaction imported twice. Only groups that include a row
    # new since last night are reported, so a pair that was already there doesn't warn every night.
    seen = defaultdict(list)
    for transactions in months.values():
        for transaction in transactions:
            key = (transaction.get("acct"), transaction.get("date"), transaction.get("amt"), str(transaction.get("merchant", "")).strip().lower())
            seen[key].append(transaction.get("id"))
    for (account, day, amount, merchant), ids in sorted(seen.items(), key=lambda item: str(item[0])):
        if len(set(ids)) > 1 and any(transaction_id not in old_by_id for transaction_id in ids):
            report.note(f"possible duplicate: {merchant!r} {amount} on {day} ({account}) under ids {', '.join(map(str, ids))}")


def print_report(report, totals_by_month, transactions_by_id):
    for note in report.notes:
        print("NOTE ", note)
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
              f" | net ${money_in - spent - one_time:,.2f} | invested ${-totals.get('invest', 0):,.2f}")
    flagged = sum(1 for transaction in transactions_by_id.values() if transaction.get("flag"))
    print(f"{len(transactions_by_id)} transactions, {flagged} flagged, {len(report.errors)} errors, {len(report.warnings)} warnings")


def main(folder, strict=False, previous=None):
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
    months_read = {}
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
        months_read[month] = transactions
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

    if previous and not os.path.isdir(previous):
        # The first night, or a folder that was never kept: there is nothing to compare, which is not a problem.
        report.note(f"--previous {previous}: no such folder, so nothing was compared")
    elif previous:
        previous_meta, previous_months = read_database(previous)
        if previous_meta is None:
            report.warn(f"--previous {previous}: no readable meta.json there, so nothing was compared")
        else:
            check_against_previous(meta, months_read, previous_meta, previous_months, report)

    print_report(report, totals_by_month, transactions_by_id)
    return 1 if report.errors or (strict and report.warnings) else 0


if __name__ == "__main__":
    arguments = sys.argv[1:]
    previous_folder = None
    for position, argument in enumerate(arguments):
        if argument == "--previous":
            if position + 1 >= len(arguments):
                # A malformed command line must not quietly skip the comparison and report success.
                print("ERROR --previous needs the folder of last night's copy")
                sys.exit(2)
            previous_folder = arguments.pop(position + 1)  # the folder after the flag is its value, not the database folder
            break
        if argument.startswith("--previous="):
            previous_folder = argument.split("=", 1)[1]
            break
    folders = [argument for argument in arguments if not argument.startswith("--")]
    sys.exit(main(folders[0] if folders else ".", strict="--strict" in arguments, previous=previous_folder))
