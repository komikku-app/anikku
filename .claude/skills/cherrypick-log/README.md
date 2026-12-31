# Upstream cherry-pick log

Tracks which upstream commits still need to be cherry-picked into Anikku.

- **Output:** [`cherrypick_log.md`](../../../cherrypick_log.md) in the repo root, a Markdown table with one row per upstream commit.
- **Generator:** `update_cherrypick_log.py`. This is deterministic Python 3.9+ that needs only the standard library and `git` 2.31 or newer (`--diff-merges`).
- **AI review:** `SKILL.md`, a Claude Code skill (`/cherrypick-log`). It runs the generator and then resolves the
  rows the generator couldn't decide (`?`) by comparing code.
- **Name map:** [`NAMING.md`](../cherry-pick/NAMING.md) in the `cherry-pick` skill's folder. Upstream's names for files,
  classes, methods, columns, preference keys and strings, with Anikku's, which the review needs to find a change here.
- **Settings:** `config.json`.

The script decides everything that has a mechanical answer: the list itself, its order, the filters, matching
by hash or PR, and keeping manual marks. The AI handles only the ambiguous rows, and it writes through the
script's `mark` command, so the table can't be corrupted.

The skill comes from Komikku's `.claude/skills/cherrypick-log/`. Anikku's changes to the script are marked
`# ANK -->` / `# ANK <--`: the `origin` pairing and evidence, partial copies, `github_aliases`, and Anikku's fork
markers and app names. Where the script can't be sure, it leaves a row `?` rather than `O`: a missed commit costs more
than a row to review.

## Anikku's upstreams

AGENTS.md "Upstreams" has the rules; the log follows them:

| Upstream | Role | In the log |
|----------|------|------------|
| Komikku (`komikku/master`) | General app changes. Mihon and TachiyomiSY reach Anikku only through Komikku | `main_upstream`: its commits set the order |
| Animiru (`animiru/animiru-new-main`) | Anime and player changes. It also picks Mihon commits, often squashed ("Merge from mihon") | additional: paired with Komikku where both picked the same Mihon commit |
| Aniyomi (`aniyomi/main`) | Archived; Anikku's history has it up to 2024-12-30 | additional: its last commits, no new ones |

Mihon itself is not an upstream here: Anikku never picks from it directly. Its commits only show up as the hashes in
Komikku's and Animiru's `cherry picked from commit` lines, which is how an Animiru copy of a Mihon change is linked
to Komikku's copy (see [Pairing](#pairing-copies-with-komikku-commits)). When both have it, Anikku takes Komikku's.

## Quick start

```bash
# 1. Fetch upstreams and regenerate cherrypick_log.md (safe to run any time)
python3 .claude/skills/cherrypick-log/update_cherrypick_log.py

# 2. In Claude Code, let the AI review the uncertain rows
/cherrypick-log review the ? rows

# 3. Pick commits, then mark them yourself (or edit the Status / Notes cells by hand)
python3 .claude/skills/cherrypick-log/update_cherrypick_log.py mark 1a2b3c4d --status O
python3 .claude/skills/cherrypick-log/update_cherrypick_log.py mark 5e6f7a8b --status X --note "Animiru-only release bump"
```

The upstream remotes named in `config.json` must exist. In Anikku these are
`git remote add komikku git@github.com:komikku-app/komikku.git`, `git remote add animiru https://github.com/animiruorg/Animiru`
and `git remote add aniyomi https://github.com/aniyomiorg/aniyomi.git`. The script fetches them itself unless you pass
`--no-fetch`.

## Skill arguments

`/cherrypick-log` with nothing after it fetches the upstreams, regenerates the log and reports the summary. Words after
it change what the run does; combine them freely, e.g. `/cherrypick-log no fetch review animiru limit 20`. The chat
suggestion shows them as a hint.

