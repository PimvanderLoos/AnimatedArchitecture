package nl.pim16aap2.animatedarchitecture.core.managers;

import nl.altindag.log.LogCaptor;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.api.IScheduledTask;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.tooluser.ToolUser;
import nl.pim16aap2.testing.annotations.WithLogCapture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Timeout(5)
@WithLogCapture
@ExtendWith(MockitoExtension.class)
class ToolUserManagerTest
{
    @Mock
    private RestartableHolder restartableHolder;

    @Mock
    private IExecutor executor;

    private ToolUserManager toolUserManager;
    private List<FakeScheduledTask> scheduledTasks;

    @BeforeEach
    void beforeEach()
    {
        toolUserManager = new ToolUserManager(restartableHolder, executor);
        scheduledTasks = new ArrayList<>();
    }

    @Test
    void cancelToolUser_shouldCancelScheduledTimeoutWithoutCreationCancelledMessage()
    {
        // setup
        stubDefaultScheduler();
        final UUID playerUuid = UUID.randomUUID();
        final IPlayer player = newPlayer(playerUuid);
        final ToolUser toolUser = newToolUser(player, true);
        toolUserManager.registerToolUser(toolUser);
        toolUserManager.startToolUser(toolUser, 1_000);

        // execute
        final boolean cancelled = toolUserManager.cancelToolUser(playerUuid);

        // verify
        assertThat(cancelled).isTrue();
        assertThat(toolUserManager.isToolUser(playerUuid)).isFalse();
        assertThat(scheduledTasks).hasSize(1);
        assertThat(scheduledTasks.getFirst().isCancelled()).isTrue();
        verify(toolUser).abort();
        verify(player, never()).sendError("creator.base.error.creation_cancelled");
        verify(player, never()).sendError("creator.base.error.timed_out");
    }

    @Test
    void abortToolUser_shouldCancelScheduledTimeoutOnNormalCompletion()
    {
        // setup
        stubDefaultScheduler();
        final UUID playerUuid = UUID.randomUUID();
        final IPlayer player = newPlayer(playerUuid);
        final AtomicBoolean active = new AtomicBoolean(true);
        final ToolUser toolUser = newSynchronizedToolUser(player, active, false);
        toolUserManager.registerToolUser(toolUser);
        toolUserManager.startToolUser(toolUser, 1_000);

        // execute - mirrors ToolUser.cleanUpProcess() marking inactive before unregistering
        synchronized (toolUser)
        {
            active.set(false);
            toolUserManager.abortToolUser(toolUser);
        }

        // verify
        assertThat(toolUserManager.isToolUser(playerUuid)).isFalse();
        assertThat(scheduledTasks).hasSize(1);
        assertThat(scheduledTasks.getFirst().isCancelled()).isTrue();
        verify(toolUser, never()).abort();
        verify(player, never()).sendError("creator.base.error.creation_cancelled");
        verify(player, never()).sendError("creator.base.error.timed_out");
    }

    @Test
    void registerToolUser_shouldCancelPreviousTimeoutAndKeepReplacementActive()
    {
        // setup
        stubDefaultScheduler();
        final UUID playerUuid = UUID.randomUUID();
        final IPlayer player = newNamedPlayer(playerUuid);
        final ToolUser first = newToolUser(player, true);
        final ToolUser second = newToolUser(player, true);
        toolUserManager.registerToolUser(first);
        toolUserManager.startToolUser(first, 1_000);

        // execute
        toolUserManager.registerToolUser(second);
        toolUserManager.startToolUser(second, 1_000);

        // verify
        assertThat(toolUserManager.getToolUser(playerUuid)).contains(second);
        assertThat(scheduledTasks).hasSize(2);
        assertThat(scheduledTasks.get(0).isCancelled()).isTrue();
        assertThat(scheduledTasks.get(1).isCancelled()).isFalse();
        verify(first).abort();
        verify(second, never()).abort();
        verify(player).sendError("creator.base.error.creation_cancelled");
    }

