package guide.xprate;

import com.google.inject.Provides;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.inject.Inject;
import static guide.xprate.Snapshot.source;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Player;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.ScriptID;
import net.runelite.api.WorldType;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.PostClientTick;
import net.runelite.api.events.ScriptPostFired;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.events.WidgetClosed;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarClientID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.config.Keybind;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ClientShutdown;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.PluginChanged;
import net.runelite.client.events.ProfileChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.input.KeyManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDependency;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.xptracker.XpTrackerPlugin;
import net.runelite.client.plugins.xptracker.XpTrackerService;
import net.runelite.client.util.Filepath;
import net.runelite.client.util.HotkeyListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@PluginDescriptor(
    name = "Basecamp Companion",
    internalName = "basecamp-companion",
    description = "Opt in to local character progress, worn equipment, bank and map exports.",
    tags = {"experience", "training", "export", "bank", "session", "equipment", "quests", "map"}
)
@PluginDependency(XpTrackerPlugin.class)
public final class XpRatePlugin extends Plugin
{
    private static final Logger LOG = LoggerFactory.getLogger(XpRatePlugin.class);
    private static final long MANUAL_INTERVAL = TimeUnit.MINUTES.toNanos(1);
    private static final long AUTO_INTERVAL = TimeUnit.HOURS.toNanos(1);
    private static final long WARMUP = TimeUnit.SECONDS.toNanos(10);
    private static final long MAP_INTERVAL = TimeUnit.SECONDS.toNanos(90);
    private static final long REQUEST_LIMIT = TimeUnit.SECONDS.toNanos(5);
    private static final int POTION_STORE_TAB = 15;
    // The same display name can belong to a different save on temporary
    // worlds. Allow only flags associated with ordinary character progress.
    private static final EnumSet<WorldType> REGULAR = EnumSet.of(WorldType.MEMBERS,
        WorldType.SKILL_TOTAL, WorldType.PVP, WorldType.HIGH_RISK, WorldType.BOUNTY);
    private static final Quest[] QUESTS = Quest.values();
    private static final int QUESTS_PER_TICK = 32;

    @Inject Client client;
    @Inject ClientThread clientThread;
    @Inject KeyManager keys;
    @Inject XpTrackerService tracker;
    @Inject XpRateConfig config;
    @Inject ScheduledExecutorService executor;
    LongSupplier clock = System::nanoTime;
    Supplier<Instant> utc = Instant::now;
    private BooleanSupplier trackerEnabled = () -> false;

    // Config and lifecycle events may arrive outside the client thread.
    // Invalidate queued work even when a setting is quickly turned back on.
    private final AtomicLong generation = new AtomicLong();
    private final AtomicLong mapEpoch = new AtomicLong();
    private final AtomicLong bankEpoch = new AtomicLong();
    private final AtomicBoolean writing = new AtomicBoolean();
    private final AtomicBoolean savingMap = new AtomicBoolean();
    private final AtomicBoolean savingBank = new AtomicBoolean();
    private volatile Session session = new Session();
    private final AtomicLong progressEpoch = new AtomicLong();
    private long activeEpoch = -1;
    private long autoFrom;
    private long matchedFrom;
    private Long lastAutoAttempt;
    private volatile Long lastProgressSave;
    // The client reads only while writing is false. The single worker publishes
    // successful saves before clearing writing. A partial batch can retry just
    // the missing files without exporting successful ones again.
    private final Map<Progress, Long> progressSaves = new EnumMap<>(Progress.class);
    private volatile ProgressRequest pending;
    private final Export stock = new Export();
    private final Export position = new Export();
    private volatile boolean running;
    private volatile boolean configuring;
    private volatile boolean trackerActive;
    private volatile boolean bankBuilt;
    private long lastBank = -1;
    private volatile long settledBank = -1;
    private boolean matched;
    private volatile Keybind progressBinding = Keybind.NOT_SET;
    private volatile Keybind bankBinding = Keybind.NOT_SET;
    private volatile Keybind mapBinding = Keybind.NOT_SET;

