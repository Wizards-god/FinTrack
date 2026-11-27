#!/usr/bin/env python3
"""Builds the made-up demo database in public/demo, so the app can be tried without connecting anything.

Usage: python3 tools/make_demo.py [output folder]

Nothing here is real: the names, accounts and amounts are invented. The random generator is
seeded, so running this again produces exactly the same files.

The demo was first made to run to Oct 16, then extended to Nov 24. The extension is added after
everything else (add_extension below), so every transaction from the first stretch keeps its id
(demo-0001…), and changes made in the demo, the docs' examples and the tests still point at the
same transactions.
"""
import json
import os
import random
import sys
from datetime import date, timedelta

PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUTPUT_FOLDER = sys.argv[1] if len(sys.argv) > 1 else os.path.join(PROJECT_ROOT, "public", "demo")

CHECKING, SAVINGS, CARD = "demo-checking", "demo-savings", "demo-card"
MONTHS = ["2026-07", "2026-08", "2026-09", "2026-10", "2026-11"]
# The first stretch of the demo, and how far the extension takes it.
FIRST_DAY, LAST_DAY = date(2026, 7, 20), date(2026, 10, 16)
EXTENDED_FROM, EXTENDED_TO = date(2026, 10, 17), date(2026, 11, 24)
CARD_LIMIT = 3000
# The demo's last update: the morning of Nov 24, after that morning's coffee.
UPDATED = "2026-11-24T08:55:00-06:00"
AS_OF_DAY = "2026-11-24"
CARD_AS_OF = "2026-11-24T08:30"

