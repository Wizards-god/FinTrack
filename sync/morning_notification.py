#!/usr/bin/env python3
"""FinTrack's morning notification, sent through ntfy (https://ntfy.sh) to the ntfy app on your phone.

Usage:  python3 morning_notification.py <folder with meta.json and txns-YYYY-MM.json files> <topic>
                                        [--details] [--dry-run] [--now] [--today=YYYY-MM-DD]

The nightly sync runs this once the database is uploaded (around 3 am). It works out a short summary of
the night's data and hands it to ntfy, asking ntfy to deliver it at 6:00 am Chicago time, so your phone
shows it when you wake up rather than buzzing at 3 am. Tapping it opens FinTrack.

    FinTrack · Friday, Oct 17
    October is running 15% ahead of September · 2 things need a look

  <topic>     the private ntfy topic your phone's ntfy app is subscribed to. Anyone who knows it can read
              the messages, so make it long and random (see SETUP.md).
  --details   also name the amounts ("Spent $23.40 yesterday · $745.74 so far in October…"). Without it the
              message only gives percentages and counts, because it shows on a lock screen and passes
              through ntfy's server.
  --dry-run   print the message instead of sending it.
  --now       deliver straight away instead of at 6 am (for trying it out).
  --today=YYYY-MM-DD  write the message as if it were that morning (for trying it on old data).

If the folder also holds app-settings.json (the file the FinTrack app keeps its budgets in), one more short
line says when a budget is over or on pace to go over: "1 budget is over". With --details it names the category
and the amount: "Dining Out is $12 over budget". The nightly sync never edits that file; it only reads it.
The same file says whether housing counts as regular spending ("housingIsRegular": true). Unless it does, rent and
other Housing purchases are left out of every spending figure here, as the app leaves them out of its totals.

Only Python's standard library is used, so the nightly sync can run it anywhere. Exit code 0 means sent
(or printed). If the network refuses the request, it prints a link that sends the same message when
opened (ntfy accepts messages by a GET link, /trigger, too), so the nightly sync can send it with its web tool instead.

The copy in the FinTrack repo (sync/morning_notification.py) is the original; the runbook embeds it
word for word, like validate.py.
"""
import json
import os
import re
import sys
import urllib.parse
import urllib.request
from datetime import date, datetime, time, timedelta

try:
    from zoneinfo import ZoneInfo
    CHICAGO = ZoneInfo("America/Chicago")
except Exception:  # no time zone data on this machine: Central time without daylight saving is close enough
    from datetime import timezone
    CHICAGO = timezone(timedelta(hours=-6))  # fixed offset: in summer (daylight saving) delivery then lands an hour late, at 7 am

NTFY_SERVER = "https://ntfy.sh"
APP_ADDRESS = "https://fintrack.parjanya.me/overview"  # where tapping the notification takes you
DELIVER_AT = time(6, 0)  # 6:00 am Chicago time
ABOUT_THE_SAME_PERCENT = 5  # within 5% of last month reads as "about the same pace as"
SEND_TIMEOUT_SECONDS = 20
HOURS_BEFORE_SYNC_COUNTS_AS_LATE = 27  # the same rule as the app's "sync is late" notice: a missed night is obvious

SPENDING_KINDS = {"spend", "refund"}  # a refund counts as negative spending, as in the app
HOUSING_CATEGORY = "Housing"  # its purchases and refunds are set apart from spending unless the app's setting says otherwise
HOUSING_KIND = "housing"  # what with_housing_set_apart calls them in memory (the same name the app uses)
MONTH_FILE = re.compile(r"^txns-\d{4}-\d{2}\.json$")
APP_SETTINGS_FILE = "app-settings.json"  # written by the app, never by the sync
MIN_DAYS_TO_PREDICT = 7  # before this, one big purchase would make every budget look like it is on pace to go over


# --------------------------------------------------------------------------------------------------
# Reading the database
# --------------------------------------------------------------------------------------------------