    // KeyManager filters the login screens, but still dispatches events
    // while connecting. A release on a login screen never reaches us.
    // Serialize listener state with focus and binding resets from other
    // threads. Bind each request to the configuration before key matching.
    private final class ExportKey extends HotkeyListener
    {
        private final LongConsumer submit;
        private long token;
        private boolean consumeTyped;

        private ExportKey(Supplier<Keybind> binding, LongConsumer submit)
        {
            super(binding);
            this.submit = submit;
        }

        @Override
        public synchronized void keyPressed(KeyEvent event)
        {
            token = generation.get();
            consumeTyped = false;
            // RuneLite ignores the AltGr modifier when matching a binding.
            // Do not export while typing international characters.
            if (running && !configuring && !event.isAltGraphDown() && client.getGameState() == GameState.LOGGED_IN)
            {
                super.keyPressed(event);
                consumeTyped = event.isConsumed() && !event.isActionKey();
                if (token != generation.get())
                {
                    focusLost();
                }
            }
        }

        @Override
        public void hotkeyPressed()
        {
            if (token == generation.get())
            {
                submit.accept(token);
            }
        }

        @Override
        public synchronized void keyReleased(KeyEvent event)
        {
            super.keyReleased(event);
        }

        @Override
        public synchronized void keyTyped(KeyEvent event)
        {
            // Only consume the character paired with this shortcut press.
            // A different key can be typed before the shortcut is released.
            if (consumeTyped && !event.isAltGraphDown())
            {
                super.keyTyped(event);
            }
            consumeTyped = false;
        }

        @Override
        public synchronized void focusLost()
        {
            consumeTyped = false;
            super.focusLost();
        }
    }

    private final ExportKey progressKey = new ExportKey(() -> progressBinding, token ->
    {
        long pressed = clock.getAsLong();
        clientThread.invokeLater(() -> requestProgress(token, pressed, true));
    });

    private final ExportKey bankKey = new ExportKey(() -> bankBinding, token ->
    {
        long bankToken = bankEpoch.get();
        long pressed = clock.getAsLong();
        boolean ready = bankBuilt && settledBank == bankToken;
        clientThread.invokeLater(() -> requestBank(token, bankToken, pressed, ready, true));
    });

    private final ExportKey mapKey = new ExportKey(() -> mapBinding, token ->
    {
        long area = mapEpoch.get();
        long pressed = clock.getAsLong();
        clientThread.invokeLater(() -> requestMap(token, area, pressed, true));
    });

    @Inject
    void trackerState(PluginManager plugins)
    {
        trackerEnabled = () -> plugins.getPlugins().stream().filter(plugin -> plugin instanceof XpTrackerPlugin)
            .anyMatch(plugins::isPluginActive);
    }

    @Provides
    XpRateConfig provideConfig(ConfigManager manager)
    {
        return manager.getConfig(XpRateConfig.class);
    }

    @Override
    protected void startUp()
    {
        trackerActive = trackerEnabled.getAsBoolean();
        resetProfile();
        running = true;
        updateKeys();
    }

    @Override
    protected void shutDown()
    {
        running = false;
        updateKeys();
        resetProfile();
    }

    // A bare modifier fires during ordinary typing and many unrelated
    // shortcuts. Leave it unbound. Unregister inactive listeners entirely.
    private static Keybind shortcut(Keybind binding)
    {
        if (binding == null || binding.getKeyCode() == KeyEvent.VK_UNDEFINED
            || binding.getKeyCode() == KeyEvent.VK_ALT_GRAPH || binding.getKeyCode() == KeyEvent.VK_WINDOWS)
        {
            return Keybind.NOT_SET;
        }
        return binding;
    }

    private enum Progress
    {
        XP(XpRateConfig::enabled),
        MEMBERSHIP(XpRateConfig::membership),
        SESSION(XpRateConfig::session),
        EQUIPMENT(XpRateConfig::equipment),
        QUESTS(XpRateConfig::quests);

        private final Predicate<XpRateConfig> selected;

        Progress(Predicate<XpRateConfig> selected)
        {
            this.selected = selected;
        }
    }

    private static final Progress[] PROGRESS = Progress.values();