    @Test
    void abortToolUserByUuid_shouldCancelScheduledTimeout()
    {
        // setup
        stubDefaultScheduler();
        final UUID playerUuid = UUID.randomUUID();
        final IPlayer player = newPlayer(playerUuid);
        final ToolUser toolUser = newToolUser(player, true);
        toolUserManager.registerToolUser(toolUser);
        toolUserManager.startToolUser(toolUser, 1_000);

        // execute
        toolUserManager.abortToolUser(playerUuid);

        // verify
        assertThat(toolUserManager.isToolUser(playerUuid)).isFalse();
        assertThat(scheduledTasks).hasSize(1);
        assertThat(scheduledTasks.getFirst().isCancelled()).isTrue();
        verify(player).sendError("creator.base.error.creation_cancelled");
        verify(toolUser).abort();
    }

    @Test
    void shutDown_shouldCancelAllScheduledTimeouts()
    {
        // setup
        stubDefaultScheduler();
        final IPlayer player1 = newPlayer(UUID.randomUUID());
        final IPlayer player2 = newPlayer(UUID.randomUUID());
        final ToolUser toolUser1 = newToolUser(player1, true);
        final ToolUser toolUser2 = newToolUser(player2, true);
        toolUserManager.registerToolUser(toolUser1);
        toolUserManager.startToolUser(toolUser1, 1_000);
        toolUserManager.registerToolUser(toolUser2);
        toolUserManager.startToolUser(toolUser2, 1_000);

        // execute
        toolUserManager.shutDown();

        // verify
        assertThat(toolUserManager.isToolUser(player1.getUUID())).isFalse();
        assertThat(toolUserManager.isToolUser(player2.getUUID())).isFalse();
        assertThat(scheduledTasks).hasSize(2);
        assertThat(scheduledTasks).allSatisfy(task -> assertThat(task.isCancelled()).isTrue());
        verify(toolUser1).abort();
        verify(toolUser2).abort();
    }

    @Test
    void shutDown_shouldAbortSessionsRegisteredDuringShutdownAndAllowRegistrationAfterInitialize()
    {
        // setup
        stubDefaultScheduler();
        final UUID firstUuid = UUID.randomUUID();
        final UUID secondUuid = UUID.randomUUID();
        final UUID thirdUuid = UUID.randomUUID();
        final IPlayer firstPlayer = newPlayer(firstUuid);
        final IPlayer secondPlayer = newNamedPlayer(secondUuid);
        final IPlayer thirdPlayer = newPlayer(thirdUuid);

        final AtomicBoolean firstActive = new AtomicBoolean(true);
        final AtomicBoolean secondActive = new AtomicBoolean(true);
        final AtomicBoolean thirdActive = new AtomicBoolean(true);
        final ToolUser second = newSynchronizedToolUser(secondPlayer, secondActive, true);
        final ToolUser third = newSynchronizedToolUser(thirdPlayer, thirdActive, false);

        final ToolUser first = mock();
        when(first.getPlayer()).thenReturn(firstPlayer);
        when(first.isActive()).thenAnswer(inv -> firstActive.get());
        doAnswer(inv ->
        {
            if (firstActive.getAndSet(false))
            {
                // Simulate an async command registering a new ToolUser while shutDown() is aborting existing ones.
                toolUserManager.registerToolUser(second);
                toolUserManager.startToolUser(second, 1_000);
            }
            return null;
        }).when(first).abort();

        toolUserManager.registerToolUser(first);
        toolUserManager.startToolUser(first, 1_000);

        // execute
        toolUserManager.shutDown();

        // verify - neither first nor second remains registered or active, and no uncancelled timer survives
        assertThat(toolUserManager.isToolUser(firstUuid)).isFalse();
        assertThat(toolUserManager.isToolUser(secondUuid)).isFalse();
        assertThat(firstActive.get()).isFalse();
        assertThat(secondActive.get()).isFalse();
        assertThat(scheduledTasks).allSatisfy(task -> assertThat(task.isCancelled()).isTrue());

        // execute - initialize re-enables registrations after restart
        toolUserManager.initialize();
        toolUserManager.registerToolUser(third);
        toolUserManager.startToolUser(third, 1_000);

        // verify
        assertThat(toolUserManager.getToolUser(thirdUuid)).contains(third);
        assertThat(thirdActive.get()).isTrue();
    }

