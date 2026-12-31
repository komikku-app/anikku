---
name: cherrypick-log
description: Update and review cherrypick_log.md, the todo list of upstream commits not yet cherry-picked into Anikku's target branch. The upstreams are set in config.json (in Anikku, main komikku/master for general app changes, additional animiru/animiru-new-main for anime and player changes and the archived aniyomi/main). Use when asked to refresh/update the cherry-pick log, list new upstream commits, resolve '?' (uncertain) entries by checking whether an upstream change is already in master, or clean the log by omitting (marking X) commits that only bump the app version.
argument-hint: "[no fetch] [dry run] [recheck copies] [since <date>] [on branch <branch>] [review [komikku|animiru|aniyomi] [limit <n>] [include empty] [include reviewed] [partial] [grep <regex>]] [clean] [mark <hash> <O|?|X|none> [note <text>]]"
---

# Cherry-pick log: update + AI review

Everything for this tool lives in this folder (`.claude/skills/cherrypick-log/`):

| File | Role |
|------|------|
| `SKILL.md` | This file: the procedure an AI agent follows |
| `update_cherrypick_log.py` | Deterministic generator: fetch, filter, pair, order, detect, keep manual marks |
| `config.json` | Main upstream + additional upstreams, target branch, start date (`since`), output path, excluded identities, and per upstream the optional keys (in Anikku `partial_ignore_paths` on komikku and animiru, `github_aliases` on animiru) |
| `README.md` | Human documentation: rules, columns, commands, porting to another project |

The `cherry-pick` skill's [`NAMING.md`](../cherry-pick/NAMING.md) maps upstream names to Anikku's (files, classes,
methods, columns, preference keys, strings). Use it in every review (section 3).

Anikku's upstreams (AGENTS.md "Upstreams"): general app changes come from **Komikku** (Mihon and TachiyomiSY changes only
through Komikku, never picked from Mihon directly), anime and player changes from **Animiru**, and **Aniyomi** is
archived. When Animiru and Komikku both picked the same Mihon change, Anikku takes Komikku's.

The output is `cherrypick_log.md` in the repo root. **The script is the source of truth** for
the list, its order and statuses found by hash or PR. It also flags commits that cancel each other out:
a commit and its revert (or a longer revert chain) that the fork has none of get **?** with a
`Cancels out (script):` note on every `update`. These flags are recomputed on every run until the row gets
an `AI checked` note or a status set by hand (see README "Revert chains"). The AI's job is narrow:
- decide the rows the script could not (`?`, and empty rows only if the user asks) by comparing the code itself (sections 2-4);
- when asked to clean the log, omit the commits that only bump the app version (section 5).

## Arguments

With no arguments, update the list (section 1) and stop. Otherwise each phrase maps to a step and flags; combine them
as given. README "Skill arguments" explains each one for users, with when to use it; keep both tables in step.

| Phrase | Does |
|--------|------|
| `no fetch` | `update --no-fetch` |
| `dry run` | `update --dry-run`: print the summary without writing the file |
| `recheck copies` | `update --recheck-copies`: also recheck Animiru / Aniyomi copies already `O` (without Notes) against their Komikku originals |
| `since <YYYY-MM-DD>` | `--since <date>` on every command: list commits from that date instead of `since` in `config.json` |
| `on branch <branch>` | `--target <branch>` on every command (section 1) |
| `review` | review the `?` rows (sections 2-4, then 6) |
| `komikku` / `animiru` / `aniyomi` | with `review`: `uncertain --repo <name>` |
| `limit <n>` | with `review`: `uncertain --limit <n>` |
| `include empty` | with `review`: `uncertain --include-empty`, also review empty rows |
| `include reviewed` | with `review`: `uncertain --include-reviewed`, redo rows that already have an `AI checked` note |
| `partial` | with `review`: `uncertain --details 'partial'`, only the partial picks and partial copies |
| `grep <regex>` | with `review`: `uncertain --grep <regex>`, only rows whose title matches |
| `clean` | omit the version-bump-only commits (section 5, then 6) |
| `mark <hash> <O\|?\|X\|none> [note <text>]` | `mark <hash> --status … --note …` with the user's own note: no `AI checked` prefix, since it is the user's decision. A commit listed under both Animiru and Aniyomi has two rows: both are marked, unless the user names one (`--upstream animiru`). `--force` (an `O` / `X` row) and `--no-verify` (a copy that differs) only when the user says so |

## 1. Update the list

```bash
P=.claude/skills/cherrypick-log/update_cherrypick_log.py
python3 $P                     # fetch + regenerate
python3 $P update --no-fetch   # offline
python3 $P --target my-branch update   # check against another branch than config.json's target_branch (master)
```

