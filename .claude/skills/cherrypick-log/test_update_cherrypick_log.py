"""Unit tests for update_cherrypick_log.py (stdlib only; one test builds a throwaway git repository).

Run: python3 -m unittest discover -s .claude/skills/cherrypick-log -p 'test_*.py'
"""

import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from collections import Counter
from unittest import mock

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))

import update_cherrypick_log as m  # noqa: E402

UP = m.Upstream("main", "main", "main", "owner/repo")


def commit(ch: str, message: str, date: str) -> m.Commit:
    return m.Commit(ch * 40, date, "a", "a@x", "a", "a@x", message, repo=UP.name)


def revert_of(ch: str, target: m.Commit, date: str) -> m.Commit:
    return commit(ch, f'Revert "{target.subject}"\n\nThis reverts commit {target.full}.', date)


def render(commits, states=None):
    """Rows as cmd_update builds them: (entry, cells) with status and notes from `states`."""
    states = states or [("", "")] * len(commits)
    return [
        (m.Entry(c, UP, "primary", c.full), [st, "", UP.name, c.date, c.subject, "a", "", notes])
        for c, (st, notes) in zip(commits, states)
    ]


def rerender(rows, extra=()):
    """Next run: release script omissions like cmd_update does, then add new commits."""
    released = [(e, list(m.release_script_flag(c[0], c[-1]))) for e, c in rows]
    return render([e.commit for e, _ in released] + list(extra), [tuple(x) for _, x in released] + [("", "")] * len(extra))


def statuses(rows):
    return [cells[0] for _, cells in rows]


def fake_builder(cfg, logs, changed=None):
    """A Builder reading `logs` (newest first, like git log) and `changed` paths instead of git."""

    class FakeBuilder(m.Builder):
        def log(self, up, since):
            return [x for x in logs[up.name] if not since or x.date >= since]

        def path_excluded(self, up):
            text = "".join(f"\x1e{c.full}\n\n" + "\n".join((changed or {}).get(c.full, [])) for c in logs[up.name])
            with mock.patch.object(m, "git", return_value=text):
                return super().path_excluded(up)

    return FakeBuilder(Path("."), cfg)


def mk(ch, msg, date, repo):
    return m.Commit(ch * 40, date, "a", "a@x", "a", "a@x", msg, repo=repo)


class RevertChainTest(unittest.TestCase):
    def setUp(self):
        self.c = commit("c", "Feature", "2026-01-01")
        self.r1 = revert_of("d", self.c, "2026-01-02")
        self.r2 = revert_of("e", self.r1, "2026-01-03")

    def test_pair_is_flagged_with_previous_status(self):
        rows = render([self.c, self.r1], [("?", ""), ("", "")])
        m.flag_revert_chains(rows)
        self.assertEqual(statuses(rows), ["?", "?"])
        self.assertIn("Cancels out (script): reverted by", rows[0][1][-1])
        self.assertIn("[was: ?]", rows[0][1][-1])
        self.assertIn("[was: empty]", rows[1][1][-1])

    def test_extended_chain_is_recomputed(self):
        rows = render([self.c, self.r1])
        m.flag_revert_chains(rows)
        rows = rerender(rows, extra=[self.r2])
        m.flag_revert_chains(rows)
        # odd chain: the original keeps the net change, the revert pair cancels out
        self.assertEqual(statuses(rows), ["", "?", "?"])
        self.assertEqual(rows[0][1][-1], "")

    def test_rerun_is_stable(self):
        rows = render([self.c, self.r1])
        m.flag_revert_chains(rows)
        first = [list(c) for _, c in rows]
        rows = rerender(rows)
        m.flag_revert_chains(rows)
        self.assertEqual([c for _, c in rows], first)

    def test_legacy_x_omission_becomes_flag(self):
        legacy = "Omitted (script): cancels out - reverted by `dddddddddd` [was: empty]"
        rows = render([self.c, self.r1], [("X", legacy), ("X", legacy.replace("reverted by", "reverts"))])
        rows = rerender(rows)
        m.flag_revert_chains(rows)
        self.assertEqual(statuses(rows), ["?", "?"])
        self.assertNotIn("Omitted (script)", rows[0][1][-1])

    def test_manual_x_blocks_chain(self):
        rows = render([self.c, self.r1], [("X", "won't pick"), ("", "")])
        m.flag_revert_chains(rows)
        self.assertEqual(statuses(rows), ["X", ""])
        self.assertEqual(rows[0][1][-1], "won't pick")

    def test_ai_verdict_blocks_chain(self):
        rows = render([self.c, self.r1], [("", "AI checked 2026-10-03: not found - x"), ("", "")])
        m.flag_revert_chains(rows)
        self.assertEqual(statuses(rows), ["", ""])

    def test_partial_pick_blocks_chain(self):
        note = "Partial 2026-11-02: picked without x"
        rows = render([self.c, self.r1], [("?", note), ("", "")])
        m.flag_revert_chains(rows)
        self.assertEqual(statuses(rows), ["?", ""])
        self.assertEqual(rows[0][1][-1], note)

    def test_picked_side_blocks_chain(self):
        rows = render([self.c, self.r1], [("O", ""), ("", "")])
        m.flag_revert_chains(rows)
        self.assertEqual(statuses(rows), ["O", ""])


class ReleaseTest(unittest.TestCase):
    def test_manual_x_untouched(self):
        self.assertEqual(m.release_script_flag("X", "my reason"), ("X", "my reason"))

    def test_restores_recorded_status_and_keeps_user_notes(self):
        notes = "mine; Cancels out (script): reverts `abc` [was: ?]"
        self.assertEqual(m.release_script_flag("?", notes), ("?", "mine"))
        self.assertEqual(m.release_script_flag("?", "Cancels out (script): reverts `abc` [was: empty]"), ("", ""))

    def test_legacy_x_note_is_released(self):
        self.assertEqual(m.release_script_flag("X", "Omitted (script): cancels out - reverts `abc`"), ("", ""))
        self.assertEqual(m.release_script_flag("X", "Omitted (script): x [was: ?]"), ("?", ""))

    def test_manual_x_on_new_flag_is_kept(self):
        self.assertEqual(m.release_script_flag("X", "Cancels out (script): reverts `abc` [was: empty]"), ("X", ""))

    def test_ai_reviewed_row_untouched(self):
        notes = "Cancels out (script): reverts `abc` [was: empty]; AI checked 2026-10-06: not found - x"
        self.assertEqual(m.release_script_flag("?", notes), ("?", notes))

    def test_user_text_before_mark_is_kept(self):
        notes = "ok, Cancels out (script): reverts `abc` [was: empty];mine"
        self.assertEqual(m.release_script_flag("?", notes), ("", "ok;mine"))
        self.assertEqual(m.release_script_flag("?", "a &lt; Cancels out (script): x [was: empty]"), ("", "a &lt;"))

    def test_bogus_recorded_status_is_ignored(self):
        self.assertEqual(m.release_script_flag("?", "Cancels out (script): x [was: done]"), ("", ""))

    def test_stale_note_removed_when_status_changed_by_hand(self):
        notes = "Cancels out (script): reverts `abc` [was: empty]; picked manually"
        self.assertEqual(m.release_script_flag("O", notes), ("O", "picked manually"))

    def test_escaped_entity_in_note_is_kept(self):
        notes = "use a &lt;b&gt; tag; Cancels out (script): x [was: empty]"
        self.assertEqual(m.release_script_flag("?", notes), ("", "use a &lt;b&gt; tag"))

    def test_user_separators_are_kept(self):
        notes = "a;b; Cancels out (script): x [was: empty]; c"
        self.assertEqual(m.release_script_flag("?", notes), ("", "a;b; c"))


class CarryOverTest(unittest.TestCase):
    def test_manual_status_kept(self):
        self.assertEqual(m.carry_over("O", "", ""), ("O", ""))
        self.assertEqual(m.carry_over("X", "no", "O"), ("X", "no"))

    def test_rechecked_without_ai_note(self):
        self.assertEqual(m.carry_over("?", "", ""), ("", ""))
        self.assertEqual(m.carry_over("", "", "?"), ("?", ""))

    def test_ai_verdict_kept_unless_strong_evidence(self):
        note = "AI checked 2026-10-03: partial - x"
        self.assertEqual(m.carry_over("?", note, ""), ("?", note))
        self.assertEqual(m.carry_over("", note, "?"), ("", note))
        self.assertEqual(m.carry_over("?", note, "O"), ("O", note))

    def test_partial_pick_always_kept(self):
        for note in (
            "Partial 2026-10-31: picked without removing `className`",
            "Folded 2026-11-02: github_utils.py into the pick of bec637b61c.",
            "Plan 2026-10-29: x; Partial 2026-11-01: picked without y",
        ):
            self.assertEqual(m.carry_over("?", note, ""), ("?", note))
            self.assertEqual(m.carry_over("?", note, "?"), ("?", note))
            # O evidence can't see a left-out part under partial_ignore_paths (e.g. a migration).
            self.assertEqual(m.carry_over("?", note, "O"), ("?", note))

    def test_partial_note_only_keeps_a_question_mark(self):
        note = "Partial 2026-10-31: picked without x"
        self.assertEqual(m.carry_over("", note, ""), ("", note))
        self.assertEqual(m.carry_over("", note, "?"), ("?", note))
        self.assertEqual(m.carry_over("O", note, ""), ("O", note))

    def test_partial_mark_needs_its_date(self):
        for note in ("a partial pick", "Partial: no date", "Folded into 5b791b1641", "partial 2026-10-31: lowercase"):
            self.assertEqual(m.carry_over("?", note, ""), ("", note))

    def test_script_omission_released_then_rechecked(self):
        self.assertEqual(m.carry_over("?", "Cancels out (script): x [was: empty]", ""), ("", ""))
        self.assertEqual(m.carry_over("X", "Omitted (script): x [was: empty]", "?"), ("?", ""))


class KeptRowTest(unittest.TestCase):
    """Rows dated before `since` change only on strong evidence, or to '?' when they are a partial pick."""

    PARTIAL = "master `abc` [hash of mihon (partial: 1 of 3 files not picked)]"

    def cells(self, status, details="pre-2024-01-01", notes=""):
        return [status, "[c](link)", "mihon", "2023-05-01", "Title", "a", details, notes]

    def test_partial_citation_makes_an_empty_row_maybe(self):
        cells = m.recheck_kept_row(self.cells(""), "?", [self.PARTIAL])
        self.assertEqual((cells[0], cells[6]), ("?", f"pre-2024-01-01; {self.PARTIAL}"))

    def test_other_maybe_evidence_leaves_it_empty(self):
        cells = m.recheck_kept_row(self.cells(""), "?", ["master `abc` [title]"])
        self.assertEqual((cells[0], cells[6]), ("", "pre-2024-01-01"))

    def test_maybe_and_ai_verdicts_are_kept(self):
        self.assertEqual(m.recheck_kept_row(self.cells("?"), "?", [self.PARTIAL])[6], "pre-2024-01-01")
        self.assertEqual(m.recheck_kept_row(self.cells("X"), "?", [self.PARTIAL])[0], "X")

    def test_done_evidence_still_wins(self):
        cells = m.recheck_kept_row(self.cells(""), "O", ["master `abc` [hash of mihon]"])
        self.assertEqual((cells[0], cells[6]), ("O", "pre-2024-01-01; master `abc` [hash of mihon]"))
        partial = self.cells("?", notes="Partial 2026-01-01: picked without x")
        self.assertEqual(m.recheck_kept_row(partial, "O", ["master `abc` [hash of mihon]"])[0], "?")