    @Test
    void startToolUser_shouldCancelDetachedHandleWhenCancelledBeforePublication(LogCaptor logCaptor)
        throws Exception
    {
        // setup
        final UUID playerUuid = UUID.randomUUID();
        final IPlayer player = newPlayer(playerUuid);
        final AtomicBoolean active = new AtomicBoolean(true);
        final ToolUser toolUser = newSynchronizedToolUser(player, active, true);

        final CountDownLatch schedulingEntered = new CountDownLatch(1);
        final CountDownLatch allowScheduleReturn = new CountDownLatch(1);
        final AtomicReference<FakeScheduledTask> detachedTask = new AtomicReference<>();

        when(executor.runSyncLater(any(Runnable.class), anyLong())).thenAnswer(invocation ->
        {
            schedulingEntered.countDown();
            assertThat(allowScheduleReturn.await(3, TimeUnit.SECONDS)).isTrue();
            final FakeScheduledTask task = new FakeScheduledTask(invocation.getArgument(0));
            detachedTask.set(task);
            return task;
        });

        toolUserManager.registerToolUser(toolUser);

        // execute
        try (ExecutorService pool = Executors.newFixedThreadPool(2))
        {
            final Future<?> startFuture = pool.submit(() -> toolUserManager.startToolUser(toolUser, 1_000));
            assertThat(schedulingEntered.await(3, TimeUnit.SECONDS)).isTrue();

            final Future<Boolean> cancelFuture = pool.submit(() -> toolUserManager.cancelToolUser(playerUuid));
            assertThat(cancelFuture.get(3, TimeUnit.SECONDS)).isTrue();

            allowScheduleReturn.countDown();
            startFuture.get(3, TimeUnit.SECONDS);
        }

        // verify
        assertThat(detachedTask.get()).isNotNull();
        assertThat(detachedTask.get().isCancelled()).isTrue();
        assertThat(toolUserManager.isToolUser(playerUuid)).isFalse();
        assertThat(logCaptor.getErrorLogs()).isEmpty();
        verify(player, never()).sendError("creator.base.error.timed_out");
    }

    @Test
    void startToolUser_shouldCancelDetachedHandleWithoutDeadlockWhenSessionMonitorHeld(LogCaptor logCaptor)
        throws Exception
    {
        // setup
        final UUID playerUuid = UUID.randomUUID();
        final IPlayer player = newPlayer(playerUuid);
        final AtomicBoolean active = new AtomicBoolean(true);
        final ToolUser toolUser = newSynchronizedToolUser(player, active, false);

        final CountDownLatch schedulingEntered = new CountDownLatch(1);
        final CountDownLatch allowScheduleReturn = new CountDownLatch(1);
        final AtomicReference<FakeScheduledTask> detachedTask = new AtomicReference<>();

        when(executor.runSyncLater(any(Runnable.class), anyLong())).thenAnswer(invocation ->
        {
            schedulingEntered.countDown();
            assertThat(allowScheduleReturn.await(3, TimeUnit.SECONDS)).isTrue();
            final FakeScheduledTask task = new FakeScheduledTask(invocation.getArgument(0));
            detachedTask.set(task);
            return task;
        });

        toolUserManager.registerToolUser(toolUser);

        // execute - mirrors ToolUser.cleanUpProcess() holding synchronized(toolUser) while unregistering
        try (ExecutorService pool = Executors.newFixedThreadPool(2))
        {
            final Future<?> startFuture = pool.submit(() -> toolUserManager.startToolUser(toolUser, 1_000));
            assertThat(schedulingEntered.await(3, TimeUnit.SECONDS)).isTrue();

            final Future<?> cleanupFuture = pool.submit(() ->
            {
                synchronized (toolUser)
                {
                    active.set(false);
                    toolUserManager.abortToolUser(toolUser);
                }
            });
            cleanupFuture.get(3, TimeUnit.SECONDS);

            allowScheduleReturn.countDown();
            startFuture.get(3, TimeUnit.SECONDS);
        }

        // verify
        assertThat(detachedTask.get()).isNotNull();
        assertThat(detachedTask.get().isCancelled()).isTrue();
        assertThat(toolUserManager.isToolUser(playerUuid)).isFalse();
        assertThat(logCaptor.getErrorLogs()).isEmpty();
        verify(player, never()).sendError("creator.base.error.timed_out");
    }

