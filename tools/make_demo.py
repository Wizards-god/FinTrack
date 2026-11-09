#!/usr/bin/env python3
"""Builds the made-up demo database in public/demo, so the app can be tried without connecting anything.

Usage: python3 tools/make_demo.py [output folder]

Nothing here is real: the names, accounts and amounts are invented. The random generator is
seeded, so running this again produces exactly the same files.
"""
import json
import os
import random
import sys
from datetime import date, timedelta

PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUTPUT_FOLDER = sys.argv[1] if len(sys.argv) > 1 else os.path.join(PROJECT_ROOT, "public", "demo")

CHECKING, SAVINGS, CARD = "demo-checking", "demo-savings", "demo-card"
MONTHS = ["2026-07", "2026-08", "2026-09", "2026-10"]
FIRST_DAY, LAST_DAY = date(2026, 7, 20), date(2026, 10, 16)
CARD_LIMIT = 3000
UPDATED = "2026-10-16T02:55:00-05:00"

# Everyday places: (merchant, category, cheapest, priciest).
EVERYDAY_PLACES = [
    ("Green Street Noodles", "Dining Out", 9, 16),
    ("Campus Burrito", "Dining Out", 8, 14),
    ("Brew Lab Coffee", "Coffee & Snacks", 4, 7),
    ("Quad Vending", "Coffee & Snacks", 1.5, 3.5),
    ("County Grocer", "Groceries", 18, 46),
    ("MTD Day Pass", "Transport", 2, 2),
    ("Arcade Bar", "Entertainment", 10, 25),
    ("Campus Bookstore", "Education", 12, 60),
    ("Pharmacy Plus", "Health & Fitness", 6, 22),
]

# Spending groups and their categories, in the order the app expects.
SPENDING_GROUPS = [
    ("Food", ["Dining Out", "Coffee & Snacks", "Groceries"]),
    ("Shopping", ["Shopping", "Clothing", "Personal Care", "Gifts"]),
    ("Living", ["Housing", "Bills & Subscriptions"]),
    ("Getting Around", ["Transport", "Travel"]),
    ("Health", ["Health & Fitness"]),
    ("Fun", ["Entertainment"]),
    ("Education", ["Education"]),
    ("Fees", ["Fees & Taxes"]),
    ("Other", ["Other"]),
]

transactions = []


def add(account, day, amount, merchant, kind, category, **details):
    """Records one transaction with the next id (demo-0001, demo-0002, …) and returns it."""
    transaction = {"id": f"demo-{len(transactions) + 1:04d}", "acct": account, "date": day.isoformat(), "amt": round(amount, 2),
                   "merchant": merchant, "kind": kind, "cat": category, "src": "manual", "by": "claude"}
    transaction.update(details)
    transactions.append(transaction)
    return transaction


def pair(first, second):
    """Links two halves of the same movement, e.g. both sides of a transfer."""
    first["pair"], second["pair"] = second["id"], first["id"]


def add_everyday_spending():
    """Zero to two small purchases a day, on checking or (twice as often) the card. Card rows get a time."""
    day = FIRST_DAY
    while day <= LAST_DAY:
        for _ in range(random.choice([0, 1, 1, 2])):
            merchant, category, cheapest, priciest = random.choice(EVERYDAY_PLACES)
            account = random.choice([CHECKING, CARD, CARD])
            amount = -random.uniform(cheapest, priciest)
            time = f"{random.randint(9, 21):02d}:{random.randint(0, 59):02d}" if account == CARD else None
            transaction = add(account, day, amount, merchant, "spend", category, time=time)
            if time is None:
                del transaction["time"]
        day += timedelta(days=1)


def add_monthly_pattern():
    """Money from home, two subscriptions, a card payment and a move to savings, every month."""
    for month in MONTHS:
        year, month_number = map(int, month.split("-"))
        first = date(year, month_number, 1)
        if first > LAST_DAY:
            break
        add(CHECKING, first + timedelta(days=2), 1200 if month != "2026-07" else 600, "Mom (monthly transfer)", "family", "Family Support")
        # StreamBox raised its price in October, so Insights has a price change to point out.
        streambox_price = 14.99 if month == "2026-10" else 12.99
        add(CARD, first + timedelta(days=4), -streambox_price, "StreamBox", "spend", "Bills & Subscriptions", time="06:00")
        add(CHECKING, first + timedelta(days=5), -25, "Phone plan", "spend", "Bills & Subscriptions")
        if first + timedelta(days=20) <= LAST_DAY:
            payment_out = add(CHECKING, first + timedelta(days=20), -180, "Card payment", "card_payment", "Card Payment", cp=CARD)
            payment_in = add(CARD, first + timedelta(days=20), 180, "Payment received", "card_payment", "Card Payment", cp=CHECKING, time="18:02")
            pair(payment_out, payment_in)
            to_savings = add(CHECKING, first + timedelta(days=14), -100, "To Demo Savings", "transfer", "Transfer", cp=SAVINGS)
            into_savings = add(SAVINGS, first + timedelta(days=14), 100, "From Demo Checking", "transfer", "Transfer", cp=CHECKING)
            pair(to_savings, into_savings)