class ExcludeOnlyPathsTest(unittest.TestCase):
    PREFIXES = ["src", "lib-multisrc"]

    def test_only_under(self):
        self.assertTrue(m.only_under(["src/en/a/A.kt", "lib-multisrc/t/T.kt"], self.PREFIXES))
        self.assertFalse(m.only_under(["src/en/a/A.kt", "lib/x/X.kt"], self.PREFIXES))
        self.assertFalse(m.only_under(["srcfoo/x", "lib-multisrcx/y"], self.PREFIXES))
        self.assertFalse(m.only_under([], self.PREFIXES))  # empty commit is kept
        self.assertTrue(m.only_under(["README.md"], ["README.md"]))

    def test_parse_name_only(self):
        text = "\x1eaaa\n\nsrc/a\nlib/b\n\x1ebbb\n\x1eccc\n\nsrc/c\n"
        self.assertEqual(m.parse_name_only(text), {"aaa": ["src/a", "lib/b"], "bbb": [], "ccc": ["src/c"]})

    def test_module_of(self):
        self.assertEqual(m.module_of("src/en/foo/src/eu/kanade/Foo.kt"), "src/en/foo")
        self.assertEqual(m.module_of("src/en/foo/res/mipmap-hdpi/ic_launcher.png"), "src/en/foo")
        self.assertEqual(m.module_of("src/en/foo/assets/i18n/messages.properties"), "src/en/foo")
        self.assertEqual(m.module_of("src/en/foo/build.gradle"), "src/en/foo")
        self.assertEqual(m.module_of("lib-multisrc/madara/src/eu/kanade/Madara.kt"), "lib-multisrc/madara")
        self.assertEqual(m.module_of("lib-multisrc/madara/build.gradle.kts"), "lib-multisrc/madara")

    def test_config_is_normalized_and_checked(self):
        up = m.Upstream("u", "u", "main", "o/r", ["/src/", "lib-multisrc/", "/"])
        self.assertEqual(up.exclude_only_paths, ["src", "lib-multisrc"])
        self.assertEqual(m.Upstream("u", "u", "main", "o/r").exclude_only_paths, [])
        self.assertEqual(m.Upstream("u", "u", "main", "o/r").repo_wide_min_modules, 0)
        for bad in ({"exclude_only_paths": "src/"}, {"repo_wide_min_modules": "5"}, {"repo_wide_min_modules": -1}):
            with self.assertRaises(SystemExit):
                m.Upstream("u", "u", "main", "o/r", **bad)

    def test_build_drops_path_only_commits(self):
        prim = m.Upstream("prim", "prim", "main", "o/prim", ["src"])
        sec = m.Upstream("sec", "sec", "main", "o/sec", ["src"])
        cfg = m.Config("master", "2026-01-01", "out.md", "", prim, [sec])
        p_src = mk("1", "Fix a source", "2026-01-02", "prim")
        p_lib = mk("2", "Update a lib", "2026-01-03", "prim")
        s_pick = mk("3", f"Fix a source\n\n(cherry picked from commit {p_src.full})", "2026-01-04", "sec")
        s_src = mk("4", "Own source fix", "2026-01-05", "sec")
        changed = {
            p_src.full: ["src/en/a/A.kt"],
            p_lib.full: ["lib/x/X.kt", "src/en/a/A.kt"],
            s_pick.full: ["core/Util.kt"],
            s_src.full: ["src/all/b/B.kt"],
        }
        logs = {"prim": [p_lib, p_src], "sec": [s_src, s_pick]}

        entries = fake_builder(cfg, logs, changed).build()
        self.assertEqual([e.commit.full for e in entries], [s_pick.full, p_lib.full])
        pick = entries[0]
        self.assertEqual(pick.kind, "own")
        self.assertTrue(pick.pre_pick)
        self.assertIn("(not listed: only changes under src)", pick.details[0])

    def test_build_keeps_repo_wide_commits(self):
        prim = m.Upstream("prim", "prim", "main", "o/prim", ["src", "lib-multisrc"], repo_wide_min_modules=3)
        sec = m.Upstream("sec", "sec", "main", "o/sec")
        cfg = m.Config("master", "2026-01-01", "out.md", "", prim, [sec])
        narrow = mk("1", "Fix two sources", "2026-01-02", "prim")
        wide = mk("2", "Refactor UrlActivities", "2026-01-03", "prim")
        changed = {
            narrow.full: ["src/en/a/src/A.kt", "src/en/a/res/icon.png", "src/en/b/build.gradle"],
            wide.full: ["src/en/a/src/A.kt", "src/en/b/src/B.kt", "lib-multisrc/t/src/T.kt"],
        }
        entries = fake_builder(cfg, {"prim": [wide, narrow], "sec": []}, changed).build()
        self.assertEqual([e.commit.full for e in entries], [wide.full])
        self.assertEqual(entries[0].details[0], "repo-wide: 3 modules, only under src, lib-multisrc")

    def test_repo_wide_needs_a_threshold(self):
        prim = m.Upstream("prim", "prim", "main", "o/prim", ["src"])
        cfg = m.Config("master", "2026-01-01", "out.md", "", prim, [m.Upstream("sec", "sec", "main", "o/sec")])
        wide = mk("2", "Refactor everything", "2026-01-03", "prim")
        changed = {wide.full: [f"src/en/s{i}/src/S.kt" for i in range(50)]}
        self.assertEqual(fake_builder(cfg, {"prim": [wide], "sec": []}, changed).build(), [])


def fake_target_git(log, changes, files):
    """`git` for TargetIndex: the target branch's `log`, commits' (status, path) `changes`, and `rev:path` files."""

    def run(*args, cwd, check=True, stdin=None):
        if args[0] == "rev-parse":
            return args[-1].removesuffix("^{commit}") + "\n"
        if args[0] == "rev-list":
            return ""
        if args[0] == "cat-file":  # a rev exists when it has some file
            revs = [line.removesuffix("^{tree}") for line in stdin.split()]
            return "".join("tree\n" if any(f.startswith(f"{r}:") for f in files) else f"{r}^{{tree}} missing\n" for r in revs)
        if "ls-tree" in args:
            rev, roots = args[args.index("--") - 1], args[args.index("--") + 1 :]
            paths = [f.split(":", 1)[1] for f in files if f.startswith(f"{rev}:")]
            return "".join(f"{p}\0" for p in paths if any(p == r or p.startswith(f"{r}/") for r in roots))
        if "--name-status" in args:
            return "".join(f"\x1e{h}\n\n" + "".join(f"{st}\t{p}\n" for st, p in changes.get(h, [])) for h in stdin.split())
        return "".join(
            f"{c.full}\x1f{c.date}\x1f{c.author}\x1f{c.author_email}\x1fa\x1fa@x\x1f{c.message}\x1e" for c in log
        )

    return run


class TargetPinTest(unittest.TestCase):
    def test_target_branch_is_read_at_one_commit(self):
        """History, citations and declarations all come from the tip read at the start, even if the branch moves."""
        calls = []

        def git(*args, cwd, check=True, stdin=None):
            calls.append(args)
            if args[0] == "rev-parse":
                return "f" * 40 + "\n"
            return ""

        with mock.patch.object(m, "git", side_effect=git):
            target = m.TargetIndex(Path("."), "master", [])
            target.dependency_versions()
        self.assertEqual(target.ref, "f" * 40)
        self.assertFalse([a for a in calls[1:] if "master" in a])


class PartialPickTest(unittest.TestCase):
    def test_parse_name_status(self):
        text = "\x1eaaa\n\nM\tcore/A.kt\nA\tlib/x/b c.kt\n\x1ebbb\n"
        self.assertEqual(m.parse_name_status(text), {"aaa": [("M", "core/A.kt"), ("A", "lib/x/b c.kt")], "bbb": []})

    def test_checked_paths(self):
        changes = [("M", "src/en/a/A.kt"), ("M", "core/U.kt"), ("A", "README.md")]
        self.assertEqual(m.checked_paths(m.Upstream("u", "u", "main", "o/r", ["src"]), changes), changes[1:])
        sec = m.Upstream("s", "s", "main", "o/s", partial_check_paths=["/src/"])
        self.assertEqual(sec.partial_check_paths, ["src"])
        self.assertEqual(m.checked_paths(sec, changes), changes[:1])
        with self.assertRaises(SystemExit):
            m.Upstream("s", "s", "main", "o/s", partial_check_paths="src/")

    def test_checked_paths_skips_ignored_paths(self):
        changes = [("M", "CHANGELOG.md"), ("M", "app/A.kt"), ("A", "data/migrations/9.sqm")]
        up = m.Upstream("u", "u", "main", "o/r", partial_ignore_paths=["CHANGELOG.md", "/data/migrations/"])
        self.assertEqual(up.partial_ignore_paths, ["CHANGELOG.md", "data/migrations"])
        self.assertEqual(m.checked_paths(up, changes), changes[1:2])
        with self.assertRaises(SystemExit):
            m.Upstream("u", "u", "main", "o/r", partial_ignore_paths="CHANGELOG.md")

    def test_unpicked_files(self):
        here = {"core/Old.kt", "core/Kept.kt", "lib/x/src/main/X.kt"}
        changes = [
            ("A", "core/New.kt"),  # picked
            ("M", "core/Kept.kt"),  # left out, the target has it
            ("A", "core/Skipped.kt"),  # left out, added to a module the target has
            ("D", "core/Old.kt"),  # left out, the target still has it
            ("D", "core/Gone.kt"),  # n/a: the target never had it
            ("M", "core/Dropped.kt"),  # n/a: changed upstream, but the target has no such file
            ("A", "lib/other/src/M.kt"),  # n/a: a lib the target doesn't have
            ("A", "lib/x/src/upstream/X.kt"),  # picked as lib/x/src/fork/X.kt
            ("M", "build.gradle.kts"),  # n/a: root file the target doesn't have
        ]
        picked = {"core/New.kt", "lib/x/src/fork/X.kt"}
        missing, applicable = m.unpicked_files(changes, picked, here)
        self.assertEqual(missing, ["core/Kept.kt", "core/Skipped.kt", "core/Old.kt"])
        self.assertEqual(applicable, 5)
        self.assertEqual(m.unpicked_files(changes[:1], picked, here), ([], 1))

    def test_unpicked_files_adapted_paths_and_new_modules(self):
        here = {"lib/x/src/fork/X.kt", "core/src/a/A.kt", "core/src/b/A.kt"}
        changes = [
            ("M", "lib/x/src/upstream/X.kt"),  # the target has it at an adapted path
            ("M", "core/src/a/A.kt"),  # the target has this path: a change to core/src/b/A.kt doesn't carry it
            ("A", "lib/new/src/One.kt"),  # picked
            ("A", "lib/new/src/Two.kt"),  # applies: the picks add the module
            ("M", "lib/y/src/upstream/Y.kt"),  # picked as lib/y/src/fork/Y.kt, which the target didn't have yet
        ]
        picked = {"core/src/b/A.kt", "lib/new/src/One.kt", "lib/y/src/fork/Y.kt"}
        missing = ["lib/x/src/upstream/X.kt", "core/src/a/A.kt", "lib/new/src/Two.kt"]
        self.assertEqual(m.unpicked_files(changes, picked, here), (missing, 5))
        self.assertEqual(m.unpicked_files(changes, picked | {"lib/x/src/fork/X.kt"}, here), (missing[1:], 5))

    def test_load_files_skips_a_root_commits_parent(self):
        files = {"c^:core/A.kt", "c^:lib/y/B.kt"}
        with mock.patch.object(m, "git", side_effect=fake_target_git([], {}, files)) as g:
            target = m.TargetIndex(Path("."), "master", [])
            target.load_files({"c^:core", "c^:lib/x", "root^:core"})
            target.load_files({"c^:core"})  # already read
        self.assertEqual(target.files["c^"], {"core/A.kt"})
        self.assertEqual(target.files["root^"], set())
        ls_tree = [call for call in g.call_args_list if "ls-tree" in call.args]
        self.assertEqual([call.args[call.args.index("--") - 1] for call in ls_tree], ["c^"])
        self.assertTrue(all(call.kwargs.get("check", True) for call in ls_tree))

    def test_partial_pick_is_maybe_until_the_rest_is_picked(self):
        prim = m.Upstream("prim", "prim", "main", "o/prim", ["src"])
        cfg = m.Config("master", "2026-01-01", "out.md", "", prim, [m.Upstream("sec", "sec", "main", "o/sec")])
        up = mk("1", "Add support for the new lib", "2026-01-02", "prim")
        part = mk("a", f"Add support for the new lib\n\n(cherry picked from commit {up.full})", "2026-01-03", "t")
        rest = mk("b", f"The rest of it\n\n(cherry picked from commit {up.full[:12]})", "2026-01-04", "t")
        changes = {
            up.full: [("A", "core/Cache.kt"), ("M", "core/Source.kt"), ("M", "src/en/a/A.kt")],
            part.full: [("A", "core/Cache.kt")],
            rest.full: [("M", "core/Source.kt")],
        }
        files = {f"{part.full}^:core/Source.kt"}

        def detect(log, done=()):
            builder = fake_builder(cfg, {"prim": [up], "sec": []})
            entries = builder.build()
            with mock.patch.object(m, "git", side_effect=fake_target_git(log, changes, files)):
                builder.detect(entries, done)
            return entries[0]

        e = detect([part])
        self.assertEqual(e.status, "?")  # the matching title doesn't make it O
        self.assertEqual(e.details, [f"master `{part.short}` [hash of prim (partial: 1 of 2 files not picked), title+author]"])
        e = detect([part], done={up.full})  # a row already marked O isn't checked
        self.assertEqual(e.status, "O")
        self.assertEqual(e.details, [f"master `{part.short}` [hash of prim, title+author]"])
        e = detect([rest, part])
        self.assertEqual(e.status, "O")
        # the hash names the newest pick, even though it cites a short hash
        self.assertEqual(e.details, [f"master `{rest.short}` [hash of prim]", f"master `{part.short}` [title+author]"])


