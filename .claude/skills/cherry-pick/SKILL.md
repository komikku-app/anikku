---
name: cherry-pick
description: Cherry-pick one or more upstream commits (komikku/master for general app changes, animiru/animiru-new-main for anime and player changes, or the archived aniyomi/main) into the current branch, adapt them for Anikku following AGENTS.md "Mandatory rules for AI agents" (fork markers, i18n, build verification), refuse (and argue strongly against) any pick that would break Anikku (extension loading, database migrations, backups, preferences, source IDs, Anikku features) unless the user explicitly confirms, mark them O in cherrypick_log.md in the same commit, verify the result, review each pick with the built-in code-review skill and fix what is worth fixing as uncommitted changes until nothing is left, report later upstream commits that fix bugs in the picked commit and whether the pick belongs in the current PR, a separate PR, or a PR that must wait for earlier picks, then ask whether to fold the fixes into the pick, commit them separately, both, or neither. Use when asked to cherry-pick, pick, port or bring over an upstream commit by hash.
argument-hint: "<upstream commit hash> [<more hashes>...] [quick] [on device] [fixes: as suggested|fold|separate|uncommitted]"
---

# Cherry-pick an upstream commit

Input: one or more upstream commit hashes (`$ARGUMENTS`). Pick several in the order given, taking each through every
step below before starting the next, and give one combined report at the end.

Words after the hashes answer, ahead of time, choices this procedure otherwise leaves to the user, e.g.
`/cherry-pick 70987d3cb7 a7b09ce838 quick fixes: separate`. They apply to every hash given:

| Word | What it does | Without it | When to use it |
|------|--------------|------------|----------------|
| `quick` | Steps 5 and 7 check the build with `./gradlew :app:compileDebugKotlin` instead of `assembleDebug`. `spotlessCheck` and the tests of step 5.3 still run | A full `assembleDebug` | Small picks, or when you'll build the branch yourself later. It misses resource, manifest and R8 errors that only packaging finds |
| `on device` | Step 5 installs the debug build (`./gradlew installDebug`) on the running emulator or connected device and checks the pick's runtime behavior or UI there | Step 5 only says what needs a manual check | Picks that change screens, the player, downloads or other runtime behavior |
| `fixes: as suggested` | Folds the review fixes that correct the pick into it, and commits the rest separately | The Report asks | When you'll take the review's recommendation anyway |
| `fixes: fold` | Folds the fixes that correct the pick, and leaves the rest uncommitted for you | The Report asks | To keep the branch to pick commits only and look at the rest yourself |
| `fixes: separate` | Puts all the fixes in one commit of their own after the pick, so the pick stays upstream's change | The Report asks | To keep each pick exactly as upstream wrote it |
| `fixes: uncommitted` | Leaves all the fixes uncommitted | The Report asks | To review every fix yourself before anything is committed |

Whatever the `fixes:` word, a fix outside the pick's lines is never folded into it, and a corrected commit message
goes into the pick only with `as suggested` or `fold` (otherwise it is only reported, step 7). The words never skip the
questions about a pick that is missing prerequisites, would break Anikku, or is an Animiru commit outside anime and
player code (steps 1 and 2): those need the user's answer once the commit has been read.

The fork rules live in AGENTS.md, section **Mandatory rules for AI agents** (git, fork markers, strings, formatting &
build verification), and where to pick a change from in its **Upstreams** section. They win over anything here; this
file is the procedure. The upstreams and their remotes are in `.claude/skills/cherrypick-log/config.json`:
- `komikku` (`komikku/master`, GitHub `komikku-app/komikku`), the main upstream, for general app changes. Komikku is
  based on Mihon and TachiyomiSY: it picks mihon commits (no fork markers) and SY commits (`// SY` markers), and marks
  its own code `// KMK`.
- `animiru` (`animiru/animiru-new-main`, GitHub `animiruorg/animiru`, formerly `quickdesh/animiru`), for anime and
  player changes. Its code marks Aniyomi's lines `// AY` and its own `// AM (<TAG>) -->` … `// <-- AM (<TAG>)`.
- `aniyomi` (`aniyomi/main`, GitHub `aniyomiorg/aniyomi`), archived: Animiru took over as the upstream for anime and
  player changes, but older Aniyomi commits can still be picked.

Anikku never picks from mihon or TachiyomiSY directly, and has no remote for either: their changes come through
Komikku. When Komikku and Animiru both carry the same mihon change, Anikku picks Komikku's copy (step 1, Which copy to
pick).

Never pick onto `master` or `main`, never push, and never put a bug fix in the pick commit on your own: bugs found
while picking are fixed only by step 7's review, as uncommitted changes, and the user decides whether they go in the
pick or a commit of their own. Write temporary files (messages, test data, worktrees) to the scratchpad directory, not
the repo.

**Referring to commits.** When you name a commit to the user, give its short hash and then its subject in parentheses,
with no quotes, like `git log --format=reference`. Shorten long subjects with `…` and drop a trailing PR reference such
as `(#239)` or `(mihonapp/mihon#3082)` so the parentheses don't nest: `70987d3cb7` (Switch to AndroidX bundled sqlite
driver). This is for conversation only, not for commit messages or PR descriptions.

**A pick commit holds only that upstream change**, plus its row(s) in `cherrypick_log.md` (with their new positions
and the recounted summary) and the removal of any `ISSUES.md` entry it fixes (step 4). Uncommitted changes that are
already in the tree stay out of it (step 0).

**Two rules for every commit**, picked or not:
- **A commit that changes strings is never marked `X` only because it doesn't apply to Anikku.** When you would mark a
  commit `X` for that reason (a manga reader change, a source Anikku doesn't have) but it changes strings in any
  `i18n*/` module, base or translations, mark it `?` instead, with a note naming them:
  `mark <hash> --status '?' --note "AI checked <YYYY-MM-DD>: strings only - <keys> in <module>; the rest is <what>,
  not in Anikku"` (`update` keeps a `?` with an `AI checked` note and could reset one with another). Its strings may
  still be worth picking on their own, so that Anikku's text files follow upstream's and later picks and translation
  updates don't conflict. The user decides that.
- **Every pick takes Anikku's name.** Wherever the pick brings an upstream's name for the app that users can see, it
  becomes Anikku (step 3, Strings, and Branding and URLs).

## 0. Preflight

1. The current branch is a named feature branch: `git branch --show-current` prints its name (nothing means a
   detached `HEAD`), and it is not `master` or `main`. Otherwise stop and ask.
2. Check that each argument other than the words above is a commit hash, 7 to 40 hexadecimal characters
   (`^[0-9a-f]{7,40}$`), before putting it in any command. Otherwise stop and ask. Then resolve it:
   `git rev-parse --verify '<hash>^{commit}'`, and `git branch -r --contains <hash>` must list `komikku/master`,
   `animiru/animiru-new-main` or `aniyomi/main`. If either fails (a commit that isn't fetched yet fails `rev-parse`),
   `git fetch komikku` / `git fetch animiru` / `git fetch aniyomi` and retry both.
   - **A mihon or TachiyomiSY commit** (it still doesn't resolve, or a remote of a fork that isn't an upstream
     contains it): don't pick it. Say that Anikku takes those changes through Komikku, and look for Komikku's copy,
     which cites it in a `cherry picked from commit` line: `git log komikku/master --format='%h %s' -i --grep=<hash>`.
     Offer to pick that copy instead. If Komikku has none, say so and stop.
3. Look up its row in the working tree's `cherrypick_log.md` (`grep "commit/<full-hash>" cherrypick_log.md`), so
   notes that aren't committed yet count too. A komikku row can have a `↳ animiru` (or `↳ aniyomi`) row right above
   it: Animiru's copy of the same change (its Details say `pick of komikku …`, usually because both picked the same
   mihon commit). A copy of one Komikku commit shares its status. When the komikku row is `O` or `X` and the copy
   isn't, the copy row is elsewhere in the list: find it with `grep "pick of komikku.*<short-hash>"`. An Animiru
   "Merge from mihon" squash names several Komikku commits and keeps a status of its own (cherrypick-log SKILL.md,
   section 2).
   - `O`: already picked. Stop and say where (`git log --oneline -i --grep=<first 7 characters of the hash>`; a
     citation can use a short hash, and a 7-character prefix can also match another commit, so check each hit).
   - `?` with `partial:` in its Details: part of it is already here (same `git log`). Say which part, and pick only
     the rest.
   - Any other `?`: the script matched only the title or PR number of the commit its Details names, a dependency
     commit's versions aren't all here the same way (`versions: …`), the row is part of a revert chain
     (`Cancels out (script):`), a copy differs from its original or carries more than it, or a partial pick was
     marked by hand (a `Partial …` note). Compare this commit's files with ours (`git diff <hash> HEAD -- <files>`;
     lines it adds that show as removed aren't here yet), say what is already here, and ask before picking. For a
     `strings only` note, offer to pick just its strings. When the commit also changes translations, ask whether to
     bring them or only the base text: AGENTS.md keeps non-base locales for Weblate, so they need the user's OK each
     time, and a later translation update can conflict without them. That pick's message says which part applies to
     Anikku and why the rest doesn't, and its row becomes `O`.
   - `X`: show the note and ask before picking. If the user says to pick it anyway, step 4's `mark` needs `--force`
     (it refuses to change an `O` or `X` row otherwise).
   - No row: say so (the log starts at `since` in `config.json` and leaves out commits authored only by Renovate) and
     go on. A decision about such a commit can't go in the log (`mark` finds no row), so give it in the report.
4. Read the row's **Notes** whatever its status. They can hold a decision made earlier for this commit, such as
   "fold in … from …" or "don't pick just for …". Follow it as part of this pick and say that you did. If a note
   contradicts the request, ask. Read the other copy's row too (a `↳ animiru` row's komikku row, and the reverse),
   since notes usually sit on the komikku row. An `Early pick <date>:` note names a later upstream commit already
   picked here whose lines this commit rewrites: step 3 carries its change over.
