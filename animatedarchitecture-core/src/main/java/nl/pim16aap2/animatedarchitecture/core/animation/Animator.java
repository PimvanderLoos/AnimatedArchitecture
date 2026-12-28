package nl.pim16aap2.animatedarchitecture.core.animation;

import lombok.CustomLog;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.ExtensionMethod;
import nl.pim16aap2.animatedarchitecture.core.api.IChunkLoader;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.api.IScheduledTask;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.api.animatedblock.IAnimatedBlock;
import nl.pim16aap2.animatedarchitecture.core.api.animatedblock.IAnimationHook;
import nl.pim16aap2.animatedarchitecture.core.events.StructureActionCause;
import nl.pim16aap2.animatedarchitecture.core.events.StructureActionType;
import nl.pim16aap2.animatedarchitecture.core.managers.AnimationHookManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.IPropertyValue;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.util.CompletableFutureExtensions;
import nl.pim16aap2.animatedarchitecture.core.util.Cuboid;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static nl.pim16aap2.animatedarchitecture.core.animation.Animation.AnimationState;

/**
 * Represents a class that animates blocks.
 */
@ToString
@CustomLog
@ExtensionMethod(CompletableFutureExtensions.class)
public final class Animator implements IAnimator
{
    /**
     * The amount of time (in milliseconds) to wait between the end of the animation and the placement of the blocks.
     * <p>
     * Allows for a more smooth transition between states.
     */
    private static final int FINISH_DURATION = 0;

    /**
     * The delay (measured in milliseconds) between initialization of the animation and starting to move the blocks.
     */
    private static final int START_DELAY = 700;

    /**
     * The delay (in milliseconds) before verifying the redstone state after the animation has ended.
     */
    private static final long VERIFY_REDSTONE_DELAY = 1_000L;

    /**
     * The structure whose blocks are going to be moved.
     */
    @Getter
    private final Structure structure;

    /**
     * A snapshot of the structure created before the toggle.
     */
    @Getter
    private final StructureSnapshot snapshot;

    /**
     * The player responsible for the movement.
     * <p>
     * This player may be offline.
     */
    @Getter
    private final IPlayer player;

    /**
     * Flag that indicates whether the animation has been aborted.
     */
    @Getter
    private volatile boolean aborted = false;

    /**
     * The animation component used to do all the animation stuff.
     */
    private final IAnimationComponent animationComponent;

    /**
     * The container that holds the blocks that are animated by this animator.
     */
    private final IAnimatedBlockContainer animatedBlockContainer;

    /**
     * What caused the structure to be moved.
     */
    @Getter
    private final StructureActionCause cause;

    /**
     * The type of action that is fulfilled by moving the structure.
     */
    @Getter
    private final StructureActionType actionType;

    @ToString.Exclude
    private final StructureActivityManager structureActivityManager;

    @ToString.Exclude
    private final IExecutor executor;

    @ToString.Exclude
    private final IChunkLoader chunkLoader;

    @ToString.Exclude
    private final AnimationHookManager animationHookManager;

    @ToString.Exclude
    private final int serverTickTime;

    /**
     * The amount of time (in seconds) that the animation will take.
     */
    @Getter
    private final double time;

    /**
     * When true, the blocks are moved without animating them. No animated blocks are spawned.
     */
    @Getter
    private final boolean skipAnimation;

    /**
     * True for types of movement that are supposed to keep going until otherwise stopped. For example, flags,
     * windmills, etc.
     * <p>
     * False to have the movement be time-bound, such as for doors, drawbridges, etc.
     */
    private final boolean perpetualMovement;

    /**
     * Keeps track of whether the animation has finished.
     */
    private final AtomicBoolean isFinished = new AtomicBoolean(false);

    /**
     * Keeps track of whether the animation has started.
     */
    private final AtomicBoolean hasStarted = new AtomicBoolean(false);

    /**
     * The type of animation performed by this animator.
     */
    @Getter
    private final AnimationType animationType;

    /**
     * The list of animation hooks that are hooked into this animator.
     */
    private volatile @Nullable List<IAnimationHook> hooks;