class OrderTest(unittest.TestCase):
    def setUp(self):
        self.prim = m.Upstream("prim", "prim", "main", "o/prim")
        self.sec = m.Upstream("sec", "sec", "main", "o/sec", ["src"])
        self.cfg = m.Config("master", "2026-01-01", "out.md", "", self.prim, [self.sec])
        self.m1 = mk("1", "Older main commit", "2026-01-01", "prim")
        self.m2 = mk("2", "Newer main commit", "2026-01-03", "prim")

    def copy(self, ch, p, date):
        return mk(ch, f"{p.subject}\n\n(cherry picked from commit {p.full})", date, "sec")

    def test_copies_above_originals_and_own_commits_below_newer_copies(self):
        ms1, ms2 = self.copy("3", self.m1, "2026-01-02"), self.copy("6", self.m2, "2026-01-06")
        s2, s3 = mk("4", "Own commit", "2026-01-04", "sec"), mk("5", "Another own commit", "2026-01-05", "sec")
        logs = {"prim": [self.m2, self.m1], "sec": [ms2, s3, s2, ms1]}

        entries = fake_builder(self.cfg, logs).build()
        self.assertEqual([e.commit for e in entries], [ms2, self.m2, s3, s2, ms1, self.m1])
        self.assertEqual([e.kind for e in entries], ["copy", "primary", "own", "own", "copy", "primary"])

    def test_own_commits_go_below_the_newer_copys_original(self):
        s_old = mk("4", "Own commit", "2026-01-02", "sec")
        ms2 = self.copy("6", self.m2, "2026-01-06")
        logs = {"prim": [self.m2, self.m1], "sec": [ms2, s_old]}
        entries = fake_builder(self.cfg, logs).build()
        self.assertEqual([e.commit for e in entries], [ms2, self.m2, s_old, self.m1])

    def test_own_commits_without_a_newer_copy_go_by_date(self):
        s_mid, s_old = mk("4", "Own commit", "2026-01-02", "sec"), mk("5", "Older own commit", "2026-01-01", "sec")
        logs = {"prim": [self.m2, self.m1], "sec": [s_mid, s_old]}
        entries = fake_builder(self.cfg, logs).build()
        # each goes above the newest main commit that isn't newer than it (the same date counts)
        self.assertEqual([e.commit for e in entries], [self.m2, s_mid, s_old, self.m1])
        # one older than every main commit goes last
        builder = fake_builder(self.cfg, {"prim": [self.m2], "sec": [s_mid]})
        self.assertEqual([e.commit for e in builder.build()], [self.m2, s_mid])

    def test_own_commits_without_a_newer_copy_go_first(self):
        ms1 = self.copy("3", self.m1, "2026-01-02")
        s_new = mk("4", "Own commit", "2026-01-04", "sec")
        logs = {"prim": [self.m2, self.m1], "sec": [s_new, ms1]}
        entries = fake_builder(self.cfg, logs).build()
        self.assertEqual([e.commit for e in entries], [s_new, self.m2, ms1, self.m1])

    def test_copy_of_settled_original_is_placed_like_an_own_commit(self):
        ms1, ms2 = self.copy("3", self.m1, "2026-01-02"), self.copy("6", self.m2, "2026-01-06")
        s2, s3 = mk("4", "Own commit", "2026-01-04", "sec"), mk("5", "Another own commit", "2026-01-05", "sec")
        logs = {"prim": [self.m2, self.m1], "sec": [ms2, s3, s2, ms1]}
        builder = fake_builder(self.cfg, logs)
        builder.build()

        # M1 settled: MS1 follows the nearest newer attached copy (MS2), below M2 with the own commits
        entries = builder.arrange({self.m1.full})
        self.assertEqual([e.commit for e in entries], [ms2, self.m2, s3, s2, ms1, self.m1])
        self.assertEqual([e.detached for e in entries], [False, False, False, False, True, False])
        self.assertEqual(entries[4].cluster, self.m1.full)  # still shares M1's status

        # M2 settled: MS2 has no newer attached copy to follow, so it goes first with the own commits after it
        entries = builder.arrange({self.m2.full})
        self.assertEqual([e.commit for e in entries], [ms2, s3, s2, self.m2, ms1, self.m1])

        # both settled: no SY commit has a newer attached copy, so each goes by its date among the main commits
        entries = builder.arrange({self.m1.full, self.m2.full})
        self.assertEqual([e.commit for e in entries], [ms2, s3, s2, self.m2, ms1, self.m1])

        # M1 and its copy MS1 both settled: MS1 stays above M1
        entries = builder.arrange({self.m1.full, ms1.full})
        self.assertEqual([e.commit for e in entries], [ms2, self.m2, s3, s2, ms1, self.m1])
        self.assertFalse(any(e.detached for e in entries))

    def test_settled_group_does_not_anchor_own_commits(self):
        # SY picks the old main commit M1 late, after the own commits S2 and S3 (as SY's bf6ffe61b8 follows its copy of
        # mihon dfb3091e38)
        ms1, ms2 = self.copy("3", self.m1, "2026-01-07"), self.copy("6", self.m2, "2026-01-08")
        s2, s3 = mk("4", "Own commit", "2026-01-04", "sec"), mk("5", "Another own commit", "2026-01-05", "sec")
        logs = {"prim": [self.m2, self.m1], "sec": [ms2, ms1, s3, s2]}
        builder = fake_builder(self.cfg, logs)
        # open: the own commits follow their nearest newer copy, MS1, down to M1
        self.assertEqual([e.commit for e in builder.build()], [ms2, self.m2, ms1, self.m1, s3, s2])

        # M1 and MS1 settled: MS1 stays above M1 but anchors nothing, so the own commits go by their date, above M2
        entries = builder.arrange({self.m1.full, ms1.full})
        self.assertEqual([e.commit for e in entries], [s3, s2, ms2, self.m2, ms1, self.m1])
        self.assertFalse(any(e.detached for e in entries))

        # a copy settled while its original is open still anchors them
        entries = builder.arrange({ms1.full})
        self.assertEqual([e.commit for e in entries], [ms2, self.m2, ms1, self.m1, s3, s2])

    def test_squash_copy_moves_to_newest_unsettled_original(self):
        both = mk("3", f"Squash\n\n(cherry picked from commit {self.m1.full})\n(cherry picked from commit {self.m2.full})",
                  "2026-01-04", "sec")
        builder = fake_builder(self.cfg, {"prim": [self.m2, self.m1], "sec": [both]})
        self.assertEqual([e.commit for e in builder.build()], [both, self.m2, self.m1])
        entries = builder.arrange({self.m2.full})
        self.assertEqual([e.commit for e in entries], [self.m2, both, self.m1])
        self.assertFalse(entries[1].detached)

    def test_path_excluded_copy_does_not_anchor(self):
        ms1 = self.copy("3", self.m1, "2026-01-02")
        s2 = mk("4", "Own commit", "2026-01-04", "sec")
        logs = {"prim": [self.m2, self.m1], "sec": [s2, ms1]}
        entries = fake_builder(self.cfg, logs, {ms1.full: ["src/a/A.kt"]}).build()
        self.assertEqual([e.commit for e in entries], [s2, self.m2, self.m1])


def unified(path, *lines, binary=False):
    """A ``git show -U0`` diff of one file with the given ``+`` / ``-`` lines."""
    head = f"diff --git a/{path} b/{path}\nindex 1..2 100644\n"
    if binary:
        return head + f"Binary files a/{path} and b/{path} differ\n"
    return head + f"--- a/{path}\n+++ b/{path}\n@@ -1 +1 @@\n" + "".join(f"{line}\n" for line in lines)


class RevertTitleTest(unittest.TestCase):
    def test_similar_needs_the_same_revert_prefix(self):
        def similar(a, b):
            return m.similar(m.norm_title(a), m.norm_title(b))

        self.assertFalse(similar('Revert "Bump workflows JDK to 21 (#3053)"', "Bump workflows JDK to 21 (#3053)"))
        self.assertFalse(similar('Revert "Reapply "Fix thread starvation""', 'Revert "Fix thread starvation"'))
        self.assertTrue(similar('Revert "Fix thread starvation (#2955)"', 'Revert "Fix thread starvation" (#2955)'))
        self.assertTrue(similar("Reverted the reader slider change", "Reverted the reader slider changes"))

    def test_revert_is_not_paired_with_the_commit_it_reverts(self):
        prim = m.Upstream("prim", "prim", "main", "o/prim")
        sec = m.Upstream("sec", "sec", "main", "o/sec")
        cfg = m.Config("master", "2026-01-01", "out.md", "", prim, [sec])
        bump = mk("1", "Bump workflows JDK to 21 (#3053)", "2026-01-01", "prim")
        copy = mk("2", f"{bump.subject}\n\n(cherry picked from commit {bump.full})", "2026-01-02", "sec")
        revert = mk("3", f'Revert "{bump.subject}"\n\nThis reverts commit {copy.full}.', "2026-01-03", "sec")
        entries = fake_builder(cfg, {"prim": [bump], "sec": [revert, copy]}).build()
        kinds = {e.commit.full: e.kind for e in entries}
        self.assertEqual(kinds[copy.full], "copy")
        self.assertEqual(kinds[revert.full], "own")


