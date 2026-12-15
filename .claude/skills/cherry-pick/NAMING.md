# Naming map: upstream names and their Anikku names

The same code often has a different name in Anikku. Komikku writes for manga, Animiru and Aniyomi for anime, and
Anikku mixes both by layer. The `cherry-pick` and `cherrypick-log` skills use this map to find where an upstream file,
class, method, column, preference key or string lives here, so a change isn't called missing, picked twice, or put in
the wrong file.

Checked against Anikku `d0deb6cc14`, Komikku `d8119342ea` (2026-12-11), Animiru `ad57b21e19` (2026-12-14) and Aniyomi
`97414446b8` (2026-09-14, archived).

## How to use it

1. Look the upstream name up here: `grep -n '<name>' .claude/skills/cherry-pick/NAMING.md`.
2. Not listed: find the layer in [section 1](#1-which-names-each-layer-uses), translate the words with
   [section 2](#2-word-map), and apply the path rules of [section 3](#3-files).
3. **Confirm the result before using it.** The map is an index, not proof, and both sides keep moving:
   - a file: `git ls-tree HEAD -- <path>`, or `git ls-tree -r --name-only HEAD | grep -i '<name>'`
   - a name: `git grep -n '<name>' HEAD`
   - still nothing: search for a distinctive line, constant or string of the change instead of its name
     (`git grep -n -F '<line>' HEAD`). Only then call it missing.
4. When a pick or a review turns up a rename that isn't here, or an entry that is wrong, fix this file
   ([section 10](#10-keeping-the-map-current)).

Paths are shortened:

| Short | Full path |
|-------|-----------|
| `EKT/` | `app/src/main/java/eu/kanade/tachiyomi/` |
| `EKP/` | `app/src/main/java/eu/kanade/presentation/` |
| `EKD/` | `app/src/main/java/eu/kanade/domain/` |
| `TD/` | `domain/src/main/java/tachiyomi/domain/` |
| `MD/` | `domain/src/main/java/mihon/domain/` |
| `SRC/` | `source-api/src/commonMain/kotlin/eu/kanade/tachiyomi/` |
| `SQL/` | `data/src/main/sqldelight/tachiyomi/data/` |

## 1. Which names each layer uses

Find the layer first: the same word is right in one layer and wrong in the next. "Same" means the upstream name
applies as it is.

| Layer | Anikku uses | From Komikku | From Animiru / Aniyomi |
|-------|-------------|--------------|------------------------|
| Files, packages and classes in `app`, `domain`, `data`, `presentation-*` | Manga / Chapter / read | same | translate |
| Domain model fields, repository and interactor methods | `mangaId`, `chapterNumber`, `read`, `lastPageRead` | same | translate |
| Player (`EKT/ui/player/`), `Downloader`, `Download.anime` / `.episode` | anime / episode | translate (Komikku has the reader) | same, except for [the episode's fields](#the-players-episode) |
| Seasons and fillermarks | anime / season | no counterpart | same |
| Source API | anime, in `SRC/animesource/`; `SRC/source/` holds aliases, except for [a few](#source-api) | translate, and edit the `animesource` file | same |
| SQLDelight tables, columns and queries | anime / episode, plural tables | translate | singular tables and prefixed columns since 2026-10 ([section 6](#6-sqldelight)) |
| Trackers: DB `Track` model, DTOs, API classes, status constants | anime | translate | same |
| Trackers: `Tracker` / `BaseTracker` interface, domain `Track` | Manga / Chapter / read | same | translate |
| Backup models | classes Manga / Chapter, **fields** anime / episode | translate the fields | translate the classes |
| Constants (`Manga.EPISODE_*`, notification, intent and `LibraryPreferences` constants) | anime / episode | translate | mostly same |
| Preference property names | Manga / Chapter / read | same | translate |
| Preference **keys** | mixed | differ, look up ([section 7](#7-preference-keys)) | differ, look up |
| String resources | `AYMR` / `AMR` anime keys | replace `MR` / `SYMR` / `KMR` manga keys ([section 8](#8-strings)) | `AMMR.am_*` works here, `AYMR` is preferred |

Anikku had anime names everywhere until `78bd0fe6d3` (Refactor back to Manga/Chapter, 2025-04-19), so Anikku commits
older than that use Animiru's names.

### Aliases that compile and still go wrong

Aliases keep both families compiling, so a wrong name often isn't a build error:

- **Files that only hold a typealias.** Upstream's path exists here, but the code is elsewhere. Git merges the pick
  into the stub, or conflicts with it. Put the change into the real file:

  | Upstream path (a stub here) | Real file |
  |-----------------------------|-----------|
  | `TD/anime/model/Anime.kt` | `TD/manga/model/Manga.kt` |
  | `TD/anime/interactor/GetAnime.kt` | `TD/manga/interactor/GetManga.kt` |
  | `TD/episode/model/Episode.kt` | `TD/chapter/model/Chapter.kt` |
  | `TD/episode/model/EpisodeUpdate.kt` | `TD/chapter/model/ChapterUpdate.kt` |
  | `TD/episode/interactor/GetEpisode.kt` | `TD/chapter/interactor/GetChapter.kt` |
  | `TD/episode/interactor/GetEpisodesByAnimeId.kt` | `TD/chapter/interactor/GetChaptersByMangaId.kt` |
  | `TD/episode/interactor/UpdateEpisode.kt` | `TD/chapter/interactor/UpdateChapter.kt` |
  | `EKD/episode/model/Episode.kt` | `EKD/chapter/model/Chapter.kt` |
  | `EKT/data/database/models/Episode.kt` | `EKT/data/database/models/Chapter.kt` |
  | `SRC/source/**`, except `MetadataMangasPage` | `SRC/animesource/**` ([section 3](#source-api)) |

- **Read-only alias members.** They compile when read, not in `copy()`, a constructor or a named argument, and a new
  field needs adding to the real member: `Chapter.animeId`, `.episodeNumber`, `.seen`, `.lastSecondSeen`,
  `.totalSeconds`; `Track.animeId`, `.lastEpisodeSeen`, `.totalEpisodes`; `UpdatesWithRelations.animeId`,
  `.episodeId`; `MergedMangaReference.animeId`, `.animeSourceId`, `.animeUrl`, `.downloadEpisodes`;
  `Manga.unseenFilterRaw`. The other way round: `Download.manga`, `.chapter` (the real ones are `anime`, `episode`).
- **Source API overrides.** `getMangaDetails`, `getChapterList`, `getSearchManga`, `getMangaUrl` and the like are
  extension functions here. An `override` or a new member goes on the anime name ([section 5](#source-api-methods)).
- **Strings and preference keys.** Any string is a valid key: a wrong one shows manga wording or resets the setting.

## 2. Word map

| Anime word | Manga word | Notes |
|------------|------------|-------|
| `anime`, `animes` | `manga`, `mangas` | `MyAnimeList` and `AniList` are proper names |
| `episode`, `EP` | `chapter`, `C` | see the caution below |
| `seen`, `unseen` | `read`, `unread` | `markAsSeen` ↔ `markAsRead` |
| `watching`, `rewatching`, `plan to watch` | `reading`, `rereading`, `plan to read` | |
| `lastSecondSeen`, `totalSeconds` | `lastPageRead`, `totalPages` | `totalPages` is an Anikku field; Komikku's chapter has none |
| `lastSeen`, `seenAt` | `lastRead`, `readAt` | |
| `player`, `video`, `hoster` | `reader`, `page` | different code, port by hand |

**A `chapter` in the player is a chapter of the video, never an episode.** `ChapterUtils`, `ChaptersSheet`,
`CurrentChapter` and the mpv `chapters` have the same names on both sides. Never translate them.

## 3. Files

### Animiru to Anikku

Translate the words in the folder and in the file name: `EKT/ui/anime/AnimeScreen.kt` is
`EKT/ui/manga/MangaScreen.kt`, `EKP/anime/components/EpisodeDownloadIndicator.kt` is
`EKP/manga/components/ChapterDownloadIndicator.kt`. Sometimes only one of the two changes:
`EKP/anime/EpisodeOptionsDialogScreen.kt` is `EKP/manga/EpisodeOptionsDialogScreen.kt`.

Season files keep their names and folders, with these exceptions: `GetAnimeWithEpisodesAndSeasons` is
`GetMangaWithChaptersAndSeasons` in `TD/manga/interactor/`, `MigrateSeasonSelectViewModel` is a `ScreenModel`, and
`SeasonAnime.kt` and `SeasonDisplayMode.kt` are in another folder (below). `RemoteAnimeSeasonUpdate` and
`SAnimeSeasonUpdate` have no counterpart here.

Animiru also restructured its code in 2026. A commit older than the one in the last column still uses the older name,
which is the one Anikku has. Dates in this file are commit dates (`git log --format=%cd`).

| Animiru now | Anikku | Since |
|-------------|--------|-------|
| `*ViewModel` (screens, not the player) | `*ScreenModel` | `8fbb0c8c78`, 2026-08-23 |
| `*Worker` (`LibraryUpdateWorker`, `BackupCreateWorker`, `BackupRestoreWorker`, `DownloadWorker`, `DelayedTrackingUpdateWorker`) | `*Job` | `5988ac108a`, 2026-10-24 |
| `AnimeRoute` and the other `*Route` in `core/navigation/` | the Voyager `Screen` (`MangaScreen`) | `9d02fb942d`, 2026-12-10 |
| Metro DI: `AppGraph`, `appGraph`, `metroViewModel` | Injekt: `AppModule.kt`, `DomainModule.kt`, `Injekt.get`, `rememberScreenModel` | `42656e3411`, 2026-09-04 |
| `viewModelScope` (outside the player) | `screenModelScope` | `8fbb0c8c78` |
| `database.…` queries in repositories | `handler.await { … }`, `handler.subscribeToList { … }` (`DatabaseHandler`) | `5988ac108a` |
| `MaterialSymbols.Rounded` | `Icons.Outlined`, `Icons.Default` | |
| `ExtensionStore*` | `ExtensionRepo*` ([below](#extension-stores-and-repos)) | `8fbb0c8c78` |
| `UpsertTrack`, `upsertTrack` | `InsertTrack`, `insertTrack` | `5988ac108a` |
| `source-api/src/main/kotlin/` | `source-api/src/commonMain/kotlin/` | `bf2b64bb28`, 2026-08-11 |
| `source-local/src/main/kotlin/` | `source-local/src/androidMain/kotlin/` or `commonMain` | `bf2b64bb28` |
| `domain/src/main/java/animiru/domain/player/` | `EKT/ui/player/` | `22ebf4cca1`, 2026-08-12 |
| `EKT/ui/player/mpv/` | `EKT/ui/player/` | `5df4dd3208`, 2026-07-07 |

Files the word rules don't find:

| Animiru | Anikku |
|---------|--------|
| `domain/src/main/java/animiru/domain/player/service/PlayerPreferences.kt` and the other `*Preferences.kt` there | `EKT/ui/player/settings/PlayerPreferences.kt` and so on |
| `domain/src/main/java/animiru/domain/player/model/PlayerEnums.kt` | `EKT/ui/player/PlayerEnums.kt` |
| `domain/src/main/java/animiru/domain/player/interactor/TrackSelect.kt` | `EKT/ui/player/domain/TrackSelect.kt` |
| `domain/src/main/java/animiru/domain/player/model/VideoTrack.kt`, `EKT/ui/player/mpv/MPVModels.kt` | `EKT/ui/player/PlayerModels.kt` |
| `EKT/ui/player/mpv/MPVPlayer.kt` | `EKT/ui/player/AniyomiMPVView.kt` |
| `EKT/ui/player/components/ChaptersSheet.kt`, `QualitySheet.kt` | `EKT/ui/player/controls/components/sheets/` |
| `EKT/ui/player/components/CurrentChapter.kt`, `BrightnessOverlay.kt` | `EKT/ui/player/controls/components/` |
| `EKT/ui/player/components/EpisodeItem.kt` | inside `EKT/ui/player/controls/components/dialogs/EpisodeListDialog.kt` |
| `EKT/ui/player/controls/SkipIntroControls.kt` | inside `EKT/ui/player/controls/BottomRightPlayerControls.kt` |
| `EKT/ui/player/SaveImageNotifier.kt` | `EKT/ui/reader/SaveImageNotifier.kt` |
| `cast/` module, `EKT/ui/player/cast/**` | `EKT/ui/player/CastManager.kt`, `EKT/ui/player/cast/**` (a different implementation, port by hand) |
| `app/src/main/java/animiru/feature/cast/CastProxyServer.kt`, `CastProxyServerService.kt` | `EKT/util/LocalHttpServer.kt`, `LocalHttpServerService.kt` (a different implementation too) |
| `EKT/data/connection/**`, `EKD/connection/**`, `EKT/ui/setting/connection/**` | `EKT/data/connections/**`, `EKD/connections/**`, `EKT/ui/setting/connections/**` |
| `EKT/data/connection/Connection.kt` | `EKT/data/connections/ConnectionsService.kt` |
| `EKT/data/connection/discord/DiscordRPCExternalAsset.kt`, `DiscordWebSocket.kt` | `EKT/data/connections/discord/RPCExternalAsset.kt`, `DiscordWebsocket.kt` |
| `EKP/anime/components/AnimeImagesDialog.kt` | `EKP/manga/components/MangaCoverDialog.kt` |
| `EKT/ui/anime/AnimeImageViewModel.kt` | `EKT/ui/manga/MangaCoverScreenModel.kt` |
| `EKT/data/coil/AnimeImageFetcher.kt` | `EKT/data/coil/MangaCoverFetcher.kt` |
| `EKP/anime/components/ItemHeader.kt` | `EKP/manga/components/ChapterHeader.kt` |
| `EKP/components/FloatingActionAddButton.kt` | `EKP/category/components/CategoryFloatingActionButton.kt` |
| `EKT/util/episode/EpisodeGetNextUnseen.kt` | `EKT/util/chapter/ChapterGetNextUnread.kt` |
| `TD/episode/service/EpisodeSort.kt` | `TD/chapter/service/ChapterSort.kt` |
| `EKT/util/ReaderPageImageView.kt` | `EKT/ui/reader/viewer/ReaderPageImageView.kt` |
| `domain/src/main/java/aniyomi/domain/anime/model/SeasonAnime.kt`, `SeasonDisplayMode.kt` | the same names in `domain/src/main/java/aniyomi/domain/anime/` |
| `core/common/src/main/kotlin/aniyomi/core/common/torrent/**` (no counterpart for `bencode/`) | `core/common/src/main/java/eu/kanade/tachiyomi/torrentServer/**` |
| `EKT/data/torrent/service/TorrentServerService.kt` | `EKT/data/torrentServer/service/TorrentServerService.kt` |
| `TorrentPreferences` | `TorrentServerPreferences` |
| `EKT/util/storage/StorageUtil.kt` | `EKT/util/StorageUtil.kt` |
| `EKT/ui/storage/StorageViewModel.kt` | `EKT/ui/storage/MangaStorageScreenModel.kt` |
| `app/src/main/java/mihon/core/migration/migrations/MigrationUtils.kt` | `app/src/main/java/mihon/core/migration/MigrateUtils.kt` |
| `gradle/build-logic/**`, `gradle/mihon.versions.toml`, `gradle/libs.versions.toml` | [below](#build-files-and-version-catalogs) |
| drawables `animated_*.xml` | `anim_*.xml` |
| `baseline-profile/` | `macrobenchmark/` |

No counterpart here: `EKT/data/player/service/HttpServerService.kt`, which runs a source's own `HttpServer`. It isn't
`LocalHttpServerService`, which serves files to a cast device.

### Komikku to Anikku

Komikku's paths in `app`, `domain` and `data` apply as they are, except for these:

| Komikku | Anikku |
|---------|--------|
| `SQL/mangas.sq` | `SQL/animes.sq` |
| `SQL/chapters.sq` | `SQL/episodes.sq` |
| `SQL/manga_sync.sq` | `SQL/anime_sync.sq` |
| `SQL/mangas_categories.sq` | `SQL/animes_categories.sq` |
| `SQL/extension_store.sq` | `SQL/extension_repos.sq` (another schema) |
| `EKT/data/track/anilist/dto/ALManga.kt`, `ALAddManga.kt`, `ALMangaMetadata.kt` | `ALAnime.kt`, `ALAddAnime.kt`, `ALAnimeMetadata.kt` |
| `EKT/data/track/kitsu/dto/KitsuAddManga.kt`, `KitsuMangaMetadata.kt` | `KitsuAddAnime.kt`, `KitsuAnimeMetadata.kt` |
| `EKT/data/track/myanimelist/dto/MALManga.kt` | `MALAnime.kt` |
| `EKT/data/track/shikimori/dto/SMManga.kt`, `SMAddMangaResponse.kt` | `SMAnime.kt`, `SMAddAnimeResponse.kt` |
| `EKD/manga/interactor/SetMangaViewerFlags.kt` | `EKD/anime/interactor/SetAnimeViewerFlags.kt` |
| `TD/manga/interactor/GetMangaWithChapters.kt` | `TD/manga/interactor/GetMangaWithChaptersAndSeasons.kt` |
| `TD/chapter/model/NoChaptersException.kt` | `TD/episode/model/NoEpisodesException.kt` |
| `TD/source/model/SourceWithCount.kt` | `TD/source/model/SourceWithIds.kt` |
| `domain/src/main/java/eu/kanade/tachiyomi/extension/model/Extension.kt` | `EKT/extension/model/Extension.kt` |
| `app/src/main/shortcuts.xml` | `app/shortcuts.xml` |
| `ic_download_chapter_24dp.xml` | `ic_download_item_24dp.xml` |
| `gradle/build-logic/**`, `gradle/mihon.versions.toml`, `gradle/libs.versions.toml` | [below](#build-files-and-version-catalogs) |

No counterpart here: the Kavita, Komga, Suwayomi and MangaUpdates trackers, and the MangaDex and E-Hentai code.
Komikku's `UpdateMangaFromRemote` (since `d972c02ce2`, 2026-07-10) and Animiru's `UpdateAnimeFromRemote` aren't here
either: Anikku still uses `UpdateManga` and `SyncChaptersWithSource`.

#### Source API

| Komikku (`SRC/source/`) | Anikku (`SRC/animesource/`) |
|-------------------------|------------------------------|
| `Source.kt` | `AnimeSource.kt` |
| `CatalogueSource.kt` | `AnimeCatalogueSource.kt` |
| `ConfigurableSource.kt` | `ConfigurableAnimeSource.kt` |
| `SourceFactory.kt` | `AnimeSourceFactory.kt` |
| `UnmeteredSource.kt` | `UnmeteredSource.kt` |
| `model/SManga.kt`, `model/SMangaImpl.kt` | `model/SAnime.kt`, `model/SAnimeImpl.kt` |
| `model/SChapter.kt`, `model/SChapterImpl.kt` | `model/SEpisode.kt`, `model/SEpisodeImpl.kt` |
| `model/MangasPage.kt` | `model/AnimesPage.kt` |
| `model/Filter.kt`, `model/FilterList.kt` | `model/AnimeFilter.kt`, `model/AnimeFilterList.kt` |
| `model/UpdateStrategy.kt` | `model/AnimeUpdateStrategy.kt` |
| `online/HttpSource.kt` | `online/AnimeHttpSource.kt` |
| `online/ParsedHttpSource.kt` | `online/ParsedAnimeHttpSource.kt` |
| `online/ResolvableSource.kt` | `online/ResolvableAnimeSource.kt` |
| `PreferenceScreen.kt` | `PreferenceScreen.kt` |

Anikku's `SRC/source/` has a file with an alias for most of these, and two kinds of real code:
- `model/MangasPage.kt` also holds SY's class `MetadataMangasPage`. A change to that class stays in that file.
- `Source.kt`, `CatalogueSource.kt`, `ConfigurableSource.kt`, `online/HttpSource.kt` and `online/ResolvableSource.kt`
  also hold the extension functions with the manga names. A renamed or new manga method may need one there too.

`RaisedSearchMetadata` (`source-api/src/commonMain/kotlin/exh/metadata/metadata/`) is SY's gallery metadata in
Komikku. Here it is an alias of `RankedSearchMetadata`, which only holds a rank.

No counterpart here: `model/Page.kt`, `model/SMangaUpdate.kt`, `PagePreviewSource.kt`, and SY's source interfaces in
`online/` (`MetadataSource.kt`, `LoginSource.kt`, `FollowsSource.kt` and so on).

#### Reader and player

Same role, different code: check whether the change makes sense for video, and port it by hand.

| Komikku | Anikku |
|---------|--------|
| `EKT/ui/reader/ReaderActivity.kt` | `EKT/ui/player/PlayerActivity.kt` |
| `EKT/ui/reader/ReaderViewModel.kt` | `EKT/ui/player/PlayerViewModel.kt` |
| `EKT/ui/reader/loader/ChapterLoader.kt` | `EKT/ui/player/loader/EpisodeLoader.kt` |
| `EKT/ui/reader/setting/ReaderPreferences.kt` | `EKT/ui/player/settings/PlayerPreferences.kt` |
| `EKP/reader/ChapterListDialog.kt` | `EKT/ui/player/controls/components/dialogs/EpisodeListDialog.kt` |
| `EKP/reader/ReaderContentOverlay.kt` | `EKT/ui/player/controls/components/BrightnessOverlay.kt` |
| `EKP/more/settings/screen/SettingsReaderScreen.kt` | `EKP/more/settings/screen/player/` |

#### Extension stores and repos

Komikku (since `da7ee11bb3`, 2026-07-08) and Animiru replaced extension repos with extension stores. Anikku still has
repos, with another table and another backup field.

| Komikku / Animiru | Anikku |
|-------------------|--------|
| `MD/extension/**` (`ExtensionStore`, `ExtensionStoreRepository`, `GetExtensionStores`) | `MD/extensionrepo/**` (`ExtensionRepo`, `ExtensionRepoRepository`, `GetExtensionRepo`) |
| `AddExtensionStore`, `RemoveExtensionStore` | `CreateExtensionRepo`, `DeleteExtensionRepo` |
| `UpdateExtensionStores`, `GetExtensionStoreCountAsFlow` | `UpdateExtensionRepo`, `GetExtensionRepoCount` |
| `ExtensionStoreService`, `ExtensionStoresBackupCreator` | `ExtensionRepoService`, `ExtensionRepoBackupCreator` |
| `ExtensionStoresScreen`, `ExtensionStoresScreenModel` | `ExtensionReposScreen`, `ExtensionReposScreenModel` |
| `BackupExtensionStore`, `backupExtensionStores`, `ExtensionStoreRestorer` | `BackupExtensionRepos`, `backupExtensionRepo`, `ExtensionRepoRestorer` |
| `indexUrl`, `signingKey` | `baseUrl`, `signingKeyFingerprint` |

#### Build files and version catalogs

Komikku (`09569d23e8`, 2026-12-03, and `593094c5c7`, 2026-12-04) and Animiru (`b056df37c4`, 2026-05-27) merged most
version catalogs into one and moved the build logic. A dependency update is often here already, in another file and
under another alias, so search the `gradle/*.toml` files for the artifact (`androidx.paging`), not the alias.

| Komikku / Animiru | Anikku |
|-------------------|--------|
| `gradle/libs.versions.toml`, `libs.androidx.compose.*` | `gradle/compose.versions.toml`, `compose.*` |
| `gradle/libs.versions.toml`, the other `libs.androidx.*` | `gradle/androidx.versions.toml`, `androidx.*` (a few in `gradle/libs.versions.toml`) |
| `gradle/libs.versions.toml`, `libs.kotlin.*`, `libs.kotlinx.*` | `gradle/kotlinx.versions.toml`, `kotlinx.*` |
| `android-*` and `java` versions in `gradle/mihon.versions.toml` | `buildSrc/src/main/kotlin/mihon/buildlogic/AndroidConfig.kt` |
| `gradle/build-logic/src/main/kotlin/mihon/gradle/**` | `buildSrc/src/main/kotlin/mihon/buildlogic/**` |
| `PluginAndroidApplication.kt`, `PluginAndroidLibrary.kt`, `PluginAndroidTest.kt` | `mihon.android.application.gradle.kts`, `mihon.library.gradle.kts`, `mihon.benchmark.gradle.kts` in `buildSrc/src/main/kotlin/` |
| `PluginComposeAndroid.kt` | `mihon.library.compose.gradle.kts`, `mihon.android.application.compose.gradle.kts` |
| `PluginSpotless.kt` | `mihon.code.lint.gradle.kts` |
| `alias(mihonx.plugins.android.library)` | `id("mihon.library")` |

### Aniyomi to Anikku

Aniyomi keeps an anime and a manga copy of most files. Anikku has one copy, so drop the `entries/`, `items/`, `anime/`
or `manga/` folder and the `Anime` / `Manga` infix. Take the anime copy's change.

| Aniyomi | Anikku |
|---------|--------|
| `…/entries/anime/AnimeX.kt`, `…/entries/manga/MangaX.kt` | `…/manga/MangaX.kt` |
| `…/entries/components/EntryX.kt`, `ItemX.kt` | `…/manga/components/MangaX.kt`, `ChapterX.kt` |
| `…/items/episode/EpisodeX.kt`, `…/items/chapter/ChapterX.kt` | `…/chapter/ChapterX.kt` |
| `…/items/season/**` | `…/season/**` |
| `EKT/ui/browse/anime/migration/anime/season/**` | `EKT/ui/browse/migration/season/**` |
| `EKT/data/download/anime/AnimeDownloadManager.kt` | `EKT/data/download/DownloadManager.kt` |
| `EKT/extension/anime/AnimeExtensionManager.kt`, `util/AnimeExtensionLoader.kt` | `EKT/extension/ExtensionManager.kt`, `util/ExtensionLoader.kt` |
| `EKT/ui/library/anime/AnimeLibraryScreenModel.kt` | `EKT/ui/library/LibraryScreenModel.kt` |
| `TD/category/anime/interactor/GetAnimeCategories.kt` | `TD/category/interactor/GetCategories.kt` |
| `TD/track/anime/interactor/GetAnimeTracks.kt`, `InsertAnimeTrack.kt` | `TD/track/interactor/GetTracks.kt`, `InsertTrack.kt` |
| `TD/source/anime/service/AnimeSourceManager.kt` | `TD/source/service/SourceManager.kt` |
| `TD/library/anime/LibraryAnime.kt` | `TD/library/model/LibraryManga.kt` |
| `AnimeDatabaseHandler`, `MangaDatabaseHandler` | `DatabaseHandler` |
| `data/src/main/sqldelightanime/dataanime/**` | `data/src/main/sqldelight/tachiyomi/data/**` |
| `core/common/src/main/java/**` | `core/common/src/main/kotlin/**`, except the torrent code |
| `core/common/src/main/java/aniyomi/core/common/torrent/**` | `core/common/src/main/java/eu/kanade/tachiyomi/torrentServer/**` |

Also: `ItemCover` is `MangaCover`, `EntryDownloadDropdownMenu` is `DownloadDropdownMenu`, `EntryScreenConstants` is
`MangaScreenConstants`, `ItemHeader` is `ChapterHeader`, `AnimeTrackSearch` is `TrackSearch`, `BackupAnimeTracking` is
`BackupTracking`, `StubAnimeSource` is `StubSource`, `LocalAnimeSource` is `LocalSource`. Season files keep the
`anime/` folder without `entries/` (`EKP/entries/anime/SeasonSettingsDialog.kt` is
`EKP/anime/SeasonSettingsDialog.kt`).

## 4. Classes

The classes follow their file (section 3). These are the ones a pick meets most:

| Animiru / Aniyomi | Anikku |
|-------------------|--------|
| `Anime`, `AnimeUpdate` (aliases here) | `Manga`, `MangaUpdate` |
| `Episode`, `EpisodeUpdate` (aliases here) | `Chapter`, `ChapterUpdate` |
| `LibraryAnime` | `LibraryManga` |
| `AnimeRepository`, `EpisodeRepository` | `MangaRepository`, `ChapterRepository` |
| `UpdateAnime` | `UpdateManga` |
| `NetworkToLocalAnime` | `NetworkToLocalManga` |
| `SyncEpisodesWithSource` | `SyncChaptersWithSource` |
| `SetSeenStatus` | `SetReadStatus` |
| `SetAnimeEpisodeFlags`, `SetAnimeDefaultEpisodeFlags` | `SetMangaChapterFlags`, `SetMangaDefaultChapterFlags` |
| `GetNextEpisodes` | `GetNextChapters` |
| `GetAnimeWithEpisodesAndSeasons` | `GetMangaWithChaptersAndSeasons` |
| `AnimeCover`, `AnimeNotesScreen` | `MangaCover`, `MangaNotesScreen` |
| `BackupAnime`, `BackupEpisode`, `AnimeBackupCreator`, `AnimeRestorer` | `BackupManga`, `BackupChapter`, `MangaBackupCreator`, `MangaRestorer` |

Anikku classes that keep an anime name outside the player, seasons and the source API: `SetAnimeViewerFlags`,
`SelectAnimeDialog`, `EpisodeOptionsDialogScreen`, `NoEpisodesException`, `EpisodeDetails`, `getEpisodeSort`.

## 5. Methods, fields and constants

### Domain fields and methods, Animiru to Anikku

Komikku's names apply as they are.

| Animiru | Anikku |
|---------|--------|
| `animeId`, `episodeId` | `mangaId`, `chapterId` |
| `seen`, `lastSecondSeen`, `totalSeconds` | `read`, `lastPageRead`, `totalPages` |
| `episodeNumber`, `episodeFlags` | `chapterNumber`, `chapterFlags` |
| `lastEpisodeSeen`, `totalEpisodes` (domain `Track`) | `lastChapterRead`, `totalChapters` |
| `totalCount`, `seenCount`, `unseenCount` (`LibraryAnime`) | `totalChapters`, `readCount`, `unreadCount` |
| `episodeFetchedAt`, `lastSeen` (`LibraryAnime`) | `chapterFetchedAt`, `lastRead` |
| `seenAt` (history) | `readAt` |
| `animeTitle`, `episodeName` | `mangaTitle`, `chapterName` |
| `favoriteAt` (since `3ac7eac0fb`, 2026-10-14) | `favorite`, `dateAdded`, `favoriteModifiedAt` |
| `title`, `author`, `artist` (in the `Anime` constructor and `copy`) | `ogTitle`, `ogAuthor`, `ogArtist` and so on (SY's custom info) |
| `awaitWithSeen`, `subscribeWithSeen` | `awaitWithRead`, `subscribeWithRead` |
| `getNextUnseen` | `getNextUnread` |
| `getAnimeBySource` (`AnimeRepository`) | `getMangaBySourceId` |
| `updateName`, `updateFlags`, `updateHidden`, `updateAllOrders` (`CategoryRepository`) | `updatePartial(CategoryUpdate(…))` |
| `UpdateCustomInfo`, `AnimeCustomUpdate` (since `27ba6ca197`, 2026-10-14) | `SetCustomMangaInfo`, `CustomMangaInfo` (a JSON file, not the database) |
| `LibrarySort.Type.LastSeen`, `UnseenCount`, `TotalEpisodes`, `LatestEpisode`, `EpisodeFetchDate` | `LastRead`, `UnreadCount`, `TotalChapters`, `LatestChapter`, `ChapterFetchDate` |
| `EpisodeSwipeAction`, `ToggleSeen` | `ChapterSwipeAction`, `ToggleRead` |
| `EpisodeDownloadAction` | `ChapterDownloadAction` |

**The types differ too**, since Animiru's `5988ac108a` (2026-10-24). Its dates (`lastUpdate`, `nextUpdate`,
`dateFetch`, `dateUpload`, `startDate`, …) are `Instant` or `Instant?`; Anikku's are `Long` epoch milliseconds, with 0
for "none", so a picked `!= null` becomes `!= 0L`. `seenAt` is an `Instant?` there and `readAt` a `Date?` here.
`lastSecondSeen` and `totalSeconds` are `Int` there; `lastPageRead` and `totalPages` are `Long` here. Both count
milliseconds.

### The player's episode

Anikku's player holds the database model `EKT/data/database/models/Episode.kt` (an alias of `Chapter` there), with
snake_case fields. Animiru's had the same one until `5988ac108a` (2026-10-24), and now uses the domain `Episode`:

| Animiru (player) | Anikku (player) |
|------------------|-----------------|
| `lastSecondSeen`, `totalSeconds` (`Int`) | `last_second_seen`, `total_seconds` (`Long`) |
| `episodeNumber` (`Double`) | `episode_number` (`Float`) |
| `animeId`, `sourceOrder`, `dateFetch` | `anime_id`, `source_order`, `date_fetch` |

`toDomainEpisode()` and `toDbEpisode()` convert between the two. Don't import the domain `Episode` into the player to
make a pick compile.

### Download methods

`DownloadManager` mixes both families, so check each method:

| Komikku | Animiru | Anikku |
|---------|---------|--------|
| `downloadChapters` | `downloadEpisodes` | both: `downloadChapters`, `downloadEpisodes` |
| `isChapterDownloaded` | `isEpisodeDownloaded` | both: `isChapterDownloaded`, `isEpisodeDownloaded` |
| `enqueueChaptersToDelete`, `deletePendingChapters` | `enqueueEpisodesToDelete`, `deletePendingEpisodes` | `enqueueEpisodesToDelete`, `deletePendingEpisodes` |
| `deleteChapters`, `deleteManga` | `deleteEpisodes`, `deleteAnime` | `deleteChapters`, `deleteManga` |
| `renameManga`, `renameChapter` | `renameAnime`, `renameEpisode` | `renameManga`, `renameChapter` |
| `getChaptersToDelete` | `getEpisodesToDelete` | `getChaptersToDelete` |
| `buildPageList` | `buildVideo` | `buildVideo` |
| `queueChapters`, `downloadChapter` (`Downloader`) | `queueEpisodes`, `downloadEpisode` | `queueEpisodes`, `downloadEpisode` |

### Source API methods

| Komikku | Anikku and Animiru |
|---------|--------------------|
| `getMangaDetails`, `mangaDetailsRequest`, `mangaDetailsParse` | `getAnimeDetails`, `animeDetailsRequest`, `animeDetailsParse` |
| `getChapterList`, `chapterListRequest`, `chapterListParse` | `getEpisodeList`, `episodeListRequest`, `episodeListParse` |
| `getPageList` | `getVideoList` (and `getHosterList`) |
| `getImageUrl` | `getVideoUrl` |
| `getPopularManga`, `getSearchManga` | `getPopularAnime`, `getSearchAnime` |
| `popularMangaRequest`, `searchMangaRequest` | `popularAnimeRequest`, `searchAnimeRequest` |
| `getMangaUrl`, `getChapterUrl` | `getAnimeUrl`, `getEpisodeUrl` |
| `prepareNewChapter` | `prepareNewEpisode` |

### Trackers

| Where | Komikku | Anikku |
|-------|---------|--------|
| DB `Track` (`EKT/data/database/models/Track.kt`) | `manga_id`, `last_chapter_read`, `total_chapters` | `anime_id`, `last_episode_seen`, `total_episodes` |
| DB `Track` | `started_reading_date`, `finished_reading_date` | `started_watching_date`, `finished_watching_date` |
| Status constants | `READING`, `PLAN_TO_READ`, `REREADING` | `WATCHING`, `PLAN_TO_WATCH`, `REWATCHING` |
| API classes | `addLibManga`, `updateLibManga`, `findLibManga`, `getLibManga` | `addLibAnime`, `updateLibAnime`, `findLibAnime`, `getLibAnime` |
| API classes | `getMangaMetadata`, `getMangaDetails` | `getAnimeMetadata`, `getAnimeDetails` |
| DTO fields | `num_chapters` | `num_episodes` |

The `Tracker` interface keeps Komikku's names, `getMangaMetadata` and `TrackMangaMetadata` included, so an Animiru
change to it is translated:

| Animiru | Anikku |
|---------|--------|
| `getWatchingStatus`, `getRewatchingStatus` | `getReadingStatus`, `getRereadingStatus` |
| `didWatchEpisode` | `didReadChapter` |
| `hasSeenEpisodes` | `hasReadChapters` |
| `setRemoteLastEpisodeSeen` | `setRemoteLastChapterRead` |

Two signatures differ: `register(item, anime: Anime)` takes Animiru's argument (Komikku's is `mangaId: Long`), and
`getScoreList()` returns Komikku's `ImmutableList<String>` (Animiru's returns a `List<String>`).

### Constants

| Komikku | Anikku |
|---------|--------|
| `Manga.CHAPTER_*` (`CHAPTER_SHOW_UNREAD`, `CHAPTER_SHOW_READ`, `CHAPTER_UNREAD_MASK`, `CHAPTER_SORTING_NUMBER`) | `Manga.EPISODE_*` (`EPISODE_SHOW_UNSEEN`, `EPISODE_SHOW_SEEN`, `EPISODE_UNSEEN_MASK`, `EPISODE_SORTING_NUMBER`) |
| `MANGA_NON_COMPLETED`, `MANGA_HAS_UNREAD`, `MANGA_NON_READ`, `MANGA_OUTSIDE_RELEASE_PERIOD` (`LibraryPreferences`) | `ANIME_NON_COMPLETED`, `ANIME_HAS_UNSEEN`, `ANIME_NON_SEEN`, `ANIME_OUTSIDE_RELEASE_PERIOD` |
| `CHANNEL_NEW_CHAPTERS`, `ID_NEW_CHAPTERS`, `GROUP_NEW_CHAPTERS` (`Notifications`) | `CHANNEL_NEW_EPISODES`, `ID_NEW_EPISODES`, `GROUP_NEW_EPISODES` |
| `ID_DOWNLOAD_CHAPTER_PROGRESS`, `ID_DOWNLOAD_CHAPTER_ERROR` | `ID_DOWNLOAD_EPISODE_PROGRESS`, `ID_DOWNLOAD_EPISODE_ERROR` |
| `ACTION_MARK_AS_READ`, `ACTION_OPEN_CHAPTER`, `ACTION_DOWNLOAD_CHAPTER` (`NotificationReceiver`) | `ACTION_MARK_AS_SEEN`, `ACTION_OPEN_EPISODE`, `ACTION_DOWNLOAD_EPISODE` |
| `EXTRA_MANGA_ID`, `EXTRA_CHAPTER_ID`, `EXTRA_CHAPTER_URL` | `EXTRA_ANIME_ID`, `EXTRA_EPISODE_ID`, `EXTRA_EPISODE_URL` |
| `MANGA_EXTRA`, `SHORTCUT_MANGA` (`Constants`) | `ANIME_EXTRA`, `SHORTCUT_ANIME` |
| `INTENT_SEARCH` (`MainActivity`; Animiru's name too) | `INTENT_ANIMESEARCH` |

`NotificationReceiver`'s functions keep Komikku's names (`markAsReadPendingBroadcast`, `downloadChapters`).

### Backups

Field names in the code; the stored format uses the `ProtoNumber`, see [section 9](#9-same-name-different-value).

| Komikku | Anikku |
|---------|--------|
| `BackupManga.chapters`, `.chapterFlags` | `.episodes`, `.episodeFlags` |
| `BackupChapter.read`, `.lastPageRead`, `.chapterNumber` | `.seen`, `.lastSecondSeen`, `.episodeNumber` |
| `BackupTracking.lastChapterRead`, `.totalChapters` | `.lastEpisodeSeen`, `.totalEpisodes` |
| `BackupTracking.startedReadingDate`, `.finishedReadingDate` | `.startedWatchingDate`, `.finishedWatchingDate` |

## 6. SQLDelight

Repository methods keep Komikku's names (`MangaRepository.getMangaById`); only the queries inside `*RepositoryImpl`
use anime names: `episodesQueries.update(animeId = chapterUpdate.mangaId, seen = chapterUpdate.read, …)`.

| Komikku | Animiru (since `5988ac108a`) | Anikku |
|---------|------------------------------|--------|
| `mangas` | `anime` | `animes` |
| `chapters` | `episode` | `episodes` |
| `manga_sync` | `anime_track` | `anime_sync` |
| `mangas_categories` | `anime_category` | `animes_categories` |
| `categories` | `category` | `categories` |
| `excluded_scanlators` | `excluded_scanlator` | `excluded_scanlators` |
| `mangasQueries`, `chaptersQueries`, `manga_syncQueries` | `animeQueries`, `episodeQueries`, `anime_trackQueries` | `animesQueries`, `episodesQueries`, `anime_syncQueries` |

Each `.sq` file is named after its table (Animiru's `anime_track.sq` is `anime_sync.sq`, `custom_button.sq` is
`custom_buttons.sq`, `source.sq` is `sources.sq`).

Columns:

| Komikku | Animiru (since `5988ac108a`) | Anikku |
|---------|------------------------------|--------|
| `_id` | `id` | `_id` |
| `source` | `source_id` | `source` |
| `manga_id`, `chapter_id` | `anime_id`, `episode_id` | `anime_id`, `episode_id` |
| `read` | `user_seen` | `seen` |
| `last_page_read` | `user_last_second_seen` | `last_second_seen` |
| none | `state_total_seconds` | `total_seconds` |
| `chapter_number` | `remote_episode_number` | `episode_number` |
| `source_order` | `remote_order` | `source_order` |
| `chapter_flags` | `user_episode_flags` | `episode_flags` |
| `viewer` | `user_player_flags` | `viewer` |
| `favorite`, `date_added`, `favorite_modified_at` | `user_favorite_at` | `favorite`, `date_added`, `favorite_modified_at` |
| `last_update`, `next_update` | `state_episode_last_update`, `state_episode_next_update` | `last_update`, `next_update` |
| none | `remote_background` | `background_url` |
| `thumbnail_url` | `remote_cover` | `thumbnail_url` |
| `calculate_interval` | `state_episode_fetch_interval` | `calculate_interval` |
| `last_read` (history) | `seen_at` | `last_seen` |
| `time_read` (history) | none | `time_watch` |
| `sync_id` (tracks) | `tracker_id` | `sync_id` |
| `remote_id`, `remote_url` (tracks) | `remote_id`, `remote_url` | `remote_id`, `remote_url` |
| `sort` (categories) | `order` | `sort` |
| `last_chapter_read`, `total_chapters` (tracks) | `last_episode_seen`, `total_episodes` | `last_episode_seen`, `total_episodes` |

The other columns of Animiru's `anime` and `episode` tables only gained a prefix: `remote_` (from the source), `user_`
(set by the user) or `state_` (kept by the app). Drop it: `remote_title` is `title`, `user_notes` is `notes`,
`state_initialized` is `initialized`. Its other tables have no prefixes. No counterpart here: `remote_memo` and
`state_thumbnail_last_modified_at`. The `user_custom_*` columns hold what Anikku keeps in a file
(`CustomMangaInfo`).

Queries translate word by word: `getMangaById` is `getAnimeById`, `getChaptersByMangaId` is `getEpisodesByAnimeId`,
`getMergedChaptersByMangaId` is `getMergedEpisodesByAnimeId`, `removeChaptersWithIds` is `removeEpisodesWithIds`,
`getReadDuration` is `getWatchDuration`. The merged table's columns do too: `info_manga` is `info_anime`,
`get_chapter_updates` is `get_episode_updates`, `download_chapters` is `download_episodes`, `manga_url` is
`anime_url`.

## 7. Preference keys

A key is data on the user's device. **Keep Anikku's key** when a pick touches a preference Anikku has: an upstream key
compiles, then silently resets the setting, or logs trackers out. Look at the line in Anikku's `*Preferences.kt`
before taking upstream's.

Anikku's preferences are functions: `fun showHiddenCategories() = …`, read as `showHiddenCategories().get()`. Komikku
(since `c8aa208df1`, 2026-12-03) and Animiru (since `16bbdcf389`, 2026-03-30) have properties:
`val showHiddenCategories: Preference<Boolean> = …`, read as `showHiddenCategories.get()`. Add the parentheses to a
picked line, and write a new preference as a function.

| Property in Anikku | Komikku key | Animiru key | Anikku key |
|--------------------|-------------|-------------|------------|
| `trackUsername(id)`, `trackPassword(id)` | `pref_mangasync_username_`, `…_password_` | `pref_animesync_username_`, `…_password_` | `pref_mangasync_username_`, `…_password_` |
| `autoUpdateTrack` | `pref_auto_update_manga_sync_key` | `pref_auto_update_anime_sync_key` | `pref_auto_update_manga_sync_key` |
| `autoUpdateTrackOnMarkRead` | `pref_auto_update_manga_on_mark_read` | `pref_auto_update_anime_on_mark_seen` | `pref_auto_update_manga_on_mark_read` |
| `removeAfterReadSlots` | `remove_after_read_slots` | `remove_after_seen_slots` | `remove_after_read_slots` |
| `removeAfterMarkedAsRead` | `pref_remove_after_marked_as_read_key` | `pref_remove_after_marked_as_seen_key` | `pref_remove_after_marked_as_read_key` |
| `removeExcludeCategories` | `remove_exclude_categories` | Komikku's | `remove_exclude_anime_categories` |
| `autoDownloadWhileReading` | `auto_download_while_reading` | `auto_download_while_watching` | `auto_download_while_watching` |
| `downloadNewChapters` | `download_new` | `download_new_episode` | `download_new_episode` |
| `downloadNewUnreadChaptersOnly` | `download_new_unread_chapters_only` | `download_new_unseen_episodes_only` | `download_new_unread_episodes_only` |
| `downloadNewChapterCategories` | `download_new_categories` | Komikku's | `download_new_anime_categories` |
| `autoUpdateMangaRestrictions` | `library_update_manga_restriction` | `library_update_anime_restriction` | `library_update_manga_restriction` |
| `defaultCategory` | `default_category` | Komikku's | `default_anime_category` |
| `lastUsedCategory` | `last_used_category` | Komikku's | `last_used_anime_category` |
| `updateCategories` | `library_update_categories` | Komikku's | `animelib_update_categories` |
| `sortingMode` | `library_sorting_mode` | Komikku's | `animelib_sorting_mode` |
| `randomSortSeed` | `library_random_sort_seed` | Komikku's | `library_random_anime_sort_seed` |
| `portraitColumns`, `landscapeColumns` | `pref_library_columns_portrait_key`, `…_landscape_key` | Komikku's | `pref_animelib_columns_portrait_key`, `…_landscape_key` |
| `filterUnread` (`LibraryPreferences`) | `pref_filter_library_unread_v2` | `pref_filter_library_unseen_v2` | `pref_filter_animelib_unread_v2` |
| `filterUnread` (`UpdatesPreferences`) | `pref_filter_updates_unread` | `pref_filter_updates_unseen` | `pref_filter_updates_unread` |
| the other library filters | `pref_filter_library_*_v2` | Komikku's | `pref_filter_animelib_*_v2` |
| `unreadBadge` | `display_unread_badge` | `display_unseen_badge` | `display_unread_badge` |
| `showContinueReadingButton` | `display_continue_reading_button` | `display_continue_watching_button` | `display_continue_reading_button` |
| `updateMangaTitles` | `pref_update_library_manga_titles` | `pref_update_library_anime_titles` | `pref_update_library_manga_titles` |
| `hideMissingChapters` | `pref_hide_missing_chapter_indicators` | `pref_hide_missing_episode_indicators` | `pref_hide_missing_chapter_indicators` |
| `markDuplicateReadChapterAsRead` | `mark_duplicate_read_chapter_read` | `mark_duplicate_seen_episode_seen` | `mark_duplicate_read_chapter_read` |
| `swipeToStartAction`, `swipeToEndAction` | `pref_chapter_swipe_end_action`, `…_start_action` | Anikku's | `pref_episode_swipe_end_action`, `…_start_action` |
| `filterChapterByRead` | `default_chapter_filter_by_read` | Anikku's | `default_episode_filter_by_seen` |
| `filterChapterByDownloaded`, `filterChapterByBookmarked` | `default_chapter_filter_by_downloaded`, `…_bookmarked` | Anikku's | `default_episode_filter_by_downloaded`, `…_bookmarked` |
| `sortChapterBySourceOrNumber` | `default_chapter_sort_by_source_or_number` | Anikku's | `default_episode_sort_by_source_or_number` |
| `sortChapterByAscendingOrDescending` | `default_chapter_sort_by_ascending_or_descending` | `default_episode_sort_by_ascending_or_descending` | `default_chapter_sort_by_ascending_or_descending` |
| `displayChapterByNameOrNumber` | `default_chapter_display_by_name_or_number` | `default_episode_display_by_name_or_number` | `default_chapter_display_by_name_or_number` |
| `showHiddenCategories` | `hide_hidden_categories` | `hidden_categories` (`hideHiddenCategoriesSettings`, **the opposite value**) | `show_hidden_categories` |
| `sortTagsForLibrary` | `sort_tags_for_library` | none | `sort_anime_tags_for_library` |
| `groupLibraryBy`, `groupLibraryUpdateType` | `group_library_by`, `group_library_update_type` | Komikku's | `group_anime_library_by`, `group_anime_library_update_type` |
| `disabledSources` | `hidden_catalogues` | Komikku's | `hidden_anime_catalogues` |
| `pinnedSources` | `pinned_catalogues` | Komikku's | `pinned_anime_catalogues` |
| `lastUsedSource` | `last_catalogue_source` | Komikku's | `last_anime_catalogue_source` |
| `hideInLibraryItems` | `browse_hide_in_library_items` | Komikku's | `browse_hide_in_anime_library_items` |
| `relatedMangas` | `related_mangas` | none | `related_animes` |
| `migrationPrioritizeByChapters` | `migration_prioritize_by_chapters` | `migration_prioritize_by_episodes` | `migration_prioritize_by_chapters` |
| `downloadFillermarkedEpisodes` | none | `pref_no_download_fillermarked` | `pref_allow_download_fillermarked` |
| `preserveWatchingPosition` (reader: `preserveReadingPosition`) | `eh_preserve_reading_position` | Anikku's | `pref_preserve_watching_position` |
| `folderPerAnime`, `skipSeen` (reader: `folderPerManga`, `skipRead`) | `create_folder_per_manga`, `skip_read` | none | `create_folder_per_anime`, `skip_seen` |
| `playerVolumeValue` | none | `player_volume_value_v2` (`Int`) | `player_volume_value` (`Float`) |
| the trackers in `TorrentServerPreferences` | none | `pref_torrserver_tackers` | `pref_torrent_trackers` |

In the Animiru column, "Komikku's" and "Anikku's" mean Animiru uses that column's key. Animiru's property names are
the anime ones (`autoUpdateTrackOnMarkSeen`, `downloadNewUnseenEpisodesOnly`). The `_exclude` twin of a category key
follows the same pattern. The sync settings (`EKD/sync/SyncPreferences.kt`), the connection logins
(`EKD/connections/service/ConnectionsPreferences.kt`) and the rest of the `related_mangas` settings also have anime
keys here. Aniyomi's keys are mostly Anikku's; its `overrideSubsASS` (`pref_override_subtitles_ass`, a `Boolean`) is
the enum `pref_override_subtitles_ass_enum` here. A key in neither the table nor this paragraph was the same when the
map was checked, but still compare the lines.

## 8. Strings

Komikku's manga strings still exist in Anikku's frozen modules, so **they compile and show "chapter", "manga" or
"read" in the app**. Replace them; Anikku's key is mostly the same key with the words of section 2, in `AYMR` first,
then `AMR`. Find it by its English text: `git grep -n -i '<text>' HEAD --
'i18n-aniyomi/src/commonMain/moko-resources/base' 'i18n-ank/src/commonMain/moko-resources/base'`. A dot in an XML name
is an underscore in code: `am.action_mark_as_seen` is `AMMR.strings.am_action_mark_as_seen`.

| Komikku | Anikku |
|---------|--------|
| `MR.manga` | `AYMR.entries` |
| `MR.chapters`, `MR.unread` | `AYMR.episodes`, `AYMR.unseen` |
| `MR.reading`, `MR.plan_to_read`, `MR.repeating` | `AYMR.watching`, `AYMR.plan_to_watch`, `AYMR.repeating_anime` |
| `MR.action_mark_as_read`, `MR.action_mark_as_unread` | `AYMR.action_mark_as_seen`, `AYMR.action_mark_as_unseen` |
| `MR.action_filter_unread` | `AYMR.action_filter_unseen` |
| `MR.action_bookmark`, `MR.action_remove_bookmark` | `AYMR.action_bookmark_episode`, `AYMR.action_remove_bookmark_episode` |
| `MR.action_show_manga`, `MR.action_view_chapters` | `AYMR.action_show_anime`, `AYMR.action_view_episodes` |
| `MR.action_sort_last_read`, `MR.action_sort_unread_count` | `AYMR.action_sort_last_seen`, `AYMR.action_sort_unseen_count` |
| `MR.action_display_unread_badge` | `AMR.action_display_unseen_badge` |
| `MR.no_chapters_error`, `MR.page_list_empty_error` | `AYMR.no_episodes_error`, `AYMR.video_list_empty_error` |
| `MR.chapter_error`, `MR.chapter_paused` | `AYMR.download_error`, `AYMR.download_paused` |
| `MR.missing_chapters` | `AYMR.missing_items` |
| `MR.notification_new_chapters`, `MR.channel_new_chapters` | `AYMR.notification_new_episodes`, `AMR.channel_new_episodes` |
| `MR.snack_add_to_library` | `AYMR.snack_add_to_anime_library` |
| `MR.download_ahead_info`, `MR.tracking_info` | `AYMR.download_ahead_info_anime`, `AMR.tracking_info_anime` |
| `MR.pref_remove_after_read`, `MR.pref_remove_after_marked_as_read` | `AMR.pref_remove_after_watching`, `AMR.pref_remove_after_marked_as_seen` |
| `MR.pref_reset_viewer_flags` | `AMR.pref_reset_player_flags` |
| `MR.second_to_last` to `MR.fifth_to_last` | `AMR.second_to_last_episode` to `AMR.fifth_to_last_episode` |
| `MR.extensionStores` | `MR.label_extension_repos` |
| `SYMR.sync_on_chapter_read` | `AMR.sync_on_episode_seen` |
| `SYMR.dedupe_most_chapters` | `AMR.dedupe_most_episodes` |
| `KMR.pref_manga_info` | `AMR.pref_anime_info` |

A swapped key is a rename, so the line needs no ANK marker, like Anikku's existing ones.

**A picked string with manga wording and no anime version yet:** keep upstream's entry in its own module, add the anime
version to `i18n-ank/…/base/strings.xml` under upstream's key with its words translated, and use that one (`AMR`) in
the code.

A suffix marks the anime version of a string whose key has no manga word: `_anime` (`tracking_info_anime`),
`_episode`, or `_Episodes` (`migrationConfigScreen_prioritizeByChaptersTitle_Episodes`).

Animiru's `AMMR.am_<key>` (from its Mihon merges) is mostly in `i18n-animiru/` here and compiles. Where Anikku's line
has the same string from `AYMR` or `AMR`, keep Anikku's.

## 9. Same name, different value

Never copy these numbers or values from upstream:

| What | Komikku / Animiru | Anikku |
|------|-------------------|--------|
| MyAnimeList status (`MyAnimeList.kt`) | `WATCHING` 1, `PLAN_TO_WATCH` 6, `REWATCHING` 7 | 11, 16, 17 |
| AniList status (`Anilist.kt`) | 1, 5, 6 | 11, 15, 16 |
| Kitsu status (`Kitsu.kt`) | 1, 5 | 11, 15 |
| `Manga.EPISODE_SORTING_NUMBER`, `_UPLOAD_DATE`, `_ALPHABET`, `_MASK` | Komikku: `0x100`, `0x200`, `0x300`, `0x300` | `0x200`, `0x400`, `0x600`, `0x600` (the lower bits are fillermarks) |
| `ID_NEW_EPISODES`, `ID_DOWNLOAD_EPISODE_ERROR` (`Notifications`) | -301, -202 | -1301, -204 |
| `Backup.backupManga`, `.backupCategories`, `.backupSources` | Komikku: `ProtoNumber` 1, 2, 101; Animiru (`backupAnime`): 3, 4, 103 | 3, 4, 103 |
| Extension repos in `Backup` | `backupExtensionStores`: Komikku 106, Animiru 107 | `backupExtensionRepo` 107 (106 is `backupExtensions`) |
| `EXTENSION_FEATURE`, `METADATA_*` (`ExtensionLoader.kt`) | Komikku: `tachiyomi.extension`, `tachiyomi.extension.*`; newer ones `tachiyomix.*`, in Animiru `aniyomix.*` | `tachiyomi.animeextension`, `tachiyomi.animeextension.*` |
| Database files (`AppModule.kt`, `CbzCrypto.DATABASE_NAME`) | Komikku: `tachiyomi.db`, `tachiyomiEncrypted.db` | `tachiyomi.animedb`, `tachiyomiEncrypted.animedb` |
| `LOCAL_SOURCE_PATH` (`StorageManager.kt`) | Komikku: `local` | `localanime` |
| `MAX_FILE_NAME_BYTES` (`DiskUtil.kt`) | 240 | 250 |
| `LibraryGroup.UNGROUPED` | 4 | 5 (4 is `BY_TAG`) |
| `GetRemoteManga.QUERY_POPULAR`, `.QUERY_LATEST` | `eu.kanade.domain.source.interactor.*` | `eu.kanade.domain.source.anime.interactor.*` |
| `INTENT_ANIMESEARCH` (also in `AndroidManifest.xml`) | Komikku: `eu.kanade.tachiyomi.SEARCH` | `eu.kanade.tachiyomi.ANIMESEARCH` |
| `SHORTCUT_HISTORY` (also in `app/shortcuts.xml`) | `eu.kanade.tachiyomi.SHOW_RECENTLY_READ`, in Animiru `…_SEEN` | `eu.kanade.tachiyomi.SHOW_RECENTLY_WATCH` |
| Queue warning thresholds (`Downloader.kt`) | 15 per source, 30 in all | 10, 20 |
| Tracker search and page URLs (`AnilistApi.kt`, `KitsuApi.kt`) | Komikku: `/manga/`, `kind:manga` | `/anime/`, `kind:anime` |
| Update restriction values (`LibraryPreferences`) | Komikku: `manga_ongoing`, `manga_fully_read` | `anime_ongoing`, `anime_fully_seen` |
| Tracker client IDs and login redirects (`anikku://…`), Discord IDs and images, repo signatures, help links, application IDs, `versionCode`, migration numbers | each app's own | Anikku's own |

## 10. Keeping the map current

- Add a rename when a pick or a review needed it and neither this map nor the word map gave it. Put it in the table it
  belongs to; skip anything the word map and the path rules already produce.
- Correct an entry that no longer matches when you find one, for example after Anikku takes over extension stores.
- The change never goes into a pick's commit. In a cherry-pick it stays uncommitted with the review fixes, for a commit
  of its own (`chore(skills): …`); in a log review it stays uncommitted unless the user asks for a commit.
- After an upstream restructures its code, note the commit and its date as in section 3: picks from before it use the
  older name.