    /**
     * The handle for the task that moves the animated blocks.
     * <p>
     * This will be null until the animation starts (if it does, see {@link #skipAnimation}).
     */
    private volatile @Nullable IScheduledTask moverTask = null;

    /**
     * The duration of the animation measured in ticks.
     */
    private final int animationDuration;

    /**
     * The cuboid that describes the location of the structure after the blocks have been moved.
     */
    private final Cuboid oldCuboid;

    /**
     * The cuboid that describes the location of the structure after the blocks have been moved.
     */
    private final Cuboid newCuboid;

    /**
     * The data of the animation.
     * <p>
     * This is updated after each animation step.
     */
    private volatile @Nullable Animation<IAnimatedBlock> animationData;

    /**
     * Constructs a {@link Animator}.
     * <p>
     * Once created, the animation does not start immediately. Use {@link #startAnimation()} to start it.
     *
     * @param structure
     *     The {@link Structure} that is being animated.
     * @param data
     *     The data of the movement request.
     * @param animationComponent
     *     The animation component to use for the animation. This determines the type of animation.
     * @param animatedBlockContainer
     *     The manager of the animated blocks. This is responsible for handling the lifecycle of the animated blocks.
     */
    public Animator(
        Structure structure,
        AnimationRequestData data,
        IAnimationComponent animationComponent,
        IAnimatedBlockContainer animatedBlockContainer)
    {
        executor = data.getExecutor();
        chunkLoader = data.getChunkLoader();
        structureActivityManager = data.getStructureActivityManager();
        animationHookManager = data.getAnimationHookManager();
        serverTickTime = data.getServerTickTime();

        this.structure = structure;
        this.snapshot = data.getStructureSnapshot();
        this.time = data.getAnimationTime();
        this.skipAnimation = data.isAnimationSkipped();
        this.player = data.getResponsible();
        this.animationComponent = animationComponent;
        this.animatedBlockContainer = animatedBlockContainer;
        this.newCuboid = data.getNewCuboid();
        this.oldCuboid = snapshot.getCuboid();
        this.cause = data.getCause();
        this.animationType = data.getAnimationType();
        this.actionType = data.getActionType();

        // Some animation types may place constraints on the duration of the animation.
        // When this is the case, we limit the duration here.
        // The components do not need to take this into account, as they use the duration
        // to figure out how fast they need to move, which should not change because of a time limit.
        final double animationTime = Math.min(animationType.getAnimationDurationLimit(), data.getAnimationTime());
        this.animationDuration = AnimationUtil.getAnimationTicks(animationTime, data.getServerTickTime());

        this.perpetualMovement = !data.isPreventPerpetualMovement() && isPerpetualMovement();
    }

    private boolean isPerpetualMovement()
    {
        return this.animationType.allowsPerpetualAnimation() && structure.canMovePerpetually();
    }

    /**
     * Stops the animation gracefully. May cause the animation to restart later.
     */
    public void stopAnimation()
    {
        this.stopAnimation(animationData);
    }

    private void abort(boolean blocking)
    {
        aborted = true;
        finishAnimation(blocking, false);
    }

    /**
     * Aborts the animation.
     * <p>
     * Unlike {@link #blockingAbort()}, this method does not block until the animation has finished.
     */
    public void abort()
    {
        abort(false);
    }

    /**
     * Aborts the animation and blocks until the animation has finished.
     * <p>
     * Note that this excludes database operations, which are always asynchronous.
     * <p>
     * If it is undesirable to block the main thread, use {@link #abort()} instead.
     */
    public void blockingAbort()
    {
        abort(true);
    }

    @Override
    public List<IAnimatedBlock> getAnimatedBlocks()
    {
        return animatedBlockContainer.getAnimatedBlocks();
    }

    /**
     * Replaces all blocks of the {@link Structure} with animated blocks and starts the animation.
     * <p>
     * Note that if {@link #skipAnimation} is true, the blocks will be placed in the new position immediately without
     * any animations.
     */
    public void startAnimation()
    {
        if (animationDuration < 0)
            throw new IllegalStateException(
                "Trying to start an animation with invalid endCount value: " + animationDuration);

        executor.runOnMainThread(() ->
        {
            try
            {
                startAnimation0();
            }
            catch (Exception e)
            {
                log.atError().withCause(e).log("Failed to start animation!");
                handleInitFailure();
            }
        });
    }