class CopyCheckTest(unittest.TestCase):
    def test_diff_lines_leaves_out_trivial_lines(self):
        text = unified(
            "app/A.kt",
            "+import foo.Bar",  # imports follow the code
            "+// SY -->",  # fork markers
            "+    val x =   1 /* SY --> */",  # whitespace and inline markers
            "-        fun keep()",  # re-indented: removed and added back
            "+  fun keep()",
            "-",
            "--- a SQL comment the header check must not take for a file header",
            '+<string name="a">Stored in Mihon</string>',
        ) + unified("app/res/icon.png", binary=True)
        self.assertEqual(
            m.diff_lines(text),
            {
                "app/A.kt": Counter({
                    ("+", "val x = 1"): 1,
                    ("-", "-- a SQL comment the header check must not take for a file header"): 1,
                    ("+", '<string name="a">Stored in <app></string>'): 1,
                }),
                "app/res/icon.png": Counter({("~", "binary icon.png"): 1}),
            },
        )

    def test_version_lines_are_trivial_only_in_build_files_and_app_migrations(self):
        text = (
            unified("app/build.gradle.kts", "-    versionCode = 17", "+    versionName = \"0.20.4\"")  # the release
            + unified("app/src/main/java/mihon/core/migration/migrations/M.kt", "+    override val version: Float = 18f")
            + unified("data/src/main/java/mihon/data/extension/model/Ext.kt", "+            versionCode = code,")
        )
        self.assertEqual(
            m.diff_lines(text),
            {
                "app/build.gradle.kts": Counter(),
                "app/src/main/java/mihon/core/migration/migrations/M.kt": Counter(),
                # a model's field is code, so a change to it tells two copies apart
                "data/src/main/java/mihon/data/extension/model/Ext.kt": Counter({("+", "versionCode = code,"): 1}),
            },
        )

    def test_app_names_compare_as_one(self):
        mihon = m.diff_lines(unified("i18n/tr.xml", "-Mihonda saklanan"))
        sy = m.diff_lines(unified("i18n/tr.xml", "-Tachiyomida saklanan"))
        self.assertEqual(mihon["i18n/tr.xml"], sy["i18n/tr.xml"])

    def test_copy_differences(self):
        original = m.diff_lines(
            unified("CHANGELOG.md", "+- Fixed a crash")
            + unified("app/A.kt", "-old()", "+new()")
            + unified("data/migrations/9.sqm", "+ALTER TABLE manga ADD COLUMN x;"),
        )
        # the same change: the migration renumbered, no CHANGELOG (the secondary has none)
        same = m.diff_lines(unified("app/A.kt", "-old()", "+new()") + unified("data/migrations/31.sqm", "+ALTER TABLE manga ADD COLUMN x;"))
        has = {"app/A.kt", "data/migrations/9.sqm"}
        self.assertEqual(m.copy_differences(same, original, has), (Counter(), Counter()))
        # an adaptation: an extra line, and a line of a file the secondary has left out
        adapted = m.diff_lines(unified("app/A.kt", "+new()", "+sy()"))
        extra, missing = m.copy_differences(adapted, original, has)
        self.assertEqual(extra, Counter({("+", "sy()"): 1}))
        self.assertEqual(missing, Counter({("-", "old()"): 1, ("+", "ALTER TABLE manga ADD COLUMN x;"): 1}))

    def test_copy_check_text(self):
        prim = m.Upstream("prim", "prim", "main", "o/prim", partial_ignore_paths=["CHANGELOG.md"])
        diffs = {
            "o" * 40: unified("CHANGELOG.md", "+- Fixed") + unified("app/A.kt", "-old()", "+new()"),
            "s" * 40: unified("app/A.kt", "-old()", "+new()", "+sy()"),
            "t" * 40: unified("app/A.kt", "-old()", "+new()"),
        }

        def git(*args, cwd, check=True, stdin=None):
            if "show" in args:
                return diffs[args[-1]]
            return "app/A.kt\0" if "ls-tree" in args else ""

        with mock.patch.object(m, "git", side_effect=git):
            self.assertEqual(m.copy_check(Path("."), "t" * 40, ["o" * 40], prim), "")
            self.assertEqual(
                m.copy_check(Path("."), "s" * 40, ["o" * 40], prim),
                f"differs from prim `{'o' * 10}`: 1 changed lines only here",
            )

    def test_squash_is_compared_with_the_originals_net_change(self):
        prim = m.Upstream("prim", "prim", "main", "o/prim")
        diffs = {
            "a" * 40: unified("app/A.kt", "-old()", "+mid()"),
            "b" * 40: unified("app/A.kt", "-mid()", "+new()"),
            "s" * 40: unified("app/A.kt", "-old()", "+new()"),  # the two squashed into one
        }

        def git(*args, cwd, check=True, stdin=None):
            if "show" in args:
                return diffs[args[-1]]
            return "app/A.kt\0" if "ls-tree" in args else ""

        with mock.patch.object(m, "git", side_effect=git):
            self.assertEqual(m.copy_check(Path("."), "s" * 40, ["b" * 40, "a" * 40], prim), "")

    def test_copy_records_originals_and_direct_evidence(self):
        prim = m.Upstream("prim", "prim", "main", "o/prim")
        sec = m.Upstream("sec", "sec", "main", "o/sec")
        cfg = m.Config("master", "2026-01-01", "out.md", "", prim, [sec])
        orig = mk("1", "Fix the reader crash on start", "2026-01-02", "prim")
        copy = mk("2", f"Fix the reader crash on start\n\n(cherry picked from commit {orig.full})", "2026-01-03", "sec")
        pick = mk("a", f"Fix the reader crash on start\n\n(cherry picked from commit {orig.full})", "2026-01-04", "t")
        builder = fake_builder(cfg, {"prim": [orig], "sec": [copy]})
        entries = builder.build()
        changes = {orig.full: [("M", "app/A.kt")], pick.full: [("M", "app/A.kt")]}
        with mock.patch.object(m, "git", side_effect=fake_target_git([pick], changes, {f"{pick.full}^:app/A.kt"})):
            builder.detect(entries)
        by_commit = {e.commit.full: e for e in entries}
        self.assertEqual(by_commit[copy.full].originals, [orig.full])
        self.assertEqual([e.status for e in entries], ["O", "O"])  # the copy shares its original's O…
        self.assertEqual(builder.direct, {orig.full})  # …but only the original is here itself


class MarkTest(unittest.TestCase):
    """`mark` checks an SY copy only when it is asked to set `O`, never for a note alone."""

    def setUp(self):
        import tempfile
        self.dir = Path(tempfile.mkdtemp())
        prim = m.Upstream("mihon", "mihon", "main", "o/mihon")
        self.cfg = m.Config("master", "2026-01-01", "out.md", "", prim, [m.Upstream("sy", "sy", "main", "o/sy")])
        self.full = "a" * 40

    def write(self, status):
        link = f"[{self.full[:10]}](https://github.com/o/sy/commit/{self.full})"
        cells = [status, link, "↳ sy", "2026-01-01", "t", "a", "pick of mihon `bbbbbbbbbb`", ""]
        (self.dir / "out.md").write_text(m.format_row(cells) + "\n", encoding="utf-8")

    def mark(self, **kw):
        args = dict(hash=self.full[:10], status=None, note=None, replace_note=False, force=False, no_verify=False, upstream=None)
        args.update(kw)
        with mock.patch.object(m, "mark_copy_check", return_value="differs from mihon") as check, \
                mock.patch("sys.stderr"):
            m.cmd_mark(self.dir, self.cfg, m.argparse.Namespace(**args))
        return check, m.parse_rows(self.dir / "out.md")[0][1]

    def test_status_o_checks_the_copy(self):
        self.write("?")
        check, row = self.mark(status="O")
        check.assert_called_once()
        self.assertEqual(row.status, "?")

    def test_note_on_an_o_row_keeps_its_status(self):
        self.write("O")
        check, row = self.mark(note="Plan 2026-12-03: later", force=True)
        check.assert_not_called()
        self.assertEqual(row.status, "O")
        self.assertEqual(row.cells[-1], "Plan 2026-12-03: later")


class ExcludeIdentityTest(unittest.TestCase):
    """Only commits authored solely by the excluded identity are dropped."""

    def setUp(self):
        cfg = m.Config("master", "2026-01-01", "out.md", "renovate", UP, [])
        self.builder = m.Builder(Path("."), cfg)

    def commit(self, author, email, message, committer="GitHub"):
        return m.Commit("a" * 40, "2026-01-01", author, email, committer, "noreply@github.com", message, repo=UP.name)

    def test_bot_alone_is_excluded(self):
        self.assertTrue(self.builder.excluded(self.commit("Mend Renovate", "bot@renovateapp.com", "Update x")))

    def test_bot_with_only_bot_co_authors_is_excluded(self):
        msg = "Update x\n\nCo-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com>"
        self.assertTrue(self.builder.excluded(self.commit("renovate[bot]", "bot@x", msg)))

    def test_bot_with_a_person_co_author_is_listed(self):
        msg = "Update x (#1)\n\nCo-authored-by: AntsyLich <59261191+AntsyLich@users.noreply.github.com>"
        self.assertFalse(self.builder.excluded(self.commit("Mend Renovate", "bot@renovateapp.com", msg)))

    def test_person_with_a_bot_co_author_is_listed(self):
        msg = "Update x\n\nCo-authored-by: Mend Renovate <bot@renovateapp.com>"
        self.assertFalse(self.builder.excluded(self.commit("AntsyLich", "a@x", msg)))

    def test_bot_committer_alone_does_not_exclude(self):
        self.assertFalse(self.builder.excluded(self.commit("AntsyLich", "a@x", "Fix y", committer="renovate[bot]")))

    def test_empty_regex_excludes_nothing(self):
        builder = m.Builder(Path("."), m.Config("master", "2026-01-01", "out.md", "", UP, []))
        self.assertFalse(builder.excluded(self.commit("Mend Renovate", "bot@renovateapp.com", "Update x")))