| Words | What it does | When to use it |
|-------|--------------|----------------|
| `no fetch` | Regenerates the log from the remote-tracking refs you already have (`update --no-fetch`) | Offline, or when you just fetched and want a faster run |
| `dry run` | Prints the summary of what would change and leaves `cherrypick_log.md` untouched (`update --dry-run`) | To preview a run, e.g. after changing `config.json` or the script |
| `recheck copies` | Also compares Animiru / Aniyomi copies already `O` (and without Notes) with the Komikku commits they copy, turning the ones that differ to `?` (`update --recheck-copies`, see [Copies that differ from the original](#copies-that-differ-from-the-original)) | After the copy check changed, or when you suspect an old `O` hides Animiru adaptations Anikku lacks |
| `since <YYYY-MM-DD>` | Lists commits from that date instead of `since` in `config.json`, for this run only (`--since`) | To look further back, or to narrow a review to recent commits |
| `on branch <branch>` | Checks the picks against that branch instead of `master` (`--target`). `O` and `X` found this way stay when a later run checks `master` again | Before a feature branch with picks is merged, so its picks show as `O` |
| `review` | After updating, the AI reviews the `?` rows it hasn't reviewed yet: it compares each upstream change with `master` and records `O`, `?` or empty with an `AI checked <date>:` note (SKILL.md sections 2-4). It never sets `X` | To shrink the `?` list |
| `komikku` / `animiru` / `aniyomi` | With `review`: only that upstream's rows (`uncertain --repo`) | To review one upstream at a time |
| `limit <n>` | With `review`: at most `n` rows (`uncertain --limit`) | To keep a review short; more than ~20 rows are split among subagents |
| `include empty` | With `review`: also reviews rows with an empty status, i.e. commits the script found no trace of (`uncertain --include-empty`) | To find picks the script can't see, such as reworks or squashed picks. Slow: there are many empty rows |
| `include reviewed` | With `review`: also redoes rows that already have an `AI checked` note (`uncertain --include-reviewed`) | When `master` changed since the last review, or a verdict looks wrong |
| `partial` | With `review`: only the partial picks and partial copies, rows whose Details say `partial` (`uncertain --details 'partial'`, see [Partial picks](#partial-picks) and [Partial copies](#partial-copies)) | To check whether the files a pick left out reached `master` another way, or what an Animiru squash still waits for |
| `grep <regex>` | With `review`: only rows whose title matches the regex, case-insensitive (`uncertain --grep`) | To review one feature or area, e.g. `grep player` |
| `clean` | The AI marks `X` the commits whose whole diff is release bookkeeping: version code/name, release notes, version numbers in issue templates (SKILL.md section 5, see [Omitted commits](#omitted-commits-x)) | Now and then, to drop release commits from the todo list |
| `mark <hash> <O\|?\|X\|none> [note <text>]` | Sets that commit's status (on each of its rows, for a commit listed under both Animiru and Aniyomi) and appends your note as given, with no `AI checked` prefix since it's your decision (`mark`). `none` empties the status. A row already `O` or `X` is only changed if you also say to force it, and a copy that differs from its Komikku original only becomes `O` if you say to skip the check (`--force`, `--no-verify`) | To record a decision from chat, e.g. `mark 1a2b3c4d X note Animiru-only feature` |

A `review` or `clean` ends with `update --no-fetch`, which checks the log still parses and refreshes the summary. Nothing is committed unless you ask.

## Commands

| Command | What it does |
|---------|--------------|
| `update` (default) | Fetch upstreams, rebuild the list, keep manual marks and Notes. Options: `--no-fetch`, `--dry-run`, `--verbose` (with `--dry-run`, print the whole file), `--recheck-copies` (also recheck copies already `O` against their Komikku originals) |
| `uncertain` | Print `?` rows that haven't been AI-reviewed yet. Options: `--include-empty`, `--include-reviewed`, `--repo NAME`, `--grep REGEX` (title), `--details REGEX` (Details, e.g. `'partial'`), `--limit N`, `--json` |
| `mark HASH` | Set one commit's status (`--status O\|?\|X\|none`) and/or append a note (`--note`, `--replace-note`). A commit listed under two secondaries (an Aniyomi commit Animiru's branch has too) has a row under each: both are marked, or only the one under `--upstream NAME`. A prefix of two different commits is refused. Refuses to change `O`/`X` rows unless you pass `--force`. `--status O` on a copy that differs from its Komikku original leaves it `?` unless you pass `--no-verify` |

All commands accept `--config PATH` (default: `config.json` next to the script), `--since YYYY-MM-DD`
(overrides the config's start date for this run, e.g. `... --since 2024-06-01 update`) and `--target BRANCH` (overrides
`target_branch` for this run, e.g. `... --target my-feature update` to check a branch that is not merged into `master` yet).
They go before the command. Quote `?` in zsh (`--status '?'`).

## Columns and statuses

| Column | Meaning |
|--------|---------|
| Status | `O` cherry-picked into the target branch · `?` maybe, needs review (including commits that cancel each other out, see [Revert chains](#revert-chains-flagged-)) · empty (written as one space so the raw table stays aligned) = not found · `X` won't pick (set by hand, or version-bump-only commits, see [Omitted commits](#omitted-commits-x)) |
| Commit | Short hash, linked to the full GitHub commit. The script reads the full hash back from this link, so don't edit it |
| Upstream | `komikku`, `animiru`, `aniyomi`, or `↳ animiru` / `↳ aniyomi` for a copy of a Komikku commit (named in Details), usually the komikku row directly below it (see [Order](#order-newest-first)) |
| Date | Committer date, i.e. when the commit landed on that upstream branch (ISO) |
| Title / Author | First line of the commit message and its author |
| Details | Generated on every run: why the row is listed (`repo-wide: …`, only with [path filters](#path-filters-optional)), how it was paired and how its status was found (see below) |
| Notes | Yours. Kept across runs. AI notes start with `AI checked <date>:` |

Only **Status** and **Notes** are yours to edit. Every other cell, the order of the rows and the header are rewritten on each run.

## Rules

### Which commits are listed

- Non-merge commits on each upstream branch whose committer date is on or after `since` (Anikku: `2025-01-01`, the
  day after the history Anikku shares with Aniyomi and Animiru ends; Anikku's Komikku picks start in 2025 too).
- A commit is excluded if its author matches `exclude_identity_regex` (Renovate) and so does every `Co-authored-by`
  it has. A co-author that doesn't match, such as a maintainer who changed a Renovate PR before merging it, keeps the
  commit in the list. The committer doesn't count. A copy of an excluded Komikku commit is excluded too, unless
  the copy is itself a Renovate commit a person co-authored ([pairing](#pairing-copies-with-komikku-commits)).
- Weblate translation commits are included. Mark them `X` if you don't want them.
- Optionally, an upstream's commits that only change some paths are left out (see [Path filters](#path-filters-optional)).
  Anikku doesn't use this.

### Path filters (optional)

These per-upstream keys are off in Anikku. They exist for forks that take only part of an upstream, e.g. an extensions
repo that takes the shared code but not the upstream's own sources.

- `exclude_only_paths`: a commit is excluded if every file it changes is under one of these paths. Renames count as a
  delete plus an add, so a file moved out of those paths keeps the commit. A commit that changes no files is kept. A
  secondary copy of an excluded primary commit is judged by its own files and its own upstream's setting.
- `repo_wide_min_modules`: such a commit is kept anyway, as *repo-wide*, when it touches at least this many modules.
  Its Details start with `repo-wide: N modules, only under <paths>`. A file's module is the directory before its first
  nested `src/`, `res/` or `assets/` folder (Gradle / Android layout), else the file's directory. The AI review sorts
  these rows and marks the ones that don't apply `X`.

### Pairing copies with Komikku commits

`main_upstream` in `config.json` is the **primary** one (komikku). Each entry of `additional_upstreams` is a
**secondary** (animiru, aniyomi), and each secondary is interleaved with the primary on its own: an Animiru commit is
never paired with an Aniyomi one. A secondary commit is a copy of a primary commit if one of these applies, checked in
this order (shown as Details `pick of komikku … [method]`):

1. `marker`: its message has `cherry picked from commit <komikku hash>`.
   `origin`: its message has `cherry picked from commit <hash>` for a commit a Komikku commit names in the same kind
   of line: both picked that Mihon commit. This is how an Animiru pick of Mihon is linked to Komikku's pick of it. A
   commit citing both kinds is paired by `marker+origin`. A short hash on either side matches a longer one it starts,
   unless it starts two different cited commits: then it pairs nothing.
2. `pr+title`: its title has the same `(#N)` as a primary commit, and the titles are similar. Titles are only similar
   when they start with the same `Revert` / `Reapply` words: `Revert "Bump workflows JDK to 21 (#3053)"` contains the
   title `Bump workflows JDK to 21 (#3053)`, but undoes it.
3. `title+author`: the normalized title is identical, matches only one primary commit, and has the same author. The date window is one-sided: the secondary copy may land
   any time after the primary commit, but at most 30 days before it (`PAIR_DATE_SLACK_DAYS`; a copy can be picked from
   the PR before upstream merges it).

If a secondary commit copies a Komikku commit dated before `since`, it is listed as a secondary-only commit, with
`(before <since>)` in Details.
If it copies a Komikku commit dropped by `exclude_only_paths` (and is not dropped itself), Details say
`(not listed: only changes under <paths>)` instead.
If it copies only Komikku commits excluded as authored only by Renovate, it is dropped too, unless it is itself a
Renovate commit a person co-authored: then it is listed as a secondary-only commit, with
`(not listed: authored only by <regex>)` in Details, and an unqualified `#N` in its title stays its own upstream's PR
when it was paired by `title+author`. A squash that also copies a listed Komikku commit is kept as its copy, and one
that also cites commits Komikku doesn't have is listed on its own.
A secondary-only commit paired only by `origin` keeps its unqualified `#N` as its own upstream's PR too: it picked
Mihon, not the Komikku commit.

### Partial copies

Animiru brings Mihon changes in squashed PRs ("Merge from mihon (#239)") that cite 25 to 100 Mihon commits each, and
Komikku has picked only some of them (61 of the 434 Mihon commits Animiru cited since 2025). Such a squash is paired
by `origin` with the Komikku commits that picked the same Mihon commits, but it also carries Mihon commits Komikku has no
copy of. Its Details add `partial copy: N of M cited commits not in komikku`, and it never takes its Komikku originals'
`O`: when they are all `O`, it is `?` instead (see [Copies that differ](#copies-that-differ-from-the-original)). Anikku
takes those Mihon commits through Komikku when Komikku picks them, so the review (SKILL.md section 2) checks what is
still missing, and the squash's own anime and player changes, before it is marked `O`. The same goes for a copy
paired by `marker` that also cites a commit no Komikku commit is or cites.

### Order (newest first)

- Primary (Komikku) commits keep the primary branch order.
- A copy goes **directly above** its Komikku original. If one copy squashes several Komikku commits (an Animiru
  "Merge from mihon"), it goes above the newest of them that is not `O` / `X` (the newest of them if all are).
- A copy that is **not** `O` / `X` while its Komikku original is (every listed original, for a squash) is no longer kept next to it: it is placed like a secondary-only commit (next rule). It keeps its `↳ animiru` label, and Details still name its original (`pick of komikku …`). A copy that is `O` / `X` itself stays next to its original. The statuses counted are the ones the run writes, so a row marked with `mark` moves on the next `update`.
- A secondary-only commit goes directly below the group (the copies and their Komikku original) of the nearest
  **newer** copy from the same upstream that is still shown above its original. A secondary-only commit with no such
  newer copy is placed by its date, like a Komikku commit: directly above the newest Komikku commit (and the copies
  above it) that isn't newer than it, or at the bottom if every Komikku commit is newer. Secondary-only commits placed
  this way keep their upstream's order among themselves.
- A copy that is `O` / `X` together with all its originals stays above them but anchors nothing: the older
  secondary-only commits that would follow it are placed by their date instead, up to the next older copy whose
  original is still open. Otherwise a settled group would pull open rows among settled ones (an old Komikku commit
  picked late would drag the secondary commits made just before that pick down among the old rows).

Example: Komikku `K1, Kx, K2` and Animiru `KA1, A2, A3, KA2` (KA1 copies K1, KA2 copies K2, Kx has no copy) produce
`KA2, K2, A3, A2, Kx, KA1, K1`. Once K1 is `O` while KA1 is still empty or `?`, KA1 is placed like an Animiru-only commit: it follows the nearest newer copy, KA2,
below the Animiru-only commits (`KA2, K2, A3, A2, KA1, Kx, K1`). Once K2 is `O` while KA2 isn't, KA2 has no newer copy left to follow, so it and the Animiru-only commits that follow it are
placed by date: with dates K1 < KA1 < Kx < K2 < A2 < A3 < KA2 they all go above K2 (`KA2, A3, A2, K2, Kx, KA1, K1`).
Once K2 and KA2 are both `O`, KA2 stays above K2, and A3 and A2, which followed it, are placed by date: above K2's
group (`A3, A2, KA2, K2, Kx, KA1, K1`).

### Status detection (shown as Details ``master `abc` [method]``)

A Komikku commit and its copies share one status, and evidence for any of them counts for all of them, except that a
copy which differs from its Komikku original, or is a [partial copy](#partial-copies), stays `?` (see
[Copies that differ from the original](#copies-that-differ-from-the-original)).

| Method | Status | Meaning |
|--------|--------|---------|
| `in history as …` | O | The upstream commit is reachable from the target branch |
| `hash of …` | O | A target commit's message has a `cherry picked from commit <hash>` line, and the commits that cite it carry all of its files (see [Partial picks](#partial-picks)). A `github.com/…/commit/<hash>` link doesn't count: a commit can link one it only mentions, or credit upstream for a change it made another way |
| `hash of … (partial: N of M files not picked)` | ? | They cite it, but left out N of the M files that apply here. Title and PR matches on those same commits become `?` too |
| `origin of komikku: <hashes> cited` (or `in history`) | O | Not found by its own hash, but every commit its `cherry picked from commit` lines name (the Mihon commit Komikku picked) is cited by a target commit, or is in the target's history (Komikku picked it from Anikku), those target commits carry its files, and they carry every line the Komikku commit changes (compared like a [copy](#copies-that-differ-from-the-original), but lines only Anikku changes, and the Komikku commit's lines under its `partial_ignore_paths` such as its CHANGELOG entry, don't count; a row already `O` isn't compared again). Anikku picked the same Mihon change itself, or kept Mihon's line when picking Komikku's copy |
| `origin of komikku: … (partial: …)` or `(differs from master …)` | ? | Those target commits left files out, or Komikku adapted the Mihon change in its own way (`N changed lines only in komikku`). Title and PR matches on those target commits become `?` too |
| `hash of animiru (differs from animiru …)` / `in history as animiru (differs …)` | ? | The target has an Animiru copy that doesn't cite the Komikku commit itself (paired by `origin`, PR or title): it carries Mihon's change, but not the `N changed lines only in komikku` Komikku added. Without that difference it is `O`. A row already `O` isn't compared again |
| `origin of animiru: …` / `origin of aniyomi: …` | ? | The same for a secondary-only commit: `master` has the Mihon change it picked, but maybe not what Animiru adapted around it |
| `pr+title owner/repo#N` | O | A target commit line has `owner/repo#N` (or `…/pull/N`) and a similar title, starting with the same `Revert` / `Reapply` words (a revert of the commit doesn't count). Refs right after `Fixes`, `Closes`, `See` and similar words are ignored. A ref to one of an upstream's `github_aliases` (`quickdesh/animiru#N`) counts as its `github` |
| `title+author` | O | A target commit line has the same normalized title and the same author. Not for a dependency commit (see [Dependency commits](#dependency-commits)): every update of a dependency has the same title, by the same bot, so its title match is only `title` (`?`) and its versions decide |
| `pr only owner/repo#N` | ? | The PR is referenced but the title differs |
| `title` | ? | Same title, different author, or a dependency commit with the same title and author |
| `versions: same declaration` | O | A dependency commit that only changes versions, and the target branch's tip declares each of those dependencies the same way, at any version. `, N older here: …` names those the target has at an older version. Shown as ``master [method]``, with no target commit. See [Dependency commits](#dependency-commits) |
| `versions: <reason>` | ? | Any other dependency commit: it changes more than versions, or a dependency is missing here or declared another way. See [Dependency commits](#dependency-commits) |

Title matches only count if the title is unique among the listed upstream commits, has at least 3 words,
and the target commit is at most 180 days older than the upstream commit.
The title is normalized before comparing: lowercased, conventional-commit prefix removed, `(#N)` refs and quotes removed.

### Dependency commits

A dependency commit is one whose author or a co-author matches `exclude_identity_regex` (Renovate). A person's commit that
cites several commits isn't one, even with Renovate as a co-author: an Animiru "Merge from mihon" squash has it as soon
as one of its picks is a Renovate update, and its other files say nothing about the Komikku commits it copies.

The fork's own Renovate updates the same dependencies as upstream's, in its own commits and catalog layout, so no
hash, PR or title links them. A title match doesn't count either: every update of a dependency has the same title
(`Update dependency x to v2`), by the same bot, so a dependency commit's title match is only `title` (`?`), even with
the same author. A `cherry picked from commit` line and a `pr+title` match still give `O`. When nothing else finds a
dependency commit `O`, the script judges it by its versions, and always gives a verdict (Details ``master [versions:
…]``):

- It reads the versions the commit sets, and how each one is declared: libraries (`group:artifact`) and plugins in any
  `gradle/*.toml` version catalog (inline, `version.ref` or a rich version, `strictly`, `require` and `prefer` each
  counting as its own form, and in which catalog file, by its path), the Gradle version in `gradle/wrapper/gradle-wrapper.properties` (with `gradlew`, `gradlew.bat` and the wrapper
  jar alongside), and the `uses: owner/repo@…` pins in `.github/workflows/*.yml` (a tag such as `@v4`, or a pinned hash
  with its version in a `# v4.2.2` comment). A dependency whose version stays but whose declaration changes (inline to
  `version.ref`, a tag to a pinned hash) counts too.
- It reads the same files on the target branch's tip, whatever their names and layout there, plus the versions its
  Gradle build scripts (`*.gradle.kts`) set themselves (`"group:artifact:1.0"`, `id("…") version "1.0"`).
- **`?` for any change beyond versions**, named in Details:
  - `other files changed: …`: code, other build files, Renovate config, or the wrapper scripts and jar without the
    wrapper properties. A file named in the upstream's `partial_ignore_paths` (its changelog, log and issues) doesn't
    count, but one under a folder named there does: a renumbered migration still has to be carried;
  - `aliases, bundles or tables changed in <catalog>`: a library's alias or module, a bundle, a new or removed library,
    a new catalog;
  - `versions removed in <catalog>: …`: a library that keeps its alias but no longer sets its own version, left to a
    BOM, which declares it another way;
  - `versions no library or plugin uses changed in <catalog>: …`: a `[versions]` key that no library or plugin
    references (an NDK, SDK or Java version read by build logic), added, removed or changed;
  - `wrapper settings changed in …` (a checksum added, say) and `workflow steps changed in …`;
  - `no readable version changed`: a workflow pin with no version comment, say.
- **`?` for a dependency missing or declared another way**: Details ``versions: missing here: …`` when the target
  doesn't declare it at all (a BOM counts as missing even when the target pins its libraries directly, which is
  another way of declaring them). Each missing dependency names the upstream commit that first added it (the oldest
  commit on the upstream branch with a changed line naming it in its catalogs, build scripts or workflows, by `git log
  --reverse -G` on the whole name, so `androidx.core:core` doesn't match a line about `androidx.core:core-ktx`) and that
  commit's state here, grouped by commit: ``missing here: dev.zacsweers.metro:runtime, … (added by b2015d1ef3, not
  picked)``. The state is `not picked` (empty row), `?`, `picked` (its row is `O`, or the target has it in its
  history: Anikku had the dependency and removed it), `X`, `new row` (listed for the first time in this run, so it
  has no status yet: read its row after the update), `no row` (added before `since`), or ``added by: not found``. A dependency that comes with a commit still to pick is not done, whatever Anikku uses instead today; one
  whose commit is `X`, or that Anikku removed on purpose, is (SKILL.md step 3). The Details also carry ``declared
  differently here: <dependency> (<form> upstream, <form> here)`` when the target declares it inline where the commit uses `version.ref` (or the other way round), in another catalog file
  (an upstream's `gradle/androidx.versions.toml` against Anikku's `gradle/libs.versions.toml`, or a catalog of the same
  name in another folder), in a build script instead of the
  catalog, or as a tag where the commit pins a hash. Every place the target declares it must match.
- **`O` otherwise**: every dependency is declared the same way here, whatever its version. The fork's Renovate keeps
  those versions current, so an older one here is an update still to come, not a missing pick. Details then count
  them, e.g. ``master [versions: same declaration, 1 older here: io.coil-kt.coil3:coil (3.4.0 here, 3.5.0
  upstream)]``, so `uncertain --details 'older here'` or a search finds them. An AndroidX artifact and its `-ktx` twin
  (`core` / `core-ktx`) count as the same dependency; other groups' `-ktx` artifacts don't. Versions that aren't numbers (git hashes) are older unless equal.

The check needs Python 3.11+ (`tomllib`); with an older Python it finds nothing. It looks at the target's current
declarations, so a row can turn `O` after Anikku moves a dependency into the same catalog form, and stays `O` after that.
A row already `O` runs the check again on every update, so its Details keep the `versions: same declaration` proof; if
the check no longer finds it `O` (Anikku dropped the dependency since), the row stays `O` with no `versions:` reason.
The check doesn't run for a [partial pick](#partial-picks): its citing commits left files out, so it stays `?`. It
reads the target branch at the commit it pointed to when the update started, even if the branch moves meanwhile.

### Copies that differ from the original

A shared `O` only proves that the target branch has the Komikku commit. An Animiru copy of the same Mihon change often
adapts it for anime (Animiru code in `// AM` blocks, `anime` / `episode` classes), or its lines differ because
Animiru's code differed before. So when a copy would be marked `O` only through its Komikku original, the script
first compares the two diffs. If they differ, the row gets `?` instead, with Details
``differs from komikku `abc`: N changed lines only here, M only in komikku``. A [partial copy](#partial-copies) gets
`?` without the comparison. So does a copy of several Komikku commits while any of them is neither `O` nor `X` in
this run (it shares the newest one's status only): Details ``not all picked: komikku `abc` ``. The review (SKILL.md section 2) then decides whether `master` has the difference.

- **No check** when the target branch has the copy itself: it is in the target's history, or the target's
  commits cite its hash and carry all its files (Details `hash of animiru` / `in history as animiru`).
- **Which originals:** the Komikku commits the row's Details name (`pick of komikku …`). That includes the
  secondary-only rows whose original is older than `since` or isn't listed.
- **A merge commit** (a commit in Anikku's history that a Komikku commit cites) is read as the change against its first
  parent.
- **Trivial differences don't count:** line numbers and context (the diffs are read with `-U0`), whitespace, a line
  removed and added back unchanged (a re-indent), imports, fork markers (`// SY -->`, `// KMK <--`, `// ANK -->`,
  `// AY`, `// AM`, the arrow-first `// <-- AM`, inline `/* KMK <-- */`), app names in strings (Mihon, Tachiyomi,
  TachiyomiSY, Komikku, Aniyomi, Animiru, Animetail, Anikku), `versionCode` / `versionName` in a Gradle build file
  (elsewhere they are code, such as an extension's version), an app migration's `override val version`, and the file a
  line is in (a renumbered SQLDelight migration still matches).
- **A squash is compared with the net change** of the Komikku commits it copies: a line one of them adds and a later
  one removes again doesn't count as missing from the copy.
  A Komikku file the copy leaves out only counts when the copy's upstream has that file and it is outside
  `partial_ignore_paths`, so a copy without the `CHANGELOG.md` entry or without `fastlane/` is the same change.
- **Rows already `O` are kept:** the check runs only when a row is about to become `O`. To recheck copies marked `O`
  earlier, run `update --recheck-copies`. It turns the ones that differ to `?`, but leaves rows with Notes alone (a
  decision was written down).
- **`mark --status O` checks too.** On a copy it compares it with the originals in its Details, unless
  `HEAD` or the target branch has the copy itself, or it is being cherry-picked (`CHERRY_PICK_HEAD`). When it
  differs, the row gets `?` and the difference goes in Details. A copy whose Details say `partial copy:` or
  `not all picked:` gets `?` without the comparison, as in `update`. Pass `--no-verify` once you've checked that this
  repo has the change anyway. A `mark` without `--status`, such as a note added to an `O` row with `--force`, doesn't check
  and keeps the status.
- A row left `?` this way turns `O` once the target branch has the copy itself, or once you mark it by hand.

### Partial picks

`git cherry-pick -x` adds `cherry picked from commit <hash>` even when the pick keeps only part of the commit (a
conflict resolved by dropping a file). So the script compares files: the files of the upstream commit against
the files changed by every target commit that cites it.

- Only files outside the upstream's `exclude_only_paths` and `partial_ignore_paths`, and inside its
  `partial_check_paths` (when set), count. Anikku sets `partial_ignore_paths` to:
  - on komikku, `CHANGELOG.md` (Komikku's release notes, not Anikku's), `cherrypick_log.md` and `ISSUES.md` (Komikku's own log
    and known issues, which many of its commits edit along with code), and
    `data/src/main/sqldelight/tachiyomi/migrations/` (Komikku numbers its migrations differently, so its `46.sqm` is
    another file here and the pick adds a new migration instead);
  - on animiru, the same migrations folder only: Anikku's `CHANGELOG.md` carries Animiru's entries, so a pick keeps them.
- A file the target branch had at the same path before the first citing commit counts as picked only when the citing
  commits changed that path.
- A file it had only in another package (a file of the same name in the same module) counts as picked when they
  changed a file of that name in that module.
- A new file applies when its module was there, or when the citing commits change files in it.
- Anything else doesn't apply here, and doesn't count: a changed or deleted file the target branch didn't have in any
  package (code Anikku dropped or never had, such as Aniyomi's `anime` / `episode` classes after Anikku moved to
  Manga / Chapter), or a new file in a module that neither the target branch nor the citing commits have.

When files that apply are left out, the row gets `?` instead of `O`. It turns `O` by itself once later picks that cite
the same hash carry the rest. If the rest will never be picked, mark the row `O` (or `X`) by hand.
Rows already marked `O`, by the script or by hand, skip this check: they stay `O`, and their Details never show
`partial: …`. So the check only affects rows the script hasn't marked `O` yet.

### Revert chains (flagged `?`)

On every `update`, the script flags commits that cancel each other out as `?`, with a
`Cancels out (script): reverts / reverted by <hash> [was: …]` note. You (or the AI review) decide what to do with them,
e.g. mark both `X`.

- They are found by following `This reverts commit <hash>` links between listed commits. A Komikku commit and its
  copies count as one.
- A chain is only flagged when it is linear, every row in it is still empty or `?` (the fork has none of them), and no
  row has an AI verdict or is a `?` with a `Partial <date>:` / `Folded <date>:` note (part of it is here).
- An even-length chain cancels out completely, so every commit in it is flagged. In an odd-length chain (`C`,
  `Revert C`, `Revert "Revert C"`) the oldest commit carries the net change and is not flagged.
- If the fork already has one side of a revert pair, the pair is not flagged, because the other side may still matter.

Older versions marked these rows `X` with an `Omitted (script):` note. Those rows are turned into `?` flags on the next run.

### Omitted commits (X)

`X` means "won't pick". Apart from your own marks, the AI skill marks one kind of commit `X` when asked to clean the log:
commits whose whole diff is release bookkeeping for that fork (version code/name, release notes, version numbers in issue
templates). Their note is `AI checked <date>: omitted - version bump only (<files>)`. See SKILL.md section 5. With
[path filters](#path-filters-optional), it also marks `X` the `repo-wide:` rows that turn out not to apply
(`AI checked <date>: omitted - not repo-wide (<what it changes>)`).

A commit that doesn't apply here but changes strings isn't one for `X`: it stays `?`, with a note naming the strings, so
that they can still be picked on their own (SKILL.md section 3).

### Rerunning

- Rows with a status other than empty or `?` (e.g. `O`, a manual `X`) are **never changed**.
- A revert-chain flag (a `?` with a `Cancels out (script):` note, or an older `X` with `Omitted (script):`) is released on
  every run, back to the status recorded in its `[was: …]` part, and the chains are recomputed. So when a later revert
  extends a chain, the odd/even rule applies to the whole chain again. A flagged row is left alone once it has an
  `AI checked` note, or once you change its status (e.g. to `X`). Only the stale script note is removed then.
- Empty and `?` rows are checked again. An empty or `?` row whose Notes contain `AI checked` keeps that AI verdict
  unless new `O` evidence appears.
- A `?` set by hand (or by the `cherry-pick` skill) for a partial pick, with a `Partial <YYYY-MM-DD>:` or
  `Folded <YYYY-MM-DD>:` note, is always kept, even when `O` evidence appears. Use `Partial` when you picked only part
  of a commit, and `Folded` when you folded a part of it into the pick of another commit. Detection only sees whole
  files and the commits citing a hash, so it would reset such a row to empty, e.g. while the pick is still on a branch,
  or when nothing cites the commit. It can't see a left-out part under `partial_ignore_paths` either (a SQLDelight
  migration), so the pick's own citation would look like `O` evidence. Once the rest is picked, mark the row `O` by
  hand (`mark <hash> --status O`; the `cherry-pick` skill does this). The date is required; other notes don't count.
- Notes are always kept, and new upstream commits are added in their place in the order.
- If a commit is no longer reachable from its upstream branch (force-push), it moves to a **Gone from upstream** section
  and keeps its status and notes. Delete it by hand once you no longer need it.
- Rows dated **before `since`** that are already in the file stay at the end of the list, unchanged, in their current
  order. Such rows come from a one-off pass over older history (Details starting with `pre-<since>`), or from moving
  `since` later. An empty or `?` row there only changes to `O`, when new `O` evidence appears, and an empty row
  changes to `?` when it turns out to be a [partial pick](#partial-picks) (commits here cite it but leave out some of
  its files), with the `partial: …` evidence added to its Details. You may delete such rows by hand; they are not re-added, and the summary simply counts the rows
  that are in the file.
- If a commit is still upstream and dated on or after `since`, but no longer matches the filters (e.g. you changed
  `exclude_identity_regex`, `exclude_only_paths` or `repo_wide_min_modules`), it is dropped. That run checks each
  dropped row with one `git` call, so it can take a minute when thousands of rows go.

## Config (`config.json`)

| Key | Meaning |
|-----|---------|
| `target_branch` | Branch to check for already-picked commits (`master`). The local branch is read, so keep it up to date; `--target` overrides it |
| `since` | First commit date to include, `YYYY-MM-DD` (committer date). Required, and specific to each repo (Anikku: `2025-01-01`); `--since` overrides it |
| `output` | Output Markdown path, relative to the repo root (or absolute) |
| `exclude_identity_regex` | Case-insensitive regex for bot identities (Anikku: `renovate`). A commit is excluded when its author (name or email) matches and every `Co-authored-by` matches too. Empty = exclude nothing |
| `main_upstream` | `{name, remote, branch, github}` of the main upstream, plus the optional keys below. Its commits set the order of the list. Required. Anikku: komikku |
| `additional_upstreams` | List of one or more `{name, remote, branch, github}`, each with the optional keys below. Their commits are paired with, and interleaved into, the main upstream's. Names must be unique. Anikku: animiru, aniyomi |
| `github_aliases` | Per upstream, optional. List of older `owner/repo` names of that upstream: a PR ref to one of them counts as a ref to `github`. Anikku: `quickdesh/animiru` on animiru (21 Anikku commits cite it) |
| `exclude_only_paths` | Per upstream, optional. List of repo-relative directories or files (leading / trailing `/` ignored). That upstream's commits that only change files under them are not listed ([Path filters](#path-filters-optional)). Anikku: not set |
| `repo_wide_min_modules` | Per upstream, optional, whole number. A commit dropped by `exclude_only_paths` is kept as repo-wide when it touches at least this many modules. `0` or absent = off. Anikku: not set |
| `partial_check_paths` | Per upstream, optional. List of repo-relative directories or files. A pick of that upstream's commits must carry its files under them to count as `O` ([Partial picks](#partial-picks)). Absent = all files. Anikku: not set |
| `partial_ignore_paths` | Per upstream, optional. List of repo-relative directories or files that a pick needn't carry. Anikku: `CHANGELOG.md`, `cherrypick_log.md`, `ISSUES.md` and the SQLDelight `migrations/` folder on komikku, the `migrations/` folder on animiru |

Tuning constants (similarity threshold, date limits, minimum title words, module folders, fork markers) are at the top of the script.

## Using this in another project

1. Copy the whole `.claude/skills/cherrypick-log/` folder.
2. Edit `config.json`: the `main_upstream`, one or more `additional_upstreams` (remote, branch, GitHub `owner/repo`,
   older names in `github_aliases`), target branch, start date (`since`, specific to that repo), excluded identities,
   output, and the optional path keys (excluded paths, repo-wide threshold, partial-pick paths).
3. Add the remotes (`git remote add <name> <url>`) and run the script.
4. Search `README.md`, `SKILL.md` and the script's `FORK_MARKERS` / `APP_NAME_RE` for project-specific wording (Komikku,
   Animiru, `// ANK` markers, `AGENTS.md`) and adjust it.
5. `SKILL.md` sends the review to `../cherry-pick/NAMING.md`, which isn't in this folder and describes Anikku. Write a
   map for that repo, or remove those mentions if its names are the same as upstream's.

The only hard requirement is that the fork records upstream picks with `git cherry-pick -x` (`cherry picked from commit
…`) or `owner/repo#N` references in commit titles.

## Tests

```bash
python3 -m unittest discover -s .claude/skills/cherrypick-log -p 'test_*.py'
```

The tests in `test_update_cherrypick_log.py` cover revert-chain flags (including when a chain gets longer and the older `X` omissions), releasing
the script's own flags (including notes with escaped characters and user text), manual `X` pins, the rerun status rules
(`carry_over`: manual status kept, AI verdict kept unless `O` evidence appears, a `Partial`/`Folded` `?` always kept; rows dated before `since` changing only to `O`, or from empty to `?` for a partial pick), the path
filters (path matching, modules, config checks, and `Builder.build` dropping path-only commits, keeping repo-wide ones
and keeping a copy of a dropped one), the order (copies above their originals, secondary-only commits below newer
copies' originals or else by date among the primary commits), and partial picks (which files count, ignored paths, a package moved for this repo, a file
kept at the same path, a module the picks add, reading the files a root commit's parent doesn't have, a partial pick
staying `?` even with a matching title until a later pick carries the rest, and rows already `O` skipping the check), dependency commits (version order, catalog forms, BOMs, older and newer versions on the
target, versions missing (with the commit that added them, picked or X) or declared differently there, another catalog file, `[versions]` keys no library uses, the wrapper and workflow pins, and the reason given for code or catalog changes),
and detection (a dependency commit's title match is only `?` while a citation or PR match is `O`, a commit link isn't a citation, a partial pick isn't made `O` by its versions, a row already `O` keeps its `versions:` proof, rich-version fields, `-ktx` twins only for AndroidX, catalogs told apart by their path, versions left to a BOM, an adding commit listed in the same run, and the target read at one commit).
Anikku's `AnikkuTest` covers its own additions: its fork markers (including the arrow-first `// <-- AM`) and app
names, `github_aliases`, `origin` pairing and partial copies (a short citation starting two commits, a squash with a
Renovate-only original, or with nothing else paired, a squash with a Renovate co-author not being a dependency commit, an
origin-only pre-`since` pick keeping its own `#N`, a marker copy with extra citations having
a gap, a partial copy staying `?` in `update`), a copy of several Komikku commits staying `?` until they are all `O` /
`X`, `mark` refusing `O` for a partial copy or one whose originals are still open (read from the log's current
statuses), the `before <since>` reason naming only the older commits, `copy_check` counting only the Komikku commit's
lines (without its CHANGELOG entry) and reading a merge against its first parent, a picked Animiru copy that lacks
Komikku's lines leaving the Komikku row `?`, and `origin` evidence (`O` for a Komikku row only when Anikku carries all
its lines, `?` for an Animiru-only one, every partial pick's title match made `?`, rows already `O` not checked again).
`SharedCommitTest` covers a commit listed under both Animiru and Aniyomi: `mark` marks both rows or the one under
`--upstream`, and `update` keeps each row's own status and notes.
Most example names in the older tests (`mihon`, `tachiyomiSY`, `prim`, `sec`) come from Komikku and only stand for a
primary and a secondary upstream.
Only one of them needs `git` installed: it builds a throwaway repository to check that the commit that added a
dependency is found by its whole name. The others need no git repository.

## Limitations

- These are heuristics. A reworded, split or hand-ported change can show as empty or `?`. That's what the AI review is for.
- `origin` pairing only works through `cherry picked from commit` lines. A Komikku copy of a Mihon commit that only
  names its PR (`(mihonapp/mihon#N)`) is not linked to Animiru's copy of the same commit, so both rows show up on
  their own. There is no `mihon` remote to look PR numbers up in.
- A secondary is only paired with Komikku, never with another secondary: an Animiru pick of an Aniyomi commit is listed
  next to the Aniyomi row's date, not paired with it.
- The [partial-pick](#partial-picks) check compares file names, not contents. A citing commit that changes a file
  counts as carrying all of that file's change. A file left out on purpose (a change Anikku reworked in another file)
  still makes the row `?`, and the rest of a pick made by a commit that doesn't cite the hash isn't seen.
- Reverts are only linked through git's default `This reverts commit <hash>` message, and only to commits that are in
  the list. A reworded revert, or a revert of a commit outside the list (before `since`, excluded, or deleted by hand),
  stays an ordinary row.
- Revert chains are only flagged when they are linear, the fork has none of their commits and no row in them has an AI
  verdict (`AI checked`). Branching chains (two reverts of one commit) and pairs where the fork already has one side are
  not flagged.
- One copy that squashes several Komikku commits is shown only once, above the newest of them.
