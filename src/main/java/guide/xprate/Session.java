package guide.xprate;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import net.runelite.api.ItemContainer;
import net.runelite.api.Skill;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;

/** Client-thread only. The browser chooses its own adventure baseline. */
final class Session
{
    private String owner;
    private Instant started;
    private Integer firstCoins;
    private int[] previous;
    private long elapsed;
    private long lastTick;
    private boolean ticking;

    // Skip time between disconnected, loading or stalled ticks.
    void tick(long now)
    {
        long gap = now - lastTick;
        if (ticking && gap >= 0 && gap <= TimeUnit.SECONDS.toNanos(5))
        {
            elapsed += gap;
        }
        lastTick = now;
        ticking = started != null;
    }

    // Start counting at the first matching tick, even if an hour passes
    // before the first file. Keep the initial coin count in memory only.
    void begin(String name, Instant time, Supplier<ItemContainer> inventory)
    {
        begin(name, time, inventory, () -> true);
    }

    void begin(String name, Instant time, Supplier<ItemContainer> inventory, BooleanSupplier active)
    {
        if (started == null && active.getAsBoolean())
        {
            owner = name;
            started = time;
            firstCoins = carriedCoins(inventory, active);
            ticking = true;
        }
    }

    void pause()
    {
        ticking = false;
    }

    void reset()
    {
        pause();
        owner = null;
        started = null;
        firstCoins = null;
        previous = null;
        elapsed = 0;
    }

    private static Integer carriedCoins(Supplier<ItemContainer> inventory, BooleanSupplier active)
    {
        try
        {
            ItemContainer inv = Snapshot.source(active, inventory).get();
            if (inv == null || Snapshot.source(active, inv).getId() != InventoryID.INV)
            {
                return null;
            }
            int size = Snapshot.source(active, inv).size();
            if (size < 1 || size > 28)
            {
                return null;
            }
            // Never read or persist individual inventory slots.
            int count = Snapshot.source(active, inv).count(ItemID.COINS);
            return count >= 0 ? count : null;
        }
        catch (RuntimeException unavailable)
        {
            // A missing coin count must not cancel session XP or other exports.
            return null;
        }
    }

    Snapshot sample(boolean consent, String allowed, String current, Instant time,
                    ToIntFunction<Skill> xp, Supplier<ItemContainer> inventory)
    {
        return sample(() -> consent, allowed, current, time, xp, inventory);
    }

    Snapshot sample(BooleanSupplier active, String allowed, String current, Instant time,
                    ToIntFunction<Skill> xp, Supplier<ItemContainer> inventory)
    {
        if (!Snapshot.permitted(active.getAsBoolean(), allowed, current))
        {
            reset();
            return null;
        }
        String name = Snapshot.normalize(current);
        if (!name.equalsIgnoreCase(owner))
        {
            reset();
        }
        int[] totals = new int[Skill.values().length];
        boolean rolledBack = false;
        for (Skill skill : Skill.values())
        {
            int total = Snapshot.source(active, xp).applyAsInt(skill);
            if (total < 0 || total > 200_000_000 || (skill == Skill.HITPOINTS && total < 1154))
            {
                return null;
            }
            totals[skill.ordinal()] = total;
            rolledBack |= previous != null && total < previous[skill.ordinal()];
        }
        // World modes with separate XP pools cannot share one baseline.
        Integer coins = carriedCoins(inventory, active);
        if (!active.getAsBoolean())
        {
            return null;
        }
        // A wall clock correction can put monotonic play time ahead of the
        // entire session. Start over if it exceeds the reader's two-second
        // rounding allowance, even if the timestamp is still after login.
        if (started == null || rolledBack || time.isBefore(started)
            || TimeUnit.NANOSECONDS.toSeconds(elapsed) > Duration.between(started, time).getSeconds() + 2)
        {
            owner = name;
            started = time;
            firstCoins = coins;
            elapsed = 0;
            ticking = true;
        }
        // Inventory may load after the first login tick. Establish a coin
        // baseline at the first sample if possible, never midway through
        // an already exported session with an unknown starting balance.
        if (previous == null && firstCoins == null)
        {
            firstCoins = coins;
        }
        previous = totals;
        Integer delta = coins == null || firstCoins == null ? null : coins - firstCoins;
        return Snapshot.session(name, time, started, TimeUnit.NANOSECONDS.toSeconds(elapsed), totals, delta);
    }
}
