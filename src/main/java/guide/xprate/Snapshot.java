package guide.xprate;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import net.runelite.api.Client;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.Player;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.Skill;
import net.runelite.api.WorldType;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.util.Filepath;

final class Snapshot
{
    final String name;
    final String json;
    private final String filename;

    private Snapshot(String name, String json, String filename)
    {
        this.name = name;
        this.json = json;
        this.filename = filename;
    }

    private static final Pattern DISPLAY_NAME = Pattern.compile("[A-Za-z0-9 _\\xA0-]{1,12}");
    private static final Pattern ALPHANUMERIC = Pattern.compile("[A-Za-z0-9]");
    private static final Pattern SPACES = Pattern.compile(" +");

    static String normalize(String name)
    {
        if (name == null || !DISPLAY_NAME.matcher(name).matches())
        {
            return "";
        }
        String value = name.replace('_', ' ').replace('\u00a0', ' ').trim();
        return ALPHANUMERIC.matcher(value).find() ? SPACES.matcher(value).replaceAll(" ") : "";
    }

    static boolean permitted(boolean consent, String allowed, String current)
    {
        String name = normalize(current);
        return consent && !name.isEmpty() && name.equalsIgnoreCase(normalize(allowed));
    }

    // A client call can outlive its request. Check the same generation
    // before each subsequent call, including methods on returned objects.
    static <T> T source(BooleanSupplier active, T value)
    {
        if (!active.getAsBoolean())
        {
            throw new java.util.concurrent.CancellationException();
        }
        return value;
    }

    private static JsonObject envelope(String name, Instant time, int version)
    {
        JsonObject output = new JsonObject();
        output.addProperty("version", version);
        output.addProperty("account_name", name);
        output.addProperty("exported_at", time.toString());
        return output;
    }

    // Restrict every sample to one character before consulting either XP source.
    static Snapshot capture(boolean consent, String allowed, String current, Instant time,
                            ToIntFunction<Skill> xp, ToIntFunction<Skill> hourly)
    {
        String name = normalize(current);
        if (!permitted(consent, allowed, current))
        {
            return null;
        }
        JsonObject output = envelope(name, time, 2);
        JsonObject stats = new JsonObject();
        for (Skill skill : Skill.values())
        {
            int total = xp.applyAsInt(skill);
            if (total < 0 || total > 200_000_000 || (skill == Skill.HITPOINTS && total < 1154))
            {
                return null; // The client may not have loaded this character's stats yet.
            }
            int rate = hourly.applyAsInt(skill);
            JsonObject row = new JsonObject();
            row.addProperty("experience", total);
            row.addProperty("xp_per_hour", Math.max(0, rate));
            stats.add(skill.name().toLowerCase(Locale.ROOT), row);
        }
        output.add("stats", stats);
        return new Snapshot(name, output.toString(), "xp-rate.json");
    }

    static Snapshot membership(boolean consent, String allowed, String current, Instant time,
                               IntSupplier playerMember, boolean membersWorld)
    {
        String name = normalize(current);
        if (!permitted(consent, allowed, current))
        {
            return null;
        }
        int flag = playerMember.getAsInt();
        // A member can play on free worlds. The session flag is authoritative.
        // Wait on a contradictory login sample instead of reading account credit.
        if ((flag != 0 && flag != 1) || (flag == 0 && membersWorld))
        {
            return null;
        }
        JsonObject output = envelope(name, time, 2);
        output.addProperty("members", flag == 1);
        return new Snapshot(name, output.toString(), "membership.json");
    }

    private static final Pattern TAGS = Pattern.compile("<[^<>]*>");
    private static final Pattern SPACE = Pattern.compile("\\s+");

    static String plain(String raw)
    {
        if (raw == null)
        {
            return "";
        }
        String text = TAGS.matcher(raw).replaceAll("").replace('\u00a0', ' ').trim();
        return SPACE.matcher(text).replaceAll(" ");
    }