    private boolean progressSelected()
    {
        for (Progress feed : PROGRESS)
        {
            if (feed.selected.test(config))
            {
                return true;
            }
        }
        return false;
    }

    private synchronized void updateKeys()
    {
        boolean named = running && !Snapshot.normalize(config.character()).isEmpty();
        Keybind nextProgress = named && progressSelected() ? shortcut(config.progressHotkey()) : Keybind.NOT_SET;
        if (!nextProgress.equals(progressBinding))
        {
            keys.unregisterKeyListener(progressKey);
            progressKey.focusLost();
            progressBinding = nextProgress;
            if (!Keybind.NOT_SET.equals(nextProgress))
            {
                keys.registerKeyListener(progressKey);
            }
        }
        Keybind nextBank = named && config.bank() ? shortcut(config.bankHotkey()) : Keybind.NOT_SET;
        Keybind nextMap = named && config.location() ? shortcut(config.locationHotkey()) : Keybind.NOT_SET;
        if (!nextBank.equals(bankBinding))
        {
            keys.unregisterKeyListener(bankKey);
            bankKey.focusLost();
            bankBinding = nextBank;
            if (!Keybind.NOT_SET.equals(nextBank))
            {
                keys.registerKeyListener(bankKey);
            }
        }
        if (!nextMap.equals(mapBinding))
        {
            keys.unregisterKeyListener(mapKey);
            mapKey.focusLost();
            mapBinding = nextMap;
            if (!Keybind.NOT_SET.equals(nextMap))
            {
                keys.registerKeyListener(mapKey);
            }
        }
    }

    @Subscribe
    public void onClientShutdown(ClientShutdown event)
    {
        shutDown();
    }

    private void resetProfile()
    {
        generation.incrementAndGet();
        session = new Session();
        progressEpoch.incrementAndGet();
        pending = null;
        closeBank();
    }

    private void closeBank()
    {
        bankBuilt = false;
        bankEpoch.incrementAndGet();
    }

    @Subscribe
    public void onProfileChanged(ProfileChanged event)
    {
        resetProfile();
        updateKeys();
    }

    @Subscribe
    public void onRuneScapeProfileChanged(RuneScapeProfileChanged event)
    {
        resetProfile();
    }

    @Subscribe
    public void onPluginChanged(PluginChanged event)
    {
        if (event.getPlugin() instanceof XpTrackerPlugin)
        {
            trackerActive = event.isLoaded();
            generation.incrementAndGet();
        }
    }

    @Subscribe
    public synchronized void onConfigChanged(ConfigChanged event)
    {
        if (!XpRateConfig.GROUP.equals(event.getGroup()))
        {
            return;
        }
        // Settings can change on the EDT while a client tick is due. Invalidate
        // old work first, then publish the new bindings after resetting clocks.
        configuring = true;
        try
        {
            generation.incrementAndGet();
            pending = null;
            // Wait for the selection and login to settle. Never clear successful save times here.
            if (!"bank".equals(event.getKey()) && !"location".equals(event.getKey())
                && !"autoBank".equals(event.getKey()) && !"autoMap".equals(event.getKey())
                && !event.getKey().endsWith("Hotkey"))
            {
                progressEpoch.incrementAndGet();
            }
            if ("character".equals(event.getKey()) || "session".equals(event.getKey()))
            {
                session = new Session();
            }
            if ("character".equals(event.getKey()) || "bank".equals(event.getKey()))
            {
                closeBank();
            }
            updateKeys();
        }
        finally
        {
            configuring = false;
        }
    }

    @Subscribe
    public void onGameStateChanged(GameStateChanged event)
    {
        generation.incrementAndGet();
        closeBank();
        session.pause();
        pending = null;
        GameState state = event.getGameState();
        if (state != GameState.LOGGED_IN && state != GameState.LOADING)
        {
            progressKey.focusLost();
            bankKey.focusLost();
            mapKey.focusLost();
            session = new Session();
            progressEpoch.incrementAndGet();
        }
    }

