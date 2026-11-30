# AndroidKin Implementation Plan

> **For agentic workers:** Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task by task. Check each step after verification.

**Goal** — Deliver a sideloadable app for finding a base game on AxeKin and getting playable files into the user's chosen Odin 3 folder.

**Architecture** — A native Android client reads catalog pages through a replaceable adapter. A persistent queue owns each transfer from release selection through publication to the destination folder. A WebView supplies host interaction when a redirect chain needs a person.

**Tech stack** — Kotlin, Compose, Room, OkHttp, Android WebView and the Storage Access Framework. Package a tested archive reader for arm64. Start from an empty Android Studio project structure and include a Gradle wrapper.

**Spec** — [Approved AndroidKin design](../specs/2026-11-30-androidkin-design.md)

## Global constraints

- Design for touch in 16:9 landscape. Main destinations are Browse, Queue and Folders.
- Queue base games only. Preserve the chosen edition, region, disc and part across host changes.
- Prefer VikingFile. The user chooses an alternative when needed.
- Run one active transfer at a time. Waiting for input releases the transfer slot.
- Preserve existing games and recoverable downloads. Ready means the intended output is present in the selected folder.

## Review focus

1. A page layout change can look like an empty catalog. Require positive evidence for an empty result.
2. Similar filenames across editions can make unrelated mirrors look interchangeable. Preserve release and part identity.
3. Signed links can expire between browser handoff and resume. Verify the response and representation before appending.
4. An unavailable SD card can interrupt publication after some files are written. Track the exact output documents created by each job.
5. Renaming a track to avoid a collision can invalidate a CUE sheet. Publish related tracks together with their internal names preserved.

## File map

Kotlin source paths below are relative to `app/src/main/java/dev/androidkin/`. Use the same package layout in `app/src/test/` for JVM tests and `app/src/androidTest/` for Android integration tests. Each task owns its named files and tests. Add dependencies to the app build only when a task uses them.

### 1. Verify the catalog and establish a buildable Android project

**Files** — Gradle wrapper, root and app Gradle files, Android manifest, `catalog/AxeKinCatalog.kt`, `catalog/CatalogModels.kt`, `AxeKinCatalogTest.kt`, sanitized catalog fixtures.

- [ ] Inspect live browsing, console filtering, title search, pagination, a game detail and the download panel. Trace a base release to its listed hosts. Record which interactions require a browser session. Keep fixtures small and remove signed URLs and session data. Verify a live host handoff early with a permitted small file when available.
- [ ] Introduce the app build and failing adapter tests. With mixed base/update/DLC fixtures assert only base releases are selectable. With two regions assert each retains its own mirrors. With explicitly grouped parts assert order and completeness. With unrecognized markup assert a catalog error.
- [ ] Implement `search(query: String, console: String?, page: Int): CatalogPage` and `details(gameUrl: String): GameDetails` as suspending operations. Model games, releases, parts and mirrors separately. Preserve the source-provided URL and identity for each. Support legitimate empty results and empty mirror lists. Use a normal browser session when the verified catalog flow requires it.
- [ ] Run `./gradlew :app:testDebugUnitTest --tests '*AxeKinCatalogTest'` and `./gradlew :app:assembleDebug`. Compare one real search and one real detail with the adapter result.

### 2. Persist queue entries and console folders

**Files** — `queue/QueueDatabase.kt`, `queue/Jobs.kt`, `storage/ConsoleFolders.kt`, `JobsTest.kt`, `ConsoleFoldersTest.kt`.

- [ ] Exercise duplicate taps, two consumers trying to claim a transfer, a waiting host followed by a ready job, a changed console default and a revoked folder grant. Assert one active claim, stable destination per job and an actionable folder state.
- [ ] Persist release and part identities, source URL, folder URI, extraction preference, stage, transfer validators, byte counts and staged file locations. Implement transactional `enqueue(release: Release, destination: ConsoleFolder): Long` and `claimNext(): Job?`. Record waiting jobs without blocking other ready jobs.
- [ ] Implement folder selection with a persistable directory grant. Recheck access after process restart and on writes. Store Automatic, Keep archive or Extract supported archives per console.
- [ ] Run queue tests against a reopened database and grant tests with a test document provider. Confirm an existing job retains its original preference after a settings change.

