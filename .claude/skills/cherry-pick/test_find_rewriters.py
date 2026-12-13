#!/usr/bin/env python3
"""Tests for find_rewriters.py's log parsing. Run: python3 -m unittest test_find_rewriters (from this folder).

They read rows with the cherrypick-log skill's own script, as find_rewriters.py does.
"""
from __future__ import annotations

import sys
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))

import find_rewriters as f  # noqa: E402


LOG = f.log_script()  # the cherrypick-log skill's own parsing, so a change to its format fails here


def row(status: str, full: str, upstream: str, details: str = "", notes: str = "") -> str:
    status = status or " "  # an empty Status is written as one space, as the log script does
    link = f"[{full[:10]}](https://github.com/o/r/commit/{full})"
    return f"| {status} | {link} | {upstream} | 2026-01-01 | t | a | {details} | {notes} |"


A = "a" * 40
B = "b" * 40
C = "c" * 40


class ParseRowTest(unittest.TestCase):
    def test_a_main_upstream_row_has_no_originals(self):
        self.assertEqual(f.parse_row(row("O", A, "komikku"), LOG),
                         (A, {"status": "O", "originals": [], "partial": False}))

    def test_a_copy_of_several_commits_lists_them_all(self):
        details = "pick of komikku `aaaaaaaaaa`, `bbbbbbbbbb` [origin]; partial copy: 2 of 4 cited commits not in komikku"
        _, parsed = f.parse_row(row("?", C, "↳ animiru", details), LOG)
        self.assertEqual(parsed["originals"], ["aaaaaaaaaa", "bbbbbbbbbb"])

    def test_only_a_copy_row_reads_pick_of(self):
        _, parsed = f.parse_row(row("", C, "animiru", "pick of komikku `aaaaaaaaaa` [origin]"), LOG)
        self.assertEqual(parsed["originals"], [])

    def test_a_partial_or_folded_note_marks_the_row(self):
        for note in ("Partial 2026-12-12: picked without the migration", "Folded 2026-12-12: the fix into the pick of x"):
            self.assertTrue(f.parse_row(row("?", A, "komikku", notes=note), LOG)[1]["partial"])

    def test_a_line_that_is_not_a_row_is_skipped(self):
        self.assertIsNone(f.parse_row("| komikku | 1 | 2 | 3 | 4 | 0 | 10 |", LOG))


class RowTargetTest(unittest.TestCase):
    rows = {
        A: {"status": "", "originals": [], "partial": False},
        B: {"status": "", "originals": ["aaaaaaaaaa"], "partial": False},
        C: {"status": "?", "originals": ["aaaaaaaaaa", "dddddddddd"], "partial": False},
    }

    def test_a_copy_of_one_commit_notes_the_original(self):
        self.assertEqual(f.row_target(self.rows, B), A)

    def test_a_copy_of_several_commits_notes_itself(self):
        self.assertEqual(f.row_target(self.rows, C), C)

    def test_a_main_upstream_commit_notes_itself(self):
        self.assertEqual(f.row_target(self.rows, A), A)

    def test_a_short_hash_two_rows_start_with_notes_the_copy(self):
        rows = {**self.rows, "aaaaaaaaaa" + "e" * 30: {"status": "", "originals": [], "partial": False}}
        self.assertEqual(f.row_target(rows, B), B)


class MergeRowTest(unittest.TestCase):
    def test_a_commit_listed_on_two_upstreams_is_here_when_either_row_says_so(self):
        aniyomi = {"status": "O", "originals": [], "partial": False}
        animiru = {"status": "", "originals": [], "partial": False}
        self.assertEqual(f.merge_row(animiru, aniyomi)["status"], "O")
        self.assertEqual(f.merge_row(aniyomi, animiru)["status"], "O")

    def test_a_partial_note_on_either_row_counts(self):
        plain = {"status": "?", "originals": [], "partial": False}
        partial = {"status": "?", "originals": [], "partial": True}
        self.assertTrue(f.merge_row(plain, partial)["partial"])


class CommitHitsTest(unittest.TestCase):
    def test_upstream_own_files_are_not_traced(self):
        """Komikku's changelog, cherry-pick log and known issues aren't carried, so nothing rewrites them here."""
        files = [("M", "CHANGELOG.md"), ("M", "cherrypick_log.md"), ("M", "ISSUES.md"), ("A", "app/New.kt"), ("M", "app/A.kt")]
        changed = "".join(f"{kind}\0{path}\0" for kind, path in files)
        with mock.patch.object(f, "git", return_value=changed), mock.patch.object(f, "file_hits") as traced:
            f.commit_hits(A)
        self.assertEqual([call.args[1] for call in traced.call_args_list], ["app/A.kt"])


class EarliestSinceTest(unittest.TestCase):
    def test_an_upstream_can_start_earlier(self):
        config = {"since": "2025-01-01", "main_upstream": {"name": "komikku"},
                  "additional_upstreams": [{"name": "aniyomi", "since": "2024-06-01"}]}
        self.assertEqual(f.earliest_since(config), "2024-06-01")

    def test_no_date_traces_everything(self):
        self.assertEqual(f.earliest_since({}), "")


if __name__ == "__main__":
    unittest.main()