    @Subscribe
    public void onScriptPostFired(ScriptPostFired event)
    {
        if (event.getScriptId() == ScriptID.BANKMAIN_FINISHBUILDING && running && config.bank() && !bankBuilt)
        {
            bankEpoch.incrementAndGet();
            bankBuilt = true;
        }
    }

    @Subscribe
    public void onWidgetClosed(WidgetClosed event)
    {
        if (event.getGroupId() == InterfaceID.BANKMAIN)
        {
            closeBank();
        }
    }

    @Subscribe
    public void onItemContainerChanged(ItemContainerChanged event)
    {
        if (event.getContainerId() == InventoryID.BANK && bankBuilt)
        {
            bankEpoch.incrementAndGet();
        }
    }

    @Subscribe
    public void onVarbitChanged(VarbitChanged event)
    {
        if (event.getVarbitId() == VarbitID.BANK_CURRENTTAB && bankBuilt)
        {
            // Do not carry a shortcut across a switch to or from potion storage.
            bankEpoch.incrementAndGet();
        }
        if (event.getVarbitId() == VarbitID.INSIDE_WILDERNESS || event.getVarbitId() == VarbitID.PVP_AREA_CLIENT)
        {
            mapEpoch.incrementAndGet();
        }
    }

    private int openSlots(BooleanSupplier active)
    {
        if (!bankBuilt || source(active, client).getVarbitValue(VarbitID.BANK_CURRENTTAB) == POTION_STORE_TAB)
        {
            return -1;
        }
        Widget list = source(active, client).getWidget(InterfaceID.Bankmain.ITEMS);
        Widget occupied = source(active, client).getWidget(InterfaceID.Bankmain.OCCUPIEDSLOTS);
        if (list == null || source(active, list).isHidden() || occupied == null || source(active, occupied).isHidden())
        {
            return -1;
        }
        String text = Snapshot.plain(source(active, occupied).getText());
        return text.matches("[0-9]{1,4}|[1-9],[0-9]{3}") ? Integer.parseInt(text.replace(",", "")) : -1;
    }

    @Subscribe(priority = -1) // after XP Tracker updates
    public void onGameTick(GameTick event)
    {
        long token = generation.get();
        if (!running || configuring)
        {
            return;
        }
        long bankToken = bankEpoch.get();
        settledBank = bankBuilt && lastBank == bankToken ? bankToken : -1;
        lastBank = bankToken;
        boolean selected = progressSelected();
        boolean bankDue = bankBuilt && settledBank == bankToken && config.bank() && config.autoBank();
        boolean mapSelected = config.location() && config.autoMap();
        if (!selected && !bankDue && !mapSelected && !savingBank.get() && !savingMap.get())
        {
            return;
        }
        String name = matchingCharacter(token);
        if (!activeGeneration(token))
        {
            return;
        }
        if (name == null)
        {
            if (matched || bankBuilt || savingBank.get() || savingMap.get() || writing.get() || pending != null)
            {
                matched = false;
                resetProfile();
            }
            return;
        }
        matched = true;
        long now = clock.getAsLong();
        if (bankDue && !savingBank.get() && stock.canAttempt(now, AUTO_INTERVAL, MANUAL_INTERVAL)
            && client.getVarbitValue(VarbitID.BANK_CURRENTTAB) != POTION_STORE_TAB && activeGeneration(token))
        {
            stock.attempted = now;
            requestBank(token, bankToken, now, true, false);
        }
        if (!activeGeneration(token) || (!selected && !mapSelected))
        {
            return;
        }
        if (config.session())
        {
            Session recording = session;
            recording.tick(now);
            recording.begin(name, utc.get(), () -> client.getItemContainer(InventoryID.INV), () -> activeGeneration(token));
        }

        if (!activeGeneration(token))
        {
            return;
        }
        long epoch = progressEpoch.get();
        if (activeEpoch != epoch)
        {
            activeEpoch = epoch;
            matchedFrom = now;
            autoFrom = now;
            return;
        }
        if (now - matchedFrom < WARMUP)
        {
            return;
        }
        // Check eligibility only when due. Never read a path or react to movement.
        if (mapSelected && !savingMap.get() && position.canAttempt(now, MAP_INTERVAL, MAP_INTERVAL))
        {
            position.attempted = now;
            requestMap(token, mapEpoch.get(), now, false);
        }
        if (selected && activeGeneration(token) && (config.autoProgress() || now - autoFrom >= AUTO_INTERVAL)
            && pending == null && !writing.get() && progressReady(now)
            && (lastAutoAttempt == null || now - lastAutoAttempt >= MANUAL_INTERVAL))
        {
            requestProgress(token, now, false);
        }
    }

