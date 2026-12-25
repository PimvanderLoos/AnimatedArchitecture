package nl.pim16aap2.animatedarchitecture.spigot.core.implementations;

import com.google.common.flogger.StackSize;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import lombok.AccessLevel;
import lombok.CustomLog;
import lombok.Getter;
import nl.pim16aap2.animatedarchitecture.core.animation.RotatedPosition;
import nl.pim16aap2.animatedarchitecture.core.api.Color;
import nl.pim16aap2.animatedarchitecture.core.api.HighlightedBlockSpawner;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IHighlightedBlock;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.api.IScheduledTask;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.IRestartable;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.util.Util;
import nl.pim16aap2.animatedarchitecture.spigot.core.AnimatedArchitecturePlugin;
import nl.pim16aap2.animatedarchitecture.spigot.core.animation.BlockDisplayHelper;
import nl.pim16aap2.animatedarchitecture.spigot.core.animation.HighlightedBlockDisplay;
import nl.pim16aap2.animatedarchitecture.spigot.util.SpigotAdapter;
import nl.pim16aap2.animatedarchitecture.spigot.util.SpigotUtil;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Represents an implementation of {@link HighlightedBlockSpawner} for the Spigot platform.
 */
@Singleton
@CustomLog
public class HighlightedBlockSpawnerSpigot extends HighlightedBlockSpawner implements IRestartable
{
    private static final IScheduledTask NO_OP_TASK = () ->
    {
    };

    @Getter
    private final Map<Color, Team> teams = new EnumMap<>(Color.class);

    private final Map<TrackedHighlightedBlock, IScheduledTask> spawnedBlocks = new ConcurrentHashMap<>(128);

    private final AnimatedArchitecturePlugin plugin;

    private @Nullable Scoreboard scoreboard;

    @Getter(AccessLevel.PROTECTED)
    private final IExecutor executor;

    private final BlockDisplayHelper blockDisplayHelper;

    @Inject
    HighlightedBlockSpawnerSpigot(
        RestartableHolder holder,
        AnimatedArchitecturePlugin plugin,
        BlockDisplayHelper blockDisplayHelper,
        IExecutor executor)
    {
        this.plugin = plugin;
        this.executor = executor;
        this.blockDisplayHelper = blockDisplayHelper;
        holder.registerRestartable(this);
    }

    @Override
    public Optional<IHighlightedBlock> spawnHighlightedBlock(
        IPlayer player,
        IWorld world,
        @Nullable Duration duration,
        RotatedPosition rotatedPosition,
        Color color)
    {
        executor.assertMainThread("Glowing blocks must be spawned on the main thread!");

        if (scoreboard == null)
        {
            log.atWarn().log("Failed to spawn glowing block: Scoreboard is null!");
            return Optional.empty();
        }

        if (teams.get(color) == null)
        {
            // FINER because it will already have been logged on startup.
            log.atTrace().log("GlowingBlock Color %s was not registered properly!", color.name());
            return Optional.empty();
        }

        final Long time = duration == null ? null : Math.max(50, duration.toMillis());

        final Player spigotPlayer = PlayerFactorySpigot.unwrapPlayer(player);
        if (spigotPlayer == null)
        {
            log.atError().withStackTrace(StackSize.FULL).log(
                "Player %s does not appear to be online! They will not receive any GlowingBlock packets!", player);
            return Optional.empty();
        }

        final World spigotWorld = SpigotAdapter.getBukkitWorld(world);
        if (spigotWorld == null)
        {
            log.atError().withStackTrace(StackSize.FULL).log(
                "World %s does not appear to be online! No Glowing Blocks can be spawned here!", world);
            return Optional.empty();
        }

        final HighlightedBlockDisplay block = Objects.requireNonNull(newPreviewBlock(world, rotatedPosition, color));
        final Entity entity = block.getEntity();
        if (entity == null || !setEntityTeam(entity, color))
        {
            block.kill();
            log.atError().log("Failed to create glowing entity!");
            return Optional.empty();
        }
        //noinspection UnstableApiUsage
        spigotPlayer.showEntity(plugin, entity);

        return Optional.of(onBlockSpawn(block, time));
    }