    /**
     * @throws IllegalStateException
     *     1) When called asynchronously; this method needs to be called on the main thread as determined by
     *     {@link IExecutor#isMainThread()}.
     *     <p>
     *     2) When {@link #hasStarted} has already been set to true.
     */
    private void startAnimation0()
    {
        executor.assertMainThread("Animations must be started on the main thread!");

        if (isFinished.get() || aborted)
            return;

        if (hasStarted.getAndSet(true))
            throw new IllegalStateException("Trying to start an animation again!");

        // Chunks may have unloaded since the toggle preflight, before this animator was registered.
        if (!chunksAreLoaded())
        {
            log.atWarn().log("Chunks unloaded before animation could start for structure %d", getStructureUID());
            handleInitFailure();
            return;
        }

        final Animation<IAnimatedBlock> animation = new Animation<>(
            animationDuration,
            perpetualMovement,
            oldCuboid,
            getAnimatedBlocks(),
            snapshot,
            structure.getType(),
            animationType,
            player
        );

        this.animationData = animation;

        if (!animatedBlockContainer.createAnimatedBlocks(snapshot, animationComponent))
        {
            handleInitFailure();
            return;
        }

        final boolean empty = getAnimatedBlocks().isEmpty();
        if (empty && animationType.requiresWriteAccess())
        {
            log.atWarn().log("Cannot animate structure %d without any blocks", getStructureUID());
            handleInitFailure();
            return;
        }

        final boolean animationSkipped = skipAnimation || empty;
        animation.setState(animationSkipped ? AnimationState.SKIPPED : AnimationState.ACTIVE);
        this.hooks = animationHookManager.instantiateHooks(animation);

        if (animationSkipped)
            skipAnimation(animatedBlockContainer);
        else
            animateEntities(animation);
    }

    private boolean chunksAreLoaded()
    {
        final IWorld world = snapshot.getWorld();
        final IChunkLoader.ChunkLoadMode mode = IChunkLoader.ChunkLoadMode.VERIFY_LOADED;
        return chunkLoader.checkChunks(world, oldCuboid, mode) == IChunkLoader.ChunkLoadResult.PASS &&
            (oldCuboid.equals(newCuboid) ||
                chunkLoader.checkChunks(world, newCuboid, mode) == IChunkLoader.ChunkLoadResult.PASS);
    }

    /**
     * Handles initialization failure.
     * <p>
     * This means that this block mover will be unregistered, that living animated blocks will be killed, and that we
     * will attempt to restore blocks to their original positions.
     */
    private void handleInitFailure()
    {
        abort(false);
    }

    private void executeAnimationStep(int counter, Animation<IAnimatedBlock> animation)
    {
        animationComponent.executeAnimationStep(this, this.getAnimatedBlocks(), counter);

        final var animationRegion = this.animatedBlockContainer.getAnimationRegion();
        if (animationRegion != null)
        {
            animationComponent.executeAnimationStep(this, animationRegion.getMarkerBlocks(), counter);
            animation.setRegion(animationRegion.getRegion());
        }

        animation.setState(AnimationState.ACTIVE);
    }

    @Override
    public void applyMovement(IAnimatedBlock animatedBlock, RotatedPosition targetPosition)
    {
        animatedBlock.moveToTarget(targetPosition);
    }

    private void executeFinishingStep(List<IAnimatedBlock> animatedBlocks)
    {
        for (final IAnimatedBlock animatedBlock : animatedBlocks)
            applyMovement(animatedBlock, animatedBlock.getFinalPosition());
    }

    private void executeFinishingStep(Animation<IAnimatedBlock> animation)
    {
        executeFinishingStep(animation.getAnimatedBlocks());

        final var animationRegion = this.animatedBlockContainer.getAnimationRegion();
        if (animationRegion != null)
        {
            executeFinishingStep(animationRegion.getMarkerBlocks());
            animation.setRegion(animationRegion.getRegion());
        }

        animation.setState(AnimationState.FINISHING);
    }