    @Test
    void startToolUser_shouldRunTimeoutOnceAndIgnoreLateCallbackAgainstReplacement()
    {
        // setup
        stubDefaultScheduler();
        final UUID playerUuid = UUID.randomUUID();
        final IPlayer player = newPlayer(playerUuid);
        final AtomicBoolean firstActive = new AtomicBoolean(true);
        final ToolUser first = newSynchronizedToolUser(player, firstActive, true);
        final AtomicBoolean secondActive = new AtomicBoolean(true);
        final ToolUser second = newSynchronizedToolUser(player, secondActive, false);

        toolUserManager.registerToolUser(first);
        toolUserManager.startToolUser(first, 1_000);
        final FakeScheduledTask firstTask = scheduledTasks.getFirst();

        // execute - live timeout expires, then a replacement registers, then a stale callback fires
        firstTask.runNow();
        toolUserManager.registerToolUser(second);
        toolUserManager.startToolUser(second, 1_000);
        firstTask.runNow();

        // verify
        verify(player, times(1)).sendError("creator.base.error.timed_out");
        verify(first, times(1)).abort();
        verify(second, never()).abort();
        assertThat(toolUserManager.getToolUser(playerUuid)).contains(second);
        assertThat(secondActive.get()).isTrue();
        assertThat(scheduledTasks.get(1).isCancelled()).isFalse();
    }

    @Test
    void startToolUser_shouldIgnoreInactiveToolUser(LogCaptor logCaptor)
    {
        // setup
        final ToolUser toolUser = mock();
        when(toolUser.isActive()).thenReturn(false);

        // execute
        toolUserManager.startToolUser(toolUser, 1_000);

        // verify
        assertThat(scheduledTasks).isEmpty();
        assertThat(logCaptor.getErrorLogs()).isEmpty();
        verify(executor, never()).runSyncLater(any(Runnable.class), anyLong());
    }

    private void stubDefaultScheduler()
    {
        when(executor.runSyncLater(any(Runnable.class), anyLong())).thenAnswer(invocation ->
        {
            final FakeScheduledTask task = new FakeScheduledTask(invocation.getArgument(0));
            scheduledTasks.add(task);
            return task;
        });
    }

    private IPlayer newPlayer(UUID uuid)
    {
        final IPlayer player = mock();
        when(player.getUUID()).thenReturn(uuid);
        return player;
    }

    private IPlayer newNamedPlayer(UUID uuid)
    {
        final IPlayer player = newPlayer(uuid);
        when(player.getName()).thenReturn("Player-" + uuid);
        return player;
    }

    private ToolUser newToolUser(IPlayer player, boolean active)
    {
        final ToolUser toolUser = mock();
        when(toolUser.getPlayer()).thenReturn(player);
        when(toolUser.isActive()).thenReturn(active);
        return toolUser;
    }

    private ToolUser newSynchronizedToolUser(IPlayer player, AtomicBoolean active, boolean stubAbort)
    {
        final ToolUser toolUser = mock();
        when(toolUser.getPlayer()).thenReturn(player);
        when(toolUser.isActive()).thenAnswer(invocation ->
        {
            synchronized (toolUser)
            {
                return active.get();
            }
        });
        if (stubAbort)
        {
            doAnswer(invocation ->
            {
                synchronized (toolUser)
                {
                    if (!active.getAndSet(false))
                        return null;
                    toolUserManager.abortToolUser(toolUser);
                }
                return null;
            }).when(toolUser).abort();
        }
        return toolUser;
    }

    private static final class FakeScheduledTask implements IScheduledTask
    {
        private final Runnable action;
        private final AtomicInteger cancelCalls = new AtomicInteger(0);

        private FakeScheduledTask(Runnable action)
        {
            this.action = action;
        }

        @Override
        public void cancel()
        {
            cancelCalls.incrementAndGet();
        }

        boolean isCancelled()
        {
            return cancelCalls.get() > 0;
        }

        void runNow()
        {
            action.run();
        }
    }
}