# Everyday places: (merchant, category, cheapest, priciest).
EVERYDAY_PLACES = [
    ("Main Street Noodles", "Dining Out", 9, 16),
    ("Campus Burrito", "Dining Out", 8, 14),
    ("Brew Lab Coffee", "Coffee & Snacks", 4, 7),
    ("Quad Vending", "Coffee & Snacks", 1.5, 3.5),
    ("County Grocer", "Groceries", 18, 46),
    ("Bus Day Pass", "Transport", 2, 2),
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


def add_everyday_spending(first_day, last_day):
    """Zero to two small purchases a day, on checking or (twice as often) the card. Card rows get a time."""
    day = first_day
    while day <= last_day:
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
    """Money from home, two subscriptions, a card payment and a move to savings, every month of the
    first stretch. (The rest of October's and all of November's are in add_extension.)"""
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


def add_extension():
    """Oct 17 to Nov 24: everyday spending, the monthly pattern, and fresh examples for every page.

    Added after everything above, so none of the first stretch's ids change. Everything except the
    everyday spending is fixed (no random numbers).
    """
    add_everyday_spending(EXTENDED_FROM, EXTENDED_TO - timedelta(days=1))

    # The rest of October's pattern: the move to savings and the card payment fell after Oct 16.
    to_savings = add(CHECKING, date(2026, 10, 15), -100, "To Demo Savings", "transfer", "Transfer", cp=SAVINGS)
    into_savings = add(SAVINGS, date(2026, 10, 15), 100, "From Demo Checking", "transfer", "Transfer", cp=CHECKING)
    pair(to_savings, into_savings)
    payment_out = add(CHECKING, date(2026, 10, 21), -450, "Card payment", "card_payment", "Card Payment", cp=CARD)
    payment_in = add(CARD, date(2026, 10, 21), 450, "Payment received", "card_payment", "Card Payment", cp=CHECKING, time="18:02")
    pair(payment_out, payment_in)

    # November's pattern. StreamBox stays at its new price.
    add(CHECKING, date(2026, 11, 3), 1200, "Mom (monthly transfer)", "family", "Family Support")
    add(CARD, date(2026, 11, 5), -14.99, "StreamBox", "spend", "Bills & Subscriptions", time="06:00")
    add(CHECKING, date(2026, 11, 6), -25, "Phone plan", "spend", "Bills & Subscriptions")
    to_savings = add(CHECKING, date(2026, 11, 15), -100, "To Demo Savings", "transfer", "Transfer", cp=SAVINGS)
    into_savings = add(SAVINGS, date(2026, 11, 15), 100, "From Demo Checking", "transfer", "Transfer", cp=CHECKING)
    pair(to_savings, into_savings)
    payment_out = add(CHECKING, date(2026, 11, 21), -500, "Card payment", "card_payment", "Card Payment", cp=CARD)
    payment_in = add(CARD, date(2026, 11, 21), 500, "Payment received", "card_payment", "Card Payment", cp=CHECKING, time="18:05")
    pair(payment_out, payment_in)
    add(CHECKING, date(2026, 11, 1), 0.38, "Bank interest", "income", "Interest")
    add(SAVINGS, date(2026, 11, 1), 1.24, "Bank interest", "income", "Interest")

    # The subscriptions and the weekly laundry carry on.
    add(CARD, date(2026, 11, 8), -2.99, "Cloud Storage", "spend", "Bills & Subscriptions", time="07:15")
    add(CARD, date(2026, 11, 12), -11.99, "FitTrack Plus", "spend", "Bills & Subscriptions", time="08:30")
    day = date(2026, 10, 18)
    while day <= date(2026, 11, 22):
        add(CHECKING, day, -6.00, "Laundry Card", "spend", "Housing")
        day += timedelta(days=7)

    # A new monthly subscription from late October, so Subscription watch has a new one to show.
    for day in [date(2026, 10, 22), date(2026, 11, 22)]:
        add(CARD, day, -10.99, "TuneBox Music", "spend", "Bills & Subscriptions", time="09:10")

    # November's things worth a look: the same burrito twice, and far more than the pharmacy usually
    # costs. Then two grocery runs before Thanksgiving, which push the Groceries budget toward its limit.
    add(CARD, date(2026, 11, 19), -11.85, "Campus Burrito", "spend", "Dining Out", time="12:31")
    add(CARD, date(2026, 11, 19), -11.85, "Campus Burrito", "spend", "Dining Out", time="12:33")
    add(CARD, date(2026, 11, 18), -78.40, "Pharmacy Plus", "spend", "Health & Fitness", time="16:05", note="Flu shot copay and cold medicine")
    add(CARD, date(2026, 11, 21), -72.40, "County Grocer", "spend", "Groceries", time="17:20", note="Friendsgiving groceries")
    add(CHECKING, date(2026, 11, 23), -58.20, "County Grocer", "spend", "Groceries", note="Thanksgiving shop")

    # A bus home for Thanksgiving, a purchase tagged from its receipt, one that needs a receipt, an
    # unexplained Venmo, and a return.
    add(CARD, date(2026, 11, 10), -64.00, "Bus Line", "spend", "Travel", time="21:15", note="Bus home for Thanksgiving, Nov 25")
    add(CARD, date(2026, 11, 17), -27.99, "Amazon", "spend", "Shopping", time="13:02", by="receipt",
        note="Desk lamp", receipt={"file": "demo", "name": "amazon-lamp.png", "summary": "LED desk lamp · $27.99"})
    add(CARD, date(2026, 11, 20), -54.12, "Walmart", "spend", "Shopping", time="18:40",
        flag={"type": "needs_receipt", "msg": "Walmart sells all kinds of things. Upload the receipt and I'll tag what you bought."})
    add(CHECKING, date(2026, 11, 16), 25, "Alex (Venmo)", "income", "Paybacks",
        flag={"type": "unclear", "msg": "Venmo from a friend. Was this paying you back for something?"})
    add(CARD, date(2026, 11, 4), 24.00, "Campus Bookstore", "refund", "Education", time="10:12", note="Returned the lab manual")

    # This morning, before the update.
    add(CARD, EXTENDED_TO, -5.25, "Brew Lab Coffee", "spend", "Coffee & Snacks", time="08:14")
    add(CHECKING, EXTENDED_TO, -2, "Bus Day Pass", "spend", "Transport")

    # A one-time purchase, kept out of the regular monthly numbers. It is added last, so every id above
    # stays the same. It came from Travel, which is what "was" remembers.
    add(CARD, date(2026, 11, 9), -389.00, "SkyLine Airlines", "one_off", "One-time", time="21:40", was="Travel",
        note="Flight home for winter break, Dec 18")


def all_categories():
    categories = [{"name": name, "kind": "spend", "group": group} for group, names in SPENDING_GROUPS for name in names]
    categories += [{"name": "Family Support", "kind": "family", "group": "Money In"}]
    categories += [{"name": name, "kind": "income", "group": "Money In"} for name in ["Paybacks", "Interest", "Bonuses & Rewards", "Cash Deposit", "Other Income"]]
    categories += [{"name": "One-time", "kind": "one_off", "group": "One-time"}]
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
            {"id": CHECKING, "name": "Demo Checking", "inst": "Demo Bank", "type": "checking", "mask": "0001", "bal": round(balance(CHECKING) + 400, 2), "as_of": AS_OF_DAY},
            {"id": SAVINGS, "name": "Demo Savings", "inst": "Demo Bank", "type": "savings", "mask": "0002", "bal": round(balance(SAVINGS) + 250, 2), "as_of": AS_OF_DAY},
            {"id": CARD, "name": "Demo Card", "inst": "Demo Card Co", "type": "credit", "limit": CARD_LIMIT, "bal": -owed, "avail": available_credit, "as_of": CARD_AS_OF},
        ],
        "external": {"brokerage": "Brokerage"},
        "card": {"acct": CARD, "limit": CARD_LIMIT, "itemized_since": "2026-07-20", "opening_owed": 0,
                 "snapshots": [{"at": CARD_AS_OF, "avail": available_credit, "owed": owed, "file": "demo"}]},
        "months": MONTHS,
        "categories": all_categories(),
        "rules": [{"id": "r-demo", "when": "Main Street Noodles, Campus Burrito", "then": "spend · Dining Out, never needs a receipt", "src": "default"}],
        # A receipt whose purchase hasn't shown up at the bank yet.
        "receipts_pending": [{"file": "demo", "name": "walgreens.jpg", "merchant": "Walgreens", "date": "2026-11-23", "amt": 12.48,
                              "summary": "Cough drops, tissues", "since": "2026-11-23"}],
        # One edit the nightly sync read but couldn't apply, so Review's "Couldn't apply" card shows in the demo.
        # (The real sync writes "file": the Drive id of the inbox file, and "result": "applied" or "couldn't apply: <line> (<why>)".)
        "processed": [{"file": "demo-change-1", "name": "FinTrack app - Nov 23 Main Street Noodles.txt", "type": "app_change",
                       "at": "2026-11-24T02:55:00-06:00",
                       "result": "couldn't apply: [id demo-0174] Nov 23 · Main Street Noodles · −$12.21 → category: Tuition (a purchase can't be moved to Tuition)"}],
        "log": [{"at": "2026-11-24T02:55:00-06:00", "by": "nightly", "summary": "Demo: added 5 transactions, matched 1 receipt (desk lamp), 2 items flagged."},
                {"at": UPDATED, "by": "manual", "summary": "Demo: added this morning's coffee and bus pass."}],
    }


def month_file_text(month):
    """Same layout as the real database: a one-line header, then one transaction per line."""
    month_transactions = [transaction for transaction in transactions if transaction["date"].startswith(month)]
    header = json.dumps({"schema": 1, "month": month, "updated": UPDATED, "n": len(month_transactions)}, separators=(",", ":"))[:-1]
    lines = ",\n".join(json.dumps(transaction, ensure_ascii=False, separators=(",", ":")) for transaction in month_transactions)
    return header + ',"txns":[\n' + lines + "\n]}\n"


def main():
    random.seed(7)
    add_everyday_spending(FIRST_DAY, LAST_DAY)
    add_monthly_pattern()
    add_special_cases()
    add_insight_examples()
    add_extension()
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
