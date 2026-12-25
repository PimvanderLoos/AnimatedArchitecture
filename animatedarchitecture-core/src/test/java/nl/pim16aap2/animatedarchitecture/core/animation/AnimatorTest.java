package nl.pim16aap2.animatedarchitecture.core.animation;

import nl.pim16aap2.animatedarchitecture.core.api.IChunkLoader;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IScheduledTask;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.api.animatedblock.IAnimatedBlock;
import nl.pim16aap2.animatedarchitecture.core.events.StructureActionCause;
import nl.pim16aap2.animatedarchitecture.core.events.StructureActionType;
import nl.pim16aap2.animatedarchitecture.core.managers.AnimationHookManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.util.Cuboid;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static nl.pim16aap2.animatedarchitecture.core.api.IChunkLoader.ChunkLoadMode.VERIFY_LOADED;
import static nl.pim16aap2.animatedarchitecture.core.api.IChunkLoader.ChunkLoadResult.FAIL;
import static nl.pim16aap2.animatedarchitecture.core.api.IChunkLoader.ChunkLoadResult.PASS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnimatorTest
{
    private static final Cuboid SOURCE = new Cuboid(new Vector3Di(0, 64, 0), new Vector3Di(3, 67, 0));
    private static final Cuboid DESTINATION = new Cuboid(new Vector3Di(0, 64, 0), new Vector3Di(0, 67, 3));

    @Mock private Structure structure;
    @Mock private StructureSnapshot snapshot;
    @Mock private IWorld world;
    @Mock private IChunkLoader chunkLoader;
    @Mock private IAnimationComponent component;
    @Mock private IAnimatedBlockContainer blocks;
    @Mock private StructureActivityManager activityManager;
    @Mock private AnimationHookManager hookManager;
    @Mock(answer = Answers.CALLS_REAL_METHODS) private IExecutor executor;

    private final Deque<Runnable> nextTick = new ArrayDeque<>();
    private boolean mainThread = true;
    private Animator animator;

    @BeforeEach
    void beforeEach()
    {
        when(executor.isMainThread()).thenAnswer(invocation -> mainThread);
        when(snapshot.getCuboid()).thenReturn(SOURCE);
        final AnimationRequestData data = new AnimationRequestData(
            activityManager,
            mock(),
            executor,
            chunkLoader,
            hookManager,
            50,
            mock(),
            mock(),
            snapshot,
            StructureActionCause.SERVER,
            1.0,
            false,
            true,
            DESTINATION,
            mock(),
            AnimationType.MOVE_BLOCKS,
            StructureActionType.TOGGLE
        );
        animator = new Animator(structure, data, component, blocks);
    }

    @Test
    void startAnimation_shouldIgnoreAbortedAnimator()
    {
        // setup
        animator.blockingAbort();

        // execute
        animator.startAnimation();

        // verify
        verify(blocks, never()).createAnimatedBlocks(any(), any());
        verify(activityManager).processFinishedAnimation(animator);
    }

    @Test
    void startAnimation_shouldRejectUnloadedDestination()
    {
        // setup
        when(snapshot.getWorld()).thenReturn(world);
        when(chunkLoader.checkChunks(world, SOURCE, VERIFY_LOADED)).thenReturn(PASS);
        when(chunkLoader.checkChunks(world, DESTINATION, VERIFY_LOADED)).thenReturn(FAIL);

        // execute
        animator.startAnimation();

        // verify
        verify(blocks, never()).createAnimatedBlocks(any(), any());
        verify(activityManager).processFinishedAnimation(animator);
    }

    @Test
    void startAnimation_shouldKeepMetadataForEmptyWriteAnimation() throws Exception
    {
        // setup
        allowStart();
        when(blocks.getAnimatedBlocks()).thenReturn(List.of());

        // execute
        animator.startAnimation();

        // verify
        verify(blocks, never()).removeOriginalBlocks();
        verify(blocks, never()).handleAnimationCompletion();
        verify(structure, never()).withWriteLock(any(Runnable.class));
        verify(activityManager).processFinishedAnimation(animator);
    }

    @Test
    void blockingAbort_shouldWinAgainstQueuedCompletion()
    {
        // setup
        final IScheduledTask moverTask = startWithOneBlock();
        queueMainThreadTasks();
        mainThread = false;
        animator.stopAnimation();
        mainThread = true;

        // execute
        animator.blockingAbort();
        nextTick.removeFirst().run();

        // verify
        verify(moverTask, atLeastOnce()).cancel();
        verify(blocks).restoreBlocksOnFailure();
        verify(blocks, never()).handleAnimationCompletion();
        verify(structure, never()).withWriteLock(any(Runnable.class));
        verify(executor, never()).runAsyncLater(any(Runnable.class), anyLong());
        verify(activityManager).processFinishedAnimation(animator);
    }

    @Test
    void stopAnimation_shouldCompleteAndScheduleRedstoneCheckOnce()
    {
        // setup
        final IScheduledTask moverTask = startWithOneBlock();
        queueMainThreadTasks();

        // execute
        mainThread = false;
        animator.stopAnimation();
        mainThread = true;
        nextTick.removeFirst().run();

        // verify
        verify(moverTask, atLeastOnce()).cancel();
        verify(blocks).handleAnimationCompletion();
        verify(blocks, never()).restoreBlocksOnFailure();
        verify(structure).withWriteLock(any(Runnable.class));
        verify(executor).runAsyncLater(any(Runnable.class), anyLong());
        verify(activityManager).processFinishedAnimation(animator);
    }

    @Test
    void stopAnimation_shouldCancelRepeatingTaskAndStopFurtherTicks()
    {
        // setup
        allowStart();
        final IAnimatedBlock block = mock();
        when(blocks.getAnimatedBlocks()).thenReturn(List.of(block));

        final AtomicReference<Runnable> repeatingAction = new AtomicReference<>();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        when(executor.runAsyncRepeated(any(Runnable.class), anyLong(), anyLong())).thenAnswer(invocation ->
        {
            repeatingAction.set(invocation.getArgument(0));
            return (IScheduledTask) () -> cancelled.set(true);
        });
        animator.startAnimation();

        // execute
        if (!cancelled.get())
            repeatingAction.get().run();
        animator.stopAnimation();
        if (!cancelled.get())
            repeatingAction.get().run();

        // verify
        assertThat(cancelled.get()).isTrue();
        verify(component, times(1)).executeAnimationStep(any(), anyList(), anyInt());
    }

    @Test
    void stopAnimation_shouldCancelRepeatingTaskWhenStoppedBeforeHandleAssignment()
    {
        // setup
        allowStart();
        queueMainThreadTasks();
        final IAnimatedBlock block = mock();
        when(blocks.getAnimatedBlocks()).thenReturn(List.of(block));

        final AtomicReference<Runnable> repeatingAction = new AtomicReference<>();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        when(executor.runAsyncRepeated(any(Runnable.class), anyLong(), anyLong())).thenAnswer(invocation ->
        {
            repeatingAction.set(invocation.getArgument(0));
            // Simulate an async stopAnimation() arriving before runAsyncRepeated() returns its handle.
            mainThread = false;
            animator.stopAnimation();
            mainThread = true;
            return (IScheduledTask) () -> cancelled.set(true);
        });

        // execute
        animator.startAnimation();
        assertThat(nextTick).hasSize(1);
        nextTick.removeFirst().run();
        if (!cancelled.get())
            repeatingAction.get().run();

        // verify
        assertThat(cancelled.get()).isTrue();
        verify(component, never()).executeAnimationStep(any(), anyList(), anyInt());
        verify(activityManager).processFinishedAnimation(animator);
    }

    @Test
    void blockingAbort_shouldDeregisterWhenRollbackThrows()
    {
        // setup
        doThrow(new IllegalStateException("rollback failed")).when(blocks).restoreBlocksOnFailure();

        // execute
        assertThatThrownBy(animator::blockingAbort).hasMessage("rollback failed");

        // verify
        verify(activityManager).processFinishedAnimation(animator);
    }

    private void allowStart()
    {
        when(snapshot.getWorld()).thenReturn(world);
        when(chunkLoader.checkChunks(world, SOURCE, VERIFY_LOADED)).thenReturn(PASS);
        when(chunkLoader.checkChunks(world, DESTINATION, VERIFY_LOADED)).thenReturn(PASS);
        when(blocks.createAnimatedBlocks(snapshot, component)).thenReturn(true);
    }

    private IScheduledTask startWithOneBlock()
    {
        allowStart();
        final IAnimatedBlock block = mock();
        final IScheduledTask moverTask = mock();
        when(blocks.getAnimatedBlocks()).thenReturn(List.of(block));
        when(executor.runAsyncRepeated(any(Runnable.class), anyLong(), anyLong())).thenReturn(moverTask);
        animator.startAnimation();
        return moverTask;
    }

    private void queueMainThreadTasks()
    {
        doAnswer(invocation ->
        {
            final Supplier<?> supplier = invocation.getArgument(0);
            final CompletableFuture<Object> result = new CompletableFuture<>();
            nextTick.add(() -> result.complete(supplier.get()));
            return result;
        }).when(executor).scheduleOnMainThread(any(Supplier.class));
    }
}
