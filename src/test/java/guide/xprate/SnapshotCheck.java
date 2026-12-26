package guide.xprate;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;
import net.runelite.api.Skill;
import net.runelite.client.util.Filepath;

public final class SnapshotCheck
{
    private static void check(boolean result)
    {
        if (!result)
        {
            throw new AssertionError();
        }
    }

    // The Gradle tasks set isolated Java homes. Refuse to write test data
    // into a real RuneLite installation if launched with a different setup.
    static Path pluginPath()
    {
        Path home = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        Path build = Path.of("build").toAbsolutePath().normalize();
        if (!home.equals(build.resolve("check-home")) && !home.equals(build.resolve("example-home")))
        {
            throw new IllegalStateException("Use Gradle check or exampleFiles with an isolated test home");
        }
        return home.resolve(".runelite").resolve("plugin-data").resolve("basecamp-companion");
    }

    static Filepath scratch() throws Exception
    {
        Path expected = pluginPath();
        Filepath root = new XpRatePlugin().outputRoot();
        check(Path.of(root.toString()).equals(expected));
        root.createDirectories();
        return root.createTempDir("check-");
    }

    public static void main(String[] args) throws Exception
    {
        Files.createDirectories(Path.of("build"));
        Path examples = args.length == 1 ? Path.of(args[0]) : null;
        AdventureCheck.run(examples);
        if (examples != null)
        {
            additionalExamples(examples);
        }
        LifecycleCheck.run();
        original();
    }