class DependencyVersionTest(unittest.TestCase):
    """A dependency-bot commit that only changes versions is picked when the target declares each dependency the same way."""

    OLD = '[versions]\ncoil = "3.4.0"\n[libraries]\ncoil-core = { module = "io.coil-kt.coil3:coil", version.ref = "coil" }\n'
    NEW = OLD.replace("3.4.0", "3.5.0")
    COIL = "io.coil-kt.coil3:coil"
    REF = "version.ref in gradle/libs.versions.toml"
    INLINE = "inline in gradle/libs.versions.toml"

    def bumps(self, files):
        changes = [("M", p) for p in files]
        return m.dependency_bumps(changes, lambda side, path: files[path][0 if side == "old" else 1])

    def test_version_order(self):
        self.assertTrue(m.version_at_least("1.10.0", "1.9.1"))
        self.assertTrue(m.version_at_least("v4.2.2", "4.2"))
        self.assertTrue(m.version_at_least("1.0.0", "1.0.0-rc13"))
        self.assertTrue(m.version_at_least("1.2.0-beta01", "1.2.0-alpha05"))
        self.assertFalse(m.version_at_least("1.0.0-rc13", "1.0.0"))
        self.assertFalse(m.version_at_least("2026.06.01", "2026.11.00"))
        self.assertTrue(m.version_at_least("547f5b1597", "547f5b1597"))
        self.assertFalse(m.version_at_least("547f5b1597", "e0def6b3dc"))

    def test_catalog_forms(self):
        text = (
            '[versions]\nk = "2.0"\n[libraries]\na = "g:a:1.0"\nb = { group = "g", name = "b", version.ref = "k" }\n'
            'bom-managed = { module = "g:c" }\nr = { module = "g:r", version = { strictly = "3.0" } }\n'
            '[plugins]\np = { id = "x.y", version.ref = "k" }\n'
        )
        self.assertEqual(m.catalog_versions(text), {"g:a": "1.0", "g:b": "2.0", "g:r": "3.0", "plugin:x.y": "2.0"})
        self.assertEqual(
            m.catalog_entries(text),
            {
                "g:a": [("1.0", m.FORM_INLINE)],
                "g:b": [("2.0", m.FORM_REF)],
                "g:r": [("3.0", f"{m.FORM_RICH} (strictly)")],
                "plugin:x.y": [("2.0", m.FORM_REF)],
            },
        )

    def test_catalog_bump(self):
        bumps, other = self.bumps({"gradle/libs.versions.toml": (self.OLD, self.NEW)})
        self.assertEqual((bumps, other), ({self.COIL: ("3.5.0", self.REF)}, []))
        coil = self.COIL
        self.assertEqual(m.compare_bumps(bumps, {coil: [("3.5.0", self.REF)]}), ([], [], []))
        self.assertEqual(m.compare_bumps(bumps, {coil: [("3.6.0", self.REF)]}), ([], [], []))
        # Older here: still present, declared the same way, only counted.
        self.assertEqual(m.compare_bumps(bumps, {coil: [("3.4.0", self.REF)]}), ([], [], [coil]))
        self.assertEqual(m.compare_bumps(bumps, {coil: [("3.6.0", self.REF), ("3.4.0", self.REF)]}), ([], [], [coil]))
        self.assertEqual(m.compare_bumps(bumps, {}), ([coil], [], []))  # a dependency the target lacks

    def test_declared_differently(self):
        coil = self.COIL
        bumps = {coil: ("3.5.0", self.REF)}
        self.assertEqual(m.compare_bumps(bumps, {coil: [("3.6.0", self.INLINE)]}), ([], [coil], []))
        self.assertEqual(m.compare_bumps(bumps, {coil: [("3.5.0", m.FORM_SCRIPT)]}), ([], [coil], []))
        self.assertEqual(m.compare_bumps(bumps, {coil: [("3.4.0", self.INLINE)]}), ([], [coil], []))  # the form decides
        # The same form in another catalog file is another way too.
        other_file = "version.ref in gradle/androidx.versions.toml"
        self.assertEqual(m.compare_bumps(bumps, {coil: [("3.5.0", other_file)]}), ([], [coil], []))

    def test_form_change_is_a_bump(self):
        inline = '[libraries]\ncoil-core = "io.coil-kt.coil3:coil:3.5.0"\n'
        self.assertEqual(self.bumps({"gradle/libs.versions.toml": (inline, self.NEW)}), ({self.COIL: ("3.5.0", self.REF)}, []))

    def test_catalog_change_beyond_versions(self):
        problem = ({}, ["aliases, bundles or tables changed in gradle/libs.versions.toml"])
        renamed = self.NEW.replace("coil-core =", "coil =")
        self.assertEqual(self.bumps({"gradle/libs.versions.toml": (self.OLD, renamed)}), problem)
        added = self.NEW + 'coil-gif = { module = "io.coil-kt.coil3:coil-gif", version.ref = "coil" }\n'
        self.assertEqual(self.bumps({"gradle/libs.versions.toml": (self.OLD, added)}), problem)
        self.assertEqual(self.bumps({"gradle/libs.versions.toml": ("", self.NEW)}), problem)  # a new catalog

    def test_unused_version_key(self):
        # android-ndk is read by build logic, not by a library: the version check can't tell whether the fork has it.
        old = self.OLD.replace("[libraries]", 'android-ndk = "27.0"\njava = "17"\n[libraries]')
        new = old.replace("3.4.0", "3.5.0").replace('"27.0"', '"28.0"')
        bumps, other = self.bumps({"gradle/mihon.versions.toml": (old, new)})
        self.assertEqual(bumps, {self.COIL: ("3.5.0", "version.ref in gradle/mihon.versions.toml")})
        self.assertEqual(other, ["versions no library or plugin uses changed in gradle/mihon.versions.toml: android-ndk"])
        added = old.replace('java = "17"', 'java = "17"\nkotlin-jvm = "21"')
        self.assertEqual(
            self.bumps({"gradle/mihon.versions.toml": (old, added)}),
            ({}, ["versions no library or plugin uses changed in gradle/mihon.versions.toml: kotlin-jvm"]),
        )

    def test_script_entries(self):
        text = 'implementation("com.squareup.okhttp3:okhttp:5.1.0")\nplugins { id("com.x.y") version "1.2.3" }\n'
        self.assertEqual(
            m.script_entries(text),
            {"com.squareup.okhttp3:okhttp": [("5.1.0", m.FORM_SCRIPT)], "plugin:com.x.y": [("1.2.3", m.FORM_SCRIPT)]},
        )

    def test_code_change_is_not_a_bump(self):
        files = {"gradle/libs.versions.toml": (self.OLD, self.NEW), "app/src/main/java/Installer.kt": ("a", "b")}
        self.assertEqual(self.bumps(files), ({}, ["other files changed: app/src/main/java/Installer.kt"]))

    def test_ktx_twin(self):
        core, ktx = "androidx.core:core", "androidx.core:core-ktx"
        self.assertEqual(m.compare_bumps({core: ("1.17.0", self.REF)}, {ktx: [("1.17.0", self.REF)]}), ([], [], []))
        self.assertEqual(m.compare_bumps({core: ("1.19.0", self.REF)}, {ktx: [("1.17.0", self.REF)]}), ([], [], [core]))

    def test_ktx_twin_is_only_androidx(self):
        """Another group's ``-ktx`` artifact is a library of its own, not a twin."""
        lib, ktx = "io.coil-kt:coil", "io.coil-kt:coil-ktx"
        self.assertEqual(m.compare_bumps({lib: ("1.0", self.REF)}, {ktx: [("1.0", self.REF)]}), ([lib], [], []))

    def test_rich_version_fields_differ(self):
        catalog = '[libraries]\na = {{ module = "g:a", version = {{ {} = "1.0" }} }}\n'
        strictly = m.catalog_entries(catalog.format("strictly"))["g:a"]
        require = m.catalog_entries(catalog.format("require"))["g:a"]
        self.assertEqual((strictly, require), ([("1.0", "rich version (strictly)")], [("1.0", "rich version (require)")]))
        self.assertEqual(m.compare_bumps({"g:a": strictly[0]}, {"g:a": require}), ([], ["g:a"], []))

    def test_catalog_form_names_the_whole_path(self):
        """Two catalogs with the same file name in different folders are different catalogs."""
        here = m.in_catalog({"g:a": [("1.0", m.FORM_REF)]}, "gradle/build-logic/gradle/libs.versions.toml")
        self.assertEqual(m.compare_bumps({"g:a": ("1.0", self.REF)}, here), ([], ["g:a"], []))

    def test_version_left_to_a_bom_is_not_a_bump(self):
        """A commit that bumps one library and leaves another's version to a BOM changed how that one is declared."""
        old = self.OLD + 'coil-gif = { module = "io.coil-kt.coil3:coil-gif", version = "1.0" }\n'
        new = self.NEW + 'coil-gif = { module = "io.coil-kt.coil3:coil-gif" }\n'
        path = "gradle/libs.versions.toml"
        bumps, problems = self.bumps({path: (old, new)})
        self.assertEqual(problems, [f"versions removed in {path}: io.coil-kt.coil3:coil-gif"])

    def test_bom_not_met_by_pinned_libraries(self):
        bumps = {"io.coil-kt.coil3:coil-bom": ("3.5.0", self.REF)}
        have = {self.COIL: [("3.5.0", self.REF)]}
        self.assertEqual(m.compare_bumps(bumps, have), (["io.coil-kt.coil3:coil-bom"], [], []))

    def test_wrapper_and_workflow(self):
        props = "distributionUrl=https\\://services.gradle.org/distributions/gradle-{}-bin.zip\n"
        wrapper = "gradle/wrapper/gradle-wrapper.properties"
        files = {
            wrapper: (props.format("8.12"), props.format("8.13")),
            "gradlew": ("a", "b"),
            ".github/workflows/build.yml": ("      - uses: actions/checkout@aaa # v4.2.1\n", "      - uses: actions/checkout@bbb # v4.2.2\n"),
        }
        self.assertEqual(
            self.bumps(files), ({"gradle": ("8.13", m.FORM_WRAPPER), "action:actions/checkout": ("v4.2.2", m.FORM_PIN)}, [])
        )
        # the scripts alone don't say which version
        self.assertEqual(self.bumps({"gradlew": ("a", "b")}), ({}, ["other files changed: gradlew"]))
        # Adding a checksum, or changing a workflow step, is more than a version.
        sha = props.format("8.13") + "distributionSha256Sum=abc\n"
        self.assertEqual(self.bumps({wrapper: (props.format("8.12"), sha)}), ({}, [f"wrapper settings changed in {wrapper}"]))
        step = ("      - uses: actions/checkout@v4\n", "      - uses: actions/checkout@v5\n        with:\n          fetch-depth: 0\n")
        self.assertEqual(
            self.bumps({".github/workflows/build.yml": step}), ({}, ["workflow steps changed in .github/workflows/build.yml"])
        )

    def test_workflow_tag_and_pin(self):
        text = "  - uses: actions/checkout@v4\n  - uses: actions/cache@0123abcd # v4.2.2\n  - uses: x/y@0123abcd\n"
        self.assertEqual(
            m.workflow_entries(text),
            {"action:actions/checkout": [("v4", m.FORM_TAG)], "action:actions/cache": [("v4.2.2", m.FORM_PIN)]},
        )
        pin, _ = self.bumps({".github/workflows/b.yml": ("  - uses: actions/checkout@v4\n", "  - uses: actions/checkout@0123abcd # v4\n")})
        self.assertEqual(pin, {"action:actions/checkout": ("v4", m.FORM_PIN)})
        self.assertEqual(
            m.compare_bumps(pin, {"action:actions/checkout": [("v4", m.FORM_TAG)]}), ([], ["action:actions/checkout"], [])
        )

    def test_no_readable_version(self):
        unpinned = ("  - uses: x/y@0123abcd\n", "  - uses: x/y@4567cdef\n")
        self.assertEqual(self.bumps({".github/workflows/b.yml": unpinned}), ({}, ["no readable version changed"]))

    def test_bot_made(self):
        builder = m.Builder(Path("."), m.Config("master", "2026-01-01", "out.md", "renovate", UP, []))
        bot = m.Commit("a" * 40, "2026-01-01", "Mend Renovate", "bot@renovateapp.com", "GitHub", "x", "Update x", repo=UP.name)
        person = m.Commit("b" * 40, "2026-01-01", "AntsyLich", "a@x", "GitHub", "x", "Fix y", repo=UP.name)
        self.assertTrue(builder.bot_made(bot))
        self.assertFalse(builder.bot_made(person))


class VersionsPresentTest(unittest.TestCase):
    """`versions_present` always has a verdict for a dependency commit: O, or ? with the reason."""

    OLD = DependencyVersionTest.OLD
    NEW = DependencyVersionTest.NEW
    COIL = DependencyVersionTest.COIL
    REF = DependencyVersionTest.REF

    def verdict(self, files, have, added=None, rows=None, reachable=(), listed=()):
        """`added` maps a searched name to the upstream commits `git log -G` finds, oldest first; `rows` are row statuses."""
        builder = m.Builder(Path("."), m.Config("master", "2026-01-01", "out.md", "renovate", UP, []))
        builder.row_status = rows or {}
        builder.listed = set(listed)
        c = m.Commit("a" * 40, "2026-01-01", "Mend Renovate", "bot@x", "GitHub", "x", "Update coil", repo=UP.name)
        target = mock.Mock(changes={c.full: [("M", p) for p in files]}, reachable=set(reachable))
        target.dependency_versions.return_value = have
        self.searches = []

        def git(*args, cwd, check=True, stdin=None):
            if args[0] == "log":
                pattern = next(a[2:] for a in args if a.startswith("-G"))
                prefix, suffix = m.name_pattern("\0").split("\0")
                self.assertTrue(pattern.startswith(prefix) and pattern.endswith(suffix))
                needle = re.sub(r"\\(.)", r"\1", pattern[len(prefix) : -len(suffix)])
                self.searches.append((needle, args[args.index("--") + 1 :]))
                return "".join(f"{h}\n" for h in (added or {}).get(needle, []))
            rev, path = args[1].split(":", 1)
            return files[path][0 if rev.endswith("^") else 1]

        with mock.patch.object(m, "git", side_effect=git):
            return builder.versions_present(c, target)

    def test_same_declaration_is_o_whatever_the_version(self):
        files = {"gradle/libs.versions.toml": (self.OLD, self.NEW)}
        self.assertEqual(self.verdict(files, {self.COIL: [("3.6.0", self.REF)]}), ("O", "versions: same declaration"))
        self.assertEqual(
            self.verdict(files, {self.COIL: [("3.4.0", self.REF)]}),
            ("O", f"versions: same declaration, 1 older here: {self.COIL} (3.4.0 here, 3.5.0 upstream)"),
        )

    # ANK -->
    def test_ignored_files_are_not_other_changes(self):
        """The upstream's own changelog and log are never carried; a migration is, under another number."""
        up = m.Upstream(
            UP.name, UP.remote, UP.branch, UP.github,
            partial_ignore_paths=["CHANGELOG.md", "cherrypick_log.md", "data/migrations/"],
        )
        bump, have = {"gradle/libs.versions.toml": (self.OLD, self.NEW)}, {self.COIL: [("3.5.0", self.REF)]}
        noted = {**bump, "CHANGELOG.md": ("a", "b"), "cherrypick_log.md": ("a", "b")}
        with mock.patch(f"{__name__}.UP", up):
            self.assertEqual(self.verdict(noted, have), ("O", "versions: same declaration"))
            self.assertEqual(
                self.verdict({**bump, "data/migrations/46.sqm": ("", "b")}, have),
                ("?", "versions: other files changed: data/migrations/46.sqm"),
            )
        self.assertEqual(self.verdict(noted, have)[0], "?")  # nothing ignored
    # ANK <--

    def test_missing_or_declared_differently_is_maybe(self):
        files = {"gradle/libs.versions.toml": (self.OLD, self.NEW)}
        self.assertEqual(self.verdict(files, {}), ("?", f"versions: missing here: {self.COIL} (added by: not found)"))
        self.assertEqual(
            self.verdict(files, {self.COIL: [("3.5.0", "inline in gradle/libs.versions.toml")]}),
            ("?", f"versions: declared differently here: {self.COIL} ({self.REF} upstream, inline in gradle/libs.versions.toml here)"),
        )

    def test_missing_names_the_commit_that_adds_it(self):
        old = self.OLD + 'coil-gif = { module = "io.coil-kt.coil3:coil-gif", version.ref = "coil" }\n'
        files = {"gradle/libs.versions.toml": (old, old.replace("3.4.0", "3.5.0"))}
        adder, later = "b" * 40, "c" * 40
        added = {self.COIL: [adder, later], "io.coil-kt.coil3:coil-gif": [adder]}
        # Not picked yet: both libraries come with the same commit, grouped under it.
        verdict = self.verdict(files, {}, added, rows={adder: ""})
        self.assertEqual(
            verdict, ("?", f"versions: missing here: {self.COIL}, io.coil-kt.coil3:coil-gif (added by {adder[:10]}, not picked)")
        )
        self.assertEqual(self.searches[0], (self.COIL, ("gradle/", "*.gradle.kts", "*.gradle")))
        # Its row is X: the dependency won't come, and the review can mark the bump done.
        verdict = self.verdict(files, {"io.coil-kt.coil3:coil-gif": [("3.5.0", self.REF)]}, added, rows={adder: "X"})
        self.assertEqual(verdict, ("?", f"versions: missing here: {self.COIL} (added by {adder[:10]}, X)"))
        # In the target's history: Komikku had it and removed it. No row: added before `since`.
        verdict = self.verdict(files, {"io.coil-kt.coil3:coil-gif": [("3.5.0", self.REF)]}, added, reachable={adder})
        self.assertEqual(verdict, ("?", f"versions: missing here: {self.COIL} (added by {adder[:10]}, picked)"))
        verdict = self.verdict(files, {"io.coil-kt.coil3:coil-gif": [("3.5.0", self.REF)]}, added)
        self.assertEqual(verdict, ("?", f"versions: missing here: {self.COIL} (added by {adder[:10]}, no row)"))

    def test_adding_commit_is_found_by_the_whole_name(self):
        """A longer name containing the dependency's (``compose-bom-beta``, ``core-ktx``) isn't the commit that adds it."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)

            def run(*args):
                subprocess.run(["git", *args], cwd=root, check=True, capture_output=True)

            run("init", "-q")
            run("config", "user.email", "t@x")
            run("config", "user.name", "t")
            run("config", "commit.gpgsign", "false")
            catalog = root / "gradle" / "libs.versions.toml"
            catalog.parent.mkdir()
            lines = [
                'bom = { module = "androidx.compose:compose-bom-beta", version = "1" }',
                'core = { module = "androidx.core:core-ktx", version = "1" }',
                'bom-stable = { module = "androidx.compose:compose-bom", version = "1" }',
                'core-plain = "androidx.core:core:1.2.0"',
            ]
            hashes = []
            for i in range(len(lines)):
                catalog.write_text("[libraries]\n" + "\n".join(lines[: i + 1]) + "\n")
                run("add", "-A")
                run("commit", "-q", "-m", f"c{i}")
                hashes.append(subprocess.run(["git", "rev-parse", "HEAD"], cwd=root, capture_output=True, text=True).stdout.strip())
            run("update-ref", "refs/remotes/up/main", "HEAD")
            up = m.Upstream("up", "up", "main", "owner/repo")
            builder = m.Builder(root, m.Config("master", "2026-01-01", "out.md", "renovate", up, []))
            self.assertEqual(builder.added_by("up", "androidx.compose:compose-bom"), hashes[2])
            self.assertEqual(builder.added_by("up", "androidx.core:core"), hashes[3])
            self.assertEqual(builder.added_by("up", "androidx.core:core-ktx"), hashes[1])
            self.assertIsNone(builder.added_by("up", "androidx.core:core-splashscreen"))

    def test_adder_listed_in_this_run_is_a_new_row(self):
        """An adding commit listed for the first time has no old row yet, but it isn't from before ``since``."""
        files = {"gradle/libs.versions.toml": (self.OLD, self.NEW)}
        adder = "e" * 40
        verdict = self.verdict(files, {}, {self.COIL: [adder]}, listed={adder})
        self.assertEqual(verdict, ("?", f"versions: missing here: {self.COIL} (added by {adder[:10]}, new row)"))

    def test_missing_action_is_searched_in_workflows(self):
        files = {".github/workflows/b.yml": ("  - uses: x/y@v1\n", "  - uses: x/y@v2\n")}
        verdict = self.verdict(files, {}, {"x/y": ["d" * 40]}, rows={"d" * 40: "?"})
        self.assertEqual(verdict, ("?", f"versions: missing here: action:x/y (added by {'d' * 10}, ?)"))
        self.assertEqual(self.searches, [("x/y", (".github/workflows/",))])

    def test_other_changes_are_maybe(self):
        files = {"gradle/libs.versions.toml": (self.OLD, self.NEW), "app/A.kt": ("a", "b")}
        self.assertEqual(self.verdict(files, {self.COIL: [("3.5.0", self.REF)]}), ("?", "versions: other files changed: app/A.kt"))