def load_database(folder):
    """meta.json and every transaction from the month files, as (meta, transactions)."""
    with open(os.path.join(folder, "meta.json"), encoding="utf-8") as meta_file:
        meta = json.load(meta_file)

    transactions = []
    seen_ids = set()
    for name in sorted(os.listdir(folder)):
        if not MONTH_FILE.match(name):
            continue
        with open(os.path.join(folder, name), encoding="utf-8") as month_file:
            for transaction in json.load(month_file).get("txns", []):
                if transaction.get("id") in seen_ids:
                    continue  # the same transaction in two files counts once, as in the app
                seen_ids.add(transaction.get("id"))
                transactions.append(transaction)
    return meta, transactions


def with_housing_set_apart(transactions):
    """The transactions with every Housing purchase and refund (also as a part of a split) marked as kind "housing", so
    nothing that adds up spending counts it. One place decides, as in the app; the files themselves are never touched."""
    def marked(part):
        if part.get("kind") in SPENDING_KINDS and part.get("cat") == HOUSING_CATEGORY:
            return {**part, "kind": HOUSING_KIND}
        return part

    result = []
    for transaction in transactions:
        if transaction.get("split"):
            result.append({**transaction, "split": [marked(part) for part in transaction["split"]]})
        else:
            result.append(marked(transaction))
    return result


def spending_parts(transaction, include_housing=False):
    """What one transaction added to spending, as (category, amount) pairs: a $12 charge gives one pair worth 12,
    a $5 refund gives one worth -5, a transfer gives none. A split transaction gives one pair per spending part;
    split amounts are sizes that take the transaction's sign. Housing set apart (with_housing_set_apart) gives none,
    unless include_housing: a budget on the Housing category itself still tracks it."""
    kinds = SPENDING_KINDS | {HOUSING_KIND} if include_housing else SPENDING_KINDS
    if transaction.get("status") == "reversed":
        return []
    amount = transaction.get("amt", 0)
    sign = -1 if amount < 0 else 1
    parts = transaction.get("split") or [{"kind": transaction.get("kind"), "cat": transaction.get("cat"), "amt": amount}]
    pairs = []
    for part in parts:
        if part.get("kind") in kinds:
            part_amount = abs(part.get("amt", 0)) * sign if transaction.get("split") else part.get("amt", 0)
            pairs.append((part.get("cat"), -part_amount))  # a charge is negative in its account, so flip it
    return pairs


def spending_in(transaction):
    """What one transaction added to spending in total (the parts from spending_parts added up)."""
    return sum(spent for _category, spent in spending_parts(transaction))


def spent_between(transactions, first_day, last_day):
    """Total spending from first_day to last_day, both included ("YYYY-MM-DD" strings compare as dates)."""
    first, last = first_day.isoformat(), last_day.isoformat()
    return round(sum(spending_in(t) for t in transactions if first <= t.get("date", "") <= last), 2)


def things_waiting(meta, transactions):
    """What the app's Review tab counts from the data itself: flagged transactions, receipts unmatched for
    30 days, and card stretches no screenshot covers. (Unusual activity is worked out in the app.)"""
    flagged = sum(1 for t in transactions if t.get("flag"))
    stale_receipts = sum(1 for receipt in meta.get("receipts_pending", []) if receipt.get("stale"))
    card_gaps = len((meta.get("card") or {}).get("gaps", []))
    return flagged + stale_receipts + card_gaps


def read_app_settings(folder):
    """The app's settings file as a dict. Missing, unreadable or not an object means no settings at all: the morning
    message must never fail because of this file."""
    try:
        with open(os.path.join(folder, APP_SETTINGS_FILE), encoding="utf-8") as settings_file:
            settings = json.load(settings_file)
    except (OSError, ValueError):
        return {}
    return settings if isinstance(settings, dict) else {}


def housing_is_regular(folder):
    """True only when the app's switch "Count housing as regular spending" is on. Missing or anything else: housing is set apart."""
    return read_app_settings(folder).get("housingIsRegular") is True


