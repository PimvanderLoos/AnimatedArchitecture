package nl.pim16aap2.animatedarchitecture.spigot.util.implementations;

import nl.altindag.log.LogCaptor;
import nl.pim16aap2.animatedarchitecture.core.api.IScheduledTask;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.testing.annotations.WithLogCapture;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Timeout(5)
@WithLogCapture
@ExtendWith(MockitoExtension.class)
class ExecutorSpigotTest
{
    @Mock
    private JavaPlugin plugin;

    @Mock
    private RestartableHolder restartableHolder;

    @Mock
    private BukkitScheduler scheduler;

    private MockedStatic<Bukkit> bukkitMock;
    private ExecutorSpigot executor;

    @BeforeEach
    void beforeEach()
    {
        bukkitMock = mockStatic(Bukkit.class);
        bukkitMock.when(Bukkit::getScheduler).thenReturn(scheduler);
        executor = new ExecutorSpigot(plugin, Thread.currentThread().threadId(), restartableHolder);
    }

    @AfterEach
    void afterEach()
    {
        executor.shutDown();
        bukkitMock.close();
    }

    @Test
    void runSyncLater_shouldCancelBukkitTaskAndPreventExecution()
    {
        // setup
        final List<ScheduledEntry> scheduled = new ArrayList<>();
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), eq(20L)))
            .thenAnswer(invocation -> recordCancellableTask(scheduled, invocation.getArgument(1)));

        final AtomicInteger executions = new AtomicInteger(0);

        // execute
        final IScheduledTask handle = executor.runSyncLater(executions::incrementAndGet, 1_000L);
        handle.cancel();
        handle.cancel();
        runPending(scheduled);

        // verify
        assertThat(scheduled).hasSize(1);
        assertThat(scheduled.getFirst().cancelled().get()).isTrue();
        verify(scheduled.getFirst().bukkitTask(), times(2)).cancel();
        assertThat(executions.get()).isZero();
    }

    @Test
    void runAsyncLater_shouldConvertMillisToTicksAndCancelBukkitTask()
    {
        // setup
        final List<ScheduledEntry> scheduled = new ArrayList<>();
        when(scheduler.runTaskLaterAsynchronously(eq(plugin), any(Runnable.class), eq(5L)))
            .thenAnswer(invocation -> recordCancellableTask(scheduled, invocation.getArgument(1)));

        final AtomicInteger executions = new AtomicInteger(0);

        // execute
        final IScheduledTask handle = executor.runAsyncLater(executions::incrementAndGet, 250L);
        handle.cancel();
        runPending(scheduled);

        // verify
        assertThat(scheduled).hasSize(1);
        assertThat(scheduled.getFirst().cancelled().get()).isTrue();
        assertThat(executions.get()).isZero();
    }

    @Test
    void runSyncRepeated_shouldCancelRepeatingTaskAndStopFurtherTicks()
    {
        // setup
        final List<ScheduledEntry> scheduled = new ArrayList<>();
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), eq(14L), eq(1L)))
            .thenAnswer(invocation -> recordCancellableTask(scheduled, invocation.getArgument(1)));

        final AtomicInteger executions = new AtomicInteger(0);

        // execute
        final IScheduledTask handle = executor.runSyncRepeated(executions::incrementAndGet, 700L, 50L);
        runPending(scheduled);
        handle.cancel();
        runPending(scheduled);

        // verify
        assertThat(scheduled).hasSize(1);
        assertThat(scheduled.getFirst().cancelled().get()).isTrue();
        assertThat(executions.get()).isEqualTo(1);
    }

    @Test
    void runAsyncRepeated_shouldCancelRepeatingTaskAndStopFurtherTicks()
    {
        // setup
        final List<ScheduledEntry> scheduled = new ArrayList<>();
        when(scheduler.runTaskTimerAsynchronously(eq(plugin), any(Runnable.class), eq(14L), eq(1L)))
            .thenAnswer(invocation -> recordCancellableTask(scheduled, invocation.getArgument(1)));

        final AtomicInteger executions = new AtomicInteger(0);

        // execute
        final IScheduledTask handle = executor.runAsyncRepeated(executions::incrementAndGet, 700L, 50L);
        runPending(scheduled);
        handle.cancel();
        runPending(scheduled);

        // verify
        assertThat(scheduled).hasSize(1);
        assertThat(scheduled.getFirst().cancelled().get()).isTrue();
        assertThat(executions.get()).isEqualTo(1);
    }

    @Test
    void runSyncAndRunAsync_shouldReturnCancellationHandles()
    {
        // setup
        final List<ScheduledEntry> scheduled = new ArrayList<>();
        when(scheduler.runTask(eq(plugin), any(Runnable.class)))
            .thenAnswer(invocation -> recordCancellableTask(scheduled, invocation.getArgument(1)));
        when(scheduler.runTaskAsynchronously(eq(plugin), any(Runnable.class)))
            .thenAnswer(invocation -> recordCancellableTask(scheduled, invocation.getArgument(1)));

        final AtomicInteger executions = new AtomicInteger(0);

        // execute
        final IScheduledTask syncTask = executor.runSync(executions::incrementAndGet);
        final IScheduledTask asyncTask = executor.runAsync(executions::incrementAndGet);
        syncTask.cancel();
        asyncTask.cancel();
        runPending(scheduled);

        // verify
        assertThat(scheduled).hasSize(2);
        assertThat(scheduled).allSatisfy(entry -> assertThat(entry.cancelled().get()).isTrue());
        assertThat(executions.get()).isZero();
    }

    @Test
    void runSyncLater_shouldCatchAndLogActionExceptions(LogCaptor logCaptor)
    {
        // setup
        final List<ScheduledEntry> scheduled = new ArrayList<>();
        when(scheduler.runTaskLater(any(Plugin.class), any(Runnable.class), anyLong())).thenAnswer(invocation ->
        {
            final BukkitTask bukkitTask = mock();
            scheduled.add(new ScheduledEntry(bukkitTask, invocation.getArgument(1), new AtomicBoolean(false)));
            return bukkitTask;
        });

        // execute
        executor.runSyncLater(() ->
        {
            throw new IllegalStateException("boom");
        }, 50L);
        runPending(scheduled);

        // verify
        assertThat(logCaptor.getErrorLogs())
            .anyMatch(msg -> msg.contains("Encountered an exception while executing a runnable."));
    }

    private static BukkitTask recordCancellableTask(List<ScheduledEntry> scheduled, Runnable runnable)
    {
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final BukkitTask bukkitTask = mock();
        doAnswer(invocation ->
        {
            cancelled.set(true);
            return null;
        }).when(bukkitTask).cancel();
        scheduled.add(new ScheduledEntry(bukkitTask, runnable, cancelled));
        return bukkitTask;
    }

    private static void runPending(List<ScheduledEntry> scheduled)
    {
        for (final ScheduledEntry entry : scheduled)
        {
            if (!entry.cancelled().get())
                entry.runnable().run();
        }
    }

    private record ScheduledEntry(BukkitTask bukkitTask, Runnable runnable, AtomicBoolean cancelled)
    {
    }
}
