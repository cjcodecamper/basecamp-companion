# Basecamp Companion

Basecamp Companion 1.5.0 saves local snapshots of one RuneLite character for [OSRS Basecamp](https://osrsbasecamp.whiteelephant6.chatgpt.site/#getting-started/plugins/connect). XP, membership, worn gear, quests and diaries, session totals and bank counts can update automatically. Map position requires a separate keypress for each save. The plugin makes no network requests, sends no game inputs and works without another application or a Basecamp account.

## Set up automatic saves

1. Open **Basecamp Companion** in RuneLite settings. Set **Character name** to your in-game display name. Never enter login details. Keep RuneLite XP Tracker enabled and use a regular game world.
2. Turn on the **Allow** switches for the files you want. All seven default to off. Check any choices retained from a previous version.
3. Turn on the automatic options you want below. Both default to off and require the corresponding export permissions. You can leave all hotkeys unset for these six exports.

| Automatic option | When Companion writes |
| --- | --- |
| **Start progress automatically** | After about 10 seconds with matching character and stable settings, then at most once an hour per selected progress file. With this option off, the first automatic progress save waits a full hour. |
| **Automatic bank snapshots** | When you open the ordinary bank yourself and it stays stable for two game ticks. At most once an hour, only while the bank is open. |

Automatic saves run quietly. Switching worlds, changing profiles or toggling options cannot shorten a successful file's cooldown within a running client. The timers are in memory and start over in a new client. A blank or mismatched character name blocks all saves. Special modes with separate progress are excluded.

## Optional manual map pin

Enable **Allow map export** and assign a distinct **Map export hotkey**. Press it once on the ground floor in a safe surface area, such as Lumbridge. Each successful press replaces `location.json` with one exact tile, your display name and the time. Wait at least a minute before saving again. Moving or waiting never updates this file. Basecamp's pin expires after two minutes. The file stays on disk.

If you tried an earlier 1.5.0 preview, this revision ignores its automatic map setting. Check for any previous file before granting browser access.

## Connect the folder once

1. In desktop Chrome or Edge, sign in to [OSRS Basecamp](https://osrsbasecamp.whiteelephant6.chatgpt.site/#getting-started/plugins/connect) and link the same character. Choose **Connect RuneLite** if the connection panel is closed.
2. After the first save, under **Choose individual exports**, select the progress and bank files you want. Leave **Map position** unchecked unless you also want to read manual pins. Select **Remember this folder on this device** and **Connect character folder**. Grant read access to just your character folder. Other browsers can use **Import files once**.
3. Keep Basecamp visible and unlocked. Open your normal bank in game and leave it open for a few seconds. Within ten minutes of the snapshot, choose **Review bank** and check the counts before choosing **Apply and keep synced**. Later eligible snapshots update automatically. Changing the connection or editing counts can require a fresh review.

```text
~/.runelite/plugin-data/basecamp-companion/<display name>/
```

On macOS use **Copy Plugin Hub path** and press **Command-Shift-G** in the folder picker. On Windows start at `%USERPROFILE%\.runelite\plugin-data\basecamp-companion\`. The [developer preview](TESTING.md) uses the project's **.preview-home** in place of your usual home folder. Your folder appears after the first successful export.

Basecamp checks selected files every ten seconds while the page is visible and unlocked. Reading a file never triggers a new export. A remembered folder can reconnect on this device for the same account and character while the browser allows access. Select **Allow read access** if the browser asks again. Connecting an export replaces its individual file reader. Connecting quests and diaries turns off automatic RuneProfile quest checks. Live Location Sharing has separate controls.

## What is saved

| Export permission | File | Contents |
| --- | --- | --- |
| Allow XP export | xp-rate.json | All skill totals and active XP Tracker rates. Basecamp keeps higher saved progress. |
| Allow equipment export | equipment.json | Worn items only. Excludes carried inventory. |
| Allow quests and diaries | quests.json | Finished and in-progress quests and completed diary tiers. Manual steps stay intact. |
| Allow membership export | membership.json | Member or free status. No credit or billing details. |
| Allow session export | session.json | Skill totals, elapsed play time and the change in carried coins. |
| Allow bank export | bank.json | Names, IDs and quantities across ordinary tabs, even when searching. Excludes placeholders, fillers, potion storage and other vaults. |
| Allow map export | location.json | Manual only. Exact surface tile outside PvP, the Wilderness and instances on eligible worlds. No world number, nearby players or route history. Anyone with ongoing access to the file can observe changes. |

Every file includes your display name and export time in plain text. Keep the folder private. If data is unavailable, Companion leaves the previous file in place. Early automatic progress retries missing files after at least one minute without rewriting successful ones. An incomplete bank can retry after a minute if it remains open.

## Reading the timestamps

Basecamp accepts XP totals, membership and ongoing session updates for 65 minutes. XP rates expire after two minutes. An old bank file cannot be newly imported after ten minutes. Previously approved counts stay saved.

For a measured adventure, start in [Today](https://osrsbasecamp.whiteelephant6.chatgpt.site/#camp/plan) within 90 seconds of a fresh session snapshot. Wait for a new reading before logging the result. A short adventure between hourly snapshots may have no measured gain. Idle time counts. Long stalls and loading gaps are skipped. Hopping worlds, logging out or moving the clock back far enough to invalidate elapsed time starts a new baseline. Bank transfers affect carried coins, so enter net profit separately.

For an optional earlier update, assign distinct shortcuts to **Progress export hotkey** or **Bank export hotkey**. Avoid modifier-only keys, AltGr and the Windows key. Press the progress shortcut before and after a short adventure if you want precise endpoints. Leave at least a minute between successful saves of the same kind. A manual progress or bank save also postpones that file's next automatic update.

## Disconnect

Choose **Disconnect and forget** in Basecamp to stop polling and remove the remembered folder connection, or uncheck individual files. Applied progress, session readings and approved bank counts can remain in your encrypted browser save. Gear and the local map pin from this folder stay in the tab.

Turn off the relevant **Allow** switches in RuneLite to stop file writes. Disabling only **Start progress automatically** restores the original hourly schedule. Remove old files yourself if you no longer want them on disk.