def load_budgets(folder):
    """The app's budgets as (total limit or None, {category: monthly limit}). Missing, unreadable or empty
    settings simply mean "no budgets"."""
    budgets = read_app_settings(folder).get("budgets") or {}
    if not isinstance(budgets, dict):
        return None, {}
    total = budgets.get("total")
    categories = budgets.get("categories") or {}
    return (total if isinstance(total, (int, float)) and total > 0 else None,
            {name: limit for name, limit in categories.items() if isinstance(limit, (int, float)) and limit > 0})


def spent_by_category(transactions, first_day, last_day, include_housing=False):
    """Spending per category from first_day to last_day, both included."""
    first, last = first_day.isoformat(), last_day.isoformat()
    totals = {}
    for transaction in transactions:
        if first <= transaction.get("date", "") <= last:
            for category, spent in spending_parts(transaction, include_housing):
                totals[category] = totals.get(category, 0) + spent
    return totals


def budgets_needing_a_look(transactions, budgets, yesterday):
    """Budgets for yesterday's month that are over, or on course to go over, as two lists of (name, amount):
    over = [(name, how much over)], heading_over = [(name, projected overspend)], biggest first.
    "On pace to go over" assumes the rest of the month goes at the pace so far, and waits for a week of data.
    It is a simpler estimate than the app's budget bars (which blend in your usual spending), so the two can
    disagree about a budget that is close to its limit."""
    total_limit, category_limits = budgets
    month_start = first_of_month(yesterday)
    days_in_month = (first_of_month(month_start + timedelta(days=32)) - month_start).days
    month_is_over = yesterday.day == days_in_month

    spent = spent_by_category(transactions, month_start, yesterday, include_housing=True)  # a Housing budget tracks housing
    limits = dict(category_limits)
    if total_limit:
        limits["Total spending"] = total_limit
        spent["Total spending"] = sum(spent_by_category(transactions, month_start, yesterday).values())  # housing set apart is not in it

    over, heading_over = [], []
    for name, limit in limits.items():
        spent_so_far = round(spent.get(name, 0), 2)
        if spent_so_far > limit:
            over.append((name, round(spent_so_far - limit, 2)))
            continue
        if month_is_over or yesterday.day < MIN_DAYS_TO_PREDICT:
            continue
        projected = spent_so_far / yesterday.day * days_in_month
        if projected > limit:
            heading_over.append((name, round(projected - limit, 2)))
    return sorted(over, key=lambda item: -item[1]), sorted(heading_over, key=lambda item: -item[1])


# --------------------------------------------------------------------------------------------------
# The words
# --------------------------------------------------------------------------------------------------

def money(amount):
    """1234.5 → "$1,234.50" """
    return f"${amount:,.2f}"


def first_of_month(day):
    return day.replace(day=1)


def same_day_last_month(day):
    """The same day number in the month before, or that month's last day when it's shorter (Mar 31 → Feb 28)."""
    last_day_of_previous_month = first_of_month(day) - timedelta(days=1)
    return last_day_of_previous_month.replace(day=min(day.day, last_day_of_previous_month.day))


def pace_line(transactions, yesterday, show_amounts):
    """This month so far against last month by the same day: "October is running 15% ahead of September".
    On the 1st there's nothing of the new month yet, so it sums up the month that just ended instead."""
    month_name = yesterday.strftime("%B")
    previous_month_day = same_day_last_month(yesterday)
    previous_month_name = previous_month_day.strftime("%B")

    spent_so_far = spent_between(transactions, first_of_month(yesterday), yesterday)
    is_whole_month = (yesterday + timedelta(days=1)).day == 1  # yesterday was the month's last day
    # A finished month is compared with the whole month before it (not just up to the same day number:
    # February's 28th would otherwise leave out the end of January).
    previous_end = first_of_month(yesterday) - timedelta(days=1) if is_whole_month else previous_month_day
    previous_by_then = spent_between(transactions, first_of_month(previous_month_day), previous_end)

    so_far = f"{month_name} came to {money(spent_so_far)}" if is_whole_month else f"{money(spent_so_far)} so far in {month_name}"
    if previous_by_then <= 0:
        return so_far if show_amounts else ""

    percent = round((spent_so_far - previous_by_then) / previous_by_then * 100)
    if abs(percent) < ABOUT_THE_SAME_PERCENT:
        comparison = f"about the same as {previous_month_name}"
    elif percent > 0:
        comparison = f"{percent}% more than {previous_month_name}" if is_whole_month else f"{percent}% ahead of {previous_month_name}"
    else:
        comparison = f"{-percent}% less than {previous_month_name}" if is_whole_month else f"{-percent}% behind {previous_month_name}"

    if show_amounts:
        return f"{so_far}, {comparison}" + ("" if is_whole_month else f" by day {yesterday.day}")
    if is_whole_month:
        return f"{month_name} came in {comparison}"
    return f"{month_name} is running {comparison}"