    private boolean activeGeneration(long token)
    {
        return running && !configuring && generation.get() == token;
    }

    private String matchingCharacter(long token)
    {
        String allowed = config.character();
        if (!activeGeneration(token) || Snapshot.normalize(allowed).isEmpty() || client.getGameState() != GameState.LOGGED_IN)
        {
            return null;
        }
        EnumSet<WorldType> world = activeGeneration(token) ? client.getWorldType() : null;
        if (world == null || !REGULAR.containsAll(world))
        {
            return null;
        }
        Player player = activeGeneration(token) ? client.getLocalPlayer() : null;
        String current = player == null || !activeGeneration(token) ? null : player.getName();
        return Snapshot.permitted(true, allowed, current) ? Snapshot.normalize(current) : null;
    }

    private boolean progressReady(long now)
    {
        Long last = lastProgressSave;
        return last == null || now - last >= MANUAL_INTERVAL;
    }

    private void requestProgress(long token, long pressed, boolean manual)
    {
        if (!running || token != generation.get() || !progressSelected()
            || (manual && (Keybind.NOT_SET.equals(progressBinding) || !distinctKey(progressBinding))))
        {
            return;
        }
        String name = matchingCharacter(token);
        if (!activeGeneration(token))
        {
            return;
        }
        long now = clock.getAsLong();
        if (name == null || now - pressed > REQUEST_LIMIT)
        {
            if (manual && client.getGameState() == GameState.LOGGED_IN)
            {
                feedback("Check Character name and use the shortcut on a regular world.");
            }
            return;
        }
        if (pending != null || writing.get() || !progressReady(now))
        {
            if (manual)
            {
                feedback("Progress export is limited to one save per minute.");
            }
            return;
        }

        EnumSet<Progress> feeds = EnumSet.noneOf(Progress.class);
        for (Progress feed : PROGRESS)
        {
            Long last = progressSaves.get(feed);
            if ((manual || last == null || now - last >= AUTO_INTERVAL) && feed.selected.test(config))
            {
                feeds.add(feed);
            }
        }
        if (feeds.isEmpty() || !activeGeneration(token))
        {
            return;
        }
        if (!manual)
        {
            lastAutoAttempt = now;
        }

        // A manual save can establish a session before our first GameTick.
        // The next tick must clear it if the owner or world no longer matches.
        matched = true;
        // Keep the original full-hour wait for users who haven't opted into early saves.
        // Bank and map requests never enter this list or use this shortcut.
        autoFrom = now;
        ProgressRequest request = new ProgressRequest(token, pressed, name, manual, feeds);
        if (request.states != null)
        {
            pending = request;
        }
        else
        {
            captureProgress(request);
        }
    }

    private static final class ProgressRequest
    {
        private final long token;
        private final long pressed;
        private final String name;
        private final boolean manual;
        private final EnumSet<Progress> feeds;
        private final QuestState[] states;
        private int index;

        private ProgressRequest(long token, long pressed, String name, boolean manual, EnumSet<Progress> feeds)
        {
            this.token = token;
            this.pressed = pressed;
            this.name = name;
            this.manual = manual;
            this.feeds = feeds;
            states = feeds.contains(Progress.QUESTS) ? new QuestState[QUESTS.length] : null;
        }
    }

    private boolean valid(ProgressRequest request)
    {
        return activeGeneration(request.token) && clock.getAsLong() - request.pressed <= REQUEST_LIMIT;
    }

