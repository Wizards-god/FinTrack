#!/usr/bin/env python3
"""FinTrack's morning notification, sent through ntfy (https://ntfy.sh) to the ntfy app on your phone.

Usage:  python3 morning_notification.py <folder with meta.json and txns-YYYY-MM.json files> <topic>
                                        [--details] [--dry-run] [--now] [--today=YYYY-MM-DD]

The nightly sync runs this once the database is uploaded (around 3 am). It works out a short summary of
the night's data and hands it to ntfy, asking ntfy to deliver it at 8:00 am Chicago time, so your phone
shows it when you wake up rather than buzzing at 3 am. Tapping it opens FinTrack.

    FinTrack · Friday, Oct 17
    October is running 15% ahead of September · 2 things need a look

  <topic>     the private ntfy topic your phone's ntfy app is subscribed to. Anyone who knows it can read
              the messages, so make it long and random (see SETUP.md).
  --details   also name the amounts ("Spent $23.40 yesterday · $745.74 so far in October…"). Without it the
              message only gives percentages and counts, because it shows on a lock screen and passes
              through ntfy's server.
  --dry-run   print the message instead of sending it.
  --now       deliver straight away instead of at 8 am (for trying it out).
  --today=YYYY-MM-DD  write the message as if it were that morning (for trying it on old data).

Only Python's standard library is used, so the nightly sync can run it anywhere. Exit code 0 means sent
(or printed). If the network refuses the request, it prints a link that sends the same message when
opened (ntfy accepts messages by link too), so the nightly sync can send it with its web tool instead.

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
    CHICAGO = timezone(timedelta(hours=-6))

NTFY_SERVER = "https://ntfy.sh"
APP_ADDRESS = "https://fintrack.parjanya.me/#/overview"  # where tapping the notification takes you
DELIVER_AT = time(8, 0)  # 8:00 am Chicago time
ABOUT_THE_SAME_PERCENT = 5  # within 5% of last month reads as "about the same pace as"
SEND_TIMEOUT_SECONDS = 20

SPENDING_KINDS = {"spend", "refund"}  # a refund counts as negative spending, as in the app
MONTH_FILE = re.compile(r"^txns-\d{4}-\d{2}\.json$")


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


def spending_in(transaction):
    """What one transaction added to spending: a $12 charge adds 12, a $5 refund takes 5 off, a transfer adds 0.
    A split transaction only counts its spending parts; split amounts are sizes that take the transaction's sign."""
    if transaction.get("status") == "reversed":
        return 0.0
    amount = transaction.get("amt", 0)
    sign = -1 if amount < 0 else 1
    parts = transaction.get("split") or [{"kind": transaction.get("kind"), "amt": amount}]
    spent = 0.0
    for part in parts:
        if part.get("kind") in SPENDING_KINDS:
            part_amount = abs(part.get("amt", 0)) * sign if transaction.get("split") else part.get("amt", 0)
            spent += -part_amount  # a charge is negative in its account, so flip it
    return spent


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
    previous_by_then = spent_between(transactions, first_of_month(previous_month_day), previous_month_day)
    is_whole_month = (yesterday + timedelta(days=1)).day == 1  # yesterday was the month's last day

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


def morning_message(meta, transactions, today, show_amounts):
    """(title, body) for the morning of `today`. Lines are joined with " · " so it reads as one short sentence."""
    yesterday = today - timedelta(days=1)
    lines = []

    if show_amounts:
        spent_yesterday = spent_between(transactions, yesterday, yesterday)
        lines.append(f"Spent {money(spent_yesterday)} yesterday" if spent_yesterday > 0.004 else "Nothing spent yesterday")

    lines.append(pace_line(transactions, yesterday, show_amounts))
    if today.weekday() == 0:  # Monday
        lines.append(last_week_line(transactions, yesterday, show_amounts))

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
    """When ntfy should deliver: 8:00 am Chicago time, today if that's still ahead, else straight away."""
    eight_today = datetime.combine(now.date(), DELIVER_AT, tzinfo=CHICAGO)
    return eight_today if eight_today > now else None


def send(topic, title, body, deliver_at):
    """Posts the message to ntfy. Returns True when ntfy accepted it.
    It goes as JSON rather than as headers, because headers can't safely carry characters like "·"."""
    message = {"topic": topic, "title": title, "message": body, "click": APP_ADDRESS, "tags": ["moneybag"]}
    if deliver_at:
        message["delay"] = str(int(deliver_at.timestamp()))  # ntfy holds it until then
    request = urllib.request.Request(NTFY_SERVER, data=json.dumps(message).encode("utf-8"),
                                     headers={"Content-Type": "application/json"}, method="POST")
    with urllib.request.urlopen(request, timeout=SEND_TIMEOUT_SECONDS) as response:
        return 200 <= response.status < 300


def link_that_sends(topic, title, body, deliver_at):
    """The same message as a link: opening it sends the notification (ntfy's "publish by link")."""
    query = {"title": title, "message": body, "click": APP_ADDRESS, "tags": "moneybag"}
    if deliver_at:
        query["delay"] = str(int(deliver_at.timestamp()))
    return f"{NTFY_SERVER}/{urllib.parse.quote(topic)}/publish?{urllib.parse.urlencode(query)}"


def main(arguments):
    flags = {argument.split("=")[0] for argument in arguments if argument.startswith("--")}
    pretend_today = next((argument.split("=", 1)[1] for argument in arguments if argument.startswith("--today=")), None)
    positional = [argument for argument in arguments if not argument.startswith("--")]
    if len(positional) != 2:
        print(__doc__)
        return 2
    folder, topic = positional

    meta, transactions = load_database(folder)
    now = datetime.now(CHICAGO)
    today = date.fromisoformat(pretend_today) if pretend_today else now.date()
    title, body = morning_message(meta, transactions, today, show_amounts="--details" in flags)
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
        print(f"Could not reach ntfy ({error}). Open this link once to send it instead:")
        print(link_that_sends(topic, title, body, deliver_at))
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
