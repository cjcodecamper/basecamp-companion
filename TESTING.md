# Test Basecamp Companion

Use a full JDK 21. The included Gradle 8.14.3 wrapper downloads Gradle and dependencies on first use. The build targets Java 11 and RuneLite 1.13.10. Use `.\gradlew.bat` instead of `./gradlew` in Windows PowerShell.

## Automated checks

```sh
./gradlew clean build exampleFiles
```

Open `build/reports/tests/test/index.html`. The tests use RuneLite classes with simulated client events, an isolated home and synthetic game data. Registration checks do not launch the client. The examples under `build/examples` use the fictional name Guide One. They are intended for browser tests with a controlled clock. Seven example files and a separate session baseline exercise the browser adapters. The bank has 222 nature runes and a rune scimitar. Compare baseline.json with session.json for 180 seconds, 3,250 Magic XP gained and 123 more coins carried.

The automatic export tests use a simulated clock and unset shortcuts. They exercise every combination of the three automatic controls, check all seven files at the first eligible tick, then advance through 40 map intervals and a full hourly refresh. They also test an unavailable XP source, a late opt-in, switching out of potion storage, a map setting change just before an hourly save, and cancellation on logout, consent changes, profile changes or expired work.

## Optional desktop test

Read the source first. On your computer run the following command from the extracted project.

```sh
./gradlew run
```

On macOS, if the preview fails because Java cannot open `com.apple.eawt`, use this command from the project directory for that run.

```sh
JAVA_TOOL_OPTIONS='--add-opens=java.desktop/com.apple.eawt=ALL-UNNAMED' ./gradlew --no-daemon run
```

This starts a separate RuneLite client in developer mode. It leaves your Jagex Launcher setup intact and keeps its own settings and player data at `.preview-home`. RuneLite itself uses the network. For a Jagex account, follow [RuneLite's Jagex account guide](https://github.com/runelite/runelite/wiki/Using-Jagex-Accounts) in that client. Select the Jagex account button on the sidebar, add your account through Jagex, select a character and choose Play Now. Only the player should sign in and operate the game. Never send anyone login details, bank PINs, authentication codes, logs containing personal details, exports or the preview folder.

### All seven without shortcuts

1. Leave all three shortcuts unset. With a blank or different character name, verify no export appears. Choose all seven permissions and the three new automatic options in [settings](README.md). Set the correct display name last. Use a regular world in a safe ground-level area.
2. Check for five progress files and one local map file after about ten seconds. Pair the preview character folder in Chrome or Edge using **Connect all 7 & remember**. With the bank still closed, there should be no new bank file.
3. In Today, start an adventure within 90 seconds of the first session reading. Record the XP and carried coins. Open the ordinary bank and wait for two stable game ticks. Compare a stack in **Review bank** with the game and choose **Apply and keep synced**. Check for seven current snapshots.
4. Move to another safe surface tile. Check for a new local pin after at least 90 seconds. Turn off map export and check the pin expires two minutes after the last reading. There is no need to visit a dangerous area.
5. Play normally for an hour. Change a worn item, earn XP and change one bank stack. Confirm the progress files and bank do not immediately update. After an hour, check the new progress timestamps, XP, membership, gear, quest status and a completed diary tier. Reopen the ordinary bank, wait for it to settle and compare the new count. Check elapsed time, XP and carried coins before finishing the adventure. Bank transfers affect the carried amount.
6. Reload the visible, unlocked Basecamp page and check that the same remembered folder reconnects if permitted. Choose **Disconnect and forget**, reload and confirm no new files are read. Turn off all export permissions and verify that timestamps stop changing. Existing files should remain.

### Upgrade and optional shortcuts

1. With the three new automatic controls off and exports allowed, verify there is no automatic bank or map save. Progress should wait an hour on a matching character without changes to settings, profile or world.
2. Assign different shortcuts. Check each save and its one-minute cooldown. Try a bank press when closed and another in potion storage. Neither should queue a later save. Confirm ordinary typing works after focus changes and login.
3. Disable an export, switch profiles and return. Check that the disabled setting remains off. Close the preview.

When reporting a problem, include only the step, pass or fail, OS, browser and RuneLite versions and any redacted error text. Do not attach account files.
