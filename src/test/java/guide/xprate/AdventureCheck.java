package guide.xprate;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.Skill;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.util.Filepath;

final class AdventureCheck
{
    private static final String NAME = "Guide One";
    private static final Instant START = Instant.parse("2026-05-01T10:00:00Z");

    private static void check(boolean ok)
    {
        if (!ok)
        {
            throw new AssertionError();
        }
    }

    private static <T> T stub(Class<T> type, Function<String, Object> response)
    {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
            (proxy, method, args) -> response.apply(method.getName())));
    }

    static ItemContainer container(Item... items)
    {
        return contents(InventoryID.BANK, items);
    }

    static ItemContainer worn(boolean equipped)
    {
        Item[] gear = new Item[14];
        java.util.Arrays.fill(gear, new Item(-1, 0));
        if (equipped)
        {
            gear[3] = new Item(1333, 1);
        }
        // Appearance slots must be ignored.
        gear[6] = new Item(4444, 1);
        return contents(InventoryID.WORN, gear);
    }

    private static ItemContainer contents(int containerId, Item... items)
    {
        return stub(ItemContainer.class, method ->
        {
            switch (method)
            {
                case "getId": return containerId;
                case "getItems": return items;
                case "size": return items.length;
                default: throw new AssertionError(method);
            }
        });
    }

    static ItemContainer coins(int amount)
    {
        return (ItemContainer) Proxy.newProxyInstance(ItemContainer.class.getClassLoader(),
            new Class<?>[]{ItemContainer.class}, (proxy, method, args) ->
            {
                switch (method.getName())
                {
                    case "getId": return InventoryID.INV;
                    case "size": return 28;
                    case "count":
                        check((Integer) args[0] == ItemID.COINS);
                        return amount;
                    default: throw new AssertionError("Read unrelated inventory data");
                }
            });
    }

    static ItemComposition definition(int id)
    {
        return stub(ItemComposition.class, method ->
        {
            switch (method)
            {
                case "getId": return id;
                case "getPlaceholderTemplateId": return id == 14440 ? 14401 : -1;
                case "getMembersName":
                    switch (id)
                    {
                        case 0: return "Dwarf remains";
                        case 561: return "<col=aacc00>Nature\u00a0 rune</col>";
                        case 995: return "Coins";
                        case 1333: return "Rune scimitar";
                        default: return "null";
                    }
                default: throw new AssertionError(method);
            }
        });
    }

    private static Snapshot bank(Instant at, int occupied, Item... items)
    {
        return Snapshot.bank(() -> true, NAME, "Guide_One", at, () -> occupied, () -> container(items),
            AdventureCheck::definition);
    }

    private static JsonObject parse(Snapshot snapshot)
    {
        return new JsonParser().parse(snapshot.json).getAsJsonObject();
    }

    static void run(Path fixtures) throws Exception
    {
        Instant start = fixtures == null ? START : Instant.now().minusSeconds(180);
        Instant end = start.plusSeconds(180);
        Snapshot stock = bank(end, 6, new Item(1333, 1), new Item(-1, 0), new Item(561, 200),
            new Item(14440, 7), new Item(ItemID.BANK_FILLER, 1), new Item(561, 22), new Item(995, 0));
        JsonObject content = parse(stock);
        check(content.get("version").getAsInt() == 1);
        check(content.keySet().equals(Set.of("version", "account_name", "exported_at", "items")));
        check(content.getAsJsonArray("items").size() == 2);
        JsonObject rune = content.getAsJsonArray("items").get(0).getAsJsonObject();
        check(rune.keySet().equals(Set.of("id", "name", "quantity")));
        check(rune.get("id").getAsInt() == 561 && rune.get("name").getAsString().equals("Nature rune"));
        check(rune.get("quantity").getAsInt() == 222);
        Session session = new Session();
        session.tick(0);
        Snapshot baseline = session.sample(true, NAME, "guide_one", start,
            skill -> 2000, () -> coins(1000));
        check(parse(baseline).get("coins_delta").getAsInt() == 0);
        for (int i = 1; i <= 300; i++)
        {
            session.tick(TimeUnit.MILLISECONDS.toNanos(i * 600L));
        }
        Snapshot sample = session.sample(true, NAME, NAME, end,
            skill -> skill == Skill.MAGIC ? 5250 : 2000, () -> coins(1123));
        JsonObject summary = parse(sample);
        check(summary.get("version").getAsInt() == 2);
        check(summary.keySet().equals(Set.of("version", "account_name", "exported_at", "started_at",
            "elapsed_seconds", "xp", "coins_delta")));
        check(summary.get("started_at").getAsString().equals(start.toString()));
        check(summary.get("elapsed_seconds").getAsInt() == 180);
        check(summary.get("coins_delta").getAsInt() == 123);
        check(summary.getAsJsonObject("xp").size() == 24);
        check(summary.getAsJsonObject("xp").get("magic").getAsInt() == 5250);
        if (fixtures != null)
        {
            Files.writeString(fixtures.resolve("bank.json"), stock.json);
            Files.writeString(fixtures.resolve("session.json"), sample.json);
            Files.writeString(fixtures.resolve("baseline.json"), baseline.json);
        }
        // Invalid names, mismatched accounts, disabled exports and closed
        // banks must stop before consulting any equipment or session data.
        for (boolean enabled : new boolean[]{false, true})
        {
            String current = enabled ? "Other" : NAME;
            check(Snapshot.bank(() -> enabled, NAME, current, start,
                () -> { throw new AssertionError("Bank accessed"); }, null, null) == null);
            check(session.sample(enabled, NAME, current, start,
                skill -> { throw new AssertionError("XP accessed"); }, null) == null);
        }
        check(Snapshot.bank(() -> true, NAME, NAME, start, () -> -1,
            () -> { throw new AssertionError("Closed bank accessed"); }, null) == null);
        check(Snapshot.bank(() -> true, NAME, NAME, start, () -> 1, () -> null, null) == null);
        check(bank(end, 2, new Item(561, 1)) == null);
        check(bank(end, 1, new Item(561, -1)) == null);
        check(bank(end, 1, new Item(562, 2)) == null);
        check(bank(end, 2, new Item(561, Integer.MAX_VALUE), new Item(561, 2)) == null);
        check(parse(bank(end, 0)).getAsJsonArray("items").size() == 0);
        check(parse(bank(end, 1, new Item(0, 1))).getAsJsonArray("items").size() == 1);
        check(session.sample(true, NAME, NAME, start, skill -> 0,
            () -> { throw new AssertionError("Unloaded character"); }) == null);
        check(parse(session.sample(true, NAME, NAME, start, skill -> 2000, () -> null))
            .get("coins_delta").isJsonNull());
        check(parse(session.sample(true, NAME, NAME, end, skill -> 2000, () -> coins(200)))
            .get("coins_delta").isJsonNull());
        session.reset();
        session.tick(0);
        session.begin(NAME, start, () -> { throw new IllegalStateException("Inventory unavailable"); });
        session.tick(TimeUnit.SECONDS.toNanos(1));
        check(parse(session.sample(true, NAME, NAME, start.plusSeconds(1), skill -> 2000, () -> coins(150)))
            .get("coins_delta").getAsInt() == 0);
        check(parse(session.sample(true, NAME, NAME, end, skill -> 2000, () -> coins(180)))
            .get("coins_delta").getAsInt() == 30);
        check(parse(session.sample(true, NAME, NAME, end, skill -> 2000,
            () -> { throw new IllegalStateException("Inventory unavailable"); }))
            .get("coins_delta").isJsonNull());
        session.reset();
        session.tick(0);
        session.sample(true, NAME, NAME, start, skill -> 2000, () -> coins(500));
        session.tick(TimeUnit.SECONDS.toNanos(2));
        session.pause();
        session.tick(TimeUnit.SECONDS.toNanos(30));
        session.tick(TimeUnit.SECONDS.toNanos(31));
        session.tick(TimeUnit.SECONDS.toNanos(100));
        JsonObject spent = parse(session.sample(true, NAME, NAME, end, skill -> 2000, () -> coins(120)));
        check(spent.get("elapsed_seconds").getAsLong() == 3);
        check(spent.get("coins_delta").getAsInt() == -380);
        JsonObject rollback = parse(session.sample(true, NAME, NAME, end, skill -> 1800, () -> coins(300)));
        check(rollback.get("elapsed_seconds").getAsLong() == 0);
        check(rollback.get("coins_delta").getAsInt() == 0);
        check(rollback.get("started_at").getAsString().equals(end.toString()));
        for (int i = 1; i <= 8; i++)
        {
            session.tick(TimeUnit.SECONDS.toNanos(100 + i));
        }
        JsonObject adjusted = parse(session.sample(true, NAME, NAME, end.plusSeconds(1), skill -> 1800, () -> coins(320)));
        check(adjusted.get("elapsed_seconds").getAsLong() == 0);
        check(adjusted.get("started_at").getAsString().equals(end.plusSeconds(1).toString()));
        Filepath base = SnapshotCheck.scratch();
        Path folder = Path.of(base.toString(), NAME);
        for (Snapshot snap : new Snapshot[]{stock, sample})
        {
            AtomicInteger checks = new AtomicInteger();
            snap.write(base, () -> checks.incrementAndGet() == 1);
            check(checks.get() == 2);
            Path file = folder.resolve(snap == stock ? "bank.json" : "session.json");
            check(!Files.exists(file));
            snap.write(base, () -> true);
            check(Files.readString(file).equals(snap.json));
            Files.delete(file);
        }
        Files.delete(folder);
        base.delete();
        System.out.println("Passed bank slot reconciliation, placeholder and filler exclusion, identity, opt-ins, bounded stacks, 24 XP totals, paused ticks, nullable carried coins, XP rollback and cancellation.");
    }
}
