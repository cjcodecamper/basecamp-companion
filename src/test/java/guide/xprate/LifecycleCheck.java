package guide.xprate;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.inject.Guice;
import java.awt.Canvas;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.Set;
import java.util.Queue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.Player;
import net.runelite.api.Quest;
import net.runelite.api.ScriptID;
import net.runelite.api.WorldType;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.PostClientTick;
import net.runelite.api.events.ScriptPostFired;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.events.WidgetClosed;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.gameval.VarClientID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.Keybind;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.events.ClientShutdown;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.PluginChanged;
import net.runelite.client.events.ProfileChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.input.KeyManager;
import net.runelite.client.plugins.xptracker.XpTrackerPlugin;
import net.runelite.client.plugins.xptracker.XpTrackerService;

/** Real RuneLite key handling and event dispatch against simulated game data. */
final class LifecycleCheck implements XpRateConfig
{
    private static final Keybind SAVE = new Keybind(KeyEvent.VK_B, InputEvent.CTRL_DOWN_MASK);
    private final EventBus events = new EventBus(error -> { throw new AssertionError(error); });
    private final Queue<Runnable> jobs = new ArrayDeque<>();
    private final Queue<Runnable> callbacks = new ArrayDeque<>();
    private final XpRatePlugin plugin = new XpRatePlugin();
    private final Path folder = SnapshotCheck.pluginPath().resolve("Guide One");
    private final Thread clientThread = Thread.currentThread();
    private String player = "Guide One";
    private String feedback = "";
    private boolean bank, session, hidden, rates, membership;
    private boolean equipment, quests, location;
    private boolean autoProgress, autoBank, autoMap;
    private boolean equipped = true;
    private boolean ardougne = true;
    private boolean instance, wilderness, pvp;
    private boolean counterHidden, malformedCounter, unavailablePoint;
    private Runnable duringRefresh, duringQuest;
    private String interruptRead;
    private boolean revoked;
    private int wornReads, questReads, positionReads;
    private int questStatus, dragonSlayer;
    private int memberFlag = 1;
    private boolean unavailableQuest;
    private boolean unavailableTracker, unavailableDefinition, unavailableDiary;
    private String allowed = "Guide One";
    private Keybind progressKey = Keybind.NOT_SET;
    private Keybind mapKey = Keybind.NOT_SET;
    private EnumSet<WorldType> world = EnumSet.of(WorldType.MEMBERS);
    private WorldPoint point = new WorldPoint(3222, 3219, 0);
    private final WorldView top = controlled(WorldView.class, (method, args) ->
    {
        check(location && method.equals("isInstance"));
        return instance;
    });
    private Keybind hotkey = Keybind.NOT_SET;
    private int used = 3;
    private int runes = 100;
    private int tab;
    private int money = 1000;
    private int xp = 2000;
    private int bankReads;
    private int playerReads;
    private long now;
    private GameState state = GameState.LOGGED_IN;

    @Override public boolean autoProgress() { return autoProgress; }
    @Override public boolean autoBank() { return autoBank; }
    @Override public boolean autoMap() { return autoMap; }
    @Override public boolean enabled() { return rates; }
    @Override public boolean membership() { return membership; }
    @Override public boolean equipment() { return equipment; }
    @Override public boolean quests() { return quests; }
    @Override public boolean location() { return location; }
    @Override public Keybind progressHotkey() { return progressKey; }
    @Override public Keybind locationHotkey() { return mapKey; }
    @Override public boolean bank() { return bank; }
    @Override public boolean session() { return session; }
    @Override public Keybind bankHotkey() { return hotkey; }
    @Override public String character()
    {
        if (duringRefresh != null)
        {
            Runnable action = duringRefresh;
            duringRefresh = null;
            action.run();
        }
        return allowed;
    }

    private static void check(boolean ok)
    {
        if (!ok) { throw new AssertionError(); }
    }

    private interface MethodCall
    {
        Object apply(String method, Object[] args);
    }

