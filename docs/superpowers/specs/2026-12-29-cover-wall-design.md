# AndroidKin Cover Wall

Selected direction A • 29 December 2026 • Design for approval

## Intent and boundaries

Make AndroidKin feel like a polished console storefront on a landscape Odin 3. The user selected the large cover grid, dark surfaces and obvious controller focus. Carry that visual language through the whole app. The following dimensions, compact behavior and secondary screens are design proposals.

Keep Android 10+, Kotlin, Jetpack Compose, Material 3, Coil, current navigation and native folder picker. Preserve all catalog, release, storage, transfer, update and browser behavior. No new services, permissions, art downloads beyond the current catalog, dependencies or bundled mockup assets. The illustrative Steam titles, sizes and banner do not ship.

## Approaches

- **A · Cover Wall, selected.** Six covers across at the reference size give a recognizable shelf and four-way navigation. More vertical scrolling than today's 108 dp minimum grid is intentional.
- **B · Spotlight.** A full-width scene gives one game more presence but requires landscape art and slows scanning across rows.
- **C · Library index.** A text list makes file comparisons quick but only one large cover is visible.

## Reference and responsive layout

The 1280 × 720 preview is a visual reference in pixels. Compute from available Compose dp after system insets. Maintain these regions in order.

    AndroidKin        L1   Browse   Queue   Folders   About   R1        Search
    Catalog                                                     All consoles
    [ cover ]   [ cover ]   [ cover ]   [ cover ]   [ cover ]   [ cover ]
    Game title  ...
    Console  Size
    [ next row, scrolling within the remaining space                       ]
    Previous    Page 1    Next                     D-pad Move   A Details   B Back

- Use symmetric gutters near 3.2% of width, rounded to 4 dp and clamped to 16–40 dp. Use 16 dp gaps at 960 dp and up, 12 below. Target six columns at 960–1280 dp, five at 800–959, four at 640–799 and three below. For larger widths add columns to keep art near 180–200 dp. At high font scales reduce column count to fit labels. Never assume 1280 physical pixels means 1280 dp.
- Reference heights at 1280 dp are 80 dp navigation, 84 dp catalog controls and 64 dp footer. At heights below 540 dp shrink these to 48 dp each, use compact titles and reduce vertical padding. At short heights constrain art height to leave the title and metadata visible for one row when possible. Let rows scroll fully into view. Keep controls at least 48 dp high. Allow controls to reflow or scroll at enlarged text sizes.
- Use a flat charcoal canvas #101317, raised surface #1B2026, separator #30363E, primary text #F4F7FA, secondary #B5BEC9 and mint #85EFCC. Reserve semantic warning colors for actual errors and destructive actions with explicit text. System sans, weights 400–600, section titles 24–32 sp, game names 16–18 sp, controls 14–16 sp, metadata 12–14 sp with aligned figures. Use 4 dp spacing increments and 8 dp corners. No glow, persistent motion or heavy card frames.
- Preserve the AndroidKin name and existing cartridge identity. Center tabs where space allows. Underline the active tab and draw a separate focus ring on whichever control has focus. Show shoulder guides in controller mode. Search belongs at the trailing edge on Browse. Activating it reveals the current editable search field in the catalog row, with clear and dismiss actions. Retain query and results on dismissal, show an active query summary, and allow reopening. At compact widths hide the wordmark before sacrificing controls, keep tabs horizontally scrollable and use a labeled magnifier for Search. Keep the existing console chooser accessible while searching.
- Covers use portrait 2:3 wells with Fit on a quiet surface for square or wide artwork. Keep the cartridge fallback for missing or failed images. Reserve inset space for a 3 dp mint focus ring with a 4 dp dark gap around the art. Tint the focused title mint. Maintain identical tile bounds across focus changes. Use two aligned title lines with ellipsis and the full title in semantics. Console abbreviations and optional size share a baseline, with size protected from truncation. No fabricated metadata.
- Move Previous, page number and Next from the final grid item into a stationary footer outside the scrolling grid. Keep current enablement and callbacks. Show contextual controller hints only when applicable, hide them first on narrow screens or touch input. Hints are never extra focus stops. During initial load, error and empty states keep search and filter reachable, omit stale pagination and preserve retry and catalog session actions.

