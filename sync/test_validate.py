"""Tests for sync/validate.py: one small fixture per rule (a good one and a bad one), plus the demo.

Usage:  python sync/test_validate.py

Only Python's standard library is used. Every fixture is a tiny database written into a temporary folder,
so nothing here touches real data. The checks run validate.py the way the nightly routine does: as a
program, reading its exit code and output.
"""
import copy
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
VALIDATE = os.path.join(HERE, "validate.py")
MORNING = os.path.join(HERE, "morning_notification.py")
DEMO = os.path.join(os.path.dirname(HERE), "public", "demo")


def good_meta():
    """The smallest meta.json that passes: one checking account, two categories, nothing else."""
    return {
        "schema": 1,
        "updated": "2026-11-24T02:55:00-06:00",
        "months": ["2026-11"],
        "accounts": [{"id": "chk", "name": "Checking", "type": "checking", "bal": 1000.00, "as_of": "2026-11-24"}],
        "categories": [{"name": "Groceries", "kind": "spend"}, {"name": "Pay", "kind": "income"}],
        "log": [],
    }


def spend(txn_id, amount=-10.00, merchant="Corner Shop", day="2026-11-10", **extra):
    transaction = {"id": txn_id, "acct": "chk", "date": day, "amt": amount, "merchant": merchant,
                   "kind": "spend", "cat": "Groceries"}
    transaction.update(extra)
    return transaction


def good_month(count=6):
    """A month with `count` distinct purchases, so a drop of more than 3 is easy to make."""
    return [spend(f"t{number}", amount=-10.00 - number, merchant=f"Shop {number}", day=f"2026-11-{number + 1:02d}")
            for number in range(count)]


def write_database(folder, meta, transactions, month="2026-11"):
    """Writes meta.json and one month file whose n matches the real count."""
    os.makedirs(folder, exist_ok=True)
    with open(os.path.join(folder, "meta.json"), "w", encoding="utf-8") as handle:
        json.dump(meta, handle)
    document = {"schema": 1, "month": month, "updated": meta["updated"], "n": len(transactions), "txns": transactions}
    with open(os.path.join(folder, f"txns-{month}.json"), "w", encoding="utf-8") as handle:
        json.dump(document, handle)


def run_validate(*arguments):
    """(exit code, output) of validate.py with the given arguments."""
    result = subprocess.run([sys.executable, VALIDATE, *arguments], capture_output=True, text=True, encoding="utf-8")
    return result.returncode, result.stdout


