package guide.xprate;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Keybind;

@ConfigGroup(XpRateConfig.GROUP)
public interface XpRateConfig extends Config
{
    String GROUP = "fieldguidexprate";

    @ConfigItem(
        keyName = "character",
        name = "Character name",
        description = "Enter only your in-game name. Blank blocks exports. Use a regular game world. Never enter login details.",
        position = 0
    )
    default String character()
    {
        return "";
    }

    @ConfigItem(
        keyName = "progressHotkey",
        name = "Progress export hotkey",
        description = "Save selected progress now and restart the hourly wait. Choose a distinct non-modifier key. Excludes bank and map.",
        position = 1
    )
    default Keybind progressHotkey()
    {
        return Keybind.NOT_SET;
    }

    @ConfigItem(
        keyName = "enabled",
        name = "Allow XP export",
        description = "Save all skill totals and rates locally with your name hourly or by hotkey. Requires XP Tracker.",
        position = 2
    )
    default boolean enabled()
    {
        return false;
    }

    @ConfigItem(
        keyName = "membership",
        name = "Allow membership export",
        description = "Save membership and display name locally hourly or by hotkey. No credit balance or expiry date.",
        position = 3
    )
    default boolean membership()
    {
        return false;
    }

    @ConfigItem(
        keyName = "bank",
        name = "Allow bank export",
        description = "Allow a local copy of the open bank by shortcut or with the separate automatic bank option.",
        warning = "This saves all bank item IDs, names and quantities with your display name.\n"
            + "Turning off this export leaves the last file on disk.",
        position = 4
    )
    default boolean bank()
    {
        return false;
    }

    @ConfigItem(
        keyName = "bankHotkey",
        name = "Bank export hotkey",
        description = "Choose a distinct shortcut with a non-modifier key. Press in the open bank. One save per minute.",
        position = 5
    )
    default Keybind bankHotkey()
    {
        return Keybind.NOT_SET;
    }

    @ConfigItem(
        keyName = "session",
        name = "Allow session export",
        description = "Save elapsed play time, all skill XP and carried coin changes locally hourly or by hotkey. Includes idle time.",
        warning = "This saves play time, skill XP and changes in carried coins with your display name.\n"
            + "Turning off this export leaves the last file on disk.",
        position = 6
    )
    default boolean session()
    {
        return false;
    }

    @ConfigItem(
        keyName = "equipment",
        name = "Allow equipment export",
        description = "Save worn items with your name locally hourly or by hotkey. Excludes inventory.",
        position = 7
    )
    default boolean equipment()
    {
        return false;
    }

    @ConfigItem(
        keyName = "quests",
        name = "Allow quests and diaries",
        description = "Save active and finished quests and completed diary tiers with your name locally hourly or by hotkey.",
        position = 8
    )
    default boolean quests()
    {
        return false;
    }

    @ConfigItem(
        keyName = "location",
        name = "Allow map export",
        description = "Allow one local surface position by shortcut or with the separate automatic map option.",
        warning = "This saves one exact map tile, your display name and the time of export.\n"
            + "Keep the file private. Turning off this export leaves the last file on disk.",
        position = 9
    )
    default boolean location()
    {
        return false;
    }

    @ConfigItem(
        keyName = "locationHotkey",
        name = "Map export hotkey",
        description = "Use a distinct shortcut with a non-modifier key. One save per minute outside PvP and instances.",
        position = 10
    )
    default Keybind locationHotkey()
    {
        return Keybind.NOT_SET;
    }

    @ConfigItem(
        keyName = "autoProgress",
        name = "Start progress automatically",
        description = "Save selected progress after 10 seconds on the matching character, then at most hourly. Excludes bank and map.",
        warning = "This starts local progress snapshots shortly after login instead of waiting an hour.\n"
            + "Only enabled progress exports are included. Each file contains your display name.",
        position = 11
    )
    default boolean autoProgress()
    {
        return false;
    }

    @ConfigItem(
        keyName = "autoBank",
        name = "Automatic bank snapshots",
        description = "Also requires Allow bank export. Save when the normal bank is open and settled, at most hourly.",
        warning = "Save your full ordinary bank with item names, IDs, quantities and display name automatically.\n"
            + "The last local file remains after you turn this off. Keep it private.",
        position = 12
    )
    default boolean autoBank()
    {
        return false;
    }

    @ConfigItem(
        keyName = "autoMap",
        name = "Automatic map snapshots",
        description = "Also requires Allow map export. Save one eligible ground-level tile at most every 90 seconds.",
        warning = "Save your exact tile, time and display name locally every 90 seconds when eligible.\n"
            + "Anyone with file access can observe changes. The last file remains after you turn this off.",
        position = 13
    )
    default boolean autoMap()
    {
        return false;
    }
}
