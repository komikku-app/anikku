# Anikku – AI Agent Guide

Anikku is an Android anime/movie watcher (min SDK 26, target SDK 36, JVM target 17 / Kotlin). It takes its general app code from **Komikku** (itself built on **Mihon** and **TachiyomiSY**) and its anime and player code from **Aniyomi** and **Animiru**. `applicationId`: `app.anikku` (debug: `app.anikku.dev`).

Features: configurable mpv-android player, downloads/offline viewing, trackers (MyAnimeList, AniList, Kitsu, Simkl, Shikimori, Bangumi, Jellyfin), recommendations, metadata editing, library categories/tags/filters, multi-source browsing and feed tabs.

### Upstreams

| Project | Role for Anikku | Branch (git remote) | Code marker | Strings |
|---------|-----------------|---------------------|-------------|---------|
| Mihon | Base of Komikku; reaches Anikku only through Komikku | — | none (base code) | `MR` (`i18n/`) |
| TachiyomiSY | Komikku's other base; reaches Anikku through Komikku | — | `// SY -->` … `// SY <--` (legacy `// EXH` blocks also come from SY) | `SYMR` (`i18n-sy/`) |
| Komikku | Upstream for general app changes | `komikku/master` | `// KMK -->` … `// KMK <--` | `KMR` (`i18n-kmk/`) |
| Aniyomi | Former upstream for anime and player changes; now archived, older history only | `aniyomi/main` | `// AY -->` … `// AY <--` | `AYMR` (`i18n-aniyomi/`) |
| Animiru | Upstream for anime and player changes | `animiru/animiru-new-main` | `// AM -->` … `// <-- AM` | `AMMR` (`i18n-animiru/`) |
| **Anikku** (this repo) | | `origin/master` | `// ANK -->` … `// ANK <--` | `AMR` (`i18n-ank/`) |

Where to pick a change from:

- **General app changes come from Komikku, never directly from Mihon.** Mihon and TachiyomiSY changes reach Anikku as Komikku has picked and adapted them.
- **Anime and player changes come from Animiru.** Aniyomi is archived, so it gets no new picks; Animiru picked from it in the past, as Aniyomi picked from Mihon.
- **Animiru now also picks from Mihon directly.** When Komikku has the same Mihon change, take Komikku's version and not Animiru's, so the change arrives the way the rest of Anikku's Mihon code did.

---

## Mandatory rules for AI agents

**Read this section before every change.** These rules override shortcuts (e.g. copying nearby `MR` imports or only running `compileDebugKotlin`).

### Git

| Rule | Required behavior |
|------|-------------------|
| Branch | Create a **feature branch** for the task (`git checkout -b <type>/<short-description>`, e.g. `feat/anime-recommendations`). |
| Commit | **OK** on a feature branch when work is ready. **Never** commit or push to `master` / `main` unless the user explicitly asks. |

Before `git push`, confirm the current branch is not `master` or `main` (`git branch --show-current`).

### Fork markers

Every Anikku addition or modification to existing code **must** be wrapped:

```kotlin
// ANK -->
// your code here
// ANK <--
```

- Use `// ANK` for code written for Anikku: new features, fixes, and the adaptations a port needs. Never write new `// AY`, `// SY`, `// KMK`, `// AM` or `// EXH` blocks by hand.
- Code picked from an upstream keeps the markers it has there: a Komikku commit keeps its `// KMK` (and `// SY`) blocks, an Animiru commit keeps its `// AM` blocks, and Mihon code picked through Komikku stays unmarked. Don't re-mark picked code as `// ANK`.
- Keep existing `// AY` / `// SY` / `// KMK` / `// AM` / `// EXH` blocks intact when merging, rebasing or cherry-picking; when changing code inside one, wrap your change in a nested `// ANK` block.
- Markers apply to `.sq` queries, `.sqm` migrations (`-- ANK -->` … `-- ANK <--`) and mappers too.

### Internationalization (strings)