5. Not already on this branch: `git log --oneline --grep=<full-hash> master..HEAD` is empty.
6. If tracked files already have uncommitted changes, staged or not, list them, stash them with
   `git stash push -m "unrelated to <short-hash>"` and note the stash's commit (`git rev-parse refs/stash`).
   `git cherry-pick` refuses to start with staged changes, and a dirty `cherrypick_log.md` would otherwise be committed
   along with the row. Keep them stashed until the end, so that verification, review and the fixes see only the pick:
   pop the stash once step 7 has carried out the user's answer, or as soon as you stop without committing (a "don't
   pick" decision, or after `git cherry-pick --abort` if the pick is in progress, since `git stash pop` fails while it
   has unresolved conflicts). Pop it by that commit, not by position, since another session may push or drop stashes
   meanwhile: find its entry with `git stash list --format='%gd %H' | grep <commit>`, then
   `git stash pop 'stash@{N}'`. Untracked files can stay, unless the pick adds a file at the same path; then ask.

When the user decides something about a commit that isn't being picked now (pick it later with a change, skip it,
fold part of it into another pick), record it in that commit's row, not only in chat or private memory:
`python3 .claude/skills/cherrypick-log/update_cherrypick_log.py mark <hash> --note 'Plan <YYYY-MM-DD>: …'`. On an `O`
or `X` row `mark` refuses even a note: add `--force` and leave out `--status`, so the status stays. Don't start the note
with `AI checked`, which is reserved for review verdicts. A commit with no row gets its decision in the report instead.

## 1. Read it before picking

- `git show --stat <hash>`, then the whole `git show <hash>`. Note the subject's `(#N)` or `(<owner>/<repo>#N)`, and
  the message's `(cherry picked from commit …)` lines (a Komikku copy of a mihon or SY commit).
- **Which copy to pick.**
  - **A Komikku commit** (its own, or its copy of a mihon or SY commit): pick it.
  - **The same mihon change in Komikku and Animiru** (a `↳ animiru` row naming the Komikku commit, or
    `git log komikku/master --format='%h %s' -i --grep=<mihon-hash>` for a mihon hash Animiru's message cites): pick
    Komikku's copy. Animiru brings mihon changes in squashed "Merge from mihon" commits: `3ac7eac0fb` (Merge from mihon)
    carries 41 mihon commits in 643 files, among them mihon's compileSdk 37.1 bump, which Anikku takes as Komikku's
    `8655a5a6e9` (Bump compileSdk to 37.1). Never pick such a squash, even when asked for one of the changes in it:
    name the Komikku copy instead, or say Komikku hasn't picked that change yet.
    - When Animiru's copy also adapts the change to anime code that Komikku's copy doesn't touch (lines in `// AY` or
      `// AM` blocks, the player, episodes, seasons), say what that part does and ask whether to bring it in from
      Animiru's commit, limited to those files:
      `git diff --no-color --no-ext-diff <animiru-hash>~1 <animiru-hash> -- <file> | git apply -3`. Step 4 has the
      message line for it.
  - **An Animiru commit that is not a copy:**
    - Anime and player changes (the player and mpv, episodes, seasons, hosters and videos, subtitles and tracks, anime
      trackers, anime downloads, the `animesource` extension API and loader): pick it.
    - Anything else (general app code: library, browse, settings, backups, sync, build files, dependencies): **ask
      each time**, before picking. Say whether Komikku has a commit for the same thing
      (`git log komikku/master --oneline -i --grep='<keywords>'`, or `-S'<distinctive line>'`), since that one is
      preferred.
  - **An Aniyomi commit** (archived): Animiru merged Aniyomi, so an older Aniyomi commit is often in
    `animiru/animiru-new-main` with the same hash (`git branch -r --contains <hash>`). Treat it like an Animiru commit.
    Aniyomi's code keeps `domain/entries/anime` and `domain/entries/manga` apart, so its paths rarely match Anikku's
    (Naming, below) and most Aniyomi picks are ported by hand.
- **Naming.** The same code often has another name here. [`NAMING.md`](NAMING.md) maps upstream files, classes, methods,
  fields, columns, preference keys and strings to Anikku's. Read its sections 1 and 2 before the first pick, then
  `grep -n` it for each file and name the commit touches. In short:
  - App and domain code uses Manga/Chapter, as Mihon and Komikku do, since `78bd0fe6d3` (Refactor back to
    Manga/Chapter): `Anime` and `Episode` are only typealiases there. Komikku's paths and names apply as they are, and
    an Animiru change to an `anime` file goes into Anikku's `manga` one, keeping Anikku's names: `1f7fcd1a4b` (Add
    season support for (enhanced) trackers) took Animiru's changes to `ui/anime/AnimeScreen.kt` and
    `ui/anime/AnimeScreenModel.kt` into `ui/manga/MangaScreen.kt` and `ui/manga/MangaScreenModel.kt`.
  - The source API, SQLDelight, the tracker DTOs and statuses, the player, the downloader, the backup fields and many
    constants use anime names, so there it is **Komikku's** names that change.
  - A path that exists here can be a file with only a typealias, such as `source/Source.kt` or
    `domain/anime/model/Anime.kt`. The change goes into the real file (`NAMING.md` section 1).
  - Preference keys, strings and some constants (status numbers, the extension metadata keys, the database file name)
    compile with upstream's value and then reset a setting, show manga wording, store a wrong status or load no
    extension (`NAMING.md` sections 7 to 9).
  - Check each path with `git ls-tree HEAD -- <path>` and each name with `git grep -n '<name>' HEAD`: the map is an
    index, not proof.
  - Never rename Anikku's own code to match upstream. Leave upstream's names in lines that compile as they are, except
    for the preference keys, strings and values above.
- Sort the touched files:
  - **Present here:** adapt them (step 3).
  - **Present here under another name** (Naming, above): port the change into Anikku's file (step 3).
  - **Gone here** (Anikku removed it, or never had it, such as Komikku's manga-only sources): drop it.
  - **`CHANGELOG.md`:** Anikku's changelog carries Animiru's entries. Keep the entry of an Animiru (or Aniyomi)
    commit; if it conflicts only because of entries Anikku lacks, keep Anikku's side plus the new entry. Drop a
    Komikku commit's change to `CHANGELOG.md` (Komikku's changelog follows mihon's) like a gone file.
  - **Komikku's `cherrypick_log.md` and `ISSUES.md`:** Komikku's own log of mihon and SY commits and its own known
    issues, which many of its commits edit along with code. Anikku's files of the same names are separate: keep
    Anikku's side of both (step 3), and change them only as step 4 says. When the commit adds an `ISSUES.md` entry for
    a problem the picked code has here too, write that entry for Anikku's code in step 4.
  - **SQLDelight migrations** (`data/src/main/sqldelight/tachiyomi/migrations/N.sqm`): Anikku numbers its own
    migrations, unrelated to Komikku's and Animiru's numbers. Never apply an upstream migration to the file of the
    same number here; it becomes the next Anikku migration (step 3). Aniyomi's migrations live elsewhere
    (`data/src/main/sqldelight/migrations/` for manga, `data/src/main/sqldelightanime/migrations/` for anime) and
    describe its own split schema: port them by hand.
  - **App migrations** (`app/src/main/java/mihon/core/migration/migrations/`): their `version` is an app
    `versionCode`, and Anikku's codes differ from every upstream's (step 3).
  - **`versionCode` / `versionName` in `app/build.gradle.kts`:** upstream's own release numbers, often raised along
    with a new app migration (Komikku's `2394ec3594` (Add installation id for feature flags) raises its `versionCode`
    from 81 to 82). Never apply them (step 3).
  - **Strings:** each upstream's strings stay in the module they come in: `i18n/` (`MR`), `i18n-sy/` (`SYMR`) and
    `i18n-kmk/` (`KMR`) from Komikku, `i18n-aniyomi/` (`AYMR`) and `i18n-animiru/` (`AMMR`) from Animiru and Aniyomi.
    Translation commits from Weblate also change non-base locales; that is the only kind of pick that may (AGENTS.md
    "Internationalization"), apart from a strings-only pick whose translations the user said to bring (step 0).
- For each file present here, see how ours already differs from upstream's parent: `git diff <hash>~1 HEAD -- <file>`.
  Every difference is code from another upstream (an Animiru or Aniyomi file has Komikku's `// KMK` and `// SY` code
  here, and the reverse: `// AY`, `// AM` blocks, or unmarked lines a pick from there brought), Anikku code
  (`// ANK`), something upstream has and Anikku dropped or reworked on purpose, or a later upstream commit picked early
  (below). Keep all of them, except Anikku code that step 3 finds upstream now covers.
  `git log --oneline -5 -- <file>` shows why a line is ours.
- **Later upstream commits picked early.** Anikku can already have an upstream commit that comes after this one
  upstream, such as a fix picked before the refactor it follows. List the later upstream commits that touch this
  commit's files, new ones included, on every upstream (step 6's `<range>`), and keep the ones picked here:

  ```bash
  git log --reverse --format=%H <range> -- <files it touched, including new ones> | while read -r c; do
    git log --format="%h (%s) carries ${c:0:10}" --grep="$c" HEAD
  done
  ```

  Git keeps such a pick's change only where this commit leaves its lines alone. Where this commit moves, deletes or
  rewrites them, the early pick's lines conflict and taking upstream's side drops them, and code moved into a new file
  arrives in its older form, with no conflict at all: a fix picked early into a function that this commit moves into
  a new repository class is lost there, silently. Step 3 carries such a change over.