When the user names a branch (e.g. "on branch my-branch"), pass `--target <branch>` to every `update` of the run. The
header line `checked against` shows which branch the statuses came from. `O` and `X` stay when a later run checks
`master` again.

Report the summary line (commits / new / status changes / gone) and the summary table at the top
of `cherrypick_log.md`. If the user only asked to update, stop here.

## 2. Get the rows to review

```bash
python3 $P uncertain --json                      # '?' rows not yet AI-reviewed
python3 $P uncertain --json --repo animiru --limit 20
python3 $P uncertain --json --include-empty --repo komikku --limit 30   # only when the user asks
python3 $P uncertain --json --details 'partial'  # only the partial picks and partial copies (README "Partial picks")
```

Rows whose Notes already contain `AI checked` are skipped (use `--include-reviewed` to redo them).

A `↳ animiru` (or `↳ aniyomi`) row is a copy of the komikku row directly below it (or, when the komikku row is `O` / `X`
and the copy isn't, of the komikku commit its Details name, `pick of komikku …`: such a copy is placed like an
Animiru-only commit). Most are paired by `[origin]`: both forks picked the same Mihon commit (both name it in a
`cherry picked from commit` line). A copy and its original share one status, so review the komikku commit once and
mark both rows, with two exceptions that stay `?` even when the komikku row is `O`:
- **A copy that makes a different change** (Details ``differs from komikku `abc` …``): Animiru adapted it for anime
  (README "Copies that differ from the original"). Compare `git show <animiru>` with `git show <komikku>`, and mark it
  `O --no-verify` only when `master` has Animiru's extra lines too (often in a `// AM` block). Otherwise leave it `?`
  with an `AI checked` note naming what's missing, or saying why it doesn't apply here.