| String kind | Module | Resource class | Base folder only |
|-------------|--------|----------------|------------------|
| **Anikku-only** | `i18n-ank/` | **`AMR`** | `i18n-ank/src/commonMain/moko-resources/base/` |
| Mihon (frozen upstream) | `i18n/` | `MR` | `i18n/src/commonMain/moko-resources/base/` |
| TachiyomiSY (frozen upstream) | `i18n-sy/` | `SYMR` | `i18n-sy/src/commonMain/moko-resources/base/` |
| Aniyomi (frozen upstream) | `i18n-aniyomi/` | `AYMR` | `i18n-aniyomi/src/commonMain/moko-resources/base/` |
| Komikku (frozen upstream) | `i18n-kmk/` | `KMR` | `i18n-kmk/src/commonMain/moko-resources/base/` |
| Animiru (frozen upstream) | `i18n-animiru/` | `AMMR` | `i18n-animiru/src/commonMain/moko-resources/base/` |

**Hard rules:**

- **All new strings go to `i18n-ank/`** (`AMR`). Never add Anikku strings to `i18n/`, `i18n-sy/`, `i18n-aniyomi/`, `i18n-kmk/` or `i18n-animiru/`; reuse their existing entries, but only add or change them when syncing upstream.
- **Never** edit non-`base` locale files — Weblate owns translations.
- Inside a `// ANK` block or for Anikku-only behavior, default to **`AMR`** even if nearby code imports `MR`.

**Self-check before finishing:** `git diff` must not add new `<string>` or `<plurals>` entries under non-`base` locales in any `i18n*/src/`.

### Formatting & build verification

**“Build passes” is not enough.** After Kotlin/XML edits, run **in this order** before marking work complete:

```bash
./gradlew spotlessApply    # fix formatting
./gradlew spotlessCheck    # must pass (CI gate)
./gradlew assembleDebug    # or :app:compileDebugKotlin for a faster compile-only check
```

- **Do not** skip `spotlessCheck`. If it fails, run `spotlessApply` and re-run `spotlessCheck`.
- Spotless + ktlint config: `buildSrc/src/main/kotlin/mihon.code.lint.gradle.kts` (Kotlin: ktlint, trim trailing whitespace, end with newline; XML: trim trailing whitespace, end with newline, excluding `**/build/**` and non-`base` locales).

---

## Tech stack

- **UI:** Jetpack Compose + Material 3, Voyager navigation, Coil 3 for images
- **Video:** mpv-android, FFmpeg-kit
- **DI:** Injekt (`uy.kohesive.injekt`)
- **Database:** SQLDelight, SQLCipher encryption
- **Network:** OkHttp 5 with DNS-over-HTTPS, Brotli
- **Serialization:** Kotlinx Serialization (JSON/Protobuf)
- **JS engine:** QuickJS (used by sources)
- **Concurrency:** Kotlin coroutines + Flow for new code; RxJava remains in `source-api` for extension compatibility
- **Toolchain:** JDK 17 in CI, bytecode targets Java 17, Gradle 9.3+, compileSdk 36 (`buildSrc/src/main/kotlin/mihon/buildlogic/AndroidConfig.kt`)

Version catalogs in `gradle/`: `libs.versions.toml`, `kotlinx.versions.toml`, `androidx.versions.toml`, `compose.versions.toml`, `sy.versions.toml`, `aniyomi.versions.toml`.

---

## Module layout