    // Test-only doubles. The shipped plugin has no proxies or reflection.
    private static <T> T controlled(Class<T> api, MethodCall call)
    {
        return api.cast(Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[]{api},
            (proxy, method, args) -> call.apply(method.getName(), args)));
    }

    private Object client(String method, Object[] args)
    {
        check(Thread.currentThread() == clientThread);
        check(!revoked);
        if (method.equals(interruptRead))
        {
            revoked = true;
            String group = bank ? "bank" : location ? "location" : rates ? "enabled" : session ? "session"
                : quests ? "quests" : "equipment";
            bank = location = rates = session = quests = equipment = false;
            change(group);
            if (method.equals("getSkillExperience")) { return xp; }
            if (method.equals("getVarbitValue")) { return 0; }
            if (method.equals("getItemContainer")) { return AdventureCheck.worn(true); }
            check(method.equals("getWidget"));
            return controlled(Widget.class, (op, data) -> { throw new AssertionError("Revoked widget read"); });
        }
        switch (method)
        {
            case "getGameState": return state;
            case "addChatMessage":
                check(args[0] == ChatMessageType.GAMEMESSAGE && args[1].equals("") && args[3] == null);
                feedback = (String) args[2];
                check(feedback.startsWith("[Basecamp] ") && !feedback.contains(player));
                return null;
            case "getLocalPlayer":
                check(bank || session || rates || membership || location || quests || equipment);
                playerReads++;
                return controlled(Player.class, (op, data) ->
                {
                    if (op.equals("getWorldView")) { check(location); return top; }
                    if (op.equals("getWorldLocation"))
                    {
                        check(location && !instance && !wilderness && !pvp);
                        if (unavailablePoint) { throw new IllegalStateException("Position unavailable"); }
                        positionReads++;
                        return point;
                    }
                    check("getName".equals(op));
                    return player;
                });
            case "getWorldType": return world;
            case "getTopLevelWorldView": check(location); return top;
            case "getVarbitValue":
                if ((Integer) args[0] == VarbitID.INSIDE_WILDERNESS) { check(location); return wilderness ? 1 : 0; }
                if ((Integer) args[0] == VarbitID.PVP_AREA_CLIENT) { check(location); return pvp ? 1 : 0; }
                if ((Integer) args[0] == VarbitID.BANK_CURRENTTAB)
                {
                    check(bank);
                    return tab;
                }
                check(quests && character().equals(player));
                if (unavailableDiary) { throw new IllegalStateException("Diary unavailable"); }
                return ardougne && (Integer) args[0] == VarbitID.ARDOUGNE_DIARY_EASY_COMPLETE ? 1 : 0;
            case "getWidget":
                check(bank);
                return controlled(Widget.class, (op, data) ->
                {
                    boolean counter = (Integer) args[0] == InterfaceID.Bankmain.OCCUPIEDSLOTS;
                    if ("isHidden".equals(op)) { return counter ? counterHidden : hidden; }
                    check("getText".equals(op) && counter);
                    return malformedCounter ? "," + used : "<col=ffffff>" + used + "</col>";
                });
            case "runScript":
                Object[] parameters = (Object[]) args[0];
                check(quests && character().equals(player) && parameters.length == 2);
                check((Integer) parameters[0] == ScriptID.QUEST_STATUS_GET);
                questReads++;
                if (unavailableQuest) { throw new IllegalStateException("Quest status unavailable"); }
                int id = (Integer) parameters[1];
                questStatus = id == 17 ? 2 : id == 31 ? dragonSlayer : 1;
                if (duringQuest != null)
                {
                    Runnable action = duringQuest;
                    duringQuest = null;
                    action.run();
                }
                return null;
            case "getIntStack":
                check(quests);
                return new int[]{questStatus};
            case "getItemContainer":
                if ((Integer) args[0] == InventoryID.WORN)
                {
                    check(equipment && character().equals(player));
                    wornReads++;
                    return AdventureCheck.worn(equipped);
                }
                if ((Integer) args[0] == InventoryID.BANK)
                {
                    check(bank && !hidden && tab != 15 && character().equals(player));
                    bankReads++;
                    return AdventureCheck.container(new Item(561, runes), new Item(14440, 1), new Item(1333, 1));
                }
                check(session && (Integer) args[0] == InventoryID.INV);
                return AdventureCheck.coins(money);
            case "getItemDefinition":
                check(bank || equipment);
                if (unavailableDefinition) { throw new IllegalStateException("Definition unavailable"); }
                return AdventureCheck.definition((Integer) args[0]);
            case "getSkillExperience":
                check((session || rates) && character().equals(player));
                return xp;
            case "getVarcIntValue":
                check(membership && character().equals(player) && (Integer) args[0] == VarClientID.PLAYERMEMBER);
                return memberFlag;
            default: throw new AssertionError("Unexpected API call " + method);
        }
    }

    private void change(String key)
    {
        ConfigChanged update = new ConfigChanged();
        update.setGroup(XpRateConfig.GROUP);
        update.setKey(key);
        events.post(update);
    }

    private void state(GameState next)
    {
        state = next;
        GameStateChanged change = new GameStateChanged();
        change.setGameState(next);
        events.post(change);
    }

    private void ticks(int count)
    {
        for (int i = 0; i < count; i++)
        {
            now += TimeUnit.MILLISECONDS.toNanos(600);
            int before = questReads;
            events.post(new GameTick());
            check(questReads - before <= 32);
        }
    }

    private void frames()
    {
        for (int frame = 0; frame < 16; frame++)
        {
            int before = questReads;
            events.post(new PostClientTick());
            check(questReads - before <= 32);
        }
    }

    private void openBank()
    {
        events.post(new ScriptPostFired(ScriptID.BANKMAIN_FINISHBUILDING));
        ticks(2);
    }

    private void closeBank()
    {
        events.post(new WidgetClosed(InterfaceID.BANKMAIN, 0, true));
    }

    // Feed one synthetic key event directly to this test's isolated KeyManager.
    // No desktop events, game window, OS input or Robot are involved.
    private boolean key(int action)
    {
        KeyEvent event = new KeyEvent(new Canvas(), action, 0, SAVE.getModifiers(), SAVE.getKeyCode(), 'b')
        {
            @Override public int getExtendedKeyCode() { return getKeyCode(); }
        };
        if (action == KeyEvent.KEY_PRESSED) { plugin.keys.processKeyPressed(event); }
        else { plugin.keys.processKeyReleased(event); }
        return event.isConsumed();
    }

    private void press()
    {
        feedback = "";
        check(key(KeyEvent.KEY_PRESSED));
        check(key(KeyEvent.KEY_PRESSED));
        key(KeyEvent.KEY_RELEASED);
        check(callbacks.size() == 1); // Suppress key repeat until release.
    }

    private void request()
    {
        press();
        callbacks.remove().run();
    }

    private void finish()
    {
        check(jobs.size() == 1);
        jobs.remove().run();
        callbacks.remove().run();
    }

    private static JsonObject read(Path target) throws Exception
    {
        return new JsonParser().parse(Files.readString(target)).getAsJsonObject();
    }

    private void initialize()
    {
        check(!Files.exists(folder));
        plugin.clock = () -> now;
        plugin.utc = () -> Instant.parse("2026-05-01T10:00:00Z").plusNanos(now);
        plugin.client = controlled(Client.class, this::client);
        plugin.config = this;
        plugin.keys = Guice.createInjector(binder ->
        {
            binder.bind(EventBus.class).toInstance(events);
            binder.bind(Client.class).toInstance(plugin.client);
        }).getInstance(KeyManager.class);
        plugin.clientThread = new ClientThread()
        {
            @Override public void invokeLater(Runnable task) { callbacks.add(task); }
        };
        plugin.tracker = controlled(XpTrackerService.class, (method, args) ->
        {
            check(!revoked && rates && method.equals("getXpHr") && Thread.currentThread() == clientThread);
            if (unavailableTracker) { throw new IllegalStateException("Tracker unavailable"); }
            return 500;
        });
        plugin.executor = controlled(ScheduledExecutorService.class, (method, args) ->
        {
            check("execute".equals(method));
            jobs.add((Runnable) args[0]);
            return null;
        });
        plugin.startUp();
        check(plugin.getName().equals("Basecamp Companion"));
        events.register(plugin);
    }

    private void start()
    {
        initialize();
        ticks(2);
        check(jobs.isEmpty() && !key(KeyEvent.KEY_PRESSED));
    }

    private void bankChecks() throws Exception
    {
        Path stock = folder.resolve("bank.json");
        hotkey = SAVE;
        change("bankHotkey");
        check(!key(KeyEvent.KEY_PRESSED)); // Not opted in.
        bank = true;
        hotkey = Keybind.NOT_SET;
        change("bank");
        check(!key(KeyEvent.KEY_PRESSED));
        hotkey = SAVE;
        change("bankHotkey");
        press();
        openBank(); // A closed-bank keypress cannot carry over.
        callbacks.remove().run();
        check(feedback.contains("Open") && jobs.isEmpty());
        ticks(200);
        check(jobs.isEmpty() && bankReads == 0 && playerReads == 0);
        events.post(new ItemContainerChanged(InventoryID.BANK, AdventureCheck.container()));
        ticks(1);
        request();
        check(feedback.contains("settle") && jobs.isEmpty());
        ticks(1);
        player = "Other";
        request();
        check(feedback.contains("Character") && jobs.isEmpty() && bankReads == 0);
        player = character();
        hidden = true;
        request();
        hidden = false;
        tab = 15;
        request();
        tab = 0;
        counterHidden = true;
        request();
        counterHidden = false;
        malformedCounter = true;
        request();
        malformedCounter = false;
        VarbitChanged switched = new VarbitChanged();
        switched.setVarbitId(VarbitID.BANK_CURRENTTAB);
        tab = 15;
        events.post(switched);
        ticks(2);
        press();
        tab = 0;
        events.post(switched);
        callbacks.remove().run(); // Do not defer a potion storage shortcut to the bank.
        ticks(1);
        request();
        check(jobs.isEmpty() && bankReads == 0);
        ticks(1);
        unavailableDefinition = true;
        request();
        check(feedback.contains("complete") && jobs.isEmpty());
        unavailableDefinition = false;
        used = 4;
        request();
        check(feedback.contains("complete") && jobs.isEmpty());
        used = 3;
        request();
        closeBank();
        finish();
        check(feedback.contains("cancelled") && !Files.exists(stock));

        openBank();
        request();
        events.post(new ItemContainerChanged(InventoryID.BANK, AdventureCheck.container()));
        finish();
        check(!Files.exists(stock));
        ticks(2);
        press();
        ticks(10); // Queued keypress expired.
        callbacks.remove().run();
        check(jobs.isEmpty());
        request();
        ticks(10); // Queued file write expired.
        finish();
        check(!Files.exists(stock));
        request();
        bank = false;
        change("bank");
        bank = true;
        change("bank");
        finish();
        check(!Files.exists(stock));
        openBank();
        request();
        events.post(new ProfileChanged());
        finish();
        check(!Files.exists(stock));
        openBank();
        request();
        events.post(new RuneScapeProfileChanged("before", "after"));
        finish();
        check(!Files.exists(stock));

        openBank();
        request();
        request(); // No second snapshot while the writer is busy.
        finish();
        check(feedback.contains("saved locally"));
        check(read(stock).getAsJsonArray("items").size() == 2);
        int reads = bankReads;
        closeBank();
        openBank();
        ticks(97);
        request();
        check(feedback.contains("one save per minute") && jobs.isEmpty() && bankReads == reads);
        ticks(101);
        check(jobs.isEmpty() && bankReads == reads); // No periodic bank exports.
        String old = Files.readString(stock);
        request();
        events.post(new ClientShutdown());
        finish();
        check(!key(KeyEvent.KEY_PRESSED) && Files.readString(stock).equals(old));
        events.unregister(plugin);
        Files.delete(stock);
        Files.delete(folder);
        System.out.println("Passed manual bank hotkey, opt-in, stale, incomplete, mismatched, repeated, cancelled and rate-limited saves.");
    }

    private void regularChecks() throws Exception
    {
        Path summary = folder.resolve("session.json");
        Path status = folder.resolve("membership.json");
        Path hourly = folder.resolve("xp-rate.json");
        Path gear = folder.resolve("equipment.json");
        Path log = folder.resolve("quests.json");
        session = membership = rates = quests = equipment = true;
        change("session");
        XpTrackerPlugin tracker = new XpTrackerPlugin();
        events.post(new PluginChanged(tracker, true));
        player = "Other";
        ticks(6001);
        check(jobs.isEmpty() && !Files.exists(folder));
        player = character();
        ticks(1);
        money = 1300;
        xp = 2500;
        ticks(5999);
        frames();
        check(jobs.isEmpty() && !Files.exists(folder) && wornReads == 0 && questReads == 0);
        ticks(1);
        frames();
        jobs.remove().run();
        JsonObject earned = read(summary);
        check(earned.get("elapsed_seconds").getAsInt() == 3600);
        check(earned.get("coins_delta").getAsInt() == 300);
        check(earned.getAsJsonObject("xp").get("magic").getAsInt() == 2500);
        check(read(status).get("members").getAsBoolean());
        check(read(hourly).getAsJsonObject("stats").getAsJsonObject("magic").get("xp_per_hour").getAsInt() == 500);
        check(read(gear).getAsJsonArray("equipment").size() == 1);
        check(read(log).getAsJsonArray("quests").size() == 2);
        check(questReads == Quest.values().length && bankReads == 0 && positionReads == 0);
        state(GameState.LOADING);
        now += TimeUnit.SECONDS.toNanos(30);
        state(GameState.LOGGED_IN);
        ticks(5949);
        check(jobs.isEmpty());
        ticks(1);
        frames();
        jobs.remove().run();
        check(read(summary).get("elapsed_seconds").getAsInt() == 7169);
        String old = Files.readString(summary);
        ticks(5999);
        state(GameState.HOPPING);
        state(GameState.LOGGED_IN);
        ticks(6000);
        frames();
        check(jobs.isEmpty());
        ticks(1);
        frames();
        jobs.remove().run();
        check(read(summary).get("coins_delta").getAsInt() == 0);
        check(read(summary).get("elapsed_seconds").getAsInt() == 3600);
        check(!Files.readString(summary).equals(old));
        old = Files.readString(summary);
        ticks(6000);
        frames();
        plugin.shutDown();
        jobs.remove().run();
        check(Files.readString(summary).equals(old));
        events.unregister(plugin);
        for (Path file : new Path[]{summary, hourly, status, gear, log}) { Files.delete(file); }
        Files.delete(folder);
        System.out.println("Passed first-hour silence, hourly five-file progress, long session timing, loading, hop reset and shutdown.");
    }

    private void progressChecks() throws Exception
    {
        Path gear = folder.resolve("equipment.json");
        Path log = folder.resolve("quests.json");
        Path status = folder.resolve("membership.json");
        Path hourly = folder.resolve("xp-rate.json");
        Path summary = folder.resolve("session.json");
        progressKey = SAVE;
        change("progressHotkey");
        bank = location = true;
        change("bank");
        check(!key(KeyEvent.KEY_PRESSED)); // neither manual feed shares the progress shortcut
        equipment = true;
        change("equipment");
        hotkey = SAVE;
        change("bankHotkey");
        openBank();
        request();
        check(feedback.contains("different") && jobs.isEmpty());
        hotkey = Keybind.NOT_SET;
        mapKey = SAVE;
        change("locationHotkey");
        request();
        check(feedback.contains("different") && jobs.isEmpty());
        mapKey = Keybind.NOT_SET;
        change("locationHotkey");
        request();
        request();
        check(jobs.size() == 1 && wornReads == 1);
        finish();
        check(feedback.contains("1 of 1") && !Files.exists(log) && !Files.exists(summary));
        JsonObject item = read(gear).getAsJsonArray("equipment").get(0).getAsJsonObject();
        check(item.keySet().equals(Set.of("slot", "name", "id", "quantity")));
        check(item.get("id").getAsInt() == 1333 && item.get("slot").getAsString().equals("weapon"));
        String first = Files.readString(gear);
        quests = membership = rates = session = true;
        change("quests");
        ticks(99);
        request();
        check(feedback.contains("one save per minute") && jobs.isEmpty());
        ticks(1);
        request();
        frames();
        finish();
        check(feedback.contains("4 of 5") && !Files.exists(hourly)); // tracker inactive
        check(!first.equals(Files.readString(gear))); // explicit refresh of unchanged equipment
        check(read(log).getAsJsonArray("quests").get(1).getAsJsonObject().get("state").getAsString().equals("in_progress"));
        check(read(log).getAsJsonArray("completed_diaries").get(0).getAsString().equals("Ardougne:Easy"));
        String firstLog = Files.readString(log);
        events.post(new PluginChanged(new XpTrackerPlugin(), true));
        ticks(100);
        request();
        frames();
        finish();
        check(feedback.contains("5 of 5") && Files.exists(hourly));
        check(!firstLog.equals(Files.readString(log))); // explicit refresh of unchanged quest record
        check(bankReads == 0 && positionReads == 0 && !Files.exists(folder.resolve("bank.json"))
            && !Files.exists(folder.resolve("location.json")));
        ardougne = false;
        events.post(new VarbitChanged());
        ticks(5999);
        frames();
        check(jobs.isEmpty()); // manual save has restarted the automatic hour
        ticks(1);
        frames();
        jobs.remove().run();
        check(read(log).getAsJsonArray("completed_diaries").size() == 0);
        check(read(gear).getAsJsonArray("equipment").size() == 1);
        check(bankReads == 0 && positionReads == 0);
        ticks(100);
        equipped = false;
        request();
        frames();
        equipment = false;
        change("equipment");
        finish();
        check(read(gear).getAsJsonArray("equipment").size() == 1);
        plugin.shutDown();
        events.unregister(plugin);
        for (Path file : new Path[]{summary, hourly, status, gear, log}) { Files.delete(file); }
        Files.delete(folder);
        System.out.println("Passed manual progress opt-ins, partial saves, repeats, conflicts, hourly reset, diary refresh, revocation and bank/map isolation.");
    }

    private void mapChecks() throws Exception
    {
        Path file = folder.resolve("location.json");
        mapKey = SAVE;
        change("locationHotkey");
        check(!key(KeyEvent.KEY_PRESSED));
        location = true;
        change("location");
        ticks(200);
        check(positionReads == 0 && playerReads == 0 && jobs.isEmpty());
        bank = true;
        hotkey = SAVE;
        change("bank");
        request();
        check(feedback.contains("different") && positionReads == 0 && jobs.isEmpty());
        bank = false;
        change("bank");
        player = "Other";
        request();
        check(feedback.contains("Character") && positionReads == 0);
        player = character();
        for (WorldType type : WorldType.values())
        {
            if (type != WorldType.MEMBERS && type != WorldType.SKILL_TOTAL)
            {
                world = EnumSet.of(type);
                request();
                check(feedback.contains("surface") && jobs.isEmpty() && positionReads == 0);
            }
        }
        world = EnumSet.noneOf(WorldType.class);
        instance = true;
        request();
        instance = false;
        pvp = true;
        request();
        pvp = false;
        wilderness = true;
        request();
        wilderness = false;
        check(positionReads == 0 && jobs.isEmpty());
        for (WorldPoint bad : new WorldPoint[]{new WorldPoint(3222, 3219, 1), new WorldPoint(3000, 3700, 0),
            new WorldPoint(900, 3219, 0), new WorldPoint(3222, 9999, 0)})
        {
            point = bad;
            request();
            check(jobs.isEmpty() && !Files.exists(file));
        }
        point = new WorldPoint(3222, 3219, 0);
        unavailablePoint = true;
        request();
        check(feedback.contains("surface") && jobs.isEmpty());
        unavailablePoint = false;
        press();
        ticks(10);
        callbacks.remove().run();
        check(feedback.contains("expired") && jobs.isEmpty());
        request();
        VarbitChanged wild = new VarbitChanged();
        wild.setVarbitId(VarbitID.INSIDE_WILDERNESS);
        events.post(wild);
        finish();
        check(!Files.exists(file));
        request();
        location = false;
        change("location");
        finish();
        check(!Files.exists(file));
        location = true;
        change("location");
        request();
        finish();
        JsonObject export = read(file);
        check(export.keySet().equals(Set.of("version", "account_name", "exported_at", "x", "y", "plane")));
        check(export.get("x").getAsInt() == 3222 && export.get("y").getAsInt() == 3219);
        int reads = positionReads;
        request();
        ticks(200);
        check(positionReads == reads && feedback.contains("one save per minute") && jobs.isEmpty());
        plugin.shutDown();
        events.unregister(plugin);
        Files.delete(file);
        Files.delete(folder);
        System.out.println("Passed single-key map export, world and area exclusions, no passive reads, cancellation and cooldown.");
    }

    private void auditChecks() throws Exception
    {
        Path status = folder.resolve("membership.json");
        Path log = folder.resolve("quests.json");
        membership = quests = equipment = session = bank = true;
        hotkey = SAVE;
        change("bank");
        for (WorldType type : new WorldType[]{WorldType.SEASONAL, WorldType.DEADMAN, WorldType.BETA_WORLD,
            WorldType.TOURNAMENT_WORLD, WorldType.PVP_ARENA, WorldType.QUEST_SPEEDRUNNING,
            WorldType.LAST_MAN_STANDING, WorldType.NOSAVE_MODE, WorldType.FRESH_START_WORLD})
        {
            world = EnumSet.of(WorldType.MEMBERS, type);
            openBank();
            request();
            check(feedback.contains("regular character"));
            ticks(6001);
            frames();
            check(playerReads == 0 && jobs.isEmpty() && !Files.exists(folder));
        }
        session = equipment = bank = false;
        progressKey = SAVE;
        change("session");
        world = EnumSet.noneOf(WorldType.class);
        ticks(2);
        request();
        events.post(new PostClientTick());
        check(questReads == 32 && !Files.exists(folder));
        state(GameState.HOPPING);
        world = EnumSet.of(WorldType.SEASONAL);
        state(GameState.LOGGED_IN);
        frames();
        request();
        frames();
        check(questReads == 32 && jobs.isEmpty() && !Files.exists(log));
        state(GameState.HOPPING);
        world = EnumSet.noneOf(WorldType.class);
        state(GameState.LOGGED_IN);
        unavailableQuest = true;
        request();
        frames();
        finish();
        check(feedback.contains("1 of 2") && !Files.exists(log));
        check(read(status).get("members").getAsBoolean()); // member on free world
        memberFlag = 0;
        unavailableQuest = false;
        ticks(100);
        request();
        frames();
        finish();
        check(!read(status).get("members").getAsBoolean());
        check(questReads == 33 + Quest.values().length && Files.exists(log));
        String old = Files.readString(log);
        ticks(100);
        request();
        frames();
        state(GameState.LOGIN_SCREEN);
        finish();
        check(Files.readString(log).equals(old));
        state(GameState.LOGGED_IN);
        press();
        ticks(10);
        callbacks.remove().run();
        check(jobs.isEmpty());
        request();
        frames();
        plugin.shutDown();
        finish();
        check(Files.readString(log).equals(old));
        events.unregister(plugin);
        Files.delete(status);
        Files.delete(log);
        Files.delete(folder);
        System.out.println("Passed separate worlds, members on free worlds, interrupted quest scans, partial recovery, logout and cancellation.");
    }

    private void failureChecks() throws Exception
    {
        Path ratesFile = folder.resolve("xp-rate.json");
        Path status = folder.resolve("membership.json");
        Path gear = folder.resolve("equipment.json");
        Path log = folder.resolve("quests.json");
        events.post(new PluginChanged(new XpTrackerPlugin(), true));
        progressKey = SAVE;
        rates = equipment = quests = true;
        change("enabled");
        unavailableTracker = unavailableDefinition = unavailableDiary = true;
        request();
        frames();
        finish();
        check(feedback.contains("0 of 3") && !Files.exists(folder));

        // No successful save yet. A retry must not wait for a cooldown.
        membership = true;
        change("membership");
        request();
        frames();
        finish();
        check(feedback.contains("1 of 4") && read(status).get("members").getAsBoolean());
        check(!Files.exists(ratesFile) && !Files.exists(gear) && !Files.exists(log));
        request();
        check(feedback.contains("one save per minute") && jobs.isEmpty());
        ticks(100);

        unavailableTracker = unavailableDefinition = unavailableDiary = false;
        request();
        events.post(new PostClientTick());
        ticks(10);
        frames();
        check(feedback.contains("expired") && jobs.isEmpty() && !Files.exists(log));
        request();
        frames();
        finish();
        check(feedback.contains("4 of 4"));
        plugin.shutDown();
        events.unregister(plugin);
        for (Path file : new Path[]{ratesFile, status, gear, log}) { Files.delete(file); }
        Files.delete(folder);
        System.out.println("Passed independent source failures, retry, partial-save cooldown and manual quest timeout.");
    }

    private void keyChecks()
    {
        location = true;
        mapKey = Keybind.CTRL;
        change("locationHotkey");
        KeyEvent control = new KeyEvent(new Canvas(), KeyEvent.KEY_PRESSED, 0, InputEvent.CTRL_DOWN_MASK,
            KeyEvent.VK_CONTROL, KeyEvent.CHAR_UNDEFINED)
        {
            @Override public int getExtendedKeyCode() { return getKeyCode(); }
        };
        plugin.keys.processKeyPressed(control);
        check(callbacks.isEmpty());
        mapKey = new Keybind(KeyEvent.VK_ALT_GRAPH, InputEvent.ALT_GRAPH_DOWN_MASK);
        change("locationHotkey");
        KeyEvent altGraph = new KeyEvent(new Canvas(), KeyEvent.KEY_PRESSED, 0, InputEvent.ALT_GRAPH_DOWN_MASK,
            KeyEvent.VK_ALT_GRAPH, KeyEvent.CHAR_UNDEFINED)
        {
            @Override public int getExtendedKeyCode() { return getKeyCode(); }
        };
        plugin.keys.processKeyPressed(altGraph);
        check(!altGraph.isConsumed() && callbacks.isEmpty());
        mapKey = new Keybind(KeyEvent.VK_Q, 0);
        change("locationHotkey");
        KeyEvent international = new KeyEvent(new Canvas(), KeyEvent.KEY_PRESSED, 0, InputEvent.ALT_GRAPH_DOWN_MASK,
            KeyEvent.VK_Q, '@')
        {
            @Override public int getExtendedKeyCode() { return getKeyCode(); }
        };
        plugin.keys.processKeyPressed(international);
        check(!international.isConsumed() && callbacks.isEmpty());
        mapKey = SAVE;
        change("locationHotkey");
        check(key(KeyEvent.KEY_PRESSED));
        KeyEvent shortcut = new KeyEvent(new Canvas(), KeyEvent.KEY_TYPED, 0, SAVE.getModifiers(), KeyEvent.VK_UNDEFINED, 'b');
        plugin.keys.processKeyTyped(shortcut);
        check(shortcut.isConsumed());
        KeyEvent other = new KeyEvent(new Canvas(), KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_T, 't')
        {
            @Override public int getExtendedKeyCode() { return getKeyCode(); }
        };
        plugin.keys.processKeyPressed(other);
        KeyEvent text = new KeyEvent(new Canvas(), KeyEvent.KEY_TYPED, 0, 0, KeyEvent.VK_UNDEFINED, 't');
        plugin.keys.processKeyTyped(text);
        check(!other.isConsumed() && !text.isConsumed());
        key(KeyEvent.KEY_RELEASED);
        change("equipment");
        callbacks.remove().run();
        check(jobs.isEmpty());
        check(key(KeyEvent.KEY_PRESSED));
        state(GameState.LOGIN_SCREEN);
        key(KeyEvent.KEY_RELEASED); // RuneLite filters this release.
        state(GameState.LOGGING_IN);
        check(!key(KeyEvent.KEY_PRESSED));
        state(GameState.LOGGED_IN);
        KeyEvent typed = new KeyEvent(new Canvas(), KeyEvent.KEY_TYPED, 0, 0, KeyEvent.VK_UNDEFINED, 't');
        plugin.keys.processKeyTyped(typed);
        check(!typed.isConsumed() && callbacks.size() == 1);
        callbacks.remove().run();
        check(jobs.isEmpty() && positionReads == 0);
        check(key(KeyEvent.KEY_PRESSED));
        change("equipment");
        check(key(KeyEvent.KEY_PRESSED));
        key(KeyEvent.KEY_RELEASED);
        check(callbacks.size() == 1); // no auto-repeat after an unrelated settings edit
        callbacks.remove().run();
        check(jobs.isEmpty() && positionReads == 0); // stale request
        allowed = "";
        change("character");
        check(!key(KeyEvent.KEY_PRESSED));
        plugin.shutDown();
        events.unregister(plugin);
        System.out.println("Passed modifier safety, typing after relogin, key repeat across settings edits and blank-name listener removal.");
    }

    private void consentChecks() throws Exception
    {
        membership = true;
        progressKey = SAVE;
        change("membership");
        request();
        player = "Other";
        ticks(1); // Even a save requested before the first matching tick must stop.
        finish();
        check(!Files.exists(folder));
        player = allowed;
        ticks(6000);
        equipment = true;
        duringRefresh = () -> ticks(1); // Timer becomes due during the config event.
        change("equipment");
        check(jobs.isEmpty() && wornReads == 0);
        ticks(6000);
        check(jobs.isEmpty() && wornReads == 0);
        ticks(1);
        check(jobs.size() == 1 && wornReads == 1);
        plugin.shutDown();
        jobs.remove().run();
        check(!Files.exists(folder));
        events.unregister(plugin);
        System.out.println("Passed first-tick account loss and a newly enabled feed at the hourly boundary.");
    }

    private void earlySaveChecks() throws Exception
    {
        progressKey = SAVE;
        quests = session = true;
        change("session");
        request();
        duringQuest = () ->
        {
            quests = false;
            change("quests");
            quests = true;
            change("quests");
        };
        frames();
        check(questReads == 1 && jobs.isEmpty());
        request();
        frames();
        finish(); // Manual session save before the first matching game tick.
        player = "Other";
        ticks(1);
        player = allowed;
        money += 100;
        ticks(100);
        request();
        frames();
        finish();
        Path summary = folder.resolve("session.json");
        check(read(summary).get("coins_delta").getAsInt() == 0);
        plugin.shutDown();
        events.unregister(plugin);
        Files.delete(summary);
        Files.delete(folder.resolve("quests.json"));
        Files.delete(folder);
        System.out.println("Passed mid-frame quest cancellation and account loss after a completed early session save.");
    }

    private void interruptedReadChecks()
    {
        events.post(new PluginChanged(new XpTrackerPlugin(), true));
        progressKey = mapKey = hotkey = SAVE;
        for (String feed : new String[]{"enabled", "session", "bank", "location", "equipment", "quests"})
        {
            revoked = false;
            rates = feed.equals("enabled");
            session = feed.equals("session");
            bank = feed.equals("bank");
            location = feed.equals("location");
            equipment = feed.equals("equipment");
            quests = feed.equals("quests");
            change(feed);
            if (bank) { openBank(); }
            interruptRead = bank ? "getWidget" : equipment ? "getItemContainer"
                : location || quests ? "getVarbitValue" : "getSkillExperience";
            request();
            frames();
            check(revoked && jobs.isEmpty() && callbacks.isEmpty() && !Files.exists(folder));
        }
        plugin.shutDown();
        events.unregister(plugin);
        System.out.println("Passed mid-read revocation for XP, session, bank, map, equipment and diary data.");
    }

    // Optional manual saves must also start each automatic cooldown.
    private void mixedChecks() throws Exception
    {
        bank = equipment = location = true;
        progressKey = SAVE;
        change("equipment");
        request();
        finish();
        progressKey = Keybind.NOT_SET;
        hotkey = SAVE;
        change("bankHotkey");
        openBank();
        request();
        finish();
        hotkey = Keybind.NOT_SET;
        mapKey = SAVE;
        change("locationHotkey");
        request();
        finish();
        mapKey = Keybind.NOT_SET;
        autoProgress = autoBank = autoMap = true;
        change("autoProgress");
        change("autoBank");
        change("autoMap");
        openBank();
        ticks(147);
        check(jobs.isEmpty() && positionReads == 1);
        location = false;
        change("location");
        ticks(5848);
        check(jobs.isEmpty() && wornReads == 1 && bankReads == 1);
        endAutomatic();
    }

    private static final String[] EXPORTS = {
        "xp-rate", "membership", "equipment", "quests", "session", "bank", "location"
    };

    // No synthetic keyboard events in this path. Exercise the real subscriber,
    // delayed executor and RuneLite-managed directory with a simulated clock.
    private void startAutomatic()
    {
        check(progressKey == Keybind.NOT_SET && hotkey == Keybind.NOT_SET && mapKey == Keybind.NOT_SET);
        initialize();
        events.post(new PluginChanged(new XpTrackerPlugin(), true));
    }

    private void flushAutomatic(int expectedJobs)
    {
        check(jobs.size() == expectedJobs);
        while (!jobs.isEmpty())
        {
            jobs.remove().run();
        }
        check(callbacks.isEmpty() && feedback.isEmpty());
    }

    private void assertFiles(boolean progress, boolean stock, boolean map)
    {
        for (int i = 0; i < EXPORTS.length; i++)
        {
            boolean expected = i < 5 ? progress : i == 5 ? stock : map;
            check(Files.isRegularFile(folder.resolve(EXPORTS[i] + ".json")) == expected);
        }
    }

    private void endAutomatic() throws Exception
    {
        plugin.shutDown();
        events.unregister(plugin);
        for (String name : EXPORTS)
        {
            Files.deleteIfExists(folder.resolve(name + ".json"));
        }
        Files.deleteIfExists(folder); // Unexpected history or temporary files fail the test.
    }

    private void independentMapSetting() throws Exception
    {
        equipment = true; // Existing hourly progress, no early save or map consent.
        startAutomatic();
        ticks(5901); // 59 minutes after the first matching tick.
        autoMap = true;
        change("autoMap");
        ticks(99);
        check(jobs.isEmpty() && wornReads == 0);
        ticks(1);
        flushAutomatic(1);
        check(wornReads == 1 && positionReads == 0);
        check(Files.isRegularFile(folder.resolve("equipment.json")));
        endAutomatic();
    }

    private void returnFromPotionStorage() throws Exception
    {
        bank = autoBank = true;
        tab = 15;
        startAutomatic();
        openBank();
        check(jobs.isEmpty() && bankReads == 0);
        tab = 0;
        VarbitChanged changed = new VarbitChanged();
        changed.setVarbitId(VarbitID.BANK_CURRENTTAB);
        events.post(changed);
        ticks(1);
        check(jobs.isEmpty() && bankReads == 0);
        ticks(1); // Potion storage must not spend the normal bank's retry allowance.
        flushAutomatic(1);
        check(bankReads == 1);
        assertFiles(false, true, false);
        endAutomatic();
    }

    private void checkProgressTimes(Instant xpTime, Instant otherTime) throws Exception
    {
        for (int i = 0; i < 5; i++)
        {
            Path file = folder.resolve(EXPORTS[i] + ".json");
            Instant expected = i == 0 ? xpTime : otherTime;
            if (expected == null)
            {
                check(!Files.exists(file));
            }
            else
            {
                check(Instant.parse(read(file).get("exported_at").getAsString()).equals(expected));
            }
        }
    }

    private void missingProgressFile(boolean lateOptIn) throws Exception
    {
        autoProgress = membership = equipment = quests = session = true;
        rates = unavailableTracker = !lateOptIn;
        startAutomatic();
        ticks(18);
        frames();
        flushAutomatic(1);
        Instant first = plugin.utc.get();
        checkProgressTimes(null, first);
        unavailableTracker = false;
        if (lateOptIn)
        {
            rates = true;
            change("enabled");
        }
        ticks(99);
        frames();
        check(jobs.isEmpty());
        ticks(1);
        frames();
        flushAutomatic(1);
        Instant retry = plugin.utc.get();
        checkProgressTimes(retry, first);
        check(wornReads == 1 && questReads == Quest.values().length);

        // A later XP save cannot postpone or duplicate the four original saves.
        ticks(5899);
        frames();
        check(jobs.isEmpty());
        ticks(1);
        frames();
        flushAutomatic(1);
        Instant hourly = plugin.utc.get();
        checkProgressTimes(retry, hourly);
        ticks(99);
        frames();
        check(jobs.isEmpty());
        ticks(1);
        frames();
        flushAutomatic(1);
        checkProgressTimes(plugin.utc.get(), hourly);
        check(wornReads == 2 && questReads == 2 * Quest.values().length);
        endAutomatic();
    }

    private void selections(int mask) throws Exception
    {
        rates = membership = equipment = quests = session = bank = location = true;
        autoProgress = (mask & 1) != 0;
        autoBank = (mask & 2) != 0;
        autoMap = (mask & 4) != 0;
        startAutomatic();
        ticks(16);
        events.post(new ScriptPostFired(ScriptID.BANKMAIN_FINISHBUILDING));
        ticks(1); // 9.6 seconds after first matching tick, and only one stable bank tick.
        frames();
        check(jobs.isEmpty() && wornReads == 0 && questReads == 0 && bankReads == 0 && positionReads == 0);
        ticks(1);
        frames();
        flushAutomatic(Integer.bitCount(mask));
        assertFiles(autoProgress, autoBank, autoMap);
        check(wornReads == (autoProgress ? 1 : 0) && questReads == (autoProgress ? Quest.values().length : 0));
        check(bankReads == (autoBank ? 1 : 0) && positionReads == (autoMap ? 1 : 0));
        if (mask == 7)
        {
            for (String name : EXPORTS)
            {
                JsonObject file = read(folder.resolve(name + ".json"));
                check(file.get("account_name").getAsString().equals(player));
                check(Instant.parse(file.get("exported_at").getAsString()).equals(plugin.utc.get()));
            }
            check(read(folder.resolve("xp-rate.json")).getAsJsonObject("stats").getAsJsonObject("magic").get("xp_per_hour").getAsInt() == 500);
            check(read(folder.resolve("membership.json")).get("members").getAsBoolean());
            check(read(folder.resolve("equipment.json")).getAsJsonArray("equipment").size() == 1);
            check(read(folder.resolve("quests.json")).getAsJsonArray("completed_diaries").size() == 1);
            check(read(folder.resolve("session.json")).get("elapsed_seconds").getAsInt() == 10);
            check(read(folder.resolve("bank.json")).getAsJsonArray("items").size() == 2);
            check(read(folder.resolve("location.json")).get("x").getAsInt() == 3222);
            xp += 400;
            money += 25;
            runes += 50;
            equipped = ardougne = false;
            point = new WorldPoint(3223, 3219, 0);
            events.post(new ItemContainerChanged(InventoryID.BANK, AdventureCheck.container()));
            // The map can refresh every 90 seconds. Progress and bank data
            // cannot. Exercise every boundary in a complete simulated hour.
            for (int interval = 1; interval <= 40; interval++)
            {
                ticks(149);
                frames();
                check(jobs.isEmpty() && bankReads == 1 && positionReads == interval && wornReads == 1);
                ticks(1);
                frames();
                flushAutomatic(interval == 40 ? 3 : 1);
            }
            check(read(folder.resolve("xp-rate.json")).getAsJsonObject("stats").getAsJsonObject("magic").get("experience").getAsInt() == xp);
            check(read(folder.resolve("equipment.json")).getAsJsonArray("equipment").size() == 0);
            check(read(folder.resolve("quests.json")).getAsJsonArray("completed_diaries").size() == 0);
            JsonObject elapsed = read(folder.resolve("session.json"));
            check(elapsed.get("elapsed_seconds").getAsInt() == 3610 && elapsed.get("coins_delta").getAsInt() == 25);
            check(read(folder.resolve("bank.json")).getAsJsonArray("items").get(0).getAsJsonObject().get("quantity").getAsInt() == runes);
            check(read(folder.resolve("location.json")).get("x").getAsInt() == 3223);

            state(GameState.HOPPING);
            state(GameState.LOGGED_IN);
            events.post(new ProfileChanged());
            autoProgress = autoBank = autoMap = false;
            change("autoBank");
            autoProgress = autoBank = autoMap = true;
            change("autoBank");
            openBank();
            ticks(147);
            frames();
            check(jobs.isEmpty() && bankReads == 2 && positionReads == 41 && wornReads == 2);
            location = false;
            change("location");
            ticks(5850);
            frames();
            check(jobs.isEmpty() && bankReads == 2 && positionReads == 41 && wornReads == 2);
        }
        endAutomatic();
    }

    private void blockedAutomatic() throws Exception
    {
        autoProgress = autoMap = autoBank = true;
        startAutomatic();
        openBank();
        ticks(6001);
        frames();
        check(playerReads == 0 && jobs.isEmpty()); // Enabling scheduling grants no data.
        rates = membership = equipment = quests = session = location = bank = true;
        allowed = "";
        change("character");
        openBank();
        ticks(18);
        player = "Other";
        allowed = "Guide One";
        change("character");
        openBank();
        ticks(6001);
        player = allowed;
        world = EnumSet.of(WorldType.SEASONAL);
        openBank();
        ticks(6001);
        frames();
        check(jobs.isEmpty() && bankReads == 0 && positionReads == 0 && wornReads == 0 && questReads == 0);
        check(!Files.exists(folder));
        endAutomatic();
    }

    private void sensitiveAutomatic() throws Exception
    {
        autoBank = bank = autoMap = location = true;
        pvp = true;
        startAutomatic();
        ticks(18);
        check(jobs.isEmpty() && positionReads == 0 && bankReads == 0);
        pvp = false;
        ticks(149);
        check(jobs.isEmpty() && positionReads == 0);
        ticks(1);
        check(positionReads == 1 && jobs.size() == 1);
        VarbitChanged wild = new VarbitChanged();
        wild.setVarbitId(VarbitID.INSIDE_WILDERNESS);
        wilderness = true;
        events.post(wild);
        flushAutomatic(1);
        used = 4; // Mismatched occupied slot count rejects an incomplete bank.
        openBank();
        check(bankReads == 1 && jobs.isEmpty());
        used = 3;
        ticks(99);
        check(bankReads == 1 && jobs.isEmpty());
        ticks(1);
        check(bankReads == 2 && jobs.size() == 1);
        closeBank();
        flushAutomatic(1);
        ticks(100);
        check(!Files.exists(folder) && bankReads == 2 && positionReads == 1);
        tab = 15;
        openBank();
        ticks(100);
        check(jobs.isEmpty() && bankReads == 2);
        endAutomatic();
    }

    private void cancelAutomatic(String cause) throws Exception
    {
        rates = membership = equipment = quests = session = bank = location = true;
        autoProgress = autoBank = autoMap = true;
        startAutomatic();
        ticks(16);
        openBank();
        frames();
        switch (cause)
        {
            case "logout": state(GameState.LOGIN_SCREEN); break;
            case "profile": events.post(new RuneScapeProfileChanged("before", "after")); break;
            case "mismatch": player = "Other"; ticks(1); break;
            case "timeout": now += TimeUnit.SECONDS.toNanos(6); break;
            case "revocation":
                autoProgress = autoBank = autoMap = false;
                change("autoProgress");
                change("autoBank");
                change("autoMap");
                autoProgress = autoBank = autoMap = true;
                change("autoMap");
                break;
            default: throw new AssertionError(cause);
        }
        flushAutomatic(3);
        check(!Files.exists(folder));
        endAutomatic();
    }

    static void automatic() throws Exception
    {
        for (int mask = 0; mask < 8; mask++)
        {
            new LifecycleCheck().selections(mask);
        }
        new LifecycleCheck().independentMapSetting();
        new LifecycleCheck().returnFromPotionStorage();
        new LifecycleCheck().missingProgressFile(false);
        new LifecycleCheck().missingProgressFile(true);
        new LifecycleCheck().blockedAutomatic();
        new LifecycleCheck().sensitiveAutomatic();
        for (String cause : new String[]{"logout", "profile", "mismatch", "timeout", "revocation"})
        {
            new LifecycleCheck().cancelAutomatic(cause);
        }
        System.out.println("Passed all seven automatic exports, eight opt-in combinations, map and hourly caps, retries and cancellation.");
    }

    static Snapshot[] examples(Instant time)
    {
        LifecycleCheck sample = new LifecycleCheck();
        sample.equipment = sample.quests = sample.location = true;
        Client client = controlled(Client.class, sample::client);
        String name = sample.character();
        return new Snapshot[] {
            Snapshot.equipment(() -> true, name, name, time, () -> client.getItemContainer(InventoryID.WORN), client::getItemDefinition),
            Snapshot.quests(true, name, name, time, quest -> quest.getState(client), client::getVarbitValue),
            Snapshot.location(() -> true, name, name, time, client, client.getLocalPlayer())
        };
    }

    static void run() throws Exception
    {
        LifecycleCheck first = new LifecycleCheck();
        first.start();
        first.bankChecks();
        LifecycleCheck second = new LifecycleCheck();
        second.start();
        second.regularChecks();
        LifecycleCheck progress = new LifecycleCheck();
        progress.start();
        progress.progressChecks();
        LifecycleCheck map = new LifecycleCheck();
        map.start();
        map.mapChecks();
        LifecycleCheck audit = new LifecycleCheck();
        audit.start();
        audit.auditChecks();
        LifecycleCheck keySafety = new LifecycleCheck();
        keySafety.start();
        keySafety.keyChecks();
        LifecycleCheck consent = new LifecycleCheck();
        consent.start();
        consent.consentChecks();
        LifecycleCheck early = new LifecycleCheck();
        early.start();
        early.earlySaveChecks();
        LifecycleCheck interrupted = new LifecycleCheck();
        interrupted.start();
        interrupted.interruptedReadChecks();
        LifecycleCheck failures = new LifecycleCheck();
        failures.start();
        failures.failureChecks();
        LifecycleCheck mixed = new LifecycleCheck();
        mixed.start();
        mixed.mixedChecks();
    }
}