def add_special_cases():
    """One of each thing the app treats specially, so every screen has something to show."""
    # A tuition wire with $750 left over, which counts as Family Support.
    wire = add(SAVINGS, date(2026, 8, 20), 20000, "Family wire for tuition", "tuition", "Tuition",
               split=[{"kind": "tuition", "cat": "Tuition", "amt": 19250.0}, {"kind": "family", "cat": "Family Support", "amt": 750.0}],
               note="$19,250 went to the university on Aug 22. The $750 left over counts as Family Support.")
    tuition = add(SAVINGS, date(2026, 8, 22), -19250, "State University", "tuition", "Tuition", note="Fall tuition")
    pair(wire, tuition)
    add(SAVINGS, date(2026, 9, 2), -300, "Brokerage", "invest", "Investing", cp="brokerage")

    # A purchase tagged from its receipt, one that still needs a receipt, and an unexplained Zelle.
    add(CARD, date(2026, 10, 11), -45.87, "Amazon", "spend", "Health & Fitness", time="14:20", by="receipt",
        note="Whey protein powder, 2 lb", receipt={"file": "demo", "name": "amazon-receipt.png", "summary": "Whey protein powder 2 lb · $45.87"})
    add(CARD, date(2026, 10, 9), -32.40, "Target", "spend", "Shopping", time="17:45",
        flag={"type": "needs_receipt", "msg": "Target sells all kinds of things. Upload the receipt and I'll tag what you bought."})
    add(CHECKING, date(2026, 10, 3), 40, "Jordan (Zelle)", "income", "Paybacks",
        flag={"type": "unclear", "msg": "Zelle from a friend. Was this paying you back for something?"})

    # A refund, and a charge that was reversed the same day.
    add(CARD, date(2026, 9, 18), 19.99, "Shoe Outlet", "refund", "Clothing", time="12:00", note="Returned sneakers")
    add(CARD, date(2026, 9, 12), -19.99, "Shoe Outlet", "spend", "Clothing", time="11:10")
    charge = add(CARD, date(2026, 10, 7), -8.48, "Target.com", "void", "Void", time="12:11", note="Charged and reversed the same day")
    reversal = add(CARD, date(2026, 10, 7), 8.48, "Target.com", "void", "Void", time="16:16", status="reversed", note="Reversal of the 12:11 pm charge")
    pair(charge, reversal)

    add(CHECKING, date(2026, 8, 1), 0.42, "Bank interest", "income", "Interest")
    add(SAVINGS, date(2026, 9, 1), 1.10, "Bank interest", "income", "Interest")
    add(SAVINGS, date(2026, 10, 1), 1.18, "Bank interest", "income", "Interest")


def add_insight_examples():
    """Patterns for the Insights page to find: a new subscription, a weekly charge, and three things worth a look.

    Everything here is fixed (no random numbers), so the random everyday spending above comes out
    exactly the same as before these were added.
    """
    # A new monthly subscription that started in September.
    for day in [date(2026, 9, 8), date(2026, 10, 8)]:
        add(CARD, day, -2.99, "Cloud Storage", "spend", "Bills & Subscriptions", time="07:15")

    # A weekly charge: the laundry card, reloaded every Sunday.
    day = date(2026, 8, 30)
    while day <= date(2026, 10, 11):
        add(CHECKING, day, -6.00, "Laundry Card", "spend", "Housing")
        day += timedelta(days=7)

    # The same pizza charged twice, two minutes apart: a possible duplicate.
    add(CARD, date(2026, 10, 12), -18.40, "Pizza Palace", "spend", "Dining Out", time="19:02")
    add(CARD, date(2026, 10, 12), -18.40, "Pizza Palace", "spend", "Dining Out", time="19:04")

    # Far more than this shop usually costs: an unusually large purchase.
    add(CARD, date(2026, 10, 13), -189.00, "Campus Bookstore", "spend", "Education", time="11:30", note="Calculator and lab manual")

    # Concert tickets, so Entertainment runs well above usual in October.
    add(CARD, date(2026, 10, 14), -85.00, "Ticket Hub", "spend", "Entertainment", time="20:40")

    # A $0.99 trial that turned into a full-price charge two weeks later: Subscription watch points it out.
    add(CARD, date(2026, 9, 28), -0.99, "FitTrack Plus", "spend", "Bills & Subscriptions", time="08:30")
    add(CARD, date(2026, 10, 12), -11.99, "FitTrack Plus", "spend", "Bills & Subscriptions", time="08:30")

    # A monthly subscription that stopped in August: Subscription watch shows it as probably cancelled.
    add(CARD, date(2026, 7, 25), -9.99, "Meal Box", "spend", "Bills & Subscriptions", time="09:00")
    add(CARD, date(2026, 8, 25), -9.99, "Meal Box", "spend", "Bills & Subscriptions", time="09:00")