    // Quest.getState runs RuneLite's local quest-status script. Limit each
    // client frame to 32 calls and discard incomplete scans on account changes.
    @Subscribe
    public void onPostClientTick(PostClientTick event)
    {
        ProgressRequest request = pending;
        if (request == null)
        {
            return;
        }
        if (!running || generation.get() != request.token || !request.name.equalsIgnoreCase(matchingCharacter(request.token)))
        {
            pending = null;
            return;
        }
        if (clock.getAsLong() - request.pressed > REQUEST_LIMIT)
        {
            pending = null;
            if (request.manual)
            {
                feedback("Progress request expired during the quest check. Press the hotkey again.");
            }
            return;
        }
        int end = Math.min(request.index + QUESTS_PER_TICK, QUESTS.length);
        try
        {
            while (request.index < end)
            {
                // ConfigChanged can revoke a scan between two client scripts
                // in the same frame. Stop before consulting the next quest.
                if (!running || generation.get() != request.token)
                {
                    pending = null;
                    return;
                }
                request.states[request.index] = QUESTS[request.index].getState(client);
                request.index++;
            }
            if (request.index < QUESTS.length)
            {
                return;
            }
        }
        catch (RuntimeException unavailable)
        {
            // Other selected files can still be saved. Ignore incomplete rows.
            LOG.warn("Basecamp could not check all quest states.");
        }
        pending = null;
        captureProgress(request);
    }

    // A missing client definition, tracker state or diary value must not
    // suppress unrelated opted-in snapshots. Never log player data or paths.
    private Snapshot readProgress(ProgressRequest request, Supplier<Snapshot> reader)
    {
        return valid(request) ? readSnapshot(reader) : null;
    }

    private Snapshot readSnapshot(Supplier<Snapshot> reader)
    {
        try
        {
            return reader.get();
        }
        catch (java.util.concurrent.CancellationException cancelled)
        {
            return null;
        }
        catch (RuntimeException unavailable)
        {
            LOG.warn("Basecamp skipped an unavailable export source.");
            return null;
        }
    }

    private void captureProgress(ProgressRequest request)
    {
        if (!valid(request))
        {
            return;
        }
        BooleanSupplier active = () -> valid(request);
        Instant time = utc.get();
        String allowed = config.character();
        String name = request.name;
        // Presence in this fixed list represents one explicit opt-in. A null
        // entry reports an unavailable feed without substituting guessed data.
        Map<Progress, Snapshot> files = new EnumMap<>(Progress.class);
        if (request.feeds.contains(Progress.XP))
        {
            files.put(Progress.XP, trackerActive ? readProgress(request, () -> Snapshot.capture(true, allowed, name, time,
                skill -> source(active, client).getSkillExperience(skill), skill -> source(active, tracker).getXpHr(skill))) : null);
        }
        if (request.feeds.contains(Progress.MEMBERSHIP))
        {
            files.put(Progress.MEMBERSHIP, readProgress(request, () -> Snapshot.membership(true, allowed, name, time,
                () -> source(active, client).getVarcIntValue(VarClientID.PLAYERMEMBER),
                source(active, client).getWorldType().contains(WorldType.MEMBERS))));
        }
        if (request.feeds.contains(Progress.SESSION))
        {
            files.put(Progress.SESSION, readProgress(request, () -> session.sample(active, allowed, name, time,
                client::getSkillExperience, () -> client.getItemContainer(InventoryID.INV))));
        }
        if (request.feeds.contains(Progress.EQUIPMENT))
        {
            files.put(Progress.EQUIPMENT, readProgress(request, () -> Snapshot.equipment(active, allowed, name, time,
                () -> client.getItemContainer(InventoryID.WORN), client::getItemDefinition)));
        }
        if (request.feeds.contains(Progress.QUESTS))
        {
            files.put(Progress.QUESTS, request.index == QUESTS.length ? readProgress(request, () -> Snapshot.quests(true, allowed, name, time,
                quest -> request.states[quest.ordinal()], id -> source(active, client).getVarbitValue(id))) : null);
        }
        if (!valid(request) || files.isEmpty() || !writing.compareAndSet(false, true))
        {
            return;
        }
        try
        {
            executor.execute(() -> writeProgress(request, files));
        }
        catch (RejectedExecutionException unavailable)
        {
            writing.set(false);
            if (request.manual)
            {
                feedback("Progress save could not start. Try again later.");
            }
        }
    }