    /**
     * Gracefully stops the animation: Freeze any animated blocks, kill the animation task and place the blocks in their
     * new location.
     */
    private void stopAnimation(@Nullable Animation<IAnimatedBlock> animation)
    {
        if (animation != null)
        {
            final var animationRegion = this.animatedBlockContainer.getAnimationRegion();
            if (animationRegion != null)
                animation.setRegion(animationRegion.getRegion());
            animation.setState(AnimationState.STOPPING);
        }

        forEachHook("onAnimationEnding", IAnimationHook::onAnimationEnding);

        cancelMoverTask();
        finishAnimation(false, true);
    }

    /**
     * This method is called right before the animation is started and spawns the animated blocks.
     * <p>
     * Overriding methods should not forget to either call this method or spawn the animated blocks themselves.
     *
     * @throws RuntimeException
     *     If something went wrong during the preparation of the animation.
     */
    private void prepareAnimation()
    {
        try
        {
            executor.assertMainThread("Animated blocks must be spawned on the main thread!");
            animatedBlockContainer.spawnAnimatedBlocks();
            animationComponent.prepareAnimation(this);
        }
        catch (Exception e)
        {
            throw new RuntimeException("Failed to prepare animation!", e);
        }
    }

    /**
     * Calculates the number of ticks required in addition to the base duration of the animation to gracefully end an
     * animation.
     *
     * @return The number of ticks required to gracefully stop the animation.
     */
    private int getStopCount()
    {
        // Perpetual movers will usually not require to stop gracefully; Their blocks are not meant to
        // travel to a given position, so they can stop at any position and adding a stopCount can look glitchy.
        if (structure.canMovePerpetually())
            return 0;

        final int finishDurationTicks = Math.round((float) FINISH_DURATION / serverTickTime);
        return animationDuration + Math.max(0, finishDurationTicks);
    }

    /**
     * Moves all the real blocks from the original position to the new position without animating them.
     */
    private void skipAnimation(IAnimatedBlockContainer animatedBlockContainer)
    {
        try
        {
            animatedBlockContainer.removeOriginalBlocks();
            finishAnimation(false, false);
        }
        catch (Exception e)
        {
            log.atError().withCause(e).log("Failed to remove original blocks!");
            handleInitFailure();
        }
    }

    /**
     * Runs the animation of the animated blocks.
     */
    private void animateEntities(Animation<IAnimatedBlock> animation)
    {
        executor.assertMainThread("Animation must be started on the main thread!");

        try
        {
            prepareAnimation();
        }
        catch (Exception e)
        {
            log.atError().withCause(e).log("Failed to prepare animation!");
            handleInitFailure();
            return;
        }

        forEachHook("onPrepare", IAnimationHook::onPrepare);

        final int stopCount = getStopCount();

        final Runnable moverTask0 = new Runnable()
        {
            private int counter = 0;

            @Override
            public void run()
            {
                try
                {
                    forEachHook("onPreAnimationStep", IAnimationHook::onPreAnimationStep);
                    ++counter;

                    if (perpetualMovement || counter <= animationDuration)
                        executeAnimationStep(counter, animation);
                    else if (counter > stopCount)
                        stopAnimation(animation);
                    else
                        executeFinishingStep(animation);

                    animation.setStepsExecuted(counter);
                    forEachHook("onPostAnimationStep", IAnimationHook::onPostAnimationStep);
                }
                catch (Exception e)
                {
                    // TODO: Stop animation etc.
                    log.atError().withCause(e).log("Failed to execute animation step!");
                }
            }
        };
        final IScheduledTask scheduledTask = executor.runAsyncRepeated(moverTask0, START_DELAY, this.serverTickTime);
        moverTask = scheduledTask;
        if (aborted || isFinished.get())
            scheduledTask.cancel();
    }