    // Only count real slots from the native bank container. The visible
    // widgets can be filtered by search, tabs or layout plugins.
    static Snapshot bank(BooleanSupplier active, String allowed, String current, Instant time,
                         IntSupplier openSlots, Supplier<ItemContainer> container,
                         IntFunction<ItemComposition> definition)
    {
        if (!permitted(active.getAsBoolean(), allowed, current))
        {
            return null;
        }
        int occupied = source(active, openSlots).getAsInt();
        if (occupied < 0 || occupied > 2048)
        {
            return null;
        }
        ItemContainer containerData = source(active, container).get();
        if (containerData == null || source(active, containerData).getId() != InventoryID.BANK)
        {
            return null;
        }
        Item[] contents = source(active, containerData).getItems();
        if (contents == null || contents.length != source(active, containerData).size() || contents.length > 2048)
        {
            return null;
        }
        int seen = 0;
        Map<Integer, JsonObject> byId = new TreeMap<>();
        for (Item item : contents)
        {
            if (item == null || item.getId() < -1 || item.getId() > 65535 || item.getQuantity() < 0)
            {
                return null;
            }
            int id = item.getId();
            if (id == -1)
            {
                continue;
            }
            seen++;
            if (id == ItemID.BANK_FILLER)
            {
                continue;
            }
            ItemComposition def = source(active, definition).apply(id);
            if (def == null || source(active, def).getId() != id)
            {
                return null;
            }
            if (source(active, def).getPlaceholderTemplateId() != -1)
            {
                continue;
            }
            // A zero-quantity bank slot can also be a placeholder for an
            // ordinary item ID. Do not treat it as a held item.
            if (item.getQuantity() == 0)
            {
                continue;
            }
            String label = itemName(source(active, def));
            if (label == null)
            {
                return null;
            }
            JsonObject row = byId.get(id);
            if (row == null)
            {
                row = new JsonObject();
                row.addProperty("id", id);
                row.addProperty("name", label);
                row.addProperty("quantity", item.getQuantity());
                byId.put(id, row);
            }
            else
            {
                long total = (long) row.get("quantity").getAsInt() + item.getQuantity();
                if (total > Integer.MAX_VALUE || !row.get("name").getAsString().equals(label))
                {
                    return null;
                }
                row.addProperty("quantity", total);
            }
        }
        // Empty exports require an explicitly empty, fully built bank.
        if (seen != occupied)
        {
            return null;
        }
        String name = normalize(current);
        JsonObject output = envelope(name, time, 1);
        JsonArray items = new JsonArray();
        byId.values().forEach(items::add);
        output.add("items", items);
        return new Snapshot(name, output.toString(), "bank.json");
    }

    private static String itemName(ItemComposition def)
    {
        String label = plain(def.getMembersName());
        if (label.isEmpty() || label.length() > 120 || "null".equalsIgnoreCase(label)
            || label.contains("<") || label.contains(">") || label.chars().anyMatch(Character::isISOControl))
        {
            return null;
        }
        return label;
    }

    // Exclude the ARMS, HAIR and JAW appearance indices. Only actual worn
    // slots are shared, including ammo quantities and charged item variants.
    private static final EnumSet<EquipmentInventorySlot> SLOTS = EnumSet.of(
        EquipmentInventorySlot.HEAD, EquipmentInventorySlot.CAPE, EquipmentInventorySlot.AMULET,
        EquipmentInventorySlot.WEAPON, EquipmentInventorySlot.BODY, EquipmentInventorySlot.SHIELD,
        EquipmentInventorySlot.LEGS, EquipmentInventorySlot.GLOVES, EquipmentInventorySlot.BOOTS,
        EquipmentInventorySlot.RING, EquipmentInventorySlot.AMMO);

    static Snapshot equipment(BooleanSupplier active, String allowed, String current, Instant time,
                              Supplier<ItemContainer> container, IntFunction<ItemComposition> definition)
    {
        if (!permitted(active.getAsBoolean(), allowed, current))
        {
            return null;
        }
        ItemContainer containerData = source(active, container).get();
        if (containerData == null || source(active, containerData).getId() != InventoryID.WORN)
        {
            return null;
        }
        Item[] worn = source(active, containerData).getItems();
        if (worn == null || worn.length != source(active, containerData).size() || worn.length > EquipmentInventorySlot.values().length)
        {
            return null;
        }
        JsonArray items = new JsonArray();
        for (EquipmentInventorySlot slot : SLOTS)
        {
            int index = slot.getSlotIdx();
            if (index >= worn.length)
            {
                continue;
            }
            Item item = worn[index];
            if (item == null)
            {
                return null;
            }
            int id = item.getId();
            if (id == -1)
            {
                continue;
            }
            if (id < 0 || id > 65535 || id == ItemID.BANK_FILLER || item.getQuantity() <= 0)
            {
                return null;
            }
            ItemComposition def = source(active, definition).apply(id);
            if (def == null || source(active, def).getId() != id || source(active, def).getPlaceholderTemplateId() != -1)
            {
                return null;
            }
            String label = itemName(source(active, def));
            if (label == null)
            {
                return null;
            }
            JsonObject row = new JsonObject();
            row.addProperty("slot", slot.name().toLowerCase(Locale.ROOT));
            row.addProperty("id", id);
            row.addProperty("name", label);
            row.addProperty("quantity", item.getQuantity());
            items.add(row);
        }
        String name = normalize(current);
        JsonObject output = envelope(name, time, 1);
        output.add("equipment", items);
        return new Snapshot(name, output.toString(), "equipment.json");
    }