    private void writeProgress(ProgressRequest request, Map<Progress, Snapshot> files)
    {
        int count = 0;
        try
        {
            for (Map.Entry<Progress, Snapshot> entry : files.entrySet())
            {
                Snapshot file = entry.getValue();
                if (file != null && save(file, () -> valid(request)))
                {
                    progressSaves.put(entry.getKey(), clock.getAsLong());
                    count++;
                }
            }
        }
        finally
        {
            if (count > 0)
            {
                lastProgressSave = clock.getAsLong();
            }
            writing.set(false);
        }
        if (request.manual)
        {
            String result = "Saved " + count + " of " + files.size() + " selected progress files locally.";
            if (count != files.size())
            {
                result += " Check XP Tracker, character data and folder permissions.";
            }
            String message = result;
            clientThread.invokeLater(() ->
            {
                if (running && generation.get() == request.token && client.getGameState() == GameState.LOGGED_IN)
                {
                    feedback(message);
                }
            });
        }
    }

    private void feedback(String message)
    {
        client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "[Basecamp] " + message, null);
    }

    private boolean distinctKey(Keybind pressed)
    {
        int matches = (pressed.equals(bankBinding) ? 1 : 0) + (pressed.equals(mapBinding) ? 1 : 0)
            + (pressed.equals(progressBinding) ? 1 : 0);
        if (matches != 1)
        {
            feedback("Choose different progress, bank and map hotkeys before exporting.");
            return false;
        }
        return true;
    }

    private boolean currentMap(long area, long pressed)
    {
        return area == mapEpoch.get() && clock.getAsLong() - pressed <= REQUEST_LIMIT;
    }

    private void manualFeedback(boolean manual, String message)
    {
        if (manual)
        {
            feedback(message);
        }
    }

    private void requestMap(long token, long area, long pressed, boolean manual)
    {
        if (!activeGeneration(token) || !config.location() || (!manual && !config.autoMap())
            || client.getGameState() != GameState.LOGGED_IN
            || (manual && (Keybind.NOT_SET.equals(mapBinding) || !distinctKey(mapBinding))))
        {
            return;
        }
        if (!currentMap(area, pressed))
        {
            manualFeedback(manual, "Map request expired. Try again in a safe area.");
            return;
        }
        if (savingMap.get() || !position.due(clock.getAsLong()))
        {
            manualFeedback(manual, "Map export is limited to one save per minute.");
            return;
        }
        String allowed = config.character();
        Player player = !activeGeneration(token) || Snapshot.normalize(allowed).isEmpty() ? null : client.getLocalPlayer();
        String current = player == null || !activeGeneration(token) ? null : player.getName();
        if (!activeGeneration(token))
        {
            return;
        }
        if (!Snapshot.permitted(true, allowed, current))
        {
            manualFeedback(manual, "Set Character name to the active character before exporting.");
            return;
        }
        BooleanSupplier active = () -> activeGeneration(token) && currentMap(area, pressed);
        Snapshot point = readSnapshot(() -> Snapshot.location(active, allowed, current, utc.get(), client, player));
        if (!active.getAsBoolean())
        {
            return;
        }
        if (point == null)
        {
            manualFeedback(manual, "Use the surface on a normal world outside PvP, the Wilderness and instances.");
            return;
        }
        saveExtra(manual, position, point, token, savingMap, () -> currentMap(area, pressed),
            "Map position saved locally to location.json.", "Map save cancelled or failed. Try again later.");
    }

    private boolean currentBank(long bankToken, long pressed)
    {
        return bankBuilt && bankEpoch.get() == bankToken && clock.getAsLong() - pressed <= REQUEST_LIMIT;
    }

    // Runs on the client thread. A keypress made outside an open, settled
    // bank must never be deferred to the next bank or a later account.
    private void requestBank(long token, long bankToken, long pressed, boolean ready, boolean manual)
    {
        if (!activeGeneration(token) || !config.bank() || (!manual && !config.autoBank())
            || client.getGameState() != GameState.LOGGED_IN
            || (manual && (Keybind.NOT_SET.equals(bankBinding) || !distinctKey(bankBinding))))
        {
            return;
        }
        EnumSet<WorldType> world = activeGeneration(token) ? client.getWorldType() : null;
        if (!activeGeneration(token))
        {
            return;
        }
        if (world == null || !REGULAR.containsAll(world))
        {
            manualFeedback(manual, "Use a regular character world for bank exports.");
            return;
        }
        if (!ready || !currentBank(bankToken, pressed))
        {
            manualFeedback(manual, "Open the normal bank, wait for it to settle and press the hotkey again.");
            return;
        }
        if (savingBank.get() || !stock.due(clock.getAsLong()))
        {
            manualFeedback(manual, "Bank export is limited to one save per minute.");
            return;
        }
        String allowed = config.character();
        Player player = !activeGeneration(token) || Snapshot.normalize(allowed).isEmpty() ? null : client.getLocalPlayer();
        String current = player == null || !activeGeneration(token) ? null : player.getName();
        if (!activeGeneration(token))
        {
            return;
        }
        if (!Snapshot.permitted(true, allowed, current))
        {
            manualFeedback(manual, "Set Character name to the active character before exporting.");
            return;
        }
        BooleanSupplier active = () -> activeGeneration(token) && currentBank(bankToken, pressed);
        Snapshot bank = readSnapshot(() -> Snapshot.bank(active, allowed, current, utc.get(), () -> openSlots(active),
            () -> client.getItemContainer(InventoryID.BANK), client::getItemDefinition));
        if (!active.getAsBoolean())
        {
            return;
        }
        if (bank == null)
        {
            manualFeedback(manual, "Could not verify the complete bank. Return to the normal bank view and try again.");
            return;
        }
        saveExtra(manual, stock, bank, token, savingBank, () -> currentBank(bankToken, pressed),
            "Bank saved locally to bank.json.", "Bank save cancelled or failed. Keep the bank open and check folder permissions.");
    }

    private void saveExtra(boolean manual, Export output, Snapshot data, long token, AtomicBoolean busy,
                            BooleanSupplier valid, String success, String failure)
    {
        if (!activeGeneration(token) || !valid.getAsBoolean())
        {
            return;
        }
        busy.set(true);
        try
        {
            executor.execute(() ->
            {
                boolean saved;
                try
                {
                    saved = output.write(data, token, valid);
                }
                finally
                {
                    busy.set(false);
                }
                if (!manual)
                {
                    return;
                }
                clientThread.invokeLater(() ->
                {
                    if (running && token == generation.get() && client.getGameState() == GameState.LOGGED_IN)
                    {
                        feedback(saved ? success : failure);
                    }
                });
            });
        }
        catch (RejectedExecutionException ignored)
        {
            busy.set(false);
            manualFeedback(manual, failure);
        }
    }

    Filepath outputRoot() throws IOException
    {
        return getPluginDirectory();
    }

    private boolean save(Snapshot data, BooleanSupplier allowed)
    {
        try
        {
            return allowed.getAsBoolean() && data.write(outputRoot(), allowed);
        }
        catch (IOException | SecurityException ex)
        {
            // Never log the path, character, file contents or exception.
            LOG.warn("Basecamp could not save a local export. Check plugin data folder permissions.");
            return false;
        }
    }

    // Each bank/map stream has its own monotonic save time. The client-thread
    // attempt limit also bounds failed captures. Never reset these on a hop,
    // profile toggle, widget rebuild, interrupted write or settings change.
    private final class Export
    {
        private volatile Long last;
        private Long attempted;

        private boolean canAttempt(long now, long interval, long retry)
        {
            return (last == null || now - last >= interval) && (attempted == null || now - attempted >= retry);
        }

        private boolean due(long now)
        {
            return last == null || now - last >= MANUAL_INTERVAL;
        }

        private boolean write(Snapshot snapshot, long token, BooleanSupplier stillCurrent)
        {
            if (!save(snapshot, () -> running && generation.get() == token && stillCurrent.getAsBoolean()))
            {
                return false;
            }
            last = clock.getAsLong();
            return true;
        }
    }
}
