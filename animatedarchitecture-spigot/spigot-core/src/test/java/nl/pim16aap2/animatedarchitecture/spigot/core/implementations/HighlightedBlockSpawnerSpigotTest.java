package nl.pim16aap2.animatedarchitecture.spigot.core.implementations;

import nl.altindag.log.LogCaptor;
import nl.pim16aap2.animatedarchitecture.core.animation.RotatedPosition;
import nl.pim16aap2.animatedarchitecture.core.api.Color;
import nl.pim16aap2.animatedarchitecture.core.api.IHighlightedBlock;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Dd;
import nl.pim16aap2.animatedarchitecture.spigot.core.AnimatedArchitecturePlugin;
import nl.pim16aap2.animatedarchitecture.spigot.core.animation.BlockDisplayHelper;
import nl.pim16aap2.animatedarchitecture.spigot.util.implementations.ExecutorSpigot;
import nl.pim16aap2.testing.MockInjector;
import nl.pim16aap2.testing.annotations.WithLogCapture;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Timeout(5)
@WithLogCapture
@ExtendWith(MockitoExtension.class)
class HighlightedBlockSpawnerSpigotTest
{
    private static final RotatedPosition ORIGIN = new RotatedPosition(new Vector3Dd(1, 2, 3), new Vector3Dd(0, 0, 0));

    @Mock
    private RestartableHolder restartableHolder;

    @Mock
    private AnimatedArchitecturePlugin plugin;

    @Mock
    private Server server;

    @Mock
    private ScoreboardManager scoreboardManager;

    @Mock
    private Scoreboard scoreboard;

    @Mock
    private BukkitScheduler scheduler;

    @Mock
    private Player bukkitPlayer;

    @Mock
    private World bukkitWorld;

    @Mock
    private BlockData blockData;

    private MockedStatic<Bukkit> bukkitMock;
    private ExecutorSpigot executor;
    private HighlightedBlockSpawnerSpigot spawner;
    private List<ScheduledEntry> scheduledTasks;
    private IPlayer player;
    private IWorld world;

    @BeforeEach
    void beforeEach()
    {
        bukkitMock = mockStatic(Bukkit.class);
        bukkitMock.when(Bukkit::getServer).thenReturn(server);
        bukkitMock.when(Bukkit::getScheduler).thenReturn(scheduler);
        bukkitMock.when(() -> Bukkit.createBlockData(any(Material.class))).thenReturn(blockData);
        when(server.getScoreboardManager()).thenReturn(scoreboardManager);
        when(scoreboardManager.getMainScoreboard()).thenReturn(scoreboard);
        when(scoreboard.getTeam(anyString())).thenAnswer(invocation -> mock(Team.class));

        scheduledTasks = new ArrayList<>();
        when(scheduler.runTaskLater(any(Plugin.class), any(Runnable.class), anyLong())).thenAnswer(inv ->
        {
            final FakeBukkitTask bukkitTask = new FakeBukkitTask(plugin, scheduledTasks.size() + 1);
            scheduledTasks.add(new ScheduledEntry(inv.getArgument(1), bukkitTask));
            return bukkitTask;
        });

        final UUID playerUuid = UUID.randomUUID();
        player = mock();
        when(player.getUUID()).thenReturn(playerUuid);
        bukkitMock.when(() -> Bukkit.getPlayer(playerUuid)).thenReturn(bukkitPlayer);

        world = mock();
        when(world.worldName()).thenReturn("world");
        bukkitMock.when(() -> Bukkit.getWorld("world")).thenReturn(bukkitWorld);

        executor = new ExecutorSpigot(plugin, Thread.currentThread().threadId(), restartableHolder);
        final BlockDisplayHelper blockDisplayHelper = new MockInjector<>(BlockDisplayHelper.class).createInstance();
        spawner = new HighlightedBlockSpawnerSpigot(restartableHolder, plugin, blockDisplayHelper, executor);
        spawner.initialize();
    }

    @AfterEach
    void afterEach()
    {
        executor.shutDown();
        bukkitMock.close();
    }