class BotDetectionTest(unittest.TestCase):
    """How detection treats a dependency commit's title, its citations, and commit links."""

    def setUp(self):
        self.prim = m.Upstream("prim", "prim", "main", "o/prim")
        self.cfg = m.Config("master", "2026-01-01", "out.md", "renovate", self.prim, [])

    def detect(self, up, log, changes):
        builder = fake_builder(self.cfg, {"prim": [up]})
        entries = builder.build()
        files = {f"{t.full}^:app/A.kt" for t in log}
        with mock.patch.object(m, "git", side_effect=fake_target_git(log, changes, files)):
            builder.detect(entries)
        return entries[0]

    @staticmethod
    def bot(ch, msg, date):
        return m.Commit(ch * 40, date, "renovate[bot]", "bot@renovateapp.com", "GitHub", "x", msg, repo="prim")

    def upstream(self):
        """A Renovate update a maintainer co-authored, so it is listed."""
        msg = "Update dependency io.coil-kt to v3.5.0 (#5)\n\nCo-authored-by: AntsyLich <a@x>"
        return self.bot("1", msg, "2026-01-02")

    def test_co_authored_copy_of_a_bot_only_commit_is_listed(self):
        """An SY Renovate commit a person co-authored stays listed even when it copies a mihon commit by Renovate alone,
        which isn't listed. A person's pick of that commit (no bot in it) is dropped with it."""
        sec = m.Upstream("sec", "sec", "main", "o/sec")
        cfg = m.Config("master", "2026-01-01", "out.md", "renovate", self.prim, [sec])
        only_bot = self.bot("1", "Update dependency io.coil-kt to v3.5.0 (#5)", "2026-01-02")
        co_authored = m.Commit(
            "2" * 40, "2026-01-03", "renovate[bot]", "bot@renovateapp.com", "GitHub", "x",
            "Update dependency io.coil-kt to v3.5.0 (#9)\n\nCo-authored-by: jobobby04 <j@x>", repo="sec",
        )
        person_pick = mk("3", f"Update coil\n\n(cherry picked from commit {only_bot.full})", "2026-01-04", "sec")
        entries = fake_builder(cfg, {"prim": [only_bot], "sec": [person_pick, co_authored]}).build()
        self.assertEqual([e.commit.full for e in entries], [co_authored.full])
        e = entries[0]
        self.assertEqual(e.kind, "own")
        self.assertEqual(
            e.details, [f"pick of prim `{only_bot.short}` (not listed: authored only by `renovate`) [title+author]"]
        )
        self.assertFalse(e.pre_pick)  # its `#9` is SY's own PR, not mihon's

    def test_o_row_keeps_its_versions_proof(self):
        """A row already O by its versions runs the check again, so its Details keep the proof; a '?' verdict isn't
        shown beside an O."""
        up = self.upstream()
        builder = fake_builder(self.cfg, {"prim": [up]})
        entries = builder.build()
        for verdict, details in (
            (("O", "versions: same declaration"), ["master [versions: same declaration]"]),
            (("?", "versions: missing here: x"), []),
        ):
            with mock.patch.object(m, "git", side_effect=fake_target_git([], {up.full: []}, set())), \
                    mock.patch.object(m.Builder, "versions_present", return_value=verdict):
                builder.detect(entries, done={up.full})
            self.assertEqual(entries[0].details, details)
            entries[0].details = []

    def test_partial_pick_is_not_made_o_by_versions(self):
        up = self.upstream()
        cited = mk("a", f"Update coil\n\n(cherry picked from commit {up.full})", "2026-01-03", "t")
        changes = {up.full: [("M", "app/A.kt"), ("M", "app/B.kt")], cited.full: [("M", "app/A.kt")]}
        files = {f"{cited.full}^:app/A.kt", f"{cited.full}^:app/B.kt"}
        builder = fake_builder(self.cfg, {"prim": [up]})
        entries = builder.build()
        with mock.patch.object(m, "git", side_effect=fake_target_git([cited], changes, files)), \
                mock.patch.object(m.Builder, "versions_present", return_value=("O", "versions: same declaration")) as vp:
            builder.detect(entries)
        self.assertEqual(entries[0].status, "?")
        self.assertIn("partial:", entries[0].details[0])
        vp.assert_not_called()

    def test_bot_title_and_author_is_only_maybe(self):
        up = self.upstream()
        own = self.bot("a", "Update dependency io.coil-kt to v3.5.0", "2026-01-03")
        e = self.detect(up, [own], {up.full: [("M", "app/A.kt")]})
        self.assertEqual(e.status, "?")
        self.assertEqual(e.details, [f"master `{own.short}` [title]", "master [versions: other files changed: app/A.kt]"])

    def test_bot_cited_or_pr_matched_is_o(self):
        up = self.upstream()
        changes = {up.full: [("M", "app/A.kt")]}
        cited = self.bot("a", f"Update coil\n\n(cherry picked from commit {up.full})", "2026-01-03")
        changes[cited.full] = [("M", "app/A.kt")]
        e = self.detect(up, [cited], changes)
        self.assertEqual((e.status, e.details), ("O", [f"master `{cited.short}` [hash of prim]"]))
        by_pr = self.bot("b", "Update dependency io.coil-kt to v3.5.0 (o/prim#5)", "2026-01-03")
        e = self.detect(up, [by_pr], changes)
        self.assertEqual(e.status, "O")
        self.assertEqual(e.details, [f"master `{by_pr.short}` [pr+title o/prim#5]"])  # the `?` title match is left out

    def test_person_title_and_author_is_still_o(self):
        up = mk("1", "Fix the reader crash on start", "2026-01-02", "prim")
        own = mk("a", "Fix the reader crash on start", "2026-01-03", "t")
        e = self.detect(up, [own], {})
        self.assertEqual((e.status, e.details), ("O", [f"master `{own.short}` [title+author]"]))

    def test_commit_link_is_not_a_pick(self):
        up = mk("1", "Fix the reader crash on start", "2026-01-02", "prim")
        link = mk("a", f"Port a fix\n\nSee https://github.com/o/prim/commit/{up.full}", "2026-01-03", "t")
        changes = {up.full: [("M", "app/A.kt")], link.full: [("M", "app/A.kt")]}
        e = self.detect(up, [link], changes)
        self.assertEqual((e.status, e.details), ("", []))