    static Snapshot quests(boolean consent, String allowed, String current, Instant time,
                           Function<Quest, QuestState> status, IntUnaryOperator diaryFlag)
    {
        if (!permitted(consent, allowed, current))
        {
            return null;
        }
        JsonArray rows = new JsonArray();
        for (Quest quest : Quest.values())
        {
            QuestState state = status.apply(quest);
            if (state == null)
            {
                return null;
            }
            if (state != QuestState.NOT_STARTED)
            {
                JsonObject row = new JsonObject();
                row.addProperty("id", quest.getId());
                row.addProperty("name", quest.getName());
                row.addProperty("state", state.name().toLowerCase(Locale.ROOT));
                rows.add(row);
            }
        }
        String name = normalize(current);
        JsonObject output = envelope(name, time, 1);
        JsonArray tiers = Diary.completed(diaryFlag);
        output.add("quests", rows);
        output.add("completed_diaries", tiers);
        return new Snapshot(name, output.toString(), "quests.json");
    }

    // Read a single tile only for a permitted snapshot. Never export world number,
    // nearby players, scene data, movement history or a point in a PvP area.
    static Snapshot location(BooleanSupplier active, String allowed, String current, Instant time, Client client, Player player)
    {
        if (!permitted(active.getAsBoolean(), allowed, current) || player == null)
        {
            return null;
        }
        EnumSet<WorldType> worlds = source(active, client).getWorldType();
        if (worlds == null || !EnumSet.of(WorldType.MEMBERS, WorldType.SKILL_TOTAL).containsAll(worlds)
            || source(active, client).getVarbitValue(VarbitID.INSIDE_WILDERNESS) != 0
            || source(active, client).getVarbitValue(VarbitID.PVP_AREA_CLIENT) != 0)
        {
            return null;
        }
        WorldView view = source(active, client).getTopLevelWorldView();
        if (view == null || source(active, view).isInstance() || source(active, player).getWorldView() != view)
        {
            return null;
        }
        WorldPoint point = source(active, player).getWorldLocation();
        if (point == null || point.getPlane() != 0)
        {
            return null;
        }
        int x = point.getX();
        int y = point.getY();
        if (x < 960 || x > 4223 || y < 1216 || y > 4095 || (x >= 2944 && x <= 3455 && y >= 3520))
        {
            return null;
        }
        String name = normalize(current);
        JsonObject output = envelope(name, time, 1);
        output.addProperty("x", x);
        output.addProperty("y", y);
        output.addProperty("plane", 0);
        return new Snapshot(name, output.toString(), "location.json");
    }

    static Snapshot session(String name, Instant time, Instant start, long seconds,
                            int[] totals, Integer coinDelta)
    {
        JsonObject output = envelope(name, time, 2);
        output.addProperty("started_at", start.toString());
        output.addProperty("elapsed_seconds", seconds);
        JsonObject xp = new JsonObject();
        for (Skill skill : Skill.values())
        {
            xp.addProperty(skill.name().toLowerCase(Locale.ROOT), totals[skill.ordinal()]);
        }
        output.add("xp", xp);
        output.addProperty("coins_delta", coinDelta);
        return new Snapshot(name, output.toString(), "session.json");
    }

    // RuneLite supplies the root. Neither a user-entered path nor a legacy
    // directory is consulted. Only previously validated character names and
    // the seven fixed filenames enter the managed directory.
    boolean write(Filepath root, BooleanSupplier permitted) throws IOException
    {
        if (!permitted.getAsBoolean())
        {
            return false;
        }
        String dir = name.matches("(?i)con|prn|aux|nul|com[1-9]|lpt[1-9]") ? "_" + name : name;
        Filepath folder = root.joinSegment(dir);
        folder.createDirectories();
        Filepath target = folder.joinSegment(filename);
        if (target.exists() && !target.isFile())
        {
            throw new IOException("Unexpected export target");
        }
        Filepath temp = folder.createTempFile(".basecamp-", ".tmp");
        try
        {
            temp.write(json);
            if (!permitted.getAsBoolean())
            {
                return false;
            }
            temp.moveTo(target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        }
        finally
        {
            temp.deleteIfExists();
        }
    }
}