    @Test
    void shutDown_shouldCancelTimedHighlightsKillUntimedAndLeaveNoPendingTasks(LogCaptor logCaptor)
    {
        // setup
        final BlockDisplay timedEntity = mockBlockDisplay();
        final BlockDisplay untimedEntity = mockBlockDisplay();
        when(bukkitWorld.spawn(any(Location.class), eq(BlockDisplay.class)))
            .thenReturn(timedEntity, untimedEntity);

        final Optional<IHighlightedBlock> timedBlock =
            spawner.spawnHighlightedBlock(player, world, Duration.ofSeconds(5), ORIGIN, Color.RED);
        final Optional<IHighlightedBlock> untimedBlock =
            spawner.spawnHighlightedBlock(player, world, null, ORIGIN, Color.BLUE);
        assertThat(timedBlock).isPresent();
        assertThat(untimedBlock).isPresent();

        // execute - shutDown runs while the scheduler remains active (e.g. plugin restart)
        spawner.shutDown();
        advancePendingTasks();
        // Also simulate a late callback reaching the runnable anyway.
        scheduledTasks.getFirst().runnable().run();

        // verify
        assertThat(scheduledTasks).hasSize(1);
        assertThat(scheduledTasks.getFirst().task().isCancelled()).isTrue();
        assertThat(logCaptor.getDebugLogs()).isEmpty();
        assertThat(logCaptor.getErrorLogs()).isEmpty();
        verify(timedEntity, times(1)).remove();
        verify(untimedEntity, times(1)).remove();
    }

    @Test
    void shutDown_shouldIsolateFailuresCancelAllTasksAndResetScoreboard(LogCaptor logCaptor)
    {
        // setup
        final BlockDisplay failingEntity = mockBlockDisplay();
        final BlockDisplay healthyEntity = mockBlockDisplay();
        doThrow(new IllegalStateException("remove failed"))
            .doNothing()
            .when(failingEntity).remove();
        when(bukkitWorld.spawn(any(Location.class), eq(BlockDisplay.class)))
            .thenReturn(failingEntity, healthyEntity);

        final IHighlightedBlock failingBlock = spawner
            .spawnHighlightedBlock(player, world, Duration.ofSeconds(5), ORIGIN, Color.RED)
            .orElseThrow();
        assertThat(spawner.spawnHighlightedBlock(player, world, Duration.ofSeconds(5), ORIGIN, Color.BLUE))
            .isPresent();

        // execute - first block fails during shutdown, but second block, all tasks, and scoreboard reset still finish
        spawner.shutDown();
        advancePendingTasks();

        // verify
        assertThat(scheduledTasks).hasSize(2);
        assertThat(scheduledTasks).allSatisfy(entry -> assertThat(entry.task().isCancelled()).isTrue());
        verify(failingEntity, times(1)).remove();
        verify(healthyEntity, times(1)).remove();
        assertThat(logCaptor.getErrorLogs())
            .anyMatch(msg -> msg.contains("Failed to remove highlighted block during shutdown!"));
        assertThat(spawner.spawnHighlightedBlock(player, world, Duration.ofSeconds(5), ORIGIN, Color.GREEN)).isEmpty();

        // Failed block remains tracked so a later retry can still remove it.
        failingBlock.kill();
        verify(failingEntity, times(2)).remove();
    }

    @Test
    void kill_shouldCancelScheduledTaskAndPreventDoubleKillOnShutDown(LogCaptor logCaptor)
    {
        // setup
        final BlockDisplay timedEntity = mockBlockDisplay();
        final BlockDisplay untimedEntity = mockBlockDisplay();
        when(bukkitWorld.spawn(any(Location.class), eq(BlockDisplay.class)))
            .thenReturn(timedEntity, untimedEntity);

        final IHighlightedBlock timedBlock = spawner
            .spawnHighlightedBlock(player, world, Duration.ofSeconds(5), ORIGIN, Color.RED)
            .orElseThrow();
        final IHighlightedBlock untimedBlock = spawner
            .spawnHighlightedBlock(player, world, null, ORIGIN, Color.BLUE)
            .orElseThrow();

        // execute
        timedBlock.kill();
        untimedBlock.kill();
        advancePendingTasks();
        spawner.shutDown();

        // verify
        assertThat(scheduledTasks).hasSize(1);
        assertThat(scheduledTasks.getFirst().task().isCancelled()).isTrue();
        assertThat(logCaptor.getErrorLogs()).isEmpty();
        verify(timedEntity, times(1)).remove();
        verify(untimedEntity, times(1)).remove();
    }