# ANK -->
class AnikkuTest(unittest.TestCase):
    """Anikku's additions: its fork markers and app names, `github_aliases`, `origin` pairing and evidence."""

    def setUp(self):
        self.prim = m.Upstream("komikku", "komikku", "master", "komikku-app/komikku")
        self.sec = m.Upstream("animiru", "animiru", "main", "animiruorg/animiru", github_aliases=["quickdesh/animiru"])
        self.cfg = m.Config("master", "2026-01-01", "out.md", "", self.prim, [self.sec])
        self.mihon = "9" * 40  # a mihon commit both forks picked
        self.k = mk("1", f"Fix the reader crash on start\n\n(cherry picked from commit {self.mihon})", "2026-01-02", "komikku")

    def test_anikku_markers_and_app_names_are_trivial(self):
        text = unified(
            "app/A.kt",
            "+// ANK -->",
            "+// AY <--",
            "+// AM -->",
            "+// <-- AM",  # Aniyomi and Animiru close with the arrow first
            "+-- <-- AY",
            "+    val y =  2 /* ANK --> */ // <-- AM",
            '+<string name="a">Stored in Anikku</string>',
        )
        self.assertEqual(
            m.diff_lines(text),
            {"app/A.kt": Counter({("+", "val y = 2"): 1, ("+", '<string name="a">Stored in <app></string>'): 1})},
        )

    def test_github_aliases(self):
        self.assertEqual(self.sec.github_names, {"animiruorg/animiru", "quickdesh/animiru"})
        with self.assertRaises(SystemExit):
            m.Upstream("u", "u", "main", "o/r", github_aliases="o/old")
        pick = mk("a", "Fix the player seek bar (quickdesh/animiru#12)", "2026-01-04", "t")
        with mock.patch.object(m, "git", side_effect=fake_target_git([pick], {}, set())):
            target = m.TargetIndex(Path("."), "master", ["animiruorg/animiru"], {"quickdesh/animiru": "animiruorg/animiru"})
        self.assertIn(("animiruorg/animiru", 12), target.pr_lines)

    def test_copies_pair_through_the_commit_they_both_cite(self):
        copy = mk("2", f"Fix reader crash\n\n(cherry picked from commit {self.mihon})", "2026-01-03", "animiru")
        squash = mk(
            "3",
            f"Merge from mihon\n\n(cherry picked from commit {self.mihon})\n(cherry picked from commit {'8' * 40})",
            "2026-01-04",
            "animiru",
        )
        builder = fake_builder(self.cfg, {"komikku": [self.k], "animiru": [squash, copy]})
        entries = {e.commit.full: e for e in builder.build()}
        self.assertEqual(builder.pair(copy), ([self.k], "origin"))
        self.assertEqual((entries[copy.full].kind, entries[copy.full].gap), ("copy", (0, 0)))
        # A squash that also cites a commit Komikku has no copy of has a gap: Komikku's O doesn't cover it.
        self.assertEqual((entries[squash.full].kind, entries[squash.full].gap), ("copy", (1, 2)))
        self.assertIn("partial copy: 1 of 2 cited commits not in komikku", entries[squash.full].details)

    def test_origin_evidence(self):
        own = mk("4", f"Player: pick of mihon\n\n(cherry picked from commit {'7' * 40})", "2026-01-05", "animiru")
        pick_k = mk("a", f"Fix the reader crash\n\n(cherry picked from commit {self.mihon})", "2026-01-06", "t")
        pick_o = mk("b", f"Pick of mihon\n\n(cherry picked from commit {'7' * 40})", "2026-01-07", "t")
        builder = fake_builder(self.cfg, {"komikku": [self.k], "animiru": [own]})
        entries = builder.build()
        changes = {c.full: [("M", "app/A.kt")] for c in (self.k, own, pick_k, pick_o)}
        files = {f"{pick_k.full}^:app/A.kt", f"{pick_o.full}^:app/A.kt"}
        with mock.patch.object(m, "git", side_effect=fake_target_git([pick_o, pick_k], changes, files)), \
                mock.patch.object(m, "copy_check", return_value=""):
            builder.detect(entries)
        by_commit = {e.commit.full: e for e in entries}
        # Anikku cites the mihon commit Komikku picked: O for the Komikku row, '?' for an Animiru-only one.
        self.assertEqual(by_commit[self.k.full].status, "O")
        self.assertIn("origin of komikku: `9999999999` cited", by_commit[self.k.full].details[0])
        self.assertEqual(by_commit[own.full].status, "?")
        self.assertEqual(builder.direct, set())

    def origin_detect(self, log, changes, files, diff="", done=()):
        """Detect the Komikku commit `self.k` against target `log`, with `copy_check` returning `diff`."""
        builder = fake_builder(self.cfg, {"komikku": [self.k], "animiru": []})
        entries = builder.build()
        with mock.patch.object(m, "git", side_effect=fake_target_git(log, changes, files)), \
                mock.patch.object(m, "copy_check", return_value=diff) as check:
            builder.detect(entries, done)
        return entries[0], check

    def test_origin_evidence_needs_the_same_change(self):
        """Komikku may adapt the mihon commit it picks: its row is O by origin only when Anikku's picks make the same
        change, and a title match to those picks doesn't make up for it."""
        pick = mk("a", f"Fix the reader crash on start\n\n(cherry picked from commit {self.mihon})", "2026-01-06", "t")
        changes = {c.full: [("M", "app/A.kt")] for c in (self.k, pick)}
        files = {f"{pick.full}^:app/A.kt"}
        e, check = self.origin_detect([pick], changes, files)
        self.assertEqual(e.status, "O")
        check.assert_called_once_with(Path("."), self.k.full, [pick.full], self.prim, "master", only_extra=True)
        e, _ = self.origin_detect([pick], changes, files, diff="differs from master `aaaaaaaaaa`: 2 changed lines only here")
        self.assertEqual(e.status, "?")
        self.assertEqual(
            e.details,
            [
                f"master `{pick.short}` [origin of komikku: `9999999999` cited (differs from master `aaaaaaaaaa`: 2 "
                "changed lines only here), title+author]"
            ],
        )
        e, check = self.origin_detect([pick], changes, files, diff="differs", done={self.k.full})
        self.assertEqual(e.status, "O")  # a row already O isn't compared again
        check.assert_not_called()

    def test_partial_origin_evidence_covers_every_pick(self):
        """Two Anikku commits pick the mihon commit and leave a file out: a title match on either one proves nothing."""
        older = mk("a", f"Fix the reader crash on start\n\n(cherry picked from commit {self.mihon})", "2026-01-06", "t")
        newer = mk("b", f"Rest of the crash fix\n\n(cherry picked from commit {self.mihon})", "2026-01-07", "t")
        changes = {self.k.full: [("M", "app/A.kt"), ("M", "app/B.kt")], older.full: [("M", "app/C.kt")]}
        changes[newer.full] = [("M", "app/A.kt")]
        files = {f"{older.full}^:app/A.kt", f"{older.full}^:app/B.kt", f"{newer.full}^:app/A.kt"}
        e, check = self.origin_detect([newer, older], changes, files)
        self.assertEqual(e.status, "?")  # the older pick's title+author match is '?' too
        self.assertEqual(
            e.details,
            [
                f"master `{newer.short}` [origin of komikku: `9999999999` cited (partial: 1 of 2 files not picked)]",
                f"master `{older.short}` [title+author]",
            ],
        )
        check.assert_not_called()

    def test_squash_with_a_renovate_only_original_is_kept(self):
        """An Animiru squash citing a mihon Renovate update (Komikku's pick of it is excluded) and a mihon fix is listed
        as a copy of Komikku's fix, not dropped with the Renovate commit."""
        cfg = m.Config("master", "2026-01-01", "out.md", "renovate", self.prim, [self.sec])
        bump_mihon = "6" * 40
        bump = m.Commit(
            "5" * 40, "2026-01-02", "renovate[bot]", "bot@renovateapp.com", "GitHub", "x",
            f"Update dependency io.coil-kt to v3.5.0\n\n(cherry picked from commit {bump_mihon})", repo="komikku",
        )
        squash = mk(
            "3",
            f"Merge from mihon\n\n(cherry picked from commit {self.mihon})\n(cherry picked from commit {bump_mihon})",
            "2026-01-04",
            "animiru",
        )
        entries = {e.commit.full: e for e in fake_builder(cfg, {"komikku": [bump, self.k], "animiru": [squash]}).build()}
        self.assertEqual(entries[squash.full].kind, "copy")
        self.assertEqual(entries[squash.full].in_range, [self.k.full])
        only_bump = mk("4", f"Bump coil\n\n(cherry picked from commit {bump_mihon})", "2026-01-05", "animiru")
        entries = fake_builder(cfg, {"komikku": [bump, self.k], "animiru": [only_bump]}).build()
        self.assertNotIn(only_bump.full, [e.commit.full for e in entries])  # a copy of the bot's change alone is dropped

    def test_squash_with_a_gap_is_not_dropped_with_the_bot_commit(self):
        """An Animiru squash whose only paired Komikku commit is Renovate's, but which also cites a mihon commit Komikku
        doesn't have, is listed on its own."""
        cfg = m.Config("master", "2026-01-01", "out.md", "renovate", self.prim, [self.sec])
        bump_mihon = "6" * 40
        bump = m.Commit(
            "5" * 40, "2026-01-02", "renovate[bot]", "bot@renovateapp.com", "GitHub", "x",
            f"Update dependency io.coil-kt to v3.5.0\n\n(cherry picked from commit {bump_mihon})", repo="komikku",
        )
        cites = f"(cherry picked from commit {bump_mihon})\n(cherry picked from commit {'7' * 40})"
        bot = "\nCo-authored-by: renovate[bot] <bot@renovateapp.com>"
        for message in (f"Merge from mihon\n\n{cites}", f"Merge from mihon\n\n{cites}{bot}"):
            squash = mk("3", message, "2026-01-04", "animiru")
            entries = fake_builder(cfg, {"komikku": [bump], "animiru": [squash]}).build()
            self.assertEqual([(e.commit.full, e.kind) for e in entries], [(squash.full, "own")])
            self.assertEqual(
                entries[0].details, [f"pick of komikku `{bump.short}` (not listed: authored only by `renovate`) [origin]"]
            )

    def test_squash_with_a_bot_co_author_is_not_a_dependency_commit(self):
        """One Renovate update among an Animiru squash's picks doesn't make it, or the Komikku commits it copies, a
        dependency commit. A single pick of an update is one, and so is a commit Renovate made itself."""
        cfg = m.Config("master", "2026-01-01", "out.md", "renovate", self.prim, [self.sec])
        bot = "\nCo-authored-by: renovate[bot] <bot@renovateapp.com>"
        one, two = f"(cherry picked from commit {self.mihon})", f"(cherry picked from commit {'7' * 40})"
        squash = mk("3", f"Merge from mihon\n\n{one}\n{two}{bot}", "2026-01-04", "animiru")
        builder = fake_builder(cfg, {"komikku": [self.k], "animiru": [squash]})
        self.assertFalse(builder.bot_made(squash))
        self.assertTrue(builder.bot_made(mk("4", f"Update coil\n\n{one}{bot}", "2026-01-04", "animiru")))
        own = m.Commit("5" * 40, "2026-01-04", "renovate[bot]", "b@x", "x", "x", f"Update\n\n{one}\n{two}", repo="animiru")
        self.assertTrue(builder.bot_made(own))
        entries = builder.build()
        with mock.patch.object(m, "git", side_effect=fake_target_git([], {}, set())), \
                mock.patch.object(m.Builder, "versions_present") as check:
            builder.detect(entries)
        check.assert_not_called()
        self.assertEqual({e.commit.full: e.status for e in entries}, {squash.full: "", self.k.full: ""})

    def test_pre_pick_through_origin_keeps_its_own_pr(self):
        """An Animiru pick of a mihon commit Komikku picked before `since`: its `#12` is not a Komikku PR."""
        old_k = mk("1", f"Fix the reader crash on start\n\n(cherry picked from commit {self.mihon})", "2025-12-01", "komikku")
        copy = mk("2", f"Fix reader crash (#12)\n\n(cherry picked from commit {self.mihon})", "2026-01-03", "animiru")
        marker = mk("3", f"Fix reader crash (#13)\n\n(cherry picked from commit {old_k.full})", "2026-01-04", "animiru")
        entries = {e.commit.full: e for e in fake_builder(self.cfg, {"komikku": [old_k], "animiru": [marker, copy]}).build()}
        self.assertEqual((entries[copy.full].kind, entries[copy.full].pre_pick), ("own", False))
        self.assertEqual((entries[marker.full].kind, entries[marker.full].pre_pick), ("own", True))

    def test_short_citation_pairs_only_one_commit(self):
        a = mk("1", "Fix one\n\n(cherry picked from commit abcdef1" + "1" * 33 + ")", "2026-01-02", "komikku")
        b = mk("2", "Fix two\n\n(cherry picked from commit abcdef1" + "2" * 33 + ")", "2026-01-03", "komikku")
        builder = fake_builder(self.cfg, {"komikku": [b, a], "animiru": []})
        builder.build()
        self.assertEqual(builder.origin_primaries("abcdef1"), [])  # starts both: pairs neither
        self.assertEqual(builder.origin_primaries("abcdef12222"), [b])
        self.assertEqual(builder.origin_primaries("abcdef1" + "1" * 33), [a])

    def test_copy_with_a_gap_stays_maybe(self):
        """`cmd_update` keeps a copy with a gap '?' without comparing it, and adds no second `partial copy:` text."""
        copy = mk("2", f"Merge from mihon\n\n(cherry picked from commit {self.mihon})", "2026-01-03", "animiru")
        e = m.Entry(copy, self.sec, "copy", self.k.full, originals=[self.k.full])
        e.gap = (1, 2)
        with mock.patch.object(m, "copy_check", side_effect=AssertionError("compared")):
            self.assertEqual(m.copy_differs(Path("."), e, self.prim, {}), (True, ""))
        e.gap = (0, 0)
        with mock.patch.object(m, "copy_check", return_value="") as check:
            self.assertEqual(m.copy_differs(Path("."), e, self.prim, {}), (False, ""))
        check.assert_called_once_with(Path("."), copy.full, [self.k.full], self.prim)
        with mock.patch.object(m, "copy_check", return_value="differs from komikku `1111111111`: 1 only in komikku"):
            self.assertEqual(
                m.copy_differs(Path("."), e, self.prim, {}), (True, "differs from komikku `1111111111`: 1 only in komikku")
            )

    def test_copy_of_several_commits_needs_them_all_settled(self):
        """A squash takes the status of its newest original only: it stays '?' while another one is open."""
        older = mk("5", "Fix the player seek bar", "2026-01-01", "komikku")
        copy = mk("2", "Merge from mihon", "2026-01-03", "animiru")
        e = m.Entry(copy, self.sec, "copy", self.k.full, originals=[self.k.full, older.full])
        e.in_range = [self.k.full, older.full]
        with mock.patch.object(m, "copy_check", side_effect=AssertionError("compared")):
            self.assertEqual(
                m.copy_differs(Path("."), e, self.prim, {self.k.full: "O", older.full: ""}),
                (True, "not all picked: komikku `5555555555`"),
            )
        with mock.patch.object(m, "copy_check", return_value="") as check:
            self.assertEqual(m.copy_differs(Path("."), e, self.prim, {self.k.full: "O", older.full: "X"}), (False, ""))
        check.assert_called_once()

    def test_o_row_skips_the_origin_checks(self):
        """A row already O is not checked again for missing files or the change, like `hash of`."""
        pick = mk("a", f"Pick of mihon\n\n(cherry picked from commit {self.mihon})", "2026-01-06", "t")
        changes = {self.k.full: [("M", "app/A.kt"), ("M", "app/B.kt")], pick.full: [("M", "app/A.kt")]}
        files = {f"{pick.full}^:app/A.kt", f"{pick.full}^:app/B.kt"}
        e, _ = self.origin_detect([pick], changes, files)
        self.assertEqual(e.status, "?")  # B.kt is missing
        e, check = self.origin_detect([pick], changes, files, diff="differs", done={self.k.full})
        self.assertEqual((e.status, e.details), ("O", [f"master `{pick.short}` [origin of komikku: `9999999999` cited]"]))
        check.assert_not_called()

    def test_reason_names_only_the_commits_it_is_about(self):
        """A pick of a Renovate-only Komikku commit and of one before `since`: Details call only the latter old."""
        cfg = m.Config("master", "2026-01-01", "out.md", "renovate", self.prim, [self.sec])
        old_k = mk("1", f"Fix the reader crash on start\n\n(cherry picked from commit {self.mihon})", "2025-12-01", "komikku")
        bump_mihon = "6" * 40
        bump = m.Commit(
            "5" * 40, "2026-01-02", "renovate[bot]", "bot@renovateapp.com", "GitHub", "x",
            f"Update dependency io.coil-kt to v3.5.0\n\n(cherry picked from commit {bump_mihon})", repo="komikku",
        )
        squash = mk(
            "3",
            f"Merge from mihon\n\n(cherry picked from commit {self.mihon})\n(cherry picked from commit {bump_mihon})",
            "2026-01-04",
            "animiru",
        )
        entries = fake_builder(cfg, {"komikku": [bump, old_k], "animiru": [squash]}).build()
        self.assertEqual(entries[0].details, [f"pick of komikku `{old_k.short}` (before 2026-01-01) [origin]"])

    def test_copy_check_can_count_only_the_copys_lines(self):
        """`only_extra`: the originals may change more; only lines of `copy` they lack count."""
        diffs = {
            "k" * 40: unified("app/A.kt", "-old()", "+new()", "+kmk()"),
            "a" * 40: unified("app/A.kt", "-old()", "+new()", "+kmk()", "+ank()"),
            "b" * 40: unified("app/A.kt", "-old()", "+new()"),
        }

        def git(*args, cwd, check=True, stdin=None):
            if "show" in args:
                return diffs[args[-1]]
            return "app/A.kt\0" if "ls-tree" in args else ""

        with mock.patch.object(m, "git", side_effect=git):
            self.assertEqual(m.copy_check(Path("."), "k" * 40, ["a" * 40], self.prim, "master", only_extra=True), "")
            self.assertNotEqual(m.copy_check(Path("."), "k" * 40, ["a" * 40], self.prim, "master"), "")
            self.assertEqual(
                m.copy_check(Path("."), "k" * 40, ["b" * 40], self.prim, "master", only_extra=True),
                f"differs from master `{'b' * 10}`: 1 changed lines only in komikku",
            )
        # Komikku's own CHANGELOG entry needn't be carried (`partial_ignore_paths`), as in the partial-pick check
        prim = m.Upstream("komikku", "komikku", "master", "komikku-app/komikku", partial_ignore_paths=["CHANGELOG.md"])
        diffs["c" * 40] = unified("CHANGELOG.md", "+- Fixed the crash") + diffs["k" * 40]
        with mock.patch.object(m, "git", side_effect=git):
            self.assertEqual(m.copy_check(Path("."), "c" * 40, ["a" * 40], prim, "master", only_extra=True), "")

    def test_picked_origin_copy_needs_the_komikku_lines(self):
        """Anikku picked Animiru's copy of the mihon commit Komikku picked: the Komikku row is O only when that copy
        carries every line the Komikku commit changes."""
        copy = mk("2", f"Fix reader crash\n\n(cherry picked from commit {self.mihon})", "2026-01-03", "animiru")
        pick = mk("a", f"Fix reader crash\n\n(cherry picked from commit {copy.full})", "2026-01-06", "t")
        changes = {c.full: [("M", "app/A.kt")] for c in (self.k, copy, pick)}
        files = {f"{pick.full}^:app/A.kt"}

        def detect(diff, done=()):
            builder = fake_builder(self.cfg, {"komikku": [self.k], "animiru": [copy]})
            entries = builder.build()
            with mock.patch.object(m, "git", side_effect=fake_target_git([pick], changes, files)), \
                    mock.patch.object(m, "copy_check", return_value=diff) as check:
                builder.detect(entries, done)
            return {e.commit.full: e for e in entries}, check

        by_commit, check = detect("")
        self.assertEqual([by_commit[c.full].status for c in (self.k, copy)], ["O", "O"])
        check.assert_any_call(Path("."), self.k.full, [copy.full], self.prim, "animiru", only_extra=True)
        diff = f"differs from animiru `{copy.short}`: 1 changed lines only in komikku"
        by_commit, _ = detect(diff)
        self.assertEqual(by_commit[self.k.full].status, "?")
        self.assertEqual(by_commit[self.k.full].details, [f"master `{pick.short}` [hash of animiru ({diff})]"])
        by_commit, check = detect(diff, done={self.k.full})
        self.assertEqual(by_commit[self.k.full].status, "O")  # a row already O isn't compared again

    def test_mark_reads_the_current_status_of_open_originals(self):
        row = m.Row("2" * 40, "animiruorg/animiru", [
            "?", "", "↳ animiru", "2026-01-03", "t", "a",
            "pick of komikku `1111111111`, `5555555555` [origin]; not all picked: komikku `5555555555`", "",
        ])
        def git(*args, cwd, check=True, stdin=None):
            if args[0] == "rev-parse" and args[-1].endswith("^{commit}"):
                return args[-1][0] * 40 + "\n"  # an original's full hash
            return ""

        with mock.patch.object(m, "git_ok", return_value=False), mock.patch.object(m, "git", side_effect=git), \
                mock.patch.object(m, "copy_check", return_value="") as check:
            self.assertEqual(
                m.mark_copy_check(Path("."), self.cfg, row, {"5" * 40: ""}), "not all picked: komikku `5555555555`"
            )
            check.assert_not_called()
            # marked since: compared with its originals as usual
            self.assertEqual(m.mark_copy_check(Path("."), self.cfg, row, {"5" * 40: "O"}), "")
        check.assert_called_once_with(Path("."), row.full, ["1" * 40, "5" * 40], self.prim)

    def test_marker_copy_with_extra_cites_has_a_gap(self):
        """A copy citing a Komikku commit itself and a mihon commit Komikku lacks has a gap too."""
        copy = mk("2", f"Fix reader crash\n\n(cherry picked from commit {self.k.full})\n(cherry picked from commit {'8' * 40})",
                  "2026-01-03", "animiru")
        builder = fake_builder(self.cfg, {"komikku": [self.k], "animiru": [copy]})
        entries = {e.commit.full: e for e in builder.build()}
        self.assertEqual((entries[copy.full].kind, entries[copy.full].gap), ("copy", (1, 2)))
        self.assertIn("partial copy: 1 of 2 cited commits not in komikku", entries[copy.full].details)

    def test_mark_keeps_partial_and_unsettled_copies_maybe(self):
        """`mark --status O` refuses what `update` keeps '?': a partial copy, a copy of originals not all picked."""
        row = m.Row("2" * 40, "animiruorg/animiru", [
            "?", "", "↳ animiru", "2026-01-03", "t", "a",
            "pick of komikku `1111111111`, `5555555555` [origin]; not all picked: komikku `5555555555`", "",
        ])
        with mock.patch.object(m, "git_ok", return_value=False), mock.patch.object(m, "git", return_value=""), \
                mock.patch.object(m, "copy_check", side_effect=AssertionError("compared")):
            self.assertEqual(m.mark_copy_check(Path("."), self.cfg, row), "not all picked: komikku `5555555555`")
            row.cells[6] = "pick of komikku `1111111111` [origin]; partial copy: 1 of 2 cited commits not in komikku"
            self.assertEqual(
                m.mark_copy_check(Path("."), self.cfg, row), "partial copy: 1 of 2 cited commits not in komikku"
            )

    def test_copy_check_reads_a_merge_against_its_first_parent(self):
        calls = []

        def git(*args, cwd, check=True, stdin=None):
            calls.append(args)
            return ""

        with mock.patch.object(m, "git", side_effect=git):
            m.copy_check(Path("."), "s" * 40, ["o" * 40], self.prim)
        shows = [a for a in calls if "show" in a]
        self.assertEqual(len(shows), 2)
        self.assertTrue(all("--diff-merges=first-parent" in a for a in shows))


