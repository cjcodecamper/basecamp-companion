# Basecamp Companion

Connect one RuneLite character to [OSRS Basecamp](https://osrsbasecamp.whiteelephant6.chatgpt.site/#getting-started/plugins) for training plans, worn gear, quest progress, bank counts and travel. The plugin writes readable JSON files locally. It makes no network requests and sends no game inputs. You can use the files on their own, without a subscription, another application or a Basecamp account.

## Save a snapshot

1. In RuneLite settings, open **Basecamp Companion**. Enter your in-game **Character name**. A blank or different name blocks exports. Never put login details here.
2. Turn on only the exports you want. All seven start off. If you used a previous preview, check any retained settings. Keep RuneLite XP Tracker enabled. Use a regular world. Special modes with separate progress are excluded.
3. Assign a **Progress export hotkey** for the five progress options below. While logged in, press it once. Wait for the local confirmation and check the number of files saved. The bank and map each have their own shortcut.

## Optional browser connection

1. Open [OSRS Basecamp](https://osrsbasecamp.whiteelephant6.chatgpt.site/#getting-started/plugins).
2. Sign in to Basecamp and link the same character. Open **Getting started → Plugin setup → Connect RuneLite**. Select the features you want to use. All seven start unchecked in the browser.
3. In desktop Chrome or Edge, choose **Connect character folder**. Select only your character's folder, shown below. The browser grants read access to this directory. Basecamp reads just the selected filenames every ten seconds while the tab is visible. Other browsers can use **Import files once** to choose one or more exports. Selecting an export in a new connection stops its previous individual file reader, including when the replacement is missing or unreadable. Reconnect that file to use it again.

```text
~/.runelite/plugin-data/basecamp-companion/<display name>/
```

On Windows, start at `%USERPROFILE%\.runelite\plugin-data\basecamp-companion\`. On macOS, press **Command-Shift-G** in Finder. The [developer preview](TESTING.md) uses the project's **.preview-home** in place of your normal home folder. The folder appears after the first successful export. Older files under `.runelite/field-guide/` stay in place.

## Progress snapshots

| Setting | File | What Basecamp uses |
| --- | --- | --- |
| Allow XP export | xp-rate.json | Total XP for all skills and active XP Tracker rates. Higher saved progress stays intact. |
| Allow equipment export | equipment.json | Worn items for Character and Gear. Carried inventory is excluded. |
| Allow quests and diaries | quests.json | Finished and in-progress quests and completed diary tiers. Manual steps stay intact. |
| Allow membership export | membership.json | The members or free guide. No credit or billing details. |
| Allow session export | session.json | Skill totals, elapsed time and the change in carried coins. |

The first automatic progress save waits one hour after matching your logged-in character. Automatic saves are at least one hour apart. Changing progress options, switching profiles, logging out or hopping worlds restarts the wait. The progress key saves your selected files together and defers the next automatic save for an hour. Check the time on each file if the client is still loading. If a source is temporarily unavailable, the other selected files can still save. A failed save leaves the previous file in place. Check the saved count and timestamps before using the data.

Basecamp accepts current XP totals, membership and session readings for 65 minutes. XP rates expire after two minutes. Online equipment artwork and models require a separate browser choice and can send item identifiers to the OSRS Wiki and OpenRS2.

For training, press the progress key and connect a fresh session reading **before** starting an adventure in [Today](https://osrsbasecamp.whiteelephant6.chatgpt.site/#camp/plan). Start within 90 seconds. Press the key again after your final XP gain and wait for the new reading before logging the session. When using **Import files once**, select session.json again after training. Keep session tracking checked between the two imports. You can import a bank file separately during the adventure. Idle time counts. Long stalls and loading gaps are skipped. Hopping worlds, logging out or moving the system clock back far enough to invalidate elapsed time starts a new baseline. If carried coins are unavailable at the first reading, the change can be unknown. Bank transfers change carried coins, so enter your net profit separately.

## Two exports you control

**Bank** — Turn on **Allow bank export** and assign a **Bank export hotkey**. Reopen your regular bank, wait for two stable game ticks after opening or switching tabs, press once and leave it open until RuneLite confirms the save. Review the first **bank.json** snapshot in [Bank](https://osrsbasecamp.whiteelephant6.chatgpt.site/#camp/bank). Repeat the keypress to refresh after a change. All ordinary tabs are included, even when searching. Placeholders, fillers, separate potion storage and other vaults are excluded.

**Map** — Turn on **Allow map export** and assign a different **Map export hotkey**. Press it to save a single ground-level position in **location.json**. Use the surface on a normal world outside PvP areas, the Wilderness and instances. Basecamp's local position expires after two minutes. The last file stays on disk. No route history is exported.

All three hotkeys start unset. Choose three distinct shortcuts that you do not use for typing, such as unused function keys. Avoid modifier-only bindings, AltGr and the Windows key. Allow one minute between successful saves for each shortcut. The bank and map also have separate checkboxes in Basecamp.

## Disconnect

Uncheck a feed in Basecamp or choose **Disconnect** to end folder access in the tab. Reloading the page or switching characters also disconnects. Turn off the corresponding RuneLite switches to stop writing. Applied progress, session readings and bank counts can remain in your encrypted browser save. Worn gear and local map position from this folder stay in the tab. Other integrations, including Live Location Sharing, have separate controls.

Every export contains a character name and a timestamp in plain text. Turning off a switch leaves the previous file on disk. Before reconnecting, remove any old exports you no longer want to share. Keep the folder private, especially when filing an issue.
