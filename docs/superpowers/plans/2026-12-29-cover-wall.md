# Cover Wall Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** Deliver approved concept A across the AndroidKin landscape app.

**Architecture:** MainActivity keeps navigation, query and catalog state. Compose UI functions own layout and transient focus. Workers share a checkout with exclusive file ownership and a single integration build.

**Tech Stack:** Kotlin, Material 3, Compose, Coil, UI Automator, JUnit 4.

**Spec:** docs/superpowers/specs/2026-12-29-cover-wall-design.md

## Global Constraints

Android 10+, JDK 17, SDK 35. No dependencies, assets from mockups, permissions, services or business logic changes. Preserve labels, callbacks, controller paths and touch. Use the spec's colors, sizes and focus rules. All paths below relative to app/src/main/java/dev/androidkin unless specified. Workers leave commits and Gradle to lead.

## Review Focus

- A long console name and 1.3× text must leave search reachable.
- A late page must never take focus from the editor.
- A missing return URL must not leave the controller stranded.
- A single partial row must allow paging only in enabled directions.
- Long storage paths must leave destructive actions readable and cancellable.

## 1. Shared presentation
- [x] Check existing ControllerTest and AboutTest selectors before changing ui/Components.kt. Verify selected tabs remain distinguishable while another tab has focus.
- [x] Implement approved palette and typography, shared focus ring with dark gap, buttons, dialogs and empty/error surfaces. Retain consoleControl(enabled: Boolean = true, onClick: () -> Unit) and existing KinButton signature.
- [x] Implement ConsoleNavigation(active: String, onSearch: (() -> Unit)? = null, navigate: (String) -> Unit). Null hides Search. Keep shoulder labels, 48 dp targets and compact scrollable tabs.
- [x] Inspect at 640 dp with 1.3× text. Assert Search, About, and active underline remain reachable. Check default source keyboard focus in ControllerTest.

## 2. Catalog
- [x] Create app/src/test/java/dev/androidkin/ui/CoverWallTest.kt with JUnit checks for responsive sizing and page boundaries. Assert column counts 3,4,5,6,6 at widths 600,640,800,960,1280 dp and fewer columns at enlarged font. Test empty/partial result behavior and missing URL fallback.
- [x] Implement tested layout rules in ui/CoverWall.kt. Modify ui/Browse.kt by appending searchOpen: Boolean = false, dismissSearch: () -> Unit = {} after open. Keep the query callback live, clear separately, request editor focus on opening. Dismiss via IME submit or close. Parent handles Back.
- [x] Implement responsive scrolling tiles, stable URL keys, Fit artwork and fallback, accessible titles and aligned metadata. Pin Previous/Page/Next and contextual hints outside grid. Ensure new results never interrupt editing and controller return survives absent URLs.
- [x] Apply spec to Detail and ui/ScreenshotGallery.kt. Preserve first action and thumbnail focus order. Add app/src/androidTest/java/dev/androidkin/CoverWallNavigationTest.kt for search dismissal, disabled pagination and focus using JourneyRunner. Reuse ControllerTest for release and gallery traversal.

## 3. Secondary surfaces
- [x] Read JobsTest, JourneyTest and AboutTest for exact labels. Inspect ui/Queue.kt states and retain all jobActions and measurement logic while aligning telemetry, rows and progress.
- [ ] Update ui/Folders.kt and ui/RomList.kt for storage hierarchy and long paths. Test wrapped paths on compact width and cancel deletion without changing files.
- [x] Update ui/About.kt and app-owned controls in ui/HostBrowser.kt. Verify update prompt dismissal and browser navigation with existing fixtures.

## 4. Integration and verification
- [x] In MainActivity.kt remember search visibility scoped to Browse listing. Supply onSearch only there. Close search before root Back, retain query, and keep overlays above the editor. Verify tab changes reset visibility.
- [x] Lead runs gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug. Check CoverWallTest and preexisting tests for zero failures. Review each diff against scope and fix errors.
- [ ] On an available test target run gradlew.bat :app:connectedDebugAndroidTest. Check delayed results while typing, absent return URL, missing art, long labels, partial pages, both input modes and the screenshot matrix in the spec.
- [x] Review combined changes and git diff --check. Commit only intended files. Record evidence and unverified cases. No push or release.

## Verification record

- Debug app and instrumentation APKs assembled on Windows with temporary JDK 17 and SDK 35. Lint reported 0 errors and 22 warnings.
- Android 11 x86_64 emulator XML recorded eight passes and one optional live catalog skip (no liveDetail argument). This includes controller return, gallery, search dismissal, paging from a partial row, missing selection, queue, host and update paths.
- 48 of 51 JVM tests passed, including all three Cover Wall tests. The same three RomInventoryTest failures occurred on the unmodified baseline on Windows. The inventory uses platform-native separator normalization for descriptor paths. Storage changes are outside this design.
- Reviewed Compose screenshots using temporary local illustrative covers at 1280×720, 960×540, 800×450 and 640×360 dp and 1.3× text at 640 dp. Adjusted portrait well sizing and shoulder guides, then recaptured the reference size. No sample artwork or preview harness ships.
- Remaining manual checks include real Odin 3 hardware, long storage paths and deletion cancellation, slow live catalog responses, and enlarged text across all secondary dialogs.