| Module | Purpose |
|--------|---------|
| `app/` | UI (`eu.kanade.*`, `exh/`, `mihon/`), ScreenModels, DI, workers, build variants |
| `domain/` | Use cases in `…/interactor/`, models, repo interfaces |
| `data/` | SQLDelight DB, `*RepositoryImpl` |
| `core:common/` | Network (OkHttp), security, storage, shared utils |
| `core:archive/` | Archive reading |
| `core-metadata/` | Comic-info metadata parsing |
| `source-api/` / `source-local/` | Extension `Source` API + local source |
| `presentation-core/` | Shared Compose components |
| `presentation-widget/` | Home-screen Glance widget |
| `i18n-ank/` | Anikku strings → `AMR` |
| `i18n/` / `i18n-sy/` / `i18n-aniyomi/` / `i18n-kmk/` / `i18n-animiru/` | Upstream strings → `MR` / `SYMR` / `AYMR` / `KMR` / `AMMR` (frozen, see [Internationalization](#internationalization-strings)) |
| `flagkit/` | Country-flag drawables |
| `telemetry/` | Firebase/Crashlytics (noop unless `-Pinclude-telemetry`) |
| `macrobenchmark/` | Macrobenchmark tests (CI-only) |
| `buildSrc/` | Convention plugins (`mihon.*`) and build logic |

Dependency flow: `app` → `domain` → `source-api`; `data` implements `domain` repos. Data flow: `source-api` extensions → `data` repositories → `domain` use cases → ScreenModels → `app` screens.

---

## Architecture

**DI** – Injekt, not Hilt. Register in `AppModule.kt`, `DomainModule.kt`, `KMKDomainModule.kt`, `SYDomainModule.kt` (imported in `App.kt`) via `addSingleton` / `addSingletonFactory`, and `addFactory` for interactors. `injectLazy<T>()` for class-field delegates; `Injekt.get<T>()` for imperative resolution inside functions.

**UI & navigation** – Voyager: `Screen` in `eu.kanade.tachiyomi.ui.*`, composables in `eu.kanade.presentation.*`. State via `rememberScreenModel { … }`; models extend `StateScreenModel<State>`. Use `screenModelScope` for lifecycle-bound coroutines. `launchIO`/`withIOContext` (from `tachiyomi.core.common.util.lang`) run on **GlobalScope** — prefer `screenModelScope` when the work should be tied to the model's lifecycle.

**Activities (not Voyager)** – `MainActivity` (shell), `PlayerActivity` + `PlayerViewModel`, `WebViewActivity`, `UnlockActivity`, OAuth login activities, `DeepLinkActivity`. Player: `PlayerActivity.newIntent(context, animeId, episodeId)`. Web: `WebViewScreen` (Voyager) or `WebViewActivity.newIntent(...)`.

**Domain / data** – One class per operation under `domain/src/main/java/tachiyomi/domain/*/interactor/` (verb names like `GetTracksPerManga`, `HideCategory`; no `*Interactor` suffix). Wire repos in `eu.kanade.domain.DomainModule.kt` (+ `KMKDomainModule`, `SYDomainModule`).

**Source API types** – `SAnime`/`SEpisode` are source-layer interfaces (`source-api`); `Anime`/`Episode` are domain models. Never use source types in domain or UI layers.

**Database** – SQLDelight in `data/src/main/sqldelight/tachiyomi/`. For schema changes:
1. Add a new `migrations/*.sqm` file
2. Update the `.sq` queries
3. Update the `*RepositoryImpl` mapper
4. Regenerate: `./gradlew :data:generateSqlDelightInterface`

**Preferences** – `eu.kanade.domain.*.service.*Preferences`. App preference migrations: `app/src/main/java/mihon/core/migration/migrations/`.

**Images** – Coil 3 (`coil3.*`), configured in `App.kt`. No Glide/Picasso.

**Logging** – Anikku code: `xLogE()` / `xLog()` from `exh.log`. Mihon code: `logcat { }` from `tachiyomi.core.common.util.system`.

---

## Adding an Anikku feature

1. **Interactor:** `domain/src/main/java/tachiyomi/domain/<area>/interactor/MyFeature.kt`
2. **DI:** `addFactory { MyFeature(get()) }` inside a `// ANK` block in `DomainModule.kt`
3. **UI:** ScreenModel + Screen under `app/src/main/java/eu/kanade/tachiyomi/ui/`
4. **Strings:** `i18n-ank/src/commonMain/moko-resources/base/strings.xml`, referenced via `AMR`
5. **Markers:** wrap edits to existing files in `// ANK -->` / `// ANK <--`

Reference: `domain/src/main/java/tachiyomi/domain/category/interactor/HideCategory.kt` and its registration in `DomainModule.kt`. Search `// ANK` to find existing Anikku code.

---

## Build & CI

Build types (`applicationIdSuffix`): `debug` (`.dev`), `release`, `releaseTest` (`.rt`), `foss` (`.foss`), `preview` (`.beta`, CI default), `benchmark` (`.benchmark`).

Gradle `-P` flags (`buildSrc/src/main/kotlin/mihon/buildlogic/BuildConfig.kt`):

| Flag | Effect |
|------|--------|
| `include-telemetry` | Firebase Analytics + Crashlytics |
| `enable-updater` | In-app update checker |
| `disable-code-shrink` | Skip R8 minification |
| `include-dependency-info` | Dependency metadata in APK |

```bash
./gradlew spotlessApply                    # format
./gradlew spotlessCheck                    # CI gate
./gradlew :app:compileDebugKotlin          # compile-only check
./gradlew assembleDebug                    # debug APK, local verification
./gradlew assemblePreview                  # preview (beta) APK, CI equivalent
./gradlew assemblePreview -Pinclude-telemetry -Penable-updater  # full CI build
./gradlew assembleRelease                  # release APK
./gradlew testReleaseUnitTest              # CI unit tests
./gradlew test                             # all unit tests
./gradlew installDebug                     # install to device/emulator
./gradlew :data:generateSqlDelightInterface  # after .sq / .sqm changes
```

**Workflows** (`.github/workflows/`):
- `build_pull_request.yml` – PR validation: dependency review → wrapper validation → `spotlessCheck` → `assemblePreview` → `testReleaseUnitTest` → APK signing (authorized forks)
- `build_push.yml` – push to `master`: full build + signing
- `build_release.yml` – release builds from `v*` tags
- `build_preview.yml`, `build_dispatch_preview.yml` – manual preview builders
- `build_benchmark.yml` – manual benchmark builder

---

## Tests

- **Framework:** JUnit 5 + Kotest + MockK
- **Locations:** `<module>/src/test/java/`, mostly `domain/src/test/` and `app/src/test/`. No broad UI test suite — focus on domain and critical logic.
- **Single class:** `./gradlew :domain:testReleaseUnitTest --tests "*.ClassName"`

---

## Key files

- `App.kt` – Injekt bootstrap, logging setup, Coil initialization
- `MainActivity.kt` – Voyager navigation host
- `app/src/main/java/eu/kanade/tachiyomi/di/AppModule.kt` – core DI
- `app/src/main/java/eu/kanade/domain/DomainModule.kt` – domain interactors
- `buildSrc/src/main/kotlin/mihon/buildlogic/BuildConfig.kt` – `-P` flags; `AndroidConfig.kt` – SDK and Java versions
- `app/build.gradle.kts`, `settings.gradle.kts`
- `CONTRIBUTING.md` – prerequisites and contribution process

---

## Known issues

`ISSUES.md` (repo root) lists problems in Anikku's code that are known but not fixed yet: where each one is, how to hit it, what a fix looks like, and whether upstream (Komikku, Animiru, Mihon, Aniyomi) has fixed it.

- Check it before working on an area it names, and fix an entry there when the work allows it.
- Delete an entry in the same commit that fixes it.
- When a review or your own work finds a problem you won't fix now, add it to `ISSUES.md` instead of leaving it only in a review, a PR or a commit message.
- Put a new entry next to the entries it relates to (the same file or class, then the same feature area or upstream commit), not at the end of the file; only an entry related to none goes last.

---

## Common issues

- **Gradle OOM** – the daemon uses `-Xmx4g` (`gradle.properties`); run `./gradlew --stop` and retry.
- **Spotless failures** – run `spotlessApply`, then `spotlessCheck`.
- **SQLDelight errors** – run `./gradlew :data:generateSqlDelightInterface` after schema changes (see [Architecture](#architecture)).
- **i18n mistakes** – Anikku strings must use `AMR` + `i18n-ank/…/base/`; non-`base` locales are Weblate-managed.
- **Missing `google-services.json`** – a CI secret; builds without `-Pinclude-telemetry` don't need it.
- **First build is slow** – it downloads ~1 GB of dependencies; later builds use the Gradle cache.

---

## Cursor Cloud specific instructions

### Environment

Android SDK installed into `/opt/android-sdk`. JDK 21 pre-installed (compiles to JVM target 17). Export before running Gradle in a fresh shell:

```bash
export ANDROID_HOME=/opt/android-sdk
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
```

### Gotchas

- `local.properties` is `.gitignore`d — recreate if missing.
- No emulator/device on Cloud VM; use `assembleDebug` for verification.