    private HighlightedBlockDisplay newPreviewBlock(IWorld world, RotatedPosition rotatedPosition, Color color)
    {
        final HighlightedBlockDisplay ret = new HighlightedBlockDisplay(
            blockDisplayHelper,
            executor,
            rotatedPosition,
            world,
            color
        );
        ret.spawn();
        return ret;
    }

    private boolean setEntityTeam(Entity entity, Color color)
    {
        final Team team = teams.get(color);
        if (team == null)
        {
            log.atWarn().log("Failed to spawn glowing block: Could not find team for color: %s", color);
            return false;
        }
        team.addEntry(entity.getUniqueId().toString());
        entity.setGlowing(true);
        return true;
    }

    private TrackedHighlightedBlock onBlockSpawn(IHighlightedBlock block, @Nullable Long time)
    {
        final TrackedHighlightedBlock trackedBlock = new TrackedHighlightedBlock(block);
        spawnedBlocks.put(trackedBlock, NO_OP_TASK);

        if (time != null)
        {
            final IScheduledTask killTask = executor.runSyncLater(() -> clearBlock(trackedBlock, false), time);
            if (!spawnedBlocks.replace(trackedBlock, NO_OP_TASK, killTask))
                killTask.cancel();
        }
        return trackedBlock;
    }

    private void clearBlock(TrackedHighlightedBlock block, boolean cancelTask)
    {
        executor.assertMainThread("Highlighted blocks must be killed on the main thread!");
        if (!spawnedBlocks.containsKey(block))
            return;

        // Kill before removing so a failure leaves the entry and expiry task intact for retry or shutdown cleanup.
        block.killDelegate();

        final @Nullable IScheduledTask removed = spawnedBlocks.remove(block);
        if (removed != null && cancelTask)
            removed.cancel();
    }

    /**
     * Registers a new team with a specific color.
     *
     * @param color
     *     The color to register the team for.
     */
    private void registerTeam(Color color, Scoreboard scoreboard)
    {
        final ChatColor chatColor = SpigotUtil.toBukkitColor(color);
        final String name = "AnimatedArchitecture" + color.name();
        // Try to get an existing team, in case something had gone wrong unregistering them last time.
        Team team = scoreboard.getTeam(name);
        if (team == null)
            team = scoreboard.registerNewTeam(name);
        team.setColor(chatColor);
        team.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.NEVER);
        teams.put(color, team);
    }

    /**
     * Initializes all teams.
     */
    private void registerTeams(Scoreboard scoreboard)
    {
        for (final Color col : Color.values())
            registerTeam(col, scoreboard);
    }

    @Override
    public synchronized void initialize()
    {
        final ScoreboardManager scoreboardManager = Util.requireNonNull(
            Bukkit.getServer().getScoreboardManager(),
            "scoreboardManager"
        );
        scoreboard = Util.requireNonNull(scoreboardManager.getMainScoreboard(), "scoreboard");
        registerTeams(scoreboard);
    }

    @Override
    public synchronized void shutDown()
    {
        try
        {
            teams.forEach((color, team) -> team.unregister());
            teams.clear();

            killAllSpawnedBlocks();
        }
        finally
        {
            scoreboard = null;
        }
    }

    private void killAllSpawnedBlocks()
    {
        if (spawnedBlocks.isEmpty())
            return;

        executor.assertMainThread("Highlighted blocks must be killed on the main thread!");
        for (final TrackedHighlightedBlock block : List.copyOf(spawnedBlocks.keySet()))
        {
            final @Nullable IScheduledTask task = spawnedBlocks.replace(block, NO_OP_TASK);
            if (task != null)
                task.cancel();
            try
            {
                clearBlock(block, true);
            }
            catch (Exception e)
            {
                log.atError().withCause(e).log("Failed to remove highlighted block during shutdown!");
            }
        }
    }

    private final class TrackedHighlightedBlock implements IHighlightedBlock
    {
        private final IHighlightedBlock delegate;

        private TrackedHighlightedBlock(IHighlightedBlock delegate)
        {
            this.delegate = delegate;
        }

        @Override
        public void kill()
        {
            executor.runOnMainThread(() -> clearBlock(this, true));
        }

        @Override
        public void moveToTarget(RotatedPosition target)
        {
            delegate.moveToTarget(target);
        }

        private void killDelegate()
        {
            delegate.kill();
        }
    }
}