- **A partial copy** (Details `partial copy: N of M cited commits not in komikku`): an Animiru squash ("Merge from
  mihon") that also carries Mihon commits Komikku hasn't picked. Anikku takes those through Komikku later, never from
  the squash. List what it cites (`git show -s --format=%B <animiru>`), and for each cited commit not in Komikku check
  whether `master` has it anyway. Then check the squash's own anime / player changes beyond the Mihon picks. Mark it
  **O** (`--no-verify`) only when `master` has all of it. Otherwise leave it `?` with a note such as `AI checked
  <date>: waits for Komikku - N Mihon picks not in komikku yet (<hashes>); anime part present in <file>`.
- **A copy of several Komikku commits, not all picked** (Details ``not all picked: komikku `abc` …``): review the
  Komikku rows it names first. It goes back to the comparison on the next `update` once they are all `O` or `X`;
  don't mark it `O` by hand before then.

X stays the maintainer's call (step 4).

## 3. Review each row

A dependency commit (Renovate) gets no `O` from a title match (`title` stays `?`), so its Details also carry the
version check's verdict, ``master [versions: …]`` (README "Dependency commits"). For a `?`, the reason decides what
to check:
- `other files changed`, `aliases, bundles or tables changed`, `versions no library or plugin uses changed`, `wrapper
  settings changed`, `workflow steps changed`: review that part of the commit like any other change (code that comes
  with the update, an NDK or SDK version build logic reads, a new library, a workflow step), and check each version
  it sets; an Anikku version that is the same or newer counts as done.
- `missing here`: Anikku doesn't declare that dependency. Details name the upstream commit that first added it and its
  row (``missing here: <dependency> (added by <hash>, <its status>)``). Search the dependency by its whole name,
  `<whole name>` = `(^|[^[:alnum:]_.-])<group:artifact>([^[:alnum:]_.-]|$)` with each `.` in the name escaped as `\.`:
  a plain `-S'<group:artifact>'` also finds a longer name that contains it (`compose-bom-beta` for `compose-bom`,
  `core-ktx` for `androidx.core:core`). To check it by hand, find that commit with
  `git log --reverse --format=%h -G'<whole name>' <upstream> -- gradle/ '*.gradle.kts' '*.gradle' | head -1`, then
  read its row:
  - **empty or `?`** (not picked yet): the row is not done. Leave it `?` with the note `AI checked <date>: not yet -
    needs <hash> (<subject>); pick with or after it`, and add a note to the adding commit's row listing the bumps that
    follow it (`mark <hash> --note 'Plan <date>: later bumps to pick with it: <hash> (<subject>), …'`).
  - **`X`, or Anikku removed the dependency on purpose** (`git log master --oneline -G'<whole name>' -- gradle/
    '*.gradle.kts' '*.gradle'` shows the removal, or a `Plan` / `X` note says so): done. Mark it **O** and name the
    reason and that commit in the note.
  - **new row** (listed for the first time in this run): read that row after the update, as above.
  - **no row** (added before `since`): check `master`'s history the same way, by the whole name. If Anikku had it and
    removed it, as above; if Anikku never had it, ask the user instead of marking.

  "Anikku uses something else for this" (Injekt instead of Metro, another driver) is never a reason on its own: an
  open upstream commit that adds the dependency means it is still on its way.
- `declared differently here`: Anikku has the dependency, declared another way (inline instead of `version.ref`,
  another catalog file, a build script, a tag instead of a pinned hash). Mark it **O** only when the difference
  doesn't matter for that commit, and say why in the note; otherwise leave it `?` and name the difference.
- `origin of animiru: … cited` (or `of aniyomi`): `master` has the Mihon commit(s) this Animiru commit picked (Anikku
  took them through Komikku, or picked them itself long ago). Check only what Animiru changed beyond them (anime and
  player code, `// AM` blocks), as in step 3 below.
- `origin of komikku: … (differs from master …)`: Anikku has the Mihon commit this Komikku commit picked, but Komikku
  changed it in its own way (`// KMK` blocks, another file). Compare `git show <komikku>` with the Anikku commits named,
  and mark it **O** only when Anikku has (or doesn't need) what Komikku added.
- `hash of animiru (differs from animiru …)` (or `in history as animiru (differs …)`) on a Komikku row: Anikku picked
  Animiru's copy of the same Mihon change, but the Komikku commit changes lines that copy doesn't. Check those lines
  (`git show <komikku>` against `git show <animiru>`) as for `origin of komikku … (differs …)`.

An `O` with `older here` has every dependency declared the same way, at an older version on Anikku's side: Anikku's
own Renovate update for it is still to come, so it needs no review.

A row with a `Cancels out (script):` note is part of a revert pair or chain: review all of its rows together
(the hashes in the notes) and give them consistent verdicts. Leave them `?` with an `AI checked` note when the
pair cancels out and the fork has neither side, since dropping the pair (X) is the maintainer's decision.

For upstream commit `H` (already fetched locally):

1. `git show --stat --format=fuller H` and then the diff (`git show H -- <path>`) for the main files.
2. If Details names target commits (``master `abc` [title]``, `[pr only …]`), inspect them:
   `git show --stat abc`, then compare the hunks with the upstream change.
   - `hash of … (partial: N of M files not picked)`: commits here cite `H`, but left out some of its files (README
     "Partial picks"). Compare `git show --name-status --format= H` with the files of every commit citing it
     (`git log master --format=%h -i --grep=<first 7 characters of H>`: a citation can use a short hash, and the
     prefix can also match another commit, so check each hit), then check each left-out file as in step 3. **O**
     when the left-out changes reached `master` another way (often an Anikku rework in another file), or don't apply
     here (code Anikku dropped, a dependency it doesn't use; say which in the note). Otherwise keep **?** with a note
     naming what is missing.
3. Otherwise, search `master` for the change itself:
   - First translate the paths and names with `NAMING.md`: its section 1 tells which names each layer uses, and
     `grep -n '<name>' .claude/skills/cherry-pick/NAMING.md` finds a single one. Animiru's and Aniyomi's `anime` /
     `episode` files are mostly `manga` / `chapter` here, and Komikku's names differ in the source API, SQLDelight,
     trackers, the player, constants, preference keys and strings.
   - `git grep -n -F '<distinctive added line, with Anikku's names>' master -- <Anikku's path>`. The change may be
     wrapped in `// ANK`, `// KMK`, `// SY`, `// AM` or `// AY` markers. If the path is a file with only a typealias,
     search the real file (`NAMING.md` section 1).
   - `git log master --oneline -S'<distinctive snippet>' --since=<upstream date - 6 months>`, with Anikku's names, and
     with Animiru's for a change from before Anikku's `78bd0fe6d3` (2025-04-19).
   - Nothing found: search once more without `-- <path>`, for a part that has no manga or anime word in it (a constant,
     a string, a library call), before you write "not found".
   - For removals, check that the removed code is gone from `master`.
4. Decide:
   - **O**: the change is in `master` (cherry-picked, squashed into another commit, or re-implemented).
   - **?**: partly present, conflicts with an Anikku rework, or you can't tell.
   - **empty**: not present.
   - **Doesn't apply to Anikku, but changes strings** (a manga reader change, a source Anikku doesn't have, that adds or
     changes texts in any `i18n*/` module, base or translations): **?**, with a note naming the string keys that differ
     here, so that they can be picked on their own (the cherry-pick skill's two rules for every commit). Compare each key
     with ours, since a string can be missing in base while its translations are already here. When only the strings are
     left to pick, start the note with `AI checked <date>: strings only - <keys> in <module>; …`; when some of its code
     may matter too, say that first and add the keys. For translations alone, name the module and locales.
   Never set **X** here. That is the maintainer's "won't pick" decision. The only exception is
   section 5 (version-bump-only commits).

## 4. Record the verdict (never hand-edit the table)

```bash
python3 $P mark <hash> --status O    --note "AI checked YYYY-MM-DD: present in master <anikku-hash or file> - <why>"
python3 $P mark <hash> --status '?'  --note "AI checked YYYY-MM-DD: partial - <what is missing>"
python3 $P mark <hash> --status '?'  --note "AI checked YYYY-MM-DD: strings only - <keys> in <module>; the rest is <what>, not in Anikku"
python3 $P mark <hash> --status none --note "AI checked YYYY-MM-DD: not found - <what you searched>"
```

- Every AI note **must start with `AI checked <date>:`**. The script uses this marker to keep an AI
  "not found" verdict and to leave reviewed rows out of `uncertain`.
- `mark` refuses to change `O` / `X` rows. Do not pass `--force` unless the user explicitly asks.
- Keep notes to one line. Mention the evidence (target commit hash, file, or search done).
- When the user (not the AI review) picked only part of a commit, or folded part of it into the pick of another
  commit, record it as `--status '?' --note "Partial YYYY-MM-DD: picked without <what>"` or
  `--note "Folded YYYY-MM-DD: <what> into the pick of <hash>"`. `update` always keeps such a `?`, so mark it `O` by hand
  once the rest is picked (README "Rerunning"). The
  `cherry-pick` skill (`.claude/skills/cherry-pick/SKILL.md`) writes these when it makes a pick.

## 5. Clean the log: omit version-bump-only commits

Run this step when the user asks to clean the log, or together with a review if they ask for that.
Release commits of a fork (Komikku's `Bump version code` / `chore(build): bump version code to 76 and version name to
1.13.4`, Animiru's and Aniyomi's `Release v…` / `Bump version`) are only for that fork's releases, so Anikku never
picks them.

1. List candidates among empty and `?` rows (an `AI checked` note does not exclude them here):
   ```bash
   python3 $P uncertain --json --include-empty --include-reviewed \
     --grep '^(release|v?[0-9]+\.[0-9]+(\.[0-9]+)?$)|version ?code|bump (the )?(app )?version|update (app )?version'
   ```
   The title only nominates a row. Also nominate rows you come across whose diff only bumps the version.
2. Check each one: `git show --stat --format= H`, then `git show H` for small diffs. Mark it **X** only if
   **every** change is release bookkeeping:
   - `versionCode` / `versionName` (or a version constant) in `app/build.gradle.kts` or another build file;
   - release notes: `CHANGELOG.md` release headings and links, `fastlane/**/changelogs`, release README badges;
   - version numbers in `.github` issue templates, and the release-notes text in a release workflow;
   - whitespace-only fixes (e.g. a missing final newline) that ride along with the release.
   Anything else in the diff (min/target SDK, dependency bumps, migrations, code, strings) means **not** X:
   leave the row as it is, and mention it in the report if it looks interesting.
3. Record it: `python3 $P mark H --status X --note "AI checked YYYY-MM-DD: omitted - version bump only (<files>)"`.
   Copies (`↳` rows) of a version-bump commit get the same mark.

## 6. Finish

1. `python3 $P update --no-fetch` (with the same `--target` as before, if any) to make sure the file still parses
   and to refresh the summary. This also applies the script's revert-chain flags.
2. If the review turned up a rename that `NAMING.md` lacks, or an entry that is wrong, fix it there (its section 10)
   and say so in the report.
3. Report to the user how many rows you reviewed, how many became O / stayed ? / empty / X, and any rows
   that need a human decision (big reworks, likely X candidates, partial copies waiting for Komikku).
4. Do not commit unless asked. If asked, follow the git rules in `AGENTS.md` (feature branch, never `master`).

## Large batches

For more than ~20 rows, split them into batches (e.g. by `--repo` and `--limit`) and give each batch
to a subagent, which only *reports* `hash → verdict + one-line evidence`. The main agent then runs all
`mark` commands, so only one process writes the file.

A subagent knows only its prompt, so tell it to follow section 3 of this file and to translate every path and name with
`.claude/skills/cherry-pick/NAMING.md` before it answers "not found". It also reports renames the map lacks and entries
that are wrong; only the main agent edits the map (section 6).

## Changing the rules

Matching and ordering rules are in `update_cherrypick_log.py`: the module docstring, the constants at
the top, `Builder.path_excluded` (optional path filters), `checked_paths` / `unpicked_files` (partial picks),
`module_of`, `Builder.pair` (including `origin` pairing), `Builder.origin_evidence`, and `Builder.build` /
`Builder.detect`. They are explained in `README.md`. Update both when you change behavior. Anikku's own changes to
the script carry `# ANK -->` / `# ANK <--` markers (they are not in Komikku's copy of the skill).