class SharedCommitTest(unittest.TestCase):
    """A commit two secondaries share (an Aniyomi commit Animiru's branch has too) has a row under each."""

    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.komikku = m.Upstream("komikku", "komikku", "master", "komikku-app/komikku")
        self.animiru = m.Upstream("animiru", "animiru", "main", "animiruorg/animiru")
        self.aniyomi = m.Upstream("aniyomi", "aniyomi", "main", "aniyomiorg/aniyomi")
        self.cfg = m.Config("master", "2026-01-01", "out.md", "", self.komikku, [self.animiru, self.aniyomi])
        self.shared = mk("6", "Fix the player seek bar", "2026-01-03", "aniyomi")
        self.other = mk("7", "Fix the player volume", "2026-01-04", "aniyomi")

    def row(self, c, up, status="", notes=""):
        link = f"[{c.short}](https://github.com/{up.github}/commit/{c.full})"
        return m.format_row([status, link, up.name, c.date, c.subject, "a", "", notes])

    def write(self, *rows):
        (self.dir / "out.md").write_text("\n".join(rows) + "\n", encoding="utf-8")

    def mark(self, hash, **kw):
        args = dict(hash=hash, status=None, note=None, replace_note=False, force=False, no_verify=False, upstream=None)
        args.update(kw)
        with mock.patch.object(m, "mark_copy_check", return_value=""), mock.patch("sys.stderr"):
            m.cmd_mark(self.dir, self.cfg, m.argparse.Namespace(**args))
        return [(m.row_upstream(r), r.status, r.notes) for _, r in m.parse_rows(self.dir / "out.md")]

    def test_mark_marks_every_row_of_the_commit(self):
        self.write(self.row(self.shared, self.animiru), self.row(self.shared, self.aniyomi))
        rows = self.mark(self.shared.full[:10], status="O", note="picked")
        self.assertEqual(rows, [("animiru", "O", "picked"), ("aniyomi", "O", "picked")])

    def test_mark_upstream_picks_one_row(self):
        self.write(self.row(self.shared, self.animiru), self.row(self.shared, self.aniyomi))
        rows = self.mark(self.shared.full[:10], status="X", upstream="aniyomi")
        self.assertEqual(rows, [("animiru", "", ""), ("aniyomi", "X", "")])
        with self.assertRaises(SystemExit):
            self.mark(self.shared.full[:10], status="O", upstream="komikku")

    def test_mark_refuses_a_prefix_of_two_commits_and_a_settled_row(self):
        a, b = mk("6", "A", "2026-01-03", "aniyomi"), m.Commit("6" * 39 + "7", "2026-01-03", "a", "a@x", "a", "a@x", "B")
        self.write(self.row(a, self.aniyomi), self.row(b, self.aniyomi))
        with self.assertRaises(SystemExit):
            self.mark("6666666666", status="O")
        self.write(self.row(self.shared, self.animiru, "O"), self.row(self.shared, self.aniyomi))
        with self.assertRaises(SystemExit):  # nothing is written unless --force
            self.mark(self.shared.full[:10], status="X")
        self.assertEqual(self.mark(self.shared.full[:10], note="n", upstream="aniyomi")[0][1], "O")

    def test_update_keeps_each_rows_own_status_and_notes(self):
        self.write(
            self.row(self.shared, self.animiru, "O", "picked with the player rework"),
            self.row(self.shared, self.aniyomi, "X", "aniyomi only"),
        )
        entries = [m.Entry(self.shared, self.animiru, "own", "a"), m.Entry(self.shared, self.aniyomi, "own", "b")]
        args = m.argparse.Namespace(no_fetch=True, dry_run=False, verbose=False, recheck_copies=False)

        def detect(self_, es, done=()):
            self_.done_seen = set(done)
            for e in es:
                e.status = ""

        with mock.patch.object(m.Builder, "build", return_value=entries), \
                mock.patch.object(m.Builder, "detect", detect), \
                mock.patch.object(m.Builder, "arrange", lambda self_, settled: entries), \
                mock.patch.object(m, "git", return_value="abc\n"), mock.patch("sys.stderr"):
            m.cmd_update(self.dir, self.cfg, args)
        rows = [(m.row_upstream(r), r.status, m.unesc(r.notes)) for _, r in m.parse_rows(self.dir / "out.md")]
        self.assertEqual(rows, [("animiru", "O", "picked with the player rework"), ("aniyomi", "X", "aniyomi only")])
# ANK <--


if __name__ == "__main__":
    unittest.main()