    @Test
    void kill_shouldScheduleMainThreadCleanupWhenCalledOffMainThread()
        throws Exception
    {
        // setup
        final List<Runnable> mainThreadQueue = new ArrayList<>();
        when(scheduler.scheduleSyncDelayedTask(any(Plugin.class), any(Runnable.class))).thenAnswer(inv ->
        {
            mainThreadQueue.add(inv.getArgument(1));
            return mainThreadQueue.size();
        });

        final BlockDisplay entity = mockBlockDisplay();
        when(bukkitWorld.spawn(any(Location.class), eq(BlockDisplay.class))).thenReturn(entity);

        final IHighlightedBlock timedBlock = spawner
            .spawnHighlightedBlock(player, world, Duration.ofSeconds(5), ORIGIN, Color.RED)
            .orElseThrow();

        // execute - calling kill() off-thread must not orphan the highlight or throw
        try (ExecutorService pool = Executors.newSingleThreadExecutor())
        {
            pool.submit(() ->
            {
                try (MockedStatic<Bukkit> asyncBukkit = mockStatic(Bukkit.class))
                {
                    asyncBukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
                    timedBlock.kill();
                }
            }).get(3, TimeUnit.SECONDS);
        }

        // verify - cleanup was queued for the main thread; running it removes the block and cancels expiry
        assertThat(mainThreadQueue).hasSize(1);
        assertThat(scheduledTasks.getFirst().task().isCancelled()).isFalse();
        verify(entity, never()).remove();

        mainThreadQueue.removeFirst().run();
        advancePendingTasks();

        assertThat(scheduledTasks.getFirst().task().isCancelled()).isTrue();
        verify(entity, times(1)).remove();
    }

    @Test
    void kill_shouldPreserveCleanupWhenDelegateKillThrows()
    {
        // setup
        final BlockDisplay entity = mockBlockDisplay();
        doThrow(new IllegalStateException("remove failed"))
            .doNothing()
            .when(entity).remove();
        when(bukkitWorld.spawn(any(Location.class), eq(BlockDisplay.class))).thenReturn(entity);

        final IHighlightedBlock timedBlock = spawner
            .spawnHighlightedBlock(player, world, Duration.ofSeconds(5), ORIGIN, Color.RED)
            .orElseThrow();

        // execute - first kill fails, second attempt / shutdown must still be able to clean up
        assertThatThrownBy(timedBlock::kill)
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("remove failed");
        assertThat(scheduledTasks.getFirst().task().isCancelled()).isFalse();

        spawner.shutDown();
        advancePendingTasks();

        // verify
        assertThat(scheduledTasks.getFirst().task().isCancelled()).isTrue();
        verify(entity, times(2)).remove();
    }

    @Test
    void spawnHighlightedBlock_shouldKillTimedBlockOnceOnNaturalExpiry(LogCaptor logCaptor)
    {
        // setup
        final BlockDisplay entity = mockBlockDisplay();
        when(bukkitWorld.spawn(any(Location.class), eq(BlockDisplay.class))).thenReturn(entity);

        final IHighlightedBlock timedBlock = spawner
            .spawnHighlightedBlock(player, world, Duration.ofSeconds(5), ORIGIN, Color.RED)
            .orElseThrow();

        // execute
        advancePendingTasks();
        timedBlock.kill();
        spawner.shutDown();

        // verify
        assertThat(scheduledTasks).hasSize(1);
        assertThat(scheduledTasks.getFirst().task().isCancelled()).isFalse();
        assertThat(logCaptor.getErrorLogs()).isEmpty();
        verify(entity, times(1)).remove();
    }

    private BlockDisplay mockBlockDisplay()
    {
        final BlockDisplay entity = mock();
        when(entity.getUniqueId()).thenReturn(UUID.randomUUID());
        return entity;
    }

    private void advancePendingTasks()
    {
        for (final ScheduledEntry entry : scheduledTasks)
        {
            if (!entry.task().isCancelled())
                entry.runnable().run();
        }
    }

    private record ScheduledEntry(Runnable runnable, FakeBukkitTask task)
    {
    }

    private static final class FakeBukkitTask implements BukkitTask
    {
        private final Plugin owner;
        private final int taskId;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        private FakeBukkitTask(Plugin owner, int taskId)
        {
            this.owner = owner;
            this.taskId = taskId;
        }

        @Override
        public int getTaskId()
        {
            return taskId;
        }

        @Override
        public Plugin getOwner()
        {
            return owner;
        }

        @Override
        public boolean isSync()
        {
            return true;
        }

        @Override
        public boolean isCancelled()
        {
            return cancelled.get();
        }

        @Override
        public void cancel()
        {
            cancelled.set(true);
        }
    }
}