    private static void additionalExamples(Path examples) throws Exception
    {
        String name = "Guide One";
        JsonObject sample = new JsonParser().parse(Files.readString(examples.resolve("session.json"))).getAsJsonObject();
        Instant time = Instant.parse(sample.get("exported_at").getAsString());
        Snapshot status = Snapshot.membership(true, name, name, time, () -> 1, true);
        Snapshot rates = Snapshot.capture(true, name, name, time,
            skill -> skill == Skill.MAGIC ? 5250 : 2000, skill -> skill == Skill.MAGIC ? 40500 : 0);
        Filepath base = scratch();
        check(status.write(base, () -> true));
        check(rates.write(base, () -> true));
        for (Snapshot data : LifecycleCheck.examples(time))
        {
            check(data.write(base, () -> true));
        }
        Path folder = Path.of(base.toString(), name);
        for (String filename : new String[]{"membership.json", "xp-rate.json", "equipment.json", "quests.json", "location.json"})
        {
            Path source = folder.resolve(filename);
            Files.copy(source, examples.resolve(filename), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.delete(source);
        }
        Files.delete(folder);
        base.delete();
    }

    static void original() throws Exception
    {
        XpRateConfig defaults = new XpRateConfig() {};
        check(!defaults.enabled() && !defaults.membership() && !defaults.session() && !defaults.bank() && defaults.character().isEmpty());
        check(!defaults.quests() && !defaults.equipment() && !defaults.location());
        check(!defaults.autoProgress() && !defaults.autoBank() && !defaults.autoMap());
        check(defaults.progressHotkey().equals(net.runelite.client.config.Keybind.NOT_SET));
        check(defaults.locationHotkey().equals(net.runelite.client.config.Keybind.NOT_SET));
        check(defaults.bankHotkey().equals(net.runelite.client.config.Keybind.NOT_SET));
        Set<Integer> flags = new HashSet<>();
        var tiers = Diary.completed(id -> {
            check(flags.add(id));
            return 1;
        });
        check(flags.size() == 48 && tiers.size() == 48);
        check(tiers.get(0).getAsString().equals("Karamja:Easy"));
        check(tiers.get(47).getAsString().equals("Kourend & Kebos:Elite"));
        check(Diary.completed(id -> 0).size() == 0 && Diary.completed(id -> 2).size() == 0);
        check(Snapshot.quests(false, "Guide One", "Guide One", Instant.EPOCH, null, null) == null);
        check(Snapshot.quests(true, "Guide One", "Other", Instant.EPOCH, null, null) == null);
        Instant start = Instant.parse("2026-05-01T00:00:00Z");
        IntSupplier blocked = () -> {throw new AssertionError("Read membership without consent");};
        check(Snapshot.membership(false, "Guide One", "Guide One", start, blocked, false) == null);
        check(Snapshot.membership(true, "Guide Two", "Guide One", start, blocked, false) == null);
        check(Snapshot.membership(true, "", "Guide One", start, blocked, false) == null);
        check(Snapshot.membership(true, "Test", "Test", start, () -> 0, true) == null);
        for (int unknown : new int[]{-1, 2, 7})
        {
            check(Snapshot.membership(true, "Test", "Test", start, () -> unknown, false) == null);
        }
        for (boolean membersWorld : new boolean[]{true, false})
        {
            Snapshot active = Snapshot.membership(true, "guide_one", "Guide\u00a0One", start, () -> 1, membersWorld);
            JsonObject member = new JsonParser().parse(active.json).getAsJsonObject();
            check(member.keySet().equals(Set.of("version", "account_name", "exported_at", "members")));
            check(member.get("version").getAsInt() == 2);
            check(member.get("account_name").getAsString().equals("Guide One"));
            check(Instant.parse(member.get("exported_at").getAsString()).equals(start));
            check(member.getAsJsonPrimitive("members").isBoolean() && member.get("members").getAsBoolean());
        }
        ToIntFunction<Skill> forbidden = skill -> {throw new AssertionError("Read without consent");};
        check(Snapshot.capture(false, "Guide One", "Guide One", start, forbidden, forbidden) == null);
        check(Snapshot.capture(true, "", "Guide One", start, forbidden, forbidden) == null);
        check(Snapshot.capture(true, "Guide Two", "Guide One", start, forbidden, forbidden) == null);
        for (String invalid : new String[]{"../path", "bad\\name", "d:drive", "", " ", "1234567890123", null})
        {
            check(Snapshot.capture(true, invalid, invalid, start, forbidden, forbidden) == null);
            check(Snapshot.membership(true, invalid, invalid, start, blocked, false) == null);
        }
        check(Snapshot.capture(true, "Test", "Test", start, skill -> -1, forbidden) == null);
        Snapshot first = Snapshot.capture(true, "guide_one", "Guide\u00a0One", start,
            skill -> 2000, skill -> skill == Skill.MAGIC ? 42815 : -1);
        JsonObject parsed = new JsonParser().parse(first.json).getAsJsonObject();
        check(parsed.keySet().equals(Set.of("version", "account_name", "exported_at", "stats")));
        check(parsed.get("version").getAsInt() == 2);
        check(parsed.get("account_name").getAsString().equals("Guide One"));
        check(Instant.parse(parsed.get("exported_at").getAsString()).equals(start));
        JsonObject stats = parsed.getAsJsonObject("stats");
        check(stats.size() == Skill.values().length);
        check(stats.has("runecraft") && stats.has("sailing"));
        for (String key : stats.keySet())
        {
            JsonObject row = stats.getAsJsonObject(key);
            check(row.keySet().equals(Set.of("experience", "xp_per_hour")));
            check(row.get("experience").getAsInt() == 2000);
            check(row.get("xp_per_hour").getAsInt() == (key.equals("magic") ? 42815 : 0));
        }
        Files.createDirectories(Path.of("build"));
        Filepath base = scratch();
        Path file = Path.of(base.toString(), "Guide One", "xp-rate.json");
        Path statusFile = file.resolveSibling("membership.json");
        Snapshot free = Snapshot.membership(true, "Guide One", "Guide One", start, () -> 0, false);
        check(!new JsonParser().parse(free.json).getAsJsonObject().get("members").getAsBoolean());
        free.write(base, () -> true);
        check(Files.readString(statusFile).equals(free.json));
        check(!Files.exists(file));
        first.write(base, () -> false);
        check(!Files.exists(file));
        first.write(base, () -> true);
        check(Files.readString(file).equals(first.json));
        Snapshot second = Snapshot.capture(true, "Guide One", "Guide One", start.plusSeconds(5),
            skill -> 2111, skill -> 32000);
        AtomicInteger calls = new AtomicInteger();
        second.write(base, () -> calls.incrementAndGet() == 1);
        check(calls.get() == 2);
        check(Files.readString(file).equals(first.json));
        second.write(base, () -> true);
        check(Files.readString(file).equals(second.json));
        check(Files.readString(statusFile).equals(free.json));
        Snapshot paid = Snapshot.membership(true, "Guide One", "Guide One", start.plusSeconds(5), () -> 1, false);
        calls.set(0);
        paid.write(base, () -> calls.incrementAndGet() == 1);
        check(calls.get() == 2 && Files.readString(statusFile).equals(free.json));
        paid.write(base, () -> true);
        check(Files.readString(statusFile).equals(paid.json));
        check(Files.readString(file).equals(second.json));
        try (Stream<Path> list = Files.list(file.getParent()))
        {
            check(list.count() == 2);
        }
        Files.delete(statusFile);
        Files.delete(file);
        Files.delete(file.getParent());
        base.delete();
        System.out.println("Passed separate opt-ins, name isolation, " + stats.size() + " skills, membership status, minimal schemas, cancellation and atomic replacement.");
    }
}