def last_week_line(transactions, yesterday, show_amounts):
    """On Mondays, the week just gone (Monday to Sunday) against the one before: "Last week: 8% less than the week before"."""
    week_start = yesterday - timedelta(days=6)
    last_week = spent_between(transactions, week_start, yesterday)
    week_before = spent_between(transactions, week_start - timedelta(days=7), week_start - timedelta(days=1))

    amount = f"{money(last_week)}, " if show_amounts else ""
    if week_before <= 0:
        return f"Last week: {money(last_week)}" if show_amounts else ""
    percent = round((last_week - week_before) / week_before * 100)
    if abs(percent) < ABOUT_THE_SAME_PERCENT:
        return f"Last week: {amount}about the same as the week before"
    more_or_less = "more" if percent > 0 else "less"
    return f"Last week: {amount}{abs(percent)}% {more_or_less} than the week before"


def count_phrase(count, state):
    """(1, "over") → "1 budget is over";  (2, "on pace to go over") → "2 budgets are on pace to go over" """
    return f"{count} budget is {state}" if count == 1 else f"{count} budgets are {state}"


def budget_line(transactions, budgets, yesterday, show_amounts):
    """One short line about budgets, or "" when none needs a look.
    Without amounts it only counts ("1 budget is over · 2 on pace to go over"), since the message shows on a lock screen.
    With amounts it names the budget furthest over ("Dining Out is $12 over budget")."""
    over, heading_over = budgets_needing_a_look(transactions, budgets, yesterday)
    if not over and not heading_over:
        return ""

    if show_amounts:
        if over:
            name, amount = over[0]
            line = f"{name} is {money(amount)} over budget"
        else:
            line = f"{heading_over[0][0]} is on pace to go over budget"
        others = len(over) + len(heading_over) - 1
        return line + (f" (+{others} more)" if others else "")

    if over and heading_over:
        return f"{count_phrase(len(over), 'over')} · {len(heading_over)} on pace to go over"
    if over:
        return count_phrase(len(over), "over")
    return count_phrase(len(heading_over), "on pace to go over")


def stale_data_line(meta, now):
    """"FinTrack's data is from Tue and may be out of date." when meta.updated is more than 27 hours before `now`, else None."""
    try:
        updated = datetime.fromisoformat(str(meta.get("updated")).replace("Z", "+00:00"))
    except ValueError:
        return None  # no readable time: say nothing rather than cry wolf
    if updated.tzinfo is None:
        updated = updated.replace(tzinfo=CHICAGO)
    if now - updated <= timedelta(hours=HOURS_BEFORE_SYNC_COUNTS_AS_LATE):
        return None
    return f"FinTrack's data is from {updated.astimezone(CHICAGO).strftime('%a')} and may be out of date."