## Interaction contract

- D-pad moves spatially between tiles without wrap. Up from the first row reaches the controls. Down from the last row reaches enabled paging controls. Provide a reachable path to the footer from incomplete rows. Disabled controls skip focus. A opens the focused item. Touch opens directly without requiring selection. Use one clickable semantic parent per tile with its title discoverable by UI Automator.
- Start controller browsing on the first available game. Avoid stealing focus while editing or when async results arrive. Keep the existing grid state and URL identity on detail return, restoring focus after layout in controller mode. If the game vanishes, fall back to a valid tile or search. New pages start at the top. L1/R1 retain existing tab switching and modal guards. B closes the innermost overlay or keyboard before leaving its parent. Preserve the existing root Back behavior.
- Focus is visible against mint primary actions too, using a dark separation gap. Press feedback may scale to 98% over 90 ms. Avoid layout shifts, delayed navigation and animation-dependent focus.

## Other surfaces

- Detail keeps a fitted cover at roughly one third width and a scrollable right column with console, size, title, available Download, Updates and DLC actions, Browse, screenshots and description. Prioritize first available release, otherwise Browse. Preserve screenshot viewer controls, count, back stack and source selection including default labels.
- Queue gives the active job the strongest type and one mint progress track. Align speed, bytes and status. Keep section order, job-specific actions, host interaction, history and clear confirmation. Use quiet dividers for other rows.
- Folders and ROM management align volume usage, console names, paths, extraction options and actions. Let paths wrap without pushing actions offscreen. Keep all folder and deletion confirmations, including cancel paths. About retains installed version, release information, links and update states. Reuse shared dialogs for choices, warnings, retries and prompts. Restyle only app-owned host browser controls. Leave web content and system surfaces alone.

## Parallel delivery after approval

Parent owns MainActivity.kt, integration, builds and final review. Establish a Browse-only search open flag and callback in the parent, keep query ownership there, and reset transient search visibility when leaving Browse. Preserve existing public signatures with optional trailing parameters or overloads until integration. Agree on exact signatures before dispatch. Three gpt-6-luna workers share the checkout with disjoint write scopes under app/src/main/java/dev/androidkin/ui.

1. Shared system — Components.kt and new shared presentation helpers. Own palette, type, focus, buttons, navigation, dialogs and search trigger. Keep existing control call sites source compatible.
2. Catalog — Browse.kt, ScreenshotGallery.kt and new catalog-only helpers. Own grid, search editor, footer, focus restoration, detail and gallery. Add deterministic grid and focus tests in new test files only.
3. Secondary screens — Queue.kt, Folders.kt, RomList.kt, About.kt and HostBrowser.kt. Own presentation and local layout only. Preserve callbacks and test-visible labels.

No worker changes Gradle, transfer logic, data models, existing tests or another worker's files. Parent resolves interfaces, checks the combined diff and runs Gradle once centrally to avoid competing builds. Sequence changes within each scope from layout and color through type, copy, details and motion. Fix failures before declaring completion.

## Release checks

- Establish a baseline with JDK 17 and Android SDK 35. Run gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug. Run :app:connectedDebugAndroidTest with a connected test target and required network. Report unavailable checks explicitly.
- Add fixture coverage for missing art, long titles, unknown size, empty and partial pages, disabled pagination, search dismissal, controller return and focus after page change. Retain ControllerTest expectations for Download, source choice, screenshots, B return and shoulders. Run AboutTest, JobsTest, JourneyTest and LiveCatalogTest without weakening assertions.
- Compare landscape screenshots at 1280×720, 960×540, 800×450 and 640×360 dp plus 1.3× text. Verify six covers at reference width, aligned labels, visible ring on boundary tiles, no footer overlap, no trapped focus, usable touch and no clipped dialogs. Check high contrast on text and controls.
- Walk a controller-only route from search and filter to detail, release, host, queue, folders, ROM list and About. Cancel destructive prompts. Repeat key paths by touch. Record screenshots and any hardware-only checks remaining. Do not publish or push.