class ValidateTestCase(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.current = os.path.join(self.temp.name, "current")
        self.previous = os.path.join(self.temp.name, "previous")

    def make(self, folder, meta=None, transactions=None):
        write_database(folder, meta or good_meta(), transactions if transactions is not None else good_month())

    def assert_passes(self, *arguments):
        code, output = run_validate(*arguments)
        self.assertEqual(code, 0, output)
        return output

    def assert_fails(self, *arguments, containing):
        code, output = run_validate(*arguments)
        self.assertEqual(code, 1, output)
        self.assertIn(containing, output)


class BasicRules(ValidateTestCase):
    def test_good_database_passes_strictly(self):
        self.make(self.current)
        self.assert_passes(self.current, "--strict")

    def test_missing_meta_fails(self):
        os.makedirs(self.current)
        self.assert_fails(self.current, containing="meta.json missing")

    def test_count_header_must_match(self):
        self.make(self.current)
        path = os.path.join(self.current, "txns-2026-11.json")
        with open(path, encoding="utf-8") as handle:
            document = json.load(handle)
        document["n"] += 1
        with open(path, "w", encoding="utf-8") as handle:
            json.dump(document, handle)
        self.assert_fails(self.current, containing="n=")

    def test_duplicate_ids_fail(self):
        self.make(self.current, transactions=[spend("same"), spend("same", merchant="Other")])
        self.assert_fails(self.current, containing="duplicate transaction id")

    def test_spend_must_be_negative(self):
        self.make(self.current, transactions=[spend("t1", amount=10.00)])
        self.assert_fails(self.current, containing="needs amt < 0")

    def test_unknown_category_fails(self):
        self.make(self.current, transactions=[spend("t1", cat="Nope")])
        self.assert_fails(self.current, containing="unknown category")

    def test_warning_only_blocks_with_strict(self):
        meta = good_meta()
        meta["accounts"][0]["type"] = "credit"  # a positive balance on a credit account is only a warning
        self.make(self.current, meta=meta)
        self.assert_passes(self.current)
        self.assert_fails(self.current, "--strict", containing="positive bal")


class AgainstPrevious(ValidateTestCase):
    def test_unchanged_database_passes(self):
        self.make(self.previous)
        self.make(self.current)
        self.assert_passes(self.current, "--previous", self.previous, "--strict")

    def test_previous_flag_can_come_first(self):
        self.make(self.previous)
        self.make(self.current)
        self.assert_passes("--previous", self.previous, self.current)

    def test_month_losing_more_than_three_fails(self):
        self.make(self.previous, transactions=good_month(6))
        self.make(self.current, transactions=good_month(6)[:2])
        self.assert_fails(self.current, "--previous", self.previous, containing="(-4)")

    def test_month_losing_three_is_fine(self):
        self.make(self.previous, transactions=good_month(6))
        self.make(self.current, transactions=good_month(6)[:3])
        self.assert_passes(self.current, "--previous", self.previous)

    def test_log_line_that_explains_the_removal_downgrades_it_to_a_warning(self):
        self.make(self.previous, transactions=good_month(6))
        meta = good_meta()
        meta["log"] = [{"at": "2026-11-25T02:55:00-06:00", "by": "nightly", "summary": "Removed 4 duplicate rows."}]
        self.make(self.current, meta=meta, transactions=good_month(6)[:2])
        output = self.assert_passes(self.current, "--previous", self.previous)
        self.assertIn("WARN", output)

    def test_losing_a_transaction_with_a_note_fails(self):
        before = good_month(6)
        before[0]["note"] = "birthday gift"
        self.make(self.previous, transactions=before)
        self.make(self.current, transactions=before[1:])
        self.assert_fails(self.current, "--previous", self.previous, containing="t0")

    def test_losing_a_receipt_or_your_own_sorting_fails(self):
        for extra in ({"receipt": {"file": "abc", "name": "r.pdf", "summary": "x"}}, {"by": "user"}, {"by": "override"}):
            with self.subTest(extra=extra):
                before = good_month(6)
                before[0].update(extra)
                self.make(self.previous, transactions=before)
                self.make(self.current, transactions=before[1:])
                self.assert_fails(self.current, "--previous", self.previous, containing="t0")

    def test_losing_an_untouched_transaction_is_fine(self):
        before = good_month(6)
        self.make(self.previous, transactions=before)
        self.make(self.current, transactions=before[1:])
        self.assert_passes(self.current, "--previous", self.previous)

    def test_balance_moving_with_nothing_to_explain_it_fails(self):
        self.make(self.previous)
        meta = good_meta()
        meta["accounts"][0]["bal"] = 1500.00
        self.make(self.current, meta=meta)
        self.assert_fails(self.current, "--previous", self.previous, containing="balance moved")

    def test_balance_moving_by_a_dollar_or_less_is_fine(self):
        self.make(self.previous)
        meta = good_meta()
        meta["accounts"][0]["bal"] = 1000.75
        self.make(self.current, meta=meta)
        self.assert_passes(self.current, "--previous", self.previous)

    def test_balance_explained_by_new_transactions_passes(self):
        self.make(self.previous)
        meta = good_meta()
        meta["accounts"][0]["bal"] = 1000.00 - 40.00
        self.make(self.current, meta=meta, transactions=good_month(6) + [spend("t99", amount=-40.00, merchant="New Place")])
        self.assert_passes(self.current, "--previous", self.previous)

    def test_unexplained_move_with_a_fresh_as_of_is_only_a_warning(self):
        self.make(self.previous)
        meta = good_meta()
        meta["accounts"][0]["bal"] = 1500.00
        meta["accounts"][0]["as_of"] = "2026-11-25"
        self.make(self.current, meta=meta)
        output = self.assert_passes(self.current, "--previous", self.previous)
        self.assertIn("WARN", output)

    def test_look_alike_rows_warn(self):
        self.make(self.previous)
        twin = copy.deepcopy(good_month(6)[0])
        twin["id"] = "t0-again"
        self.make(self.current, transactions=good_month(6) + [twin])
        output = self.assert_passes(self.current, "--previous", self.previous)
        self.assertIn("possible duplicate", output)

    def test_look_alike_rows_do_not_fail_strict(self):
        # Two genuinely identical purchases on one day are normal, so --strict must let them through.
        self.make(self.previous)
        twin = copy.deepcopy(good_month(6)[0])
        twin["id"] = "t0-again"
        self.make(self.current, transactions=good_month(6) + [twin])
        self.assert_passes(self.current, "--previous", self.previous, "--strict")

    def test_missing_previous_folder_is_fine_even_with_strict(self):
        self.make(self.current)
        self.assert_passes(self.current, "--previous", os.path.join(self.previous, "never-made"), "--strict")

    def test_ordinary_log_words_do_not_excuse_a_loss(self):
        for summary in ("validator clean", "flagged a possible duplicate", "dropped receipt into Processed", "cleaned up"):
            with self.subTest(summary=summary):
                self.make(self.previous, transactions=good_month(6))
                meta = good_meta()
                meta["log"] = [{"at": "2026-11-25T02:55:00-06:00", "by": "nightly", "summary": summary}]
                self.make(self.current, meta=meta, transactions=good_month(6)[:2])
                self.assert_fails(self.current, "--previous", self.previous, containing="(-4)")

    def test_a_pending_charge_that_posted_under_a_new_id_is_not_a_loss(self):
        before = good_month(6)
        before[0]["note"] = "birthday gift"
        after = copy.deepcopy(before[1:]) + [spend("posted-1", amount=before[0]["amt"], merchant=before[0]["merchant"], day="2026-11-03", note="birthday gift")]
        self.make(self.previous, transactions=before)
        self.make(self.current, transactions=after)
        output = self.assert_passes(self.current, "--previous", self.previous)
        self.assertIn("look-alike", output)

    def test_look_alike_rows_are_ignored_without_previous(self):
        twin = copy.deepcopy(good_month(6)[0])
        twin["id"] = "t0-again"
        self.make(self.current, transactions=good_month(6) + [twin])
        _, output = run_validate(self.current)
        self.assertNotIn("possible duplicate", output)


class HousingFixtures(ValidateTestCase):
    """A database with rent in it, and a way to write the app's settings file next to it (no tests of its own)."""

    def housing_month(self):
        rent = spend("rent", amount=-1200.00, merchant="Maple Apartments", day="2026-11-01", cat="Housing")
        return good_month() + [rent]

    def housing_meta(self):
        meta = good_meta()
        meta["categories"].append({"name": "Housing", "kind": "spend", "group": "Living"})
        return meta

    def write_settings(self, text):
        with open(os.path.join(self.current, "app-settings.json"), "w", encoding="utf-8") as handle:
            handle.write(text)


class HousingAndTheSettingsFile(HousingFixtures):
    """Housing set apart from spending is decided in the app, from app-settings.json. validate.py never reads that file."""

    def test_housing_is_saved_as_plain_spending_and_passes(self):
        self.make(self.current, meta=self.housing_meta(), transactions=self.housing_month())
        self.assert_passes(self.current, "--strict")

    def test_the_housing_switch_in_app_settings_never_fails_strictly(self):
        self.make(self.current, meta=self.housing_meta(), transactions=self.housing_month())
        for settings in ('{"schema": 1, "housingIsRegular": true}', '{"schema": 1, "housingIsRegular": false}',
                         '{"schema": 1, "someNewSettingFromANewerApp": [1, 2]}', "not json at all"):
            with self.subTest(settings=settings):
                self.write_settings(settings)
                self.assert_passes(self.current, "--strict")


def run_morning(folder, today):
    """The morning notification's body for `today`, with amounts, printed instead of sent."""
    result = subprocess.run([sys.executable, MORNING, folder, "unused-topic", "--dry-run", "--details", f"--today={today}"],
                            capture_output=True, text=True, encoding="utf-8", env={**os.environ, "PYTHONUTF8": "1"})
    assert result.returncode == 0, result.stdout + result.stderr
    return result.stdout


class TheMorningSummaryAndHousing(HousingFixtures):
    """Rent is left out of the morning summary's spending unless the app says housing counts as regular spending."""

    def make_month_with_rent(self):
        yesterday = "2026-11-09"
        transactions = [spend("shop", amount=-10.00, merchant="Corner Shop", day=yesterday),
                        spend("rent", amount=-1200.00, merchant="Maple Apartments", day=yesterday, cat="Housing")]
        self.make(self.current, meta=self.housing_meta(), transactions=transactions)

    def test_rent_is_left_out_by_default(self):
        self.make_month_with_rent()
        self.assertIn("Spent $10.00 yesterday", run_morning(self.current, "2026-11-10"))

    def test_rent_is_left_out_when_the_setting_says_false_or_is_unreadable(self):
        self.make_month_with_rent()
        for settings in ('{"housingIsRegular": false}', "[]", "not json"):
            with self.subTest(settings=settings):
                self.write_settings(settings)
                self.assertIn("Spent $10.00 yesterday", run_morning(self.current, "2026-11-10"))

    def test_rent_counts_when_housing_is_regular_spending(self):
        self.make_month_with_rent()
        self.write_settings('{"housingIsRegular": true}')
        self.assertIn("Spent $1,210.00 yesterday", run_morning(self.current, "2026-11-10"))

    def test_a_housing_budget_still_tracks_housing_but_the_total_budget_does_not(self):
        self.make_month_with_rent()
        self.write_settings('{"budgets": {"total": 100, "categories": {"Housing": 1000}}}')
        output = run_morning(self.current, "2026-11-10")
        self.assertIn("Housing is $200.00 over budget", output)  # the Housing budget sees the $1,200 rent
        self.assertNotIn("Total spending", output)  # $10 of regular spending is nowhere near the $100 total


class TheDemo(unittest.TestCase):
    def test_demo_passes_strictly(self):
        code, output = run_validate(DEMO, "--strict")
        self.assertEqual(code, 0, output)


if __name__ == "__main__":
    unittest.main()
