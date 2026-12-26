# Test Basecamp Companion

Use a full JDK 21. The included Gradle 8.14.3 wrapper downloads Gradle and dependencies on first use. The build targets Java 11 and RuneLite 1.13.10. Use `.\gradlew.bat` instead of `./gradlew` in Windows PowerShell.

## Automated checks

```sh
./gradlew clean build exampleFiles
```

Open `build/reports/tests/test/index.html`. The tests use RuneLite classes with simulated client events, an isolated home and synthetic game data. Registration checks do not launch the client. The examples under `build/examples` use the fictional name Guide One. They are intended for browser tests with a controlled clock. Seven example files and a separate session baseline exercise the browser adapters. The bank has 222 nature runes and a rune scimitar. Compare baseline.json with session.json for 180 seconds, 3,250 Magic XP gained and 123 more coins carried.

## Optional desktop test

Read the source first. On your computer run the following command from the extracted project.

```sh
./gradlew run
```

This starts a separate RuneLite client in developer mode. It leaves your Jagex Launcher setup intact and keeps its own settings and player data at `.preview-home`. RuneLite itself uses the network. For a Jagex account, follow [RuneLite's Jagex account guide](https://github.com/runelite/runelite/wiki/Using-Jagex-Accounts) in that client. Select the Jagex account button on the sidebar, add your account through Jagex, select a character and choose Play Now. Only the player should sign in and operate the game. Never send anyone login details, bank PINs, authentication codes, logs containing personal details, exports or the preview folder.

1. Check the [settings and file paths](README.md). With a blank or different character name, no file should update. Set the matching display name and enable only the features under test. Assign distinct shortcuts for progress, bank and map as needed. Press the progress key on a regular world. Check the saved count and allow a minute between saves with the same shortcut.
2. **One folder** — Open Getting started → Plugin setup in Basecamp. Confirm all boxes start unchecked. Select only the enabled exports and connect your character folder once. Check the timestamps of selected progress files. Expect new bank and map timestamps only after using their own keys. Change one worn item. Check the file stays unchanged until you press the progress key or the hour elapses. Compare a completed diary tier, quest status and Character after the new export.
3. **Bank** — With the bank closed, the hotkey should write nothing. Verify that a press in potion storage does not queue a save on return. With the ordinary bank open and stable for two game ticks, press it and compare one small stack in Basecamp. Review the replacement before applying. Change that stack by one. The file should stay unchanged until you press again after the cooldown. Check that the second count appears.
4. **Session** — Press the progress key and start an adventure with that fresh reading within 90 seconds. Note the baseline. Gain a known amount of XP in one skill. Press the progress key after at least a minute and compare the updated time and XP before finishing. If you move coins between your bank and inventory, verify the carried change separately from profit. Check the journal after logging. Repeat with **Import files once** before and after a short adventure. The second file should show the time and XP gained since your first import.
5. **Optional rates and mode** — Compare the XP Tracker rate while training and the membership flag to the game.
6. **Optional map** — On the ground floor in a safe area like Lumbridge, use the map key once and look for the local tile in Map. Check it expires after two minutes. No trip to a dangerous area is needed.
7. **Optional hourly check** — After a progress save, stay on the same regular world without changing settings or pressing shortcuts. Keep playing normally. Check for no automatic progress save in the first hour and one after that hour. Bank and map timestamps must stay unchanged.
8. **Disconnect** — Stop the connection, check that fresh readings no longer arrive and reload to confirm saved progress and the journal entry. Turn off each export and check that its timestamp stops changing. Close the preview.
9. **Keyboard** — Try each assigned shortcut. Check that ordinary typing still works after switching focus and logging back in. With a shortcut held down, check that other keys work in an empty input field. Clear the field without sending text. Use the settings screen to confirm that disabling a feed leaves it off across a profile change and return.
10. Report only pass or fail per step, OS, browser version, RuneLite version and any redacted error text. Do not attach account files.