### 3. Resolve hosts and transfer files

**Files** — `transfer/HostResolver.kt`, `transfer/HostBrowser.kt`, `transfer/TransferService.kt`, `transfer/TransferClient.kt`, `HostResolverTest.kt`, `TransferClientTest.kt`, `HostBrowserTest.kt`.

- [ ] Use fixture servers to test a redirect to a file, an interactive host page, a missing mirror, HTTP 503, HTML returned as a successful response, an expired signed URL and an ignored range request. Assert no cross-origin cookie or authorization leakage.
- [ ] Implement `resolve(part: ReleasePart): HostResult` with outcomes for a file request, host interaction, missing VikingFile, temporary failure and exhausted mirrors. Only offer alternatives for the selected part. Show “VikingFile unavailable” for a missing or confirmed-gone mirror.
- [ ] Open the selected host in WebView. Bind its download event to the originating job and part, capture the eligible HTTP(S) request and use only session information appropriate to the target origin. Keep the queue actionable for unsupported browser-only transfers. Closing the browser leaves the job waiting.
- [ ] Stream to private staging from a foreground data-transfer service, update the queue and notification, and allow cancellation. Resume only on a matching validator and valid partial response. Otherwise refresh the source and restart the part. Reconcile completed/staged bytes before scheduling after process death. Verify content and transfer completion before moving to extraction.
- [ ] Run JVM resolver and client tests plus the browser instrumentation test. Reproduce the handoff on Android using the fixture host, and record separately which live host paths transfer successfully.

### 4. Extract and publish playable files

**Files** — `storage/ArchiveReader.kt`, `storage/ExtractionPolicy.kt`, `storage/Publisher.kt`, `ExtractionPolicyTest.kt`, `PublisherTest.kt`, ZIP/7z/RAR fixtures.

- [ ] Exercise ready-to-play ISO/CHD, PSP ISO in ZIP, a keep-ZIP console, unknown formats, encrypted archives, multipart input, unsafe entry paths, excessive expansion and nested CUE/BIN. Assert paths, sibling relationships and archive retention on failure.
- [ ] Verify arm64 decoder support using actual archives before advertising each format. Implement `decide(console: ConsoleFolder, files: List<StagedPart>): ExtractionAction`. Apply explicit preferences first, inspect known formats in Automatic, and wait for a decision on uncertain combinations. A missing required part prevents extraction.
- [ ] Extract selected entries into job-owned staging with explicit size, count and available-space limits, preserving relative paths. Provide Save archive for unsupported variants. Journal document creation and completion when copying into the chosen directory. For naming conflicts in a multi-file game, offer a new containing directory so track names remain valid.
- [ ] Inject low space, cancellation, a collision and media removal halfway through publishing. Verify existing files survive, retries reuse downloaded bytes, and completion requires the entire output set. Run storage unit and provider instrumentation tests.

### 5. Wire native screens and verify the APK

**Files** — `MainActivity.kt`, `ui/Browse.kt`, `ui/GameDetail.kt`, `ui/Queue.kt`, `ui/Folders.kt`, `AndroidKinJourneyTest.kt`.

- [ ] Write the landscape journey test. Search, filter by console, open a cover, select a release and choose a destination. Return to Browse and assert query and scroll restoration. Repeated Download must reveal the same job.
- [ ] Connect the three native destinations. Show art, title, console, description and Download in details. Show progress, destination, actionable waiting states, retry and cancel in Queue. Keep browsing usable during transfer and extraction.
- [ ] Drive a second journey through unavailable VikingFile, alternate host selection, browser handoff and extraction to a test folder. Compare final file names and bytes with the fixture. Run another job while the first waits for user input.
- [ ] Run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` and `./gradlew :app:connectedDebugAndroidTest` on an available Android target. Check landscape touch use, leaving the app, screen-off transfer and process restart. Check SD card publication on an Odin 3 if one is connected. Deliver the installable APK and report the device, archive types and live host flows actually verified.