def all_categories():
    categories = [{"name": name, "kind": "spend", "group": group} for group, names in SPENDING_GROUPS for name in names]
    categories += [{"name": "Family Support", "kind": "family", "group": "Money In"}]
    categories += [{"name": name, "kind": "income", "group": "Money In"} for name in ["Paybacks", "Interest", "Bonuses & Rewards", "Cash Deposit", "Other Income"]]
    categories += [{"name": name, "kind": kind, "group": "Excluded"} for name, kind in
                   [("Tuition", "tuition"), ("Transfer", "transfer"), ("Card Payment", "card_payment"), ("Investing", "invest"), ("Void", "void")]]
    return categories


def balance(account):
    return round(sum(transaction["amt"] for transaction in transactions if transaction["acct"] == account), 2)


def build_meta():
    owed = round(-balance(CARD), 2)
    available_credit = round(CARD_LIMIT - owed, 2)
    return {
        "schema": 1, "updated": UPDATED, "tz": "America/Chicago", "currency": "USD",
        "accounts": [
            # Starting balances that predate the demo history: $400 in checking and $250 in savings.
            {"id": CHECKING, "name": "Demo Checking", "inst": "Demo Bank", "type": "checking", "mask": "0001", "bal": round(balance(CHECKING) + 400, 2), "as_of": "2026-10-16"},
            {"id": SAVINGS, "name": "Demo Savings", "inst": "Demo Bank", "type": "savings", "mask": "0002", "bal": round(balance(SAVINGS) + 250, 2), "as_of": "2026-10-16"},
            {"id": CARD, "name": "Demo Card", "inst": "Demo Card Co", "type": "credit", "limit": CARD_LIMIT, "bal": -owed, "avail": available_credit, "as_of": "2026-10-16T08:00"},
        ],
        "external": {"brokerage": "Brokerage"},
        "card": {"acct": CARD, "limit": CARD_LIMIT, "itemized_since": "2026-07-20", "opening_owed": 0,
                 "snapshots": [{"at": "2026-10-16T08:00", "avail": available_credit, "owed": owed, "file": "demo"}]},
        "months": MONTHS,
        "categories": all_categories(),
        "rules": [{"id": "r-demo", "when": "Green Street Noodles, Campus Burrito", "then": "spend · Dining Out, never needs a receipt", "src": "default"}],
        "receipts_pending": [{"file": "demo", "name": "walmart.jpg", "merchant": "Walmart", "date": "2026-10-15", "amt": 23.18,
                              "summary": "Detergent, paper towels, snacks", "since": "2026-10-15"}],
        "processed": [],
        "log": [{"at": UPDATED, "by": "nightly", "summary": "Demo: added 4 transactions, matched 1 receipt (protein powder), 2 items flagged."}],
    }


def month_file_text(month):
    """Same layout as the real database: a one-line header, then one transaction per line."""
    month_transactions = [transaction for transaction in transactions if transaction["date"].startswith(month)]
    header = json.dumps({"schema": 1, "month": month, "updated": UPDATED, "n": len(month_transactions)}, separators=(",", ":"))[:-1]
    lines = ",\n".join(json.dumps(transaction, ensure_ascii=False, separators=(",", ":")) for transaction in month_transactions)
    return header + ',"txns":[\n' + lines + "\n]}\n"


def main():
    random.seed(7)
    add_everyday_spending()
    add_monthly_pattern()
    add_special_cases()
    add_insight_examples()
    meta = build_meta()  # balances are worked out from the transactions, so build this before sorting

    transactions.sort(key=lambda transaction: (transaction["date"], transaction.get("time", "")), reverse=True)
    os.makedirs(OUTPUT_FOLDER, exist_ok=True)
    # Always UTF-8: Windows would otherwise write "·" and other non-ASCII characters in its own code page.
    with open(os.path.join(OUTPUT_FOLDER, "meta.json"), "w", encoding="utf-8") as meta_file:
        json.dump(meta, meta_file, ensure_ascii=False, indent=1)
    for month in MONTHS:
        with open(os.path.join(OUTPUT_FOLDER, f"txns-{month}.json"), "w", encoding="utf-8") as month_file:
            month_file.write(month_file_text(month))
    print(len(transactions), "demo transactions; card owed", -meta["accounts"][2]["bal"])


if __name__ == "__main__":
    main()