    /**
     * Completes the animation or restores its source blocks after an abort, then releases its registration.
     *
     * @param blocking
     *     Whether the method should block until the animation has finished.
     *     <p>
     *     Note that this excludes database operations, which are always asynchronous.
     * @param gracefulStop
     *     Whether to finish a running animation gracefully. The move completes at its destination even when stopped
     *     early. On successful completion, this marks the animation data {@link AnimationState#COMPLETED} when present
     *     and schedules redstone verification if a mover task was created.
     */
    private void finishAnimation(boolean blocking, boolean gracefulStop)
    {
        try
        {
            final CompletableFuture<Void> completion =
                executor.runOnMainThreadWithResponse(() -> finishOnMainThread(gracefulStop));
            if (blocking)
                completion.orTimeout(2, TimeUnit.SECONDS).join();
            else
                completion.handleExceptional(ex ->
                    log.atError().withCause(ex).log("Failed to finish animation for structure %d", getStructureUID()));
        }
        catch (RuntimeException e)
        {
            if (blocking)
                throw e;
            log.atError().withCause(e).log("Failed to finish animation for structure %d", getStructureUID());
        }
    }

    private void finishOnMainThread(boolean gracefulStop)
    {
        executor.assertMainThread("Animations must finish on the main thread!");
        // Unload handlers run on this thread too, so a queued completion cannot claim the animation early.
        if (isFinished.getAndSet(true))
            return;

        final boolean rollback = aborted;
        try
        {
            cancelMoverTask();
            if (rollback)
            {
                animatedBlockContainer.restoreBlocksOnFailure();
            }
            else
            {
                animatedBlockContainer.handleAnimationCompletion();
                if (animationType.requiresWriteAccess())
                    structure.withWriteLock(this::updateCoords);
                if (gracefulStop && moverTask != null)
                    executor.runAsyncLater(structure::verifyRedstoneState, VERIFY_REDSTONE_DELAY);
                final Animation<IAnimatedBlock> animation = animationData;
                if (gracefulStop && animation != null)
                {
                    animation.setState(AnimationState.COMPLETED);
                    animation.setRegion(oldCuboid);
                }
            }
            forEachHook("onAnimationCompleted", IAnimationHook::onAnimationCompleted);
        }
        finally
        {
            try
            {
                structureActivityManager.processFinishedAnimation(this);
            }
            finally
            {
                if (rollback)
                    forEachHook("onAnimationAborted", IAnimationHook::onAnimationAborted);
            }
        }
    }

    private void cancelMoverTask()
    {
        final @Nullable IScheduledTask task = moverTask;
        if (task != null)
            task.cancel();
    }

    /**
     * Updates the coordinates of a {@link Structure} and toggles its open status.
     * <p>
     * This method should only be called when the structure is in a write lock.
     */
    private void updateCoords()
    {
        if (!structure.hasWriteLock())
            throw new IllegalStateException("Trying to update the coordinates of a structure without a write lock!");

        // Invert the open status of the structure if it has the open status property.
        final IPropertyValue<Boolean> openStatus = structure.getPropertyValue(Property.OPEN_STATUS);
        if (openStatus.isSet())
            structure.setPropertyValue(Property.OPEN_STATUS, !Objects.requireNonNull(openStatus.value()));

        if (!newCuboid.equals(snapshot.getCuboid()))
            structure.setCoordinates(newCuboid);

        structure.updatePropertiesAfterToggle(snapshot);

        structure
            .syncData(false)
            .handleExceptional(ex ->
                log.atError().withCause(ex).log("""
                        Failed to update the coordinates of the structure!
                        Animation: %s
                        Structure Snapshot: %s
                        """,
                    newCuboid,
                    snapshot
                ));
    }

    /**
     * Gets the UID of the {@link Structure} being moved.
     *
     * @return The UID of the {@link Structure} being moved.
     */
    public long getStructureUID()
    {
        return snapshot.getUid();
    }

    private void forEachHook(String actionName, Consumer<IAnimationHook> call)
    {
        final var hooks0 = hooks;
        if (hooks0 == null)
            return;

        for (final IAnimationHook hook : hooks0)
        {
            log.atTrace().log("Executing '%s' for hook '%s'!", actionName, hook.getName());
            try
            {
                call.accept(hook);
            }
            catch (Exception e)
            {
                log.atError().withCause(e).log(
                    "Failed to execute '%s' for hook '%s'!", actionName, hook.getName());
            }
        }
    }
}