- **Earlier upstream commits it jumps ahead of.** The other side of the same problem: this pick can change lines that
  earlier upstream commits, not picked here yet, wrote or rewrote upstream. Each of them rewrites those lines when it
  is picked later, and loses this pick's change there. List them. When the commit has a copy on another upstream (a
  komikku row with a `↳ animiru` row naming only it), give both hashes, whichever copy you pick, since each history
  finds commits the other misses. A commit with no copy takes just its own hash:

  ```bash
  python3 .claude/skills/cherry-pick/find_rewriters.py <hash> [<other-copy-hash>]
  ```

  It traces the lines the commit changes back with `git log -L`, and also lists the commit that created a file it
  changes when that file doesn't exist here (not a rename, which git follows). It leaves out commits without a row and
  commits Anikku has: an `O` / `X` row, or a `cherry picked from` line on `HEAD` unless the row has a `Partial` or
  `Folded` note (the part left out can still rewrite those lines). It prints the row to note: the komikku row for
  Animiru's copy of a single Komikku commit, and the copy's own row for a squash of several. They are no prerequisites
  as long as the lines they rewrite exist here (Prerequisites, below, covers code that doesn't), so they don't stop
  the pick; step 4 notes their rows so whoever picks them later keeps this change.
- **Prerequisites.** Do this before picking, for every part you would keep:
  - **Context:** if the diff's context refers to code that doesn't exist here, find the earlier upstream commits that
    added it: `git log --oneline -10 <hash>~ -- <file>` lists the last commits that touched the file upstream before
    this one; check which of them Anikku has.
  - **What it uses or adds:** for every class, function, key, preference, string, resource or dependency the commit
    uses but doesn't define itself, find what defines it upstream at that commit (`git grep -n '<name>' <hash>`). Then
    check that the same thing exists here (`git grep -n '<name>' HEAD`), under its Anikku name where Naming applies
    (`NAMING.md`). Don't call it missing before you have looked for that name.
    What the commit adds itself is no prerequisite; only check that Anikku doesn't already have something different
    by that name.
  - **Don't rely on a prerequisite's status.** The log's partial-pick check compares file names, not contents, and
    skips rows already marked `O`. And a Komikku copy can itself leave part of the mihon commit it cites out: Komikku's
    `34102027d1` (Clean up some build warnings) cites mihon's `b543bc089a` but carries 14 of its 21 files, and Anikku
    picked it as `ebd9d1be96`, so its row is `O` without the other 7. For each prerequisite, compare its files with
    ours (`git diff <prerequisite> HEAD -- <those files>`).
  - **If anything is missing, stop before picking.** Tell the user which part needs which commit and what happens
    without it, testing that where you can. Then ask: pick the prerequisite first, pick this commit without that part,
    or wait, recording the plan in the Notes (step 0). Never drop, rewrite or stub out a part on your own to make the
    pick fit, and don't pull in extra commits without asking.
- Check whether Anikku already has its net effect, from another pick (Animiru's copy of the same change, picked
  earlier) or its own work. If, after the step 3 adaptation, nothing would change, don't make an empty commit. Abort
  the pick (`git cherry-pick --abort`; once git has committed a clean pick, `git reset --hard HEAD~1`, which loses
  nothing when `git diff --quiet HEAD~1` is clean) and propose marking the row `O` with the covering commit, or `X` if
  it doesn't apply (`?` if it changes strings, see the two rules at the top):
  `mark <hash> --status O --note 'covered by <hash> (<subject>)'`. Ask first.
- **Known issues.** `ISSUES.md` (repo root) lists problems Anikku knows of and hasn't fixed, each with its file,
  function and, under **Upstream**, the upstream commit that fixes it, if any. Find the entries this pick solves: those
  whose **Upstream** names this commit or its other copy (`grep -n -e '<short-hash>' -e '<other-copy-short-hash>'
  ISSUES.md`), and those about code the commit changes (`grep -n` the files and functions it touches) whose problem
  its change removes. Read the entry's **What happens** and **Fix** against the diff to decide; naming the commit isn't
  enough when the pick leaves out the part that fixes it. Step 4 clears them.

## 2. Will it break Anikku?

Upstream targets Komikku, a manga app, or Animiru, a different anime app, so a change that is right for them can break
Anikku, its users' data or its extensions. Check the commit against these, reading the current code rather than
trusting this list:

- **Extensions.** Installed anime extensions run against Anikku's `source-api` and app classes.
  - `ExtensionLoader.kt` accepts the extensions-lib versions from `LIB_VERSION_MIN` to `LIB_VERSION_MAX` (12 to 16
    today). A pick that changes them changes which installed extensions load, such as Aniyomi's `97414446b8` (feat:
    Add support for extensions-lib v17).
  - Removing or changing public API in `source-api` breaks extensions built against it: the
    `eu.kanade.tachiyomi.animesource` package (`AnimeSource`, `AnimeCatalogueSource`,
    `ConfigurableAnimeSource`, `ResolvableAnimeSource`, the `model` classes such as `SAnime`, `SEpisode`, `Video`,
    `Hoster`), and `eu.kanade.tachiyomi.network`. A Komikku pick changes the manga `eu.kanade.tachiyomi.source` API;
    check what in Anikku uses that code before taking it as it is.
  - R8 keep rules (`source-api/consumer-proguard.pro`, `app/proguard-rules.pro`) must keep every class and member
    extensions call. A class-level `-keep` doesn't keep members: Mihon 0.20.4 crashed with `NoSuchMethodError` on
    `HttpException.getCode()` (mihonapp/mihon#4027) because R8 inlined and dropped the getter. A pick that narrows keep
    rules, which Komikku writes for manga sources, must still cover the `animesource` types.
- **Database.** Users have already run every shipped migration. Never change what an existing migration does to a
  database; a new upstream migration becomes the next Anikku migration. Anikku's CI doesn't run
  `verifySqlDelightMigration` (there are no schema `.db` files), so read a new migration against the `.sq` files it
  must produce, and wrap any edit to an existing migration in `-- ANK -->` markers and say why.
- **Backups.** `app/.../data/backup/models/` are protobuf models. Keep upstream's `@ProtoNumber`s. Anikku uses SY's
  600, 602, 603 and 800 to 805 in `BackupManga`, 600 and 610 in `Backup`, and 900 in `BackupCategory`. Backups made by
  older Anikku versions, and by Animiru and Aniyomi, must still restore; Komikku's don't need to. If a pick adds a
  field at a number already used here, or at one Animiru or Aniyomi use for another field, stop: backups would be
  misread. Check theirs with
  `git grep -n '@ProtoNumber' animiru/animiru-new-main -- app/src/main/java/eu/kanade/tachiyomi/data/backup/models/`
  (and `aniyomi/main`, at the same path).
- **Preferences.** A renamed or removed preference key loses the user's setting unless a migration moves it. Upstream's
  key for a setting Anikku has is often a different one (`NAMING.md` section 7): keep Anikku's. A migration picked from
  upstream needs an Anikku `versionCode` (step 3), and Anikku's keys.
- **Source IDs.** Changing the ID of an in-app source (merged `MERGED_SOURCE_ID`, `6969`; local, `0`) or how
  extension source IDs are computed disconnects users' libraries.
- **Anikku features.** A change that removes or overrides behavior Anikku added (`// ANK` code, Anikku settings) or
  that it carries from another upstream breaks it, even when the change is right for that upstream: a Komikku pick
  can undo anime behavior from Animiru or Aniyomi in shared code (`// AY`, `// AM` blocks), and an Animiru pick can
  undo Komikku or SY features (`// KMK`, `// SY` blocks, screens under `mihon/feature/`).

If the commit would break Anikku, **stop before picking**. Run `git cherry-pick --abort` if the pick has already
started.
- Tell the user plainly that you recommend against it: what breaks, for whom (all users, or only users of some
  extensions, sources or settings), when (on update, on backup restore, at runtime), and the evidence (the Anikku code
  involved).
- Offer the alternatives: pick it with an adaptation that keeps Anikku working (say exactly which), take only the
  harmless parts, or mark it `X` with a note.
- Continue only if the user explicitly confirms. Even then, prefer the Anikku-safe adaptation.

If you can't tell, say so, and treat it as a risk to raise before picking, not a reason to stay quiet.

## 3. Pick and adapt

Run `git cherry-pick -x <hash>`, which keeps every `(cherry picked from commit …)` line already in the message (a
Komikku copy's citation of mihon or SY) and appends one for `<hash>`. If it applies cleanly, git commits it at once and
step 4 amends that commit. Otherwise the pick stays in progress.

Resolve conflicts by keeping upstream's code and layout, so later picks still apply, together with everything step 1
found that is ours. Change only what this list covers:

- **Anikku's own code, or another upstream's, in a conflict.** When our side of a conflict holds code this upstream
  doesn't have, don't take either side blindly. That is a `// ANK` block, a block from another upstream (`// AY`,
  `// AM` against a Komikku pick, `// KMK`, `// SY` against an Animiru pick), or unmarked lines whose commit is
  Anikku's: no upstream branch contains it (`git branch -r --contains <commit>` lists none of `komikku/master`,
  `animiru/animiru-new-main` and `aniyomi/main`; Anikku shares Aniyomi's history up to `9bdb3b178c`, December 2024)
  and it has no `cherry picked from` line. Check whether that code is still needed with upstream's new code:
  - **Why it exists:** find the commit that added it, with `git log -S '<distinctive line>' -- <file>`, or
    `git log -L <first>,<last>:<file> HEAD` with the line numbers of HEAD's version (`git show HEAD:<file>`), not of
    the working file, whose conflict markers and upstream lines shift them. Read its message and PR, and what it
    fixed or added.
  - **What upstream does there now:** whether this commit (or an earlier upstream one it builds on) fixes the same bug
    or adds the same behavior, makes the change wrong (it relies on code upstream removed or reworked), or leaves it
    untouched.
  - **Who else relies on it:** `git grep` the names the block defines or changes, so dropping or reshaping it doesn't
    break other Anikku code.

  Then decide, and record each decision for the report:
  - **Still needed** (upstream doesn't do what it does): keep it, adapted to upstream's new code. Anikku's own lines
    go inside ANK markers; add them around unmarked Anikku code the resolution changes. Another upstream's block keeps
    its own markers, and the lines you change in it get a nested ANK block. This is the usual case.
  - **Covered by upstream** (upstream now does the same, and keeping ours would duplicate or fight it): take
    upstream's side and drop ours, once you've checked that upstream covers every case ours handled. Dropping it
    drops behavior (step 2, Anikku features), so ask the user first unless ours is only an earlier copy of the same
    fix.
  - **Unsure:** keep ours, adapted, and say why in the report.

  Clean merges can hit that code too: git doesn't flag upstream lines landing right next to such a block, or upstream
  changing code a block relies on. In each file the pick touches, list the markers
  (`grep -n -E '(ANK|AY|AM|KMK|SY) (\([A-Z_ ]+\) )?-->|<-- AM' <file>`) and read the staged diff with enough context to
  reach them (`git diff --cached -U15 <base> -- <file>`; the default 3 lines of context hide a marker a few lines
  away), asking the same questions of every hunk near a block.

- **Fork markers** (AGENTS.md "Fork markers"): upstream's own lines go in unwrapped, with the markers they
  bring (`// KMK` and `// SY` from Komikku, `// AY` and `// AM (<TAG>)` from Animiru). Every line Anikku has to change
  or add to make the pick fit is wrapped in `// ANK -->` … `// ANK <--` (`-- ANK -->` in `.sq` / `.sqm`, inline
  `/* ANK --> */ … /* ANK <-- */` inside an expression). Keep other blocks intact; a change inside one gets a nested
  ANK block. Never add a new `// KMK`, `// SY`, `// AY` or `// AM` block yourself; a pick brings its own.
- **Naming** (step 1): a change to an upstream file that Anikku has under its Manga/Chapter name goes into Anikku's
  file. If git didn't follow it (a modify/delete conflict on upstream's path), apply that file's hunks to Anikku's
  path: `git diff --no-color --no-ext-diff <hash>~1 <hash> -- <upstream-path> | sed 's#<upstream-path>#<anikku-path>#g'
  | git apply -3`, then `git rm` upstream's path. Rename only the names that differ here (`Anime` → `Manga` where
  Anikku has no such alias, `AnimeScreenModel` → `MangaScreenModel`; for Komikku, `chaptersQueries` →
  `episodesQueries`, `getChapterList` → `getEpisodeList`), and only in the lines the pick brings; they are routine
  adaptations and need no markers when they only rename. Take the names from `NAMING.md` and check each with
  `git grep`. A rename the map lacks, or an entry that is wrong, goes into `NAMING.md` (its section 10), outside the
  pick: leave that edit uncommitted until the pick is committed, then treat it as a step 7 fix for a separate commit.
- **SQLDelight:** write an upstream migration as the next file here
  (`ls data/src/main/sqldelight/tachiyomi/migrations | sort -n | tail -1`, plus one), adapted to Anikku's schema.
  Update the `.sq` files and `*RepositoryImpl` mappers the commit touches (AGENTS.md "Architecture", Database), and run
  `./gradlew :data:generateSqlDelightInterface`.
- **App migrations:** set `version` to the `versionCode` the next Anikku release will have, not upstream's.
  `VersionRangeMigrationStrategy` runs a migration only when its version is in `(old + 1)..new`, so a version too high
  doesn't run for users updating to that release (only on a later update), and one too low never runs for users who
  already have that `versionCode`. `88ab595d7f` (fix(migration): Add Merged Manga Dedupe Mode Migration and update
  versioning) raised Anikku's `versionCode` from 5 to 6 but kept Komikku's `77f`, which no Anikku release reaches, so
  `MergedMangaDedupeModeMigration` never ran.
  - Check whether the `versionCode` in `app/build.gradle.kts` has shipped:
    `git tag --list 'v*' --contains "$(git log -1 --format=%H -G'versionCode = ' -- app/build.gradle.kts)"`. (The
    `v0.18.*` and `v0.20.0.0` tags are Aniyomi's and never contain Anikku's own commits; `r*` tags are preview builds,
    not releases.)
  - No tag: it hasn't shipped, so use it as is, as `override val version: Float = /* ANK --> */9f/* ANK <-- */`.
  - A tag: raise `versionCode` by one in the same pick (the line is Anikku's own, so no ANK markers) and use the new
    number. Today `versionCode = 8` shipped as `v0.2.0`, so a new migration raises it to 9.
  - Drop upstream's own `versionCode` / `versionName` change in either case.
  - Keep `Migration.ALWAYS` as it is. Such a migration still runs only when `versionCode` goes up
    (`MigrationStrategyFactory` returns `NoopMigrationStrategy` for `old >= new`), so the raise rule above applies to
    it too: Komikku's `2394ec3594` adds `InstallationIdMigration` with `Migration.ALWAYS`, and a pick of it raises
    Anikku's `versionCode`.
- **Strings:** keep upstream's strings in upstream's module (step 1). Never move them to `i18n-ank/` and never edit
  non-base locales, except in a translation commit, which is picked whole, or in a strings-only pick whose translations
  the user said to bring (step 0). Anikku's strings name the app Anikku: a
  string the pick adds or changes that names Komikku, Mihon, Tachiyomi, TachiyomiSY, Animiru or Aniyomi as the app
  becomes Anikku, in base and in the locales the commit touches, as `00d0ef00b9` (refactor(i18n): string from Aniyomi
  to Anikku) did. A translation commit gets this too, although it is picked whole. When renaming:
  - Read the locales' own spellings too: a translation can write the name in its alphabet (`ताचियोमी`, `மிஓன்`,
    `انيومي`), which a search for the Latin name misses, or in capitals.
  - Fit the words around it: French `de Tachiyomi` becomes `d\'Anikku`, Turkish `Tachiyomi\'nin` becomes
    `Anikku\'nun`.
  - Where the base text has a placeholder that the code fills with `app_name`, the translation needs that placeholder in
    place of the name, not next to it: `Anikku %s` showed "Anikku Anikku".
  - String keys and comments that say where a string came from keep upstream's name.
- **Branding and URLs:** an upstream's website, docs, GitHub and Discord links become Anikku's (docs on
  `anikku-app.github.io`, GitHub `komikku-app/anikku`). Copy them from current files (`README.md`, the app's
  `anikku-app.github.io` links); never type them from memory. Package names stay: Anikku keeps `mihon.*`,
  `tachiyomi.*`, `eu.kanade.*`, `exh.*`, `aniyomi.*` and `animiru.*` packages.
- **Anime parts from Animiru's copy** (step 1, Which copy to pick), only when the user said to bring them in: apply them
  from Animiru's commit with
  `git diff --no-color --no-ext-diff <animiru-hash>~1 <animiru-hash> -- <file> | git apply -3`. They are Animiru's
  lines and keep their own markers.
- **Upstream commits picked early** (step 1): where this commit moves, deletes or rewrites their lines, take upstream's
  side there like any other conflict, then bring each one's change back where this commit puts the code. Take it from
  the later upstream commit itself, which upstream wrote for the new layout:
  `git diff --no-color --no-ext-diff <later>~1 <later> -- <files this pick adds or rewrites> | git apply -3` (plain
  output even when the user's config colors diffs). Upstream commits between the two that Anikku doesn't have yet can
  stop it applying; then port the change by hand, keeping this pick's version of the lines those commits change. The
  carried lines are upstream's, so they go in unwrapped; the early pick's own `// ANK` adaptations follow the rest of
  the file's Anikku code. Check the result: every line the later commit adds to those files
  (`git diff --no-color <later>~1 <later> -- <file>`) is in the staged file (`git show :<file>`), not in the staged
  diff, which leaves out the lines this pick doesn't touch. A line that a commit in between changed shows in its ported
  form; say which.
- **Gone files:** remove them with `git rm`, including modify/delete conflicts (after porting them, when Naming
  applies). A Komikku pick's changes to `CHANGELOG.md`, `cherrypick_log.md` and `ISSUES.md` go the same way: run
  `git checkout <base> -- <file>` for each one it changes, conflicted or not, with `<base>` as below (after a pick
  without conflicts, `HEAD` already holds Komikku's version). These and the adaptations above are the only things you
  change without asking. Leaving out any other part needs the user's OK first (step 1, Prerequisites).

Files that merged without a conflict can still need these adaptations. Check everything the pick brings, not just the
conflicts. These checks read the index, so stage every adaptation first (`git add <path>` for each). `<base>` is `HEAD`
while the pick is in progress and `HEAD~1` once git has committed it; `git diff --cached HEAD~1` covers the commit plus
the adaptations staged on top:

```bash
git diff --cached <base> --stat -- data/src/main/sqldelight/tachiyomi/migrations app/src/main/java/mihon/core/migration/migrations i18n-ank CHANGELOG.md cherrypick_log.md ISSUES.md
git diff --cached <base> -- . ':!CHANGELOG.md' | grep -n -E '^\+.*(komikku-app/komikku|komikku-app\.github|mihon\.app\b|mihonapp/mihon|animiruorg|quickdesh|aniyomi\.org|aniyomiorg|discord\.gg|\b(Komikku|Mihon|Tachiyomi|TachiyomiSY|Animiru|Aniyomi)\b|@ProtoNumber|override val version|versionCode|versionName|LIB_VERSION_M)'
git diff --cached <base> --stat -- 'i18n*/src/commonMain/moko-resources/*' ':!i18n*/src/commonMain/moko-resources/base/*'
git diff --cached <base> -- 'i18n*/src/commonMain/moko-resources/*' | grep -n -i -E '^\+.*(komikku|mihon|tachiyomi|animiru|aniyomi)'
git diff --cached <base> -- 'i18n*/src/commonMain/moko-resources/*' | grep -n -E '^\+.*(انيوم|آنی.*یوم|אניומי|அனியோம|تاچیوم|ताचियोम|टाचीयोम|টাচি|ತಚಿಯೋಮ|டச்சியோம|ታቺ|তাচিওমি|மிஓன|ميهون|میهون|Михон|কমিককু)'
```

The last two search the strings: one for the Latin names, one for the spellings in other alphabets found so far in
Anikku's and the upstreams' texts (Aniyomi, Tachiyomi, Mihon, then Komikku). A translation can spell a name in a way
neither knows, so they don't replace reading the texts: for each string whose base text names the app, read every locale
the pick changes.

`cherrypick_log.md` and `ISSUES.md` must not show up yet: only step 4 changes them. Every other hit needs a reason: a
migration renumbered, a `CHANGELOG.md` entry only from an Animiru or Aniyomi pick, a URL or name that stays upstream's
on purpose (a link to the upstream PR or issue, a credit, a class name), a proto number checked in step 2, a
`versionCode` raised by step 3's rule (never upstream's number), an extensions-lib range checked in step 2, non-base
locales only in a translation commit or a strings-only pick whose translations the user said to bring.

If the adapted result changes nothing (`git diff --cached --quiet <base>`), go back to the "net effect" check in
step 1.

## 4. Message, log row, commit

- **Whose number it is.** A bare `#N` links to Anikku's PR or issue N, so qualify it by the repo it belongs to:
  `komikku-app/komikku#N` for Komikku, `animiruorg/animiru#N` for Animiru (older Anikku picks wrote
  `quickdesh/animiru#N`, Animiru's former name; GitHub redirects both), `aniyomiorg/aniyomi#N` for Aniyomi. A Komikku
  copy of a mihon or SY commit already qualifies the numbers it took over, such as `(mihonapp/mihon#2928)` in
  `a887ca2dcd` (Add `src:local` search alias for Local Source): keep them as they are. A bare `#N` in Komikku's
  message is Komikku's. When unsure, check with `gh api repos/komikku-app/komikku/issues/<N> --jq .html_url` (or
  `repos/animiruorg/animiru/…`), which answers for PRs and issues alike (`gh pr view` fails on an issue number such
  as `Fixes #3051`).
- **Subject:** qualify a trailing `(#N)`: `(komikku-app/komikku#N)`, `(animiruorg/animiru#N)` or
  `(aniyomiorg/aniyomi#N)`, as `4184670866` (Fix simkl not fetching last watched time (animiruorg/animiru#198)) did.
  A `(#N)` inside the subject, such as in a revert's quoted title, becomes `(# N)`. A subject already qualified, or
  with no number: leave it unchanged.
- **Body:** keep upstream's body, qualifying its bare `#N` references the same way (`Fixes #N` becomes
  `Fixes komikku-app/komikku#N`). Drop a `# Conflicts:` block that upstream committed in its message. If the pick folds
  in a change from another upstream commit (a Notes plan, Animiru's anime parts, or something the user approved), add
  one line to the end of the body, before the `(cherry picked from commit …)` lines, naming that commit by hash and
  PR, e.g. `Also includes <change> from upstream <hash> (animiruorg/animiru#N).` Don't hard-wrap it. For an upstream
  commit picked early and carried over by step 3, write `Keeps <change> from upstream <hash>, picked earlier as
  <pick-hash>.` instead.
- **`(cherry picked from commit …)` lines:** keep every one the message has, in order, and end them with the one for
  `<hash>`, with the full hashes and nothing between them. A Komikku copy of a mihon commit ends with two lines,
  mihon's then Komikku's, as in `a887ca2dcd`; a copy of an SY commit that cites mihon has three:

  ```
  (cherry picked from commit <mihon-full-hash>)
  (cherry picked from commit <komikku-full-hash>)
  ```

  Upstream's own trailers (its `Co-authored-by:` lines) stay. `-x` appends after the message's last trailer, so when
  Komikku's message ends with a `Co-authored-by:` line under its own `cherry picked from` lines, move the new line up
  next to them, and leave upstream's trailer where it was. Then comes the user's co-author trailer, when the pick needs
  one (Commit, below), after one blank line. Remove any blank line, `# Conflicts:` block or other text between the
  `cherry picked from` lines.
- **Log rows**, in the same commit: run
  `python3 .claude/skills/cherrypick-log/update_cherrypick_log.py mark <full-hash> --status O` for the picked commit
  and for each copy that shares its status (a `↳ animiru` or `↳ aniyomi` row naming only this commit), adding
  `--force` for an `X` row the user said to pick (step 0). `mark` rewrites only that commit's rows, in place: one, or
  two for an Aniyomi commit that Animiru's branch also carries (a row under each), which is right for a pick. Use
  `--upstream <name>` only when one row must keep its own status. Never edit the
  table by hand, except to resolve a stash-pop conflict on the row (step 7). If there is no row, skip this and say so.
  - `mark` checks a copy against the picked commit and leaves it `?` if the copy makes a different change (it says so,
    and Details get ``differs from komikku `abc` …``), as Animiru does when it adapts a change to anime code. Don't
    override that with `--no-verify` on your own: say in the report what Animiru's copy has that the pick doesn't, and
    whether Anikku needs it. Use `--no-verify` only when the pick carries the same change (step 3, Anime parts from
    Animiru's copy), and say so.
  - Leave a copy of several Komikku commits (an Animiru "Merge from mihon") alone: it waits until Komikku's copies of
    all the mihon commits it carries are here (cherrypick-log SKILL.md, section 2).
  - If the pick leaves out a part that applies here (not a gone file), use
    `--status '?' --note 'Partial <YYYY-MM-DD>: picked without <part> (<why>)'` instead, so the row doesn't claim the
    whole commit.
  - When the pick folds in part of another upstream commit (Body, above) and that commit has more to pick later, mark
    its row `--status '?' --note 'Folded <YYYY-MM-DD>: <part> into the pick of <hash>.'`.
  - For each row under `== Rows to note` in step 1's `find_rewriters.py` output (each row once, though both copies'
    lists can name it), add a note, without `--status`:
    `--note 'Early pick <YYYY-MM-DD>: <hash> (<subject>) is already here and this commit rewrites the lines it changed
    in <file> (<function or block>). Keep its change (cherry-pick skill step 3).'`, where `<hash>` is the upstream
    commit being picked. Name it by its upstream hash, not by the pick's, which changes on every amend or rebase.
    `mark` appends to a row that already has notes, and `update` keeps them.
  - If `== Rows to note` counts more than five, don't note them all on your own: a pick far ahead of upstream can list
    dozens, mostly broad refactors Anikku may never pick, and each note is a row the pick commit touches, so branches
    picking nearby commits conflict on `cherrypick_log.md`. Before committing, show the list with what each one
    rewrites, and ask with AskUserQuestion which to note: all of them, only the ones that rewrite the same function or
    block as this pick (your pick, named), or none. Say in the report which rows were left without a note.
  - `update` always keeps a `?` with either note, even when it finds `O` evidence: it can't see a left-out part under
    `partial_ignore_paths` (a SQLDelight migration). Picking the rest later marks the row `O` here. With any note other
    than these or `AI checked`, `update` re-checks the row and can reset it.
  - **Then move the touched rows and recount the summary**, once every `mark` above is done:
    `python3 .claude/skills/cherry-pick/sync_log_rows.py`, then `git add cherrypick_log.md`. It runs
    `update_cherrypick_log.py update --no-fetch`, so that a row whose status changed moves to where the log's order
    puts it now (a copy follows its original once one of them is `O` / `X`, and a commit of one upstream that isn't a
    copy moves with the copy it follows), but keeps only the moves of the rows this pick touched: the rows whose line
    differs from `--base` (default `HEAD`, the log before the marks), notes included. Everything else that run changes
    is dropped: new upstream rows, other rows' moves or Details, the header line and the summary. Then it recounts
    every row's status into the summary table, so the pick commit's summary matches its rows. Use `--base HEAD~1` when
    the pick is already committed with its marks (an amend or a fold, step 7). It prints the rows it touched and moved.
- **`ISSUES.md`**, in the same commit: delete each entry step 1 found the pick solves, from its `## ` heading down to
  the next one (`ISSUES.md` says to delete an entry in the commit that fixes it), then `git add ISSUES.md`. If the pick
  fixes only part of an entry, rewrite the entry to describe what is left, and its **Upstream** line to say what this
  pick fixed. Leave entries the pick doesn't touch alone, even if they look stale; say so in the report instead. An
  entry the upstream commit adds to its own `ISSUES.md` goes in only when the problem exists here, rewritten for
  Anikku's files and names.
- **Commit:** stage only the pick's own files, the log row and `ISSUES.md`, with `git add <path>` for each one. Never
  use `git add -A`, `git add -u` or `git commit -a`.
  - After a conflict: write the message to a scratchpad file (`.git/MERGE_MSG` without its `# Conflicts:` block), then
    `git commit -F <file>`. In a worktree `.git` is a file: read it with `git rev-parse --git-path MERGE_MSG`.
  - After a clean pick: write its message to a scratchpad file (`git log -1 --format=%B > <file>`) and edit it there,
    add the log row, then `git commit --amend -F <file>`.
  - **Co-author trailer.** Never add a `Co-Authored-By` trailer for Claude. Add one for the user when the pick holds
    Anikku work beyond resolving conflicts:
    - **Ported by hand:** upstream's file or code doesn't exist here, so its change is rewritten into other code, as
      most Aniyomi picks are (Aniyomi's `entries/anime` code has no counterpart here).
    - **Anikku changes folded in:** step 7's fixes folded into the pick, or a change from another upstream commit
      (Body, above).

    A conflict resolved in place (the code is the same, only nearby lines are in the way) and step 3's routine
    adaptations (fork markers, a change moved to Anikku's Manga/Chapter file with only names changed, migration
    numbers, strings, URLs, gone files) don't count. Take the name and email from `git config user.name` and
    `git config user.email`; never type them from memory or write them into this skill. Put the trailer on the
    message's last line, only once, separated from the `(cherry picked from commit …)` lines by one blank line (add
    it if the message doesn't end with one):

    ```
    (cherry picked from commit <full-hash>)

    Co-authored-by: <name> <email>
    ```
  - Check that the commit holds only the expected files: `git show --stat HEAD`.
  - Leave step 0's stash where it is; it comes back at the end of step 7.
- **Signature:** commits are GPG-signed automatically (`commit.gpgsign`), so `git log -1 --format='%h %G?'` must show
  `G`. Rewrite history only with rebase or amend, never `filter-branch`, which drops signatures.

## 5. Verify

AGENTS.md "Formatting & build verification" applies to every pick that changes code or build files (Kotlin, XML, `.sq` / `.sqm`,
Gradle files and version catalogs, ProGuard rules), not only Kotlin or XML, in this order. Building runs the pick's
Gradle files, plugins and tests with your privileges: if it changes build logic (Gradle files, version catalogs,
`buildSrc/`, plugins, test code), first read those hunks for anything that downloads or runs code from elsewhere or
reads credentials, and ask before building if anything does.

1. `./gradlew spotlessCheck`. CI runs it, so a pick must pass even where upstream's formatting differs. If it fails,
   run `./gradlew spotlessApply`, check that it only reformatted the picked files, amend those changes into the pick,
   and re-run `spotlessCheck`.
2. `./gradlew assembleDebug`. Use `./gradlew :app:compileDebugKotlin` instead only when the user asked for a quick
   compile check (AGENTS.md), such as with `quick` (Input).
3. Then, by what the pick touches:
   - **Tests:** the unit tests of each touched module that has them, e.g.
     `./gradlew :domain:testDebugUnitTest :app:testDebugUnitTest` (CI runs `testReleaseUnitTest`).
   - **Database:** `./gradlew :data:generateSqlDelightInterface`, then read each new migration against the `.sq`
     files (step 2, Database).
   - **Backups:** build a backup with the parent commit's debug build and restore it with the new one, or the reverse,
     when the models changed, and restore an Animiru or Aniyomi backup with the new one.
   - **R8 / keep rules / `source-api`:** `./gradlew assembleRelease` (or `assemblePreview`) for the pick and for its
     parent commit (in a scratchpad worktree), and compare what R8 removed.
     `app/build/outputs/mapping/<build type>/usage.txt` lists every class and member R8 removed, so a class being in the
     APK isn't enough: diff the two files for the `eu.kanade.tachiyomi.animesource` and `eu.kanade.tachiyomi.network`
     classes. A member extensions use (a method, a constructor, an enum constant or an object's `INSTANCE`) that only
     the pick's build removes fails at runtime with `NoSuchMethodError` or `NoSuchFieldError`.
   - **Runtime behavior or UI:** say what needs a manual check on a device or emulator (`./gradlew installDebug`), and
     do it when the user asks, or passed `on device` (Input).

If anything Anikku needs is broken, the commit already exists. Say so plainly, recommend against keeping it, and ask
whether to drop it (`git reset --keep HEAD~1` discards it, so get confirmation first; unlike `--hard`, it refuses
rather than discards uncommitted changes) or keep it and fix it in step 7.

Report what ran, what passed and what wasn't run. AGENTS.md "Common issues" covers Gradle OOM, Spotless
and SQLDelight errors.

The Bash tool runs zsh:
- **Arguments:** an unquoted `$var` isn't word-split, so pass several arguments as an array (`"${T[@]}"`).
- **Colons:** `$var:x` is a history modifier, so write `${var}` before a `:`.
- **Globs:** quote them, as in `--include='*.kt'` and `--status '?'`.

## 6. Later upstream fixes for this commit

Find later upstream commits that fix something this commit introduced, on every upstream (an Animiru commit can fix
Animiru's copy of a Komikku commit, and a Komikku commit can fix an Aniyomi change Komikku never had only by chance):

- **Range** (`<range>` below): `<hash>..<branch>` only stops at `<hash>` on the branch that contains it. Use
  `<hash>..komikku/master` for a Komikku commit and `<hash>..animiru/animiru-new-main` for an Animiru commit, or an
  Aniyomi commit Animiru merged; `<copy-hash>..animiru/animiru-new-main` for Animiru's copy of a Komikku commit. On a
  branch that doesn't contain the commit, use `--since=<the commit's date> <branch>`: a Komikku hash isn't an ancestor
  of Animiru's branch, so `<komikku-hash>..animiru/animiru-new-main` lists Animiru's whole history. `aniyomi/main` is
  archived, so it only matters for an Aniyomi commit.
- **Candidates:**
  `git log --reverse --format='%h %ad %s' --date=short <range> -- <files it touched, including new ones>` (with
  Anikku's paths mapped back to that upstream's, `NAMING.md`; for Animiru, also the older path when it renamed the file
  since).
- **References:** commits that mention it, found with `git log <range>` and `-E --grep='#<N>([^0-9]|$)'` (a bare
  `--grep='#309'` also matches `#3090`; for a Komikku copy of a mihon commit, grep `mihonapp/mihon#<N>` too),
  `--grep=<short-hash>` or `--grep='This reverts commit <full-hash>'` (for a commit with copies, grep for each hash,
  the mihon hash a Komikku copy cites included).
- **Read each candidate's diff:** does it change lines this commit added, and is the change a fix (wrong behaviour,
  crash, race, wrong value) rather than a feature or a refactor? Titles help ("fix", "crash", "potentially",
  "revert"), but decide from the code. Example: Komikku's `a7b09ce838` (Potentially fix 'database is locked' crash)
  makes the driver creation from `70987d3cb7` (Switch to AndroidX bundled sqlite driver) a synchronized singleton,
  five days later; pick both, in that order.

A candidate already picked here (its row is `O`) is one of step 1's early picks, not a fix to recommend: say that
step 3 carried its change over, or that this commit leaves its lines alone.

For each fix, give its hash, date and title, the bug it fixes, its status in `cherrypick_log.md`, and whether it
applies on its own or needs earlier commits (name them). Don't pick them; recommend an order. A fix that only exists
in mihon or TachiyomiSY is not picked here: Anikku takes those through Komikku, so say it waits for Komikku.

- **The pick doesn't work without a later fix.** If the pick fails step 5 on its own and a later upstream commit fixes
  that, say so first in the report, and ask whether to pick the fix right after, as its own commit.
- **Later commits that cancel out.** A later commit can turn the change off and another turn it back on (the log
  flags such revert chains with a `Cancels out (script):` note). Name them so the user can mark the rows together.
- **The fix is buried in a big commit.** If the fix, or any other useful change, is a small part of a large commit
  that is otherwise unrelated or can't be picked (such as an Animiru "Merge from mihon"), don't recommend picking that
  commit. Recommend Komikku's copy of the change if there is one, or folding that change into a related pick (step 4,
  Body), and record the plan in both rows' Notes (step 0). Ask first.

## 7. Review and fix

Review every pick once it passes step 5, fix what is worth fixing, and repeat until nothing worth fixing is left. The
fixes stay **uncommitted**: never amend them into the pick or commit them yourself. The user decides where they go
(Report).

1. **Run the review** with Claude Code's built-in `code-review` skill (Skill tool), at `medium` effort each round,
   however small the pick (`low` reads only the diff, so it misses callers and removed behavior). If it isn't in this
   session's skill list, say so and review by hand for correctness and the checks below.
   - **Never pass `--fix`.** It applies every finding, its cleanups included, and this step decides what is worth
     fixing. Never use `max` or `ultra` unless the user asks: each round would start many reviewers, and `ultra` is a
     billed cloud review only the user can start.
   - **Target:** `code-review` takes the current diff, a PR, a branch or a path, not a single commit. In round 1, give
     it the branch (args `medium <branch>`) and keep the findings on the pick's lines, plus pre-existing bugs
     (upstream's or Anikku's) in the files and functions the pick touches; note which kind each one is. A finding in
     another commit on the branch belongs to that commit's own review: leave it out here, and list it apart in the
     report if it looks real. From round 2 on, the uncommitted fixes are the current diff (args `medium`); name the
     pick commit (`git show <new-hash>`) as their context. Always name the upstream commit the pick came from.
   - **Ask for more than correctness:** step 2's Anikku risks, step 3's adaptation rules, step 4's message rules, and
     bugs in the picked change as it runs in Anikku (a manga-app change from Komikku running on anime entries, an
     Animiru change meeting Komikku code). It already checks AGENTS.md rules such as ANK markers and
     strings; tell it that a line which only takes Anikku's names needs no marker (step 3, Naming).
   - Its findings feed the sorting below, which decides: a confirmed bug can be one a later upstream commit fixes, and
     a cleanup it suggests in upstream's own lines is not worth fixing.
2. **Add your own findings:** the bugs found while reading, resolving and verifying, including ones the adaptation
   could bring in, such as a migration that skips an Anikku table, a missing anime case in a `when`, a name left in
   upstream's form (`NAMING.md`), or a string still naming Komikku or Animiru. Each finding needs a concrete failure
   scenario and its evidence (test output, file and line).
3. **Sort each finding:**
   - **Worth fixing:** a wrong or missing adaptation (step 3), something that breaks Anikku (step 2), a bug the pick
     brings that no later upstream commit fixes (step 6), a step 5 check that fails on a pick the user chose to keep.
   - **Not worth fixing**, with the reason, such as: a later upstream commit fixes it (recommend picking that commit
     instead, step 6, so later picks still apply); style in upstream's own lines (changing them makes later picks
     conflict); a false positive (say why); no effect for Anikku users.
   - **Outside the pick's lines:** a finding in code the pick doesn't touch is judged the same way, not dropped. It is
     worth fixing when it is a real bug for Anikku users, no upstream commit Anikku lacks fixes it, and the fix is
     small. Search all of `komikku/master` and `animiru/animiru-new-main` (and `aniyomi/main` for Aniyomi code) for
     such a fix, before `<hash>` as well as after it (`git log -G '<the buggy line>' komikku/master -- <file>`, then
     its row's status); if one exists, recommend picking it instead (step 6), since an Anikku fix would conflict with
     it later. When the fix is large or belongs to another area, don't fix it here: recommend a separate PR (step 8)
     and say why.
   - **In the commit message:** a message can't stay uncommitted. Write the corrected message to a scratchpad file,
     report it, and use it only if the user chooses to fold.
   - **Kept in `ISSUES.md`:** a real bug left unfixed here (not worth fixing now, left to a separate PR, or waiting
     for an upstream commit Anikku hasn't picked) gets an `ISSUES.md` entry in the file's format (**Severity**,
     **Where**, **What happens**, **How to hit it**, **Fix**, **Upstream**), as an uncommitted change that goes
     wherever the fixes go. A false positive, style in upstream's own lines, or a bug a later pick in this run fixes
     gets none. Put the entry next to the entries it relates to: the same file or class first, then the same feature
     area (player, downloads, extension installer, trackers, WebView, sync, …) or the same upstream commit. Only an
     entry related to none goes at the end. Name commits by hash and subject, and files and functions, not line
     numbers.
4. **Fix** the worth-fixing ones in the working tree, outside the pick's lines included. They are Anikku changes, so
   AGENTS.md applies in full: ANK markers on every line of upstream code you change, new strings in
   `i18n-ank/` (`AMR`), `xLogE()` / `xLog()` for logging in Anikku code. A fix that solves an `ISSUES.md` entry
   deletes that entry in the same change, as step 4 does for a pick, so the entry goes wherever the fix goes. Don't
   stage or commit them.
   Then re-run the step 5 checks that cover the files you changed (for code, always `spotlessCheck` and
   `assembleDebug`, or `compileDebugKotlin` with `quick`).
5. **Repeat** 1-4 until a round finds nothing worth fixing. A finding already judged not worth fixing doesn't count
   again. If round 5 still finds new things, stop and report what is open.
6. **Several picks:** keep each pick's fixes apart, and within them split by the recommendation below, not by where the
   fix is. Before the next pick, save them as patches: `<scratchpad>/review-fixes-<short-hash>-fold.patch` for the
   fixes recommended to fold, `<scratchpad>/review-fixes-<short-hash>-naming.patch` for a change to `NAMING.md`, and
   `<scratchpad>/review-fixes-<short-hash>-separate.patch` for all the others (an Anikku fix on the pick's lines that
   goes beyond upstream's change, every fix outside them, and the `ISSUES.md` entries added). `git add -N` any new file
   first, then `git diff HEAD -- <files>` for each, splitting a file's hunks between two patches when it has both
   kinds. Then stash them:
   `git stash push -u -m "review fixes for <short-hash>" -- <the fixed files>`, noting each stash's commit
   (`git rev-parse refs/stash`). The next pick then starts from a clean tree (step 0). After the last pick's review, pop
   these stashes oldest first, each by its commit as in step 0 (step 0's own `unrelated to …` stash comes back last,
   below), so all the fixes are uncommitted in the working tree. If a pop conflicts, keep both sides, run `git reset -q`
   and `git stash drop 'stash@{N}'` (a conflicted pop keeps the stash), and say so. The patch files keep each pick's
   fixes apart, and the ones recommended to fold apart from the rest.

For every finding, on the pick's lines or not, give a recommendation: fix it or not, with the reason, and for a fix,
where it should go:
- **Fold into the pick** when it corrects the pick itself (a missed adaptation, a marker, a migration number or
  version, a rename, or part of upstream's change applied wrong), so the pick commit is what it should have been and
  builds on its own.
- **A separate commit** when it goes beyond upstream's change (an Anikku fix for a bug upstream still has, or an
  improvement), so the pick stays close to upstream's patch (`git range-diff` stays small) and the fix is visible on
  its own in history. A fix outside the pick's lines always goes here, never in the pick: it isn't part of upstream's
  change, and folding it would hide it in a cherry-pick.
- **A separate PR** (step 8) for a fix that is large, in another area, or unrelated to the branch; it isn't made
  here.
- **Both** when the fixes are of both kinds: fold the first kind and commit the rest separately.

Then carry out the user's answer to the Report's question:
- **Fold:** each pick gets only its own fixes recommended to fold. The rest go in a separate commit (below) for "as
  suggested", or stay uncommitted for "fold and leave the rest". A fold puts Anikku work in the pick, so its message
  gains the user's co-author trailer (step 4, Commit) if it doesn't have it yet. Amend with `-F <file>`, where
  `<file>` is the pick's message (`git log -1 --format=%B`) with the trailer added and the corrected message applied,
  if any; use `--no-edit` only when the message already has the trailer and needs no correction.
  - One pick, at the branch tip: stage only the fixes recommended to fold (`git add <files>`, or
    `git apply --cached <partial patch>` for part of a file), then `git commit --amend -F <file>`. The other fixes
    stay unstaged for the separate commit.
  - Several picks: stash all the fixes (`git stash push -u -m "review fixes, all"`), then for each pick, earliest
    first: `git switch --detach <pick>`, `git apply -3 <its -fold patch>`, `git commit --amend -F <file>` (that
    pick's message, as above), `git rebase --onto HEAD <pick> <branch>`, which replays the later commits and checks
    out `<branch>` again. Each fold rewrites the later picks, so find the next one's new hash by its subject. Git
    before 2.44 has no `--autosquash` without `-i`, and `-i` needs an editor. Keep the tree clean between folds:
    `git switch` and `git rebase` refuse or misplace uncommitted changes. Only after the last fold, apply the
    `-separate` and `-naming` patches (`git apply -3`), for their commits (below) or to stay uncommitted for "fold and
    leave the rest". Drop the stash only once every fold is done and checked, and every patch is back.
- **Separate commit:** one commit after the picks, with an Anikku subject (`fix(<area>): …`) and a body line naming
  the pick it relates to: `Follow-up to <hash> (<subject>).` for fixes to the pick, and
  `Found while reviewing the pick of <hash> (<subject>).` for fixes outside its lines, which the pick didn't cause.
  With several picks, it takes the `-separate` patches, plus the `-fold` ones the user chose not to fold. It has no
  `(cherry picked from commit …)` line, because the log would count it as part of the pick, and no `Co-Authored-By`
  trailer. Changes to `NAMING.md` are not part of it: they get one commit of their own after it (`chore(skills): …`),
  from the `-naming` patches when there are several picks.
- **Both:** split the changes by file, or by hunk with `git apply --cached <partial patch>` (`git add -p` is
  interactive), then fold one part and commit the other.
- **Nothing:** leave the fixes uncommitted.

After any of these, every new or rewritten commit must show `G` in `git log --format='%h %G? %s' master..HEAD`, and
step 5's checks run again on the branch tip.

Last, if step 0 stashed anything, pop it by its commit (step 0). If it conflicts, keep both sides, and say so. On
`cherrypick_log.md` a conflict usually means an uncommitted note and the new `O` mark are on the same row. To resolve
that: edit the row to keep status `O` and the note. Then run `git reset -q`: a conflicted pop leaves every other popped
file staged, and the stashed changes, the note included, must come back unstaged. Then `git stash drop 'stash@{N}'`,
since a conflicted pop keeps the stash.

## 8. Which PR it belongs in

Decide whether the pick can ship in the same PR as the rest of the branch (`git log --oneline master..HEAD`), should
go in a PR of its own, or has to wait until earlier commits are merged. Give the verdict and the reason.

**Has to wait.** The pick needs a prerequisite (step 1) that is only in another open PR or branch. Name that PR and the
commit, and suggest basing this branch on it or waiting for its merge. Prefer that ordering to compatibility code:
don't add a fallback or shim that upstream doesn't have just so a pick works before its prerequisite is merged.

**Better in its own PR.** Check these:
- **Independent:** the commit neither depends on the branch's other commits nor is needed by them. Test it with a
  throwaway worktree from `master`: if the pick applies cleanly there and passes step 5's checks, it can ship alone.
- **Different area:** it touches an unrelated area, such as a tracker fix on a branch about the player. A separate PR
  keeps review and reverts simple.

**Same PR.** Keep it here when it builds on, fixes, or is needed by the branch's commits, as with an upstream follow-up
fix for an earlier pick.

**Numbered files.** A new SQLDelight migration must not take a number another open PR also adds. App migrations can
share a `version` (`EpisodeSortingFlagsMigration`, `SubtitleAssEnumMigration` and `SyncPrefKeyMigration` are all
`8f`), but two PRs must not both raise `versionCode` for the same release (step 3). List the open PRs that change
either:

```bash
gh pr list -R komikku-app/anikku --state open --limit 1000 --json number,title,files \
  --jq '.[] | {number, title, m: [.files[].path | select(startswith("data/src/main/sqldelight/tachiyomi/migrations/") or . == "app/build.gradle.kts")]} | select(.m != []) | "#\(.number) \(.title): \(.m | join(", "))"'
```

For a PR listed with `app/build.gradle.kts`, check whether it raises `versionCode`:

```bash
gh pr diff <N> -R komikku-app/anikku | grep -n '^+.*versionCode'
```

If two PRs take the same migration number or both raise `versionCode`, say so and propose which one renumbers.

**Open PRs in this repo.** List the open PRs that touch the same files:

```bash
gh pr list -R komikku-app/anikku --state open --limit 1000 --json number,title,files \
  --jq '.[] | select([.files[].path] | any(. == "<file>")) | "#\(.number) \(.title)"'
```

For each one, say what it changes that the branch doesn't, whether the pick supersedes it (so it can be closed once
the branch is merged, carrying over anything still useful), and whether they would conflict.

## Report

Name every commit as `<hash>` (<subject>). For each picked commit, report:
- which upstream and which copy was picked (Komikku's, Animiru's or Aniyomi's) and why, what was brought in from
  Animiru's copy, and for an Animiru commit outside anime and player code, that the user said to pick it;
- the Anikku verdict from step 2: safe, safe after the adaptation (say which), or would break it (not picked, or kept
  only after the user confirmed);
- any Notes plan from step 0 that you carried out;
- the new hash and subject, whether it is signed, and whether it carries the user's co-author trailer and why;
- every line that differs from upstream's patch and why (`git range-diff <hash>~1..<hash> <new>~1..<new>` shows them),
  ANK blocks and renames (`NAMING.md`) included, plus any change made to `NAMING.md`;
- each conflict (or clean merge) in Anikku's own code, or another upstream's, from step 3: the commit that added it,
  what it does, and whether it was kept as is, adapted or dropped, with the reason (and, for a drop, that the user
  agreed);
- the log rows marked `O` (or `?` with a `Partial` note), the copies `mark` left `?` and what they have that the pick
  doesn't, the rows of other commits marked `?` with a `Folded` note, the rows given an `Early pick` note (step 1,
  Earlier upstream commits it jumps ahead of), and the listed rows left without one;
- the `ISSUES.md` entries the pick or its fixes cleared (by heading), any it changed and why, any entry that names
  this commit but stays, with the reason, and the entries step 7 added, with the entry each one was placed next to;
- the verification results;
- the later fixes, from step 6;
- the review, from step 7: whether `code-review` ran (at which effort) or the review was by hand, and how many
  rounds; every finding, on the pick's lines or outside them, with its file and line, whether it is worth fixing and
  why, and for a fix, whether to fold it, commit it separately, or leave it to a separate PR; apart, the findings
  that belong to other commits on the branch, each with the commit it belongs to; and the corrected commit message,
  if any;
- which PR it belongs in, from step 8, with the reason, plus any open PR it overlaps.

If step 7 left fixes or a corrected message, ask the user with AskUserQuestion what to do with them: as suggested (fold
the ones that correct the pick, commit the rest separately), fold the ones that correct the pick and leave the rest
uncommitted, put them all in a separate commit, or nothing (leave them all uncommitted). Fixes outside the pick's
lines are never folded, whichever the answer. Anything else goes in the question's free-text answer. Carry out the
answer as step 7 describes. When a `fixes:` word (Input) already gave the answer, don't ask: carry it out and say so.

Nothing is pushed.
