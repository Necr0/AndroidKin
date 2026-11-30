# AndroidKin for Odin 3

## What the app should do

Pick a game by touch, tap Download, and keep browsing while AndroidKin delivers it to the folder the emulator scans. AndroidKin remembers the destination and extraction preference for each console. Its primary display is the Odin 3 in 16:9 landscape.

## Approaches considered

The user chose a native catalog with Android menus and a persistent download queue. This gives AndroidKin control over the layout, progress reporting and return from host pages. It requires maintaining an adapter to AxeKin's catalog.

Embedding AxeKin's website would reuse its browsing experience and reduce initial catalog work. The site would control the layout, and hiding extra sections would depend on its markup.

## Browsing

The proposed main destinations are Browse, Queue and Folders. Browse has touch search, a console filter and a scrollable grid of game covers. Game details show the title and console, cover art, description and Download. Back restores the previous search and scroll position. Search, pagination and fetching details use AxeKin's actual catalog. The app loads art as needed and shows a retry action when catalog access fails.

The first implementation milestone must verify the live catalog path for listing, searching, reading details and identifying the mirrors for a specific file. Prefer a documented public interface where available. Otherwise read the public game pages, using the normal browser session when the site requires one. Keep this integration separate from the native screens. A change to the site that prevents reading its links must produce a catalog error, distinct from a title with no downloads.

## From Download to a queued file

1. If there is one base game file, Download queues it directly. If editions, regions, discs or file types require a choice, present the choices AxeKin actually identifies. Keep updates and DLC separate from the base game. Never substitute a different release when changing mirrors. For multipart releases, keep explicitly identified required parts together and only start extraction after all are present. If grouping is ambiguous, ask for a file choice and keep the downloaded parts.
   The proposed first version offers base-game downloads only. This keeps Download focused on the game itself. Exclude update and DLC links when finding alternate hosts for a base game. Test with a catalog entry that lists all three categories.
2. The first download for a console prompts for its folder through Android's folder picker. Remember the granted folder, including an eligible folder on removable storage. Later downloads reuse it. Each job records its destination at queue time.
3. Prefer a VikingFile mirror for the selected file. Follow normal redirects. If user interaction is needed, mark the job as waiting and offer a host browser inside the app. If the mirror is absent or the file is confirmed gone, say “VikingFile unavailable” and offer the other listed hosts. A temporary network error offers retry and other hosts. If all mirrors are gone, report that for this file.
4. Open a chosen alternate host in the in-app browser. When the host offers a transferable HTTP(S) file, pass the request to the downloader with the session information required for that host. Keep credentials scoped to their origin. A page response, error document or unsupported browser-only transfer must produce an actionable status with retry or another host. Never count that response as a downloaded ROM.

## Queue and recovery

Persist the job, selected release and source page, status, destination, extraction preference and any recoverable partial file. Proposed default is one active transfer at a time. Waiting for a host, folder permission or user decision allows the next ready job to run. The native queue shows the title, stage, bytes, total when known, destination and applicable actions such as cancel, retry or open host. An Android background transfer with a progress notification should continue when the user leaves Browse or turns off the display.

On restart, reconcile interrupted jobs with staged data. Only resume partial bytes when the host confirms the same file and byte range. Otherwise acquire a fresh link and restart that transfer. Retain a completed download across extraction failures so Retry can unpack it without downloading again. A repeated tap on the same queued release opens its existing job.

## Folders and extraction

Each console has a folder and an extraction setting. Proposed choices are Automatic, Keep archive and Extract supported archives. Automatic uses a conservative per-console format table. Keep playable disc images such as CHD or ISO as delivered. For example, a ZIP containing a PSP ISO can be unpacked to the ISO, while a ZIP for a system configured to launch ZIPs can stay zipped. An unknown combination asks once for that job. The user can change console defaults in Folders.

Proposed initial archive support covers ZIP, 7z and RAR where the selected Android-compatible decoder supports the variant. Encrypted or unsupported archives stay recoverable with an explanation and a Save archive option. Preserve relative directories and related files such as CUE/BIN tracks. Reject unsafe paths, links outside the destination and unbounded expansion. Stage before publishing, avoid overwriting existing games, and request a naming decision on collision. On cancellation, low space or SD card removal, identify files owned by the job and clean up or recover partial output. Mark a game Ready only after the selected output is present in the chosen folder.

## Verification and limits

Exercise the normal entry point from catalog search through download, folder selection and emulator-visible output. Test with small redistributable fixtures for redirect chains, missing VikingFile mirrors, host interaction, interrupted transfers, archive errors, CUE/BIN paths, low space and destination collisions. Verify extraction with real archives of each advertised type. Separately verify the live catalog and a permitted live host transfer on Android, reporting which host flows and device behaviors were actually exercised.

VikingFile's public documentation describes a file-existence check. Successful handoff still depends on the transfer the live host offers. Android's WebView download callback supplies metadata for a download. The implementation must verify a usable file response before claiming success. [VikingFile API](https://vikingfile.com/api) · [Android DownloadListener](https://developer.android.com/reference/android/webkit/DownloadListener)

The builder can choose Kotlin libraries, storage schema, scheduling mechanism, decoder and visual styling after verifying Android compatibility. Emulator launching, account management and reproducing AxeKin's full website are outside this first version.
