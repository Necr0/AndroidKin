# AndroidKin

AndroidKin is a landscape Android app for browsing AxeKin on the Odin 3 and saving games into the folders your emulators scan. It supports Android 10 and later.

## Install

Download the APK from [Releases](https://github.com/Necr0/AndroidKin/releases). Copy it to the handheld and open it. On the first download for a console, choose its ROM folder in the Android folder picker. You can change the folder and extraction preference under **Folders**.

## Use

Use the D-pad to move focus, A to select, B to go back, and L1/R1 to switch tabs. You can also tap any control.

Search by title or filter by console. Open a game and choose **Download**, **Updates**, or **DLC**. Each option shows the releases and sources AxeKin lists for it. AndroidKin marks VikingFile as the default and offers HostB when available. If a host needs interaction, open it from **Queue**. AndroidKin takes over when the host provides a transferable file.

The queue handles one transfer at a time and stages files in internal storage before saving them to the console folder. Install downloaded updates and DLC using your emulator’s import controls. Automatic extraction preserves playable files and can unpack ZIP, 7z and supported RAR archives. Use **Keep archive** for a console whose emulator reads compressed games directly.

## Build

Use JDK 17 and Android SDK Platform 35. Run `./gradlew :app:assembleDebug` to build a development APK, or `./gradlew :app:assembleRelease` to build an unsigned release APK. Sign release builds with the same private signing key to allow in-place updates.

Run `./gradlew :app:testDebugUnitTest` for the JVM tests. The device tests run with `./gradlew :app:connectedDebugAndroidTest` on an Android emulator with network access.