def morning_message(meta, transactions, today, show_amounts, budgets=(None, {}), now=None):
    """(title, body) for the morning of `today`. `budgets` is what load_budgets returns. Lines are joined with " · " so it reads as one short sentence.
    `now` is only used to tell whether the data is old; without it the message is judged as of 6 am on `today`, when it is delivered."""
    yesterday = today - timedelta(days=1)
    lines = []

    # A missed nightly sync comes first, in place of "Nothing spent yesterday": that line would be a claim about stale data.
    stale_line = stale_data_line(meta, now or datetime.combine(today, DELIVER_AT, tzinfo=CHICAGO))
    if stale_line:
        lines.append(stale_line)
    elif show_amounts:
        spent_yesterday = spent_between(transactions, yesterday, yesterday)
        lines.append(f"Spent {money(spent_yesterday)} yesterday" if spent_yesterday > 0.004 else "Nothing spent yesterday")

    lines.append(pace_line(transactions, yesterday, show_amounts))
    if today.weekday() == 0:  # Monday
        lines.append(last_week_line(transactions, yesterday, show_amounts))

    lines.append(budget_line(transactions, budgets, yesterday, show_amounts))

    waiting = things_waiting(meta, transactions)
    if waiting:
        lines.append(f"{waiting} {'thing needs' if waiting == 1 else 'things need'} a look")
    for alert in meta.get("alerts", []):
        if alert.get("msg"):
            lines.append("The sync needs your help: open FinTrack")
            break

    title = f"FinTrack · {today.strftime('%A')}, {today.strftime('%b')} {today.day}"
    body = " · ".join(line for line in lines if line) or "All quiet. Nothing new needs you today."
    return title, body


# --------------------------------------------------------------------------------------------------
# Sending
# --------------------------------------------------------------------------------------------------

def delivery_time(now):
    """When ntfy should deliver: 6:00 am Chicago time, today if that's still ahead, else straight away."""
    deliver_today = datetime.combine(now.date(), DELIVER_AT, tzinfo=CHICAGO)
    return deliver_today if deliver_today > now else None


def send(topic, title, body, deliver_at):
    """Sends the message to ntfy. Returns True when ntfy accepted it.
    It is a plain GET of the "trigger" link, with the message in the address: some networks (the cloud
    this runs in) allow only GET requests, and ntfy's /trigger accepts those."""
    with urllib.request.urlopen(link_that_sends(topic, title, body, deliver_at), timeout=SEND_TIMEOUT_SECONDS) as response:
        return 200 <= response.status < 300


def link_that_sends(topic, title, body, deliver_at):
    """The message as a link: opening it (a GET, no body) sends the notification. Spaces and "·" are percent-encoded."""
    query = {"title": title, "message": body, "click": APP_ADDRESS, "tags": "moneybag"}
    if deliver_at:
        query["delay"] = str(int(deliver_at.timestamp()))
    return f"{NTFY_SERVER}/{urllib.parse.quote(topic)}/trigger?{urllib.parse.urlencode(query, quote_via=urllib.parse.quote)}"


def main(arguments):
    flags = {argument.split("=")[0] for argument in arguments if argument.startswith("--")}
    pretend_today = next((argument.split("=", 1)[1] for argument in arguments if argument.startswith("--today=")), None)
    positional = [argument for argument in arguments if not argument.startswith("--")]
    if len(positional) != 2:
        print(__doc__)
        return 2
    folder, topic = positional

    meta, transactions = load_database(folder)
    if not housing_is_regular(folder):
        transactions = with_housing_set_apart(transactions)
    now = datetime.now(CHICAGO)
    today = date.fromisoformat(pretend_today) if pretend_today else now.date()
    budgets = load_budgets(folder)
    title, body = morning_message(meta, transactions, today, show_amounts="--details" in flags, budgets=budgets,
                                  now=None if pretend_today else now)
    deliver_at = None if "--now" in flags else delivery_time(now)

    when = f"at {deliver_at:%I:%M %p %Z}" if deliver_at else "now"
    if "--dry-run" in flags:
        print(f"Would send {when}:\n  {title}\n  {body}")
        return 0

    try:
        send(topic, title, body, deliver_at)
        print(f"Morning notification sent, to arrive {when}: {body}")
        return 0
    except Exception as error:  # blocked network, ntfy down: hand over the link instead
        print(f"Could not reach ntfy ({error}). Open this link once (a GET) to send it instead:")
        print(link_that_sends(topic, title, body, deliver_at))
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
