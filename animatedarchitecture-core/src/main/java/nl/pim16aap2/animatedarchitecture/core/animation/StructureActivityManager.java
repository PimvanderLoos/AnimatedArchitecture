package nl.pim16aap2.animatedarchitecture.core.animation;

import com.google.common.flogger.StackSize;
import com.google.errorprone.annotations.CheckReturnValue;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import lombok.CustomLog;
import lombok.Getter;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.debugging.DebuggableRegistry;
import nl.pim16aap2.animatedarchitecture.core.api.debugging.IDebuggable;
import nl.pim16aap2.animatedarchitecture.core.api.factories.IAnimatedArchitectureEventFactory;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.Restartable;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.events.IAnimatedArchitectureEventCaller;
import nl.pim16aap2.animatedarchitecture.core.managers.StructureDeletionManager;
import nl.pim16aap2.animatedarchitecture.core.structures.IStructureConst;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.util.StringUtil;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Keeps track of which structures are currently active.
 */
@Singleton
@CustomLog
public final class StructureActivityManager extends Restartable
    implements StructureDeletionManager.IDeletionListener, IDebuggable
{
    /**
     * The amount of time (in milliseconds) to wait when performing a delayed redstone check.
     * <p>
     * This is used to verify the redstone state after active animations were aborted for e.g. a shutdown.
     */
    private static final long DELAYED_REDSTONE_VERIFICATION_TIME = 1_000L;

    private final Map<Long, RegisteredAnimatorEntry> animators = new ConcurrentHashMap<>();

    private final IAnimatedArchitectureEventFactory eventFactory;
    private final IAnimatedArchitectureEventCaller animatedArchitectureEventCaller;
    private final IExecutor executor;

    private volatile boolean isActive = false;

    /**
     * A list of all structure animations with write access that were aborted on shutdown.
     * <p>
     * When this manager is initialized again, {@link Structure#verifyRedstoneState()} is called for each structure in
     * this list.
     */
    @GuardedBy("this")
    private final List<Structure> structureAnimationsAbortedOnShutdown = new ArrayList<>();

    /**
     * Constructs a new {@link StructureActivityManager}.
     *
     * @param holder
     *     The {@link RestartableHolder} that manages this object.
     */
    @Inject
    public StructureActivityManager(
        RestartableHolder holder,
        IAnimatedArchitectureEventFactory eventFactory,
        IAnimatedArchitectureEventCaller animatedArchitectureEventCaller,
        IExecutor executor,
        DebuggableRegistry debuggableRegistry,
        StructureDeletionManager structureDeletionManager)
    {
        super(holder);

        this.eventFactory = eventFactory;
        this.executor = executor;
        this.animatedArchitectureEventCaller = animatedArchitectureEventCaller;

        structureDeletionManager.registerDeletionListener(this);
        debuggableRegistry.registerDebuggable(this);
    }

    /**
     * Aborts an animator entry if it exists.
     *
     * @param entryRef
     *     A reference to an animator entry. The references object may be null, in which case nothing happens.
     */
    private void abort(AtomicReference<@Nullable RegisteredAnimatorEntry> entryRef)
    {
        final StructureActivityManager.RegisteredAnimatorEntry entry = entryRef.get();
        if (entry != null)
            entry.abort();
    }

    /**
     * Attempts to register a new animation.
     * <p>
     * The registration attempt returns an optional long. This value is the stamp of the registry. In case the
     * registered animation is registered with read/write access, the stamp will be a unique, non-zero value.
     * <p>
     * Registrations with read-only access all share a single stamp for all animators for the same structure UID. The
     * stamp is still unique between each group of animators.
     * <p>
     * Once registered, the animator for the animation can be inserted using {@link #addAnimator(long, Animator)}.
     *
     * @param targetStructure
     *     The structure being animated.
     * @param requiresWriteAccess
     *     True to register the animation with read/write access. Only one such animator can be active per structure.
     * @return The stamp of the animation entry if it was registered successfully. If the animation could not be
     * registered, {@link OptionalLong#empty()} is returned.
     */
    @CheckReturnValue
    public OptionalLong registerAnimation(Structure targetStructure, boolean requiresWriteAccess)
    {
        final AtomicReference<@Nullable RegisteredAnimatorEntry> abortEntryRef = new AtomicReference<>();
        final AtomicReference<@Nullable RegisteredAnimatorEntry> newEntryRef = new AtomicReference<>();

        animators.compute(
            targetStructure.getUid(),
            (key, entry) ->
            {
                if (entry == null)
                {
                    final RegisteredAnimatorEntry newEntry =
                        RegisteredAnimatorEntry.newAnimatorEntry(targetStructure, requiresWriteAccess);
                    newEntryRef.set(newEntry);
                    return newEntry;
                }

                // If the existing entry is requiresWriteAccess, we cannot register a new animator.
                if (entry.requiresWriteAccess())
                {
                    log.atDebug().withStackTrace(StackSize.FULL).log(
                        "Trying to register animator with active requiresWriteAccess entry: %s", entry);
                    return entry;
                }

                // If the new animator is requiresWriteAccess, but the old one(s) is/are not, we have to abort the
                // old one(s) to make space for the new one.
                if (requiresWriteAccess)
                {
                    final RegisteredAnimatorEntry newEntry =
                        RegisteredAnimatorEntry.newAnimatorEntry(targetStructure, true);

                    newEntryRef.set(newEntry);
                    abortEntryRef.set(entry);
                    return newEntry;
                }

                // If there is nothing related to write access, we can re-use the existing, read-only registry entry.
                newEntryRef.set(entry);
                return entry;
            });

        abort(abortEntryRef);

        final StructureActivityManager.RegisteredAnimatorEntry newEntry = newEntryRef.get();
        return newEntry == null ? OptionalLong.empty() : OptionalLong.of(newEntry.getStamp());
    }

    /**
     * Unregisters an animation.
     *
     * @param uid
     *     The UID of the structure for which the animation was registered.
     * @param stamp
     *     The stamp of the registry entry.
     * @throws IllegalArgumentException
     *     If an entry was found and its stamp does not match the provided stamp.
     */
    public void unregisterAnimation(long uid, long stamp)
    {
        animators.compute(
            uid,
            (key, entry) ->
            {
                if (entry == null)
                    return null;
                if (stamp != entry.getStamp())
                    throw new IllegalArgumentException(
                        "Stamp mismatch: Expected stamp " + entry.getStamp() + " but got stamp: " + stamp);
                return entry.size() > 0 ? entry : null;
            });
    }

    /**
     * Stops an active animator with write access if one currently exists for the structure with the provided UID.
     * <p>
     * See {@link Animator#stopAnimation()}.
     *
     * @param uid
     *     The UID of the structure being animated.
     */
    // TODO: Rename this method. It looks like it uses/requires a write lock or something.
    public void stopAnimatorsWithWriteAccess(long uid)
    {
        final var entry = animators.get(uid);
        if (entry != null && entry.requiresWriteAccess())
            entry.stop();
    }

    /**
     * Stops all active animators regardless of read/write access.
     *
     * @param uid
     *     The UID of the structure whose animation(s) to stop.
     */
    public void stopAnimators(long uid)
    {
        final var entry = animators.get(uid);
        if (entry != null)
            entry.stop();
    }

    /**
     * Processed a finished {@link Animator}.
     * <p>
     * The {@link Structure} that was being used by the {@link Animator} will be registered as inactive and any
     * scheduling that is required will be performed.
     *
     * @param animator
     *     The {@link Animator} to post-process.
     * @throws IllegalStateException
     *     When this manager is active and no entry exists for the provided animator.
     */
    void processFinishedAnimation(Animator animator)
    {
        processFinishedAnimation0(animator);
    }

    private void processFinishedAnimation0(Animator animator)
    {
        animators.compute(
            animator.getStructureUID(),
            (key, entry) ->
            {
                if (entry != null)
                    return entry.remove(animator) ? null : entry;

                // We don't care about attempts to remove non-existent entries while shut(ting) down.
                // On shutdown, the map is cleared, so it is likely to reach this point.
                //
                // Generally, aborted animations are non-standard operations, which may happen under several
                // circumstances, with more potential causes being added as the code evolves. As such, we allow some
                // flexibility in the handling of these cases.
                if (isActive && !animator.isAborted())
                    throw new IllegalStateException("Trying to remove unregistered animator: " + animator);
                return null;
            });

        animatedArchitectureEventCaller.callAnimatedArchitectureEvent(
            eventFactory.createToggleEndEvent(
                animator.getStructure(),
                animator.getSnapshot(),
                animator.getCause(),
                animator.getActionType(),
                animator.getPlayer(),
                animator.getTime(),
                animator.isSkipAnimation())
        );
    }

    /**
     * Stores a {@link Animator} in the appropriate slot in {@link #animators}
     *
     * @param stamp
     *     The stamp of the entry.
     *     <p>
     *     The stamp is used to validate the correct
     * @param animator
     *     The {@link Animator}.
     * @throws IllegalStateException
     *     When no existing entry exists for the provided animator.
     */
    public void addAnimator(long stamp, Animator animator)
    {
        animators.compute(
            animator.getStructureUID(),
            (uid, entry) ->
            {
                if (entry == null)
                    throw new IllegalStateException("Trying to add animator to non-existent entry: " + animator);
                entry.addAnimator(stamp, animator);
                return entry;
            });
    }

    /**
     * Gets all the currently active {@link Animator}s.
     *
     * @return All the currently active {@link Animator}s.
     */
    public Stream<Animator> getBlockMovers()
    {
        return animators.values()
            .stream()
            .map(RegisteredAnimatorEntry::getAnimators)
            .flatMap(Collection::stream);
    }

    /**
     * Rolls back matching animations before an unload event returns. A failure in one animator leaves the remaining
     * animators eligible for cleanup.
     *
     * @param filter
     *     Selects animators affected by the unload.
     */
    public void abortAnimators(Predicate<Animator> filter)
    {
        executor.assertMainThread("Unload aborts must run on the main thread!");
        for (final Animator animator : getBlockMovers().filter(filter).toList())
        {
            try
            {
                animator.blockingAbort();
            }
            catch (RuntimeException e)
            {
                log.atError().withCause(e).log(
                    "Failed to abort animation for structure %d", animator.getStructureUID());
            }
        }
    }

    /**
     * Aborts all block movers that are currently active.
     * <p>
     * See {@link Animator#abort()}.
     *
     * @return A list of all aborted structures that were being animated with read/write access.
     */
    private List<Structure> abortAnimators()
    {
        final List<Structure> ret = new ArrayList<>();
        animators.values().forEach(entry ->
        {
            entry.abort();
            if (entry.requiresWriteAccess())
                ret.add(entry.getTargetStructure());
        });
        return ret;
    }

    @Override
    public void onStructureDeletion(IStructureConst structure)
    {
        final StructureActivityManager.RegisteredAnimatorEntry removed = animators.remove(structure.getUid());
        if (removed == null)
            return;

        log.atInfo().log("Aborted animation: %s\nFor deleted structure: %s", removed, structure);

        removed.abort();
    }

    @Override
    public synchronized void shutDown()
    {
        isActive = false;
        structureAnimationsAbortedOnShutdown.addAll(this.abortAnimators());
    }

    private void delayedRedstoneVerification(List<Structure> lst)
    {
        executor.runAsyncLater(
            () -> lst.forEach(Structure::verifyRedstoneState),
            DELAYED_REDSTONE_VERIFICATION_TIME
        );
    }

    @GuardedBy("this")
    private void handleStructureAnimationsAbortedOnShutdown()
    {
        if (structureAnimationsAbortedOnShutdown.isEmpty())
            return;
        delayedRedstoneVerification(new ArrayList<>(structureAnimationsAbortedOnShutdown));
        structureAnimationsAbortedOnShutdown.clear();
    }

    @Override
    public synchronized void initialize()
    {
        isActive = true;
        handleStructureAnimationsAbortedOnShutdown();
    }

    @Override
    public String getDebugInformation()
    {
        return "Registered animators: " +
            StringUtil.formatCollection(animators.entrySet(), entry -> entry.getValue().toString());
    }

    /**
     * Represents a registered animator.
     * <p>
     * In case of read-only animators, more than one animator may be registered per structure.
     */
    private sealed abstract static class RegisteredAnimatorEntry
    {
        /**
         * The stamp counter used to assign stamp values to new entries.
         */
        private static final AtomicLong STAMP_COUNTER = new AtomicLong(1);

        /**
         * The stamp of this entry.
         * <p>
         * If the entry has write access, the stamp will have a unique, non-zero value.
         * <p>
         * For read-only entries, the stamp will be shared by all animators for a given structure. Between structures,
         * the stamp will still be unique.
         */
        @Getter
        private final long stamp = STAMP_COUNTER.incrementAndGet();

        private final Structure targetStructure;

        private RegisteredAnimatorEntry(Structure targetStructure)
        {
            this.targetStructure = targetStructure;
        }

        /**
         * Creates a new {@link RegisteredAnimatorEntry} instance.
         *
         * @param targetStructure
         *     The structure being animated.
         * @param isReadWrite
         *     True if the entry is for an animator that requires write access.
         *     <p>
         *     See {@link AnimationType#requiresWriteAccess()}.
         * @return The newly created entry.
         */
        static RegisteredAnimatorEntry newAnimatorEntry(Structure targetStructure, boolean isReadWrite)
        {
            return isReadWrite ?
                new ReadWriteAnimatorEntry(targetStructure) :
                new ReadOnlyAnimatorEntry(targetStructure);
        }

        /**
         * Verifies that the provided stamp matches the stamp of this entry and throws an exception if it does not.
         *
         * @param stamp
         *     The stamp to verify against the stamp of this entry.
         * @throws IllegalArgumentException
         *     When the provided stamp does not match the stamp of this entry.
         */
        protected void verifyStamp(long stamp)
        {
            if (stamp != this.stamp)
                throw new IllegalArgumentException("Expected stamp '" + this.stamp + "' but received '" + stamp + "'");
        }

        /**
         * Aborts the registered animator and prevents new animators from being registered in this registry entry. If
         * more than one is registered, all animators are aborted.
         * <p>
         * See {@link Animator#abort()}.
         */
        public abstract void abort();

        /**
         * Gracefully the registered animator and prevents new animators from being registered in this registry entry.
         * If more than one is registered, all animators are stopped.
         * <p>
         * See {@link Animator#stopAnimation()}.
         */
        public abstract void stop();

        /**
         * Adds a new animator to the current entry.
         *
         * @param stamp
         *     The stamp to use to verify correctness of the addition.
         * @param animator
         *     The animator to add.
         * @throws IllegalArgumentException
         *     When the provided stamp does not match the expected one.
         * @throws IllegalStateException
         *     When the current entry has been aborted previously.
         */
        public abstract void addAnimator(long stamp, Animator animator)
            throws IllegalArgumentException, IllegalStateException;

        /**
         * @return All animators in this entry.
         */
        public abstract Collection<Animator> getAnimators();

        /**
         * @return The key of the entry.
         */
        protected long getKey()
        {
            return getTargetStructure().getUid();
        }

        /**
         * @return The structure being animated.
         */
        protected Structure getTargetStructure()
        {
            return targetStructure;
        }

        /**
         * @return True if this entry describes an animation that requires write access.
         * <p>
         * See {@link AnimationType#requiresWriteAccess()}.
         */
        public abstract boolean requiresWriteAccess();

        /**
         * Removes the animator from this entry.
         *
         * @return True if, after removal, the entry does <b>not</b> contain any other animators.
         */
        public abstract boolean remove(Animator animator);

        /**
         * @return The number of animators in this entry.
         */
        public abstract int size();

        static final class ReadOnlyAnimatorEntry extends RegisteredAnimatorEntry
        {
            private final Set<Animator> animators = Collections.newSetFromMap(new IdentityHashMap<>());
            private boolean isAborted = false;

            ReadOnlyAnimatorEntry(Structure targetStructure)
            {
                super(targetStructure);
            }

            @Override
            public void abort()
            {
                final List<Animator> snapshot;
                synchronized (this)
                {
                    isAborted = true;
                    snapshot = List.copyOf(animators);
                }
                snapshot.forEach(Animator::abort);
            }

            @Override
            public void stop()
            {
                getAnimators().forEach(Animator::stopAnimation);
            }

            @Override
            public synchronized int size()
            {
                return animators.size();
            }

            @Override
            public synchronized void addAnimator(long stamp, Animator animator)
            {
                verifyStamp(stamp);
                if (isAborted)
                    throw new IllegalStateException("Trying to register animator in aborted state: " + animator);
                animators.add(animator);
            }

            @Override
            public synchronized boolean remove(Animator animator)
            {
                animators.remove(animator);
                return animators.isEmpty();
            }

            @Override
            public synchronized Collection<Animator> getAnimators()
            {
                return List.copyOf(animators);
            }

            @Override
            public boolean requiresWriteAccess()
            {
                return false;
            }

            @Override
            public synchronized boolean equals(final Object o)
            {
                if (o == this)
                    return true;
                if (!(o instanceof ReadOnlyAnimatorEntry other))
                    return false;
                return this.isAborted != other.isAborted ||
                    this.getKey() != other.getKey() ||
                    !this.animators.equals(other.animators);
            }

            @Override
            public synchronized int hashCode()
            {
                final int prime = 31;
                int hashCode = 1;
                hashCode = hashCode * prime + Boolean.hashCode(this.isAborted);
                hashCode = hashCode * prime + Long.hashCode(this.getKey());
                hashCode = hashCode * prime + this.animators.hashCode();

                return hashCode;
            }

            @Override
            public synchronized String toString()
            {
                return "ReadOnlyAnimatorEntry("
                    + "stamp=" + this.getStamp()
                    + ", Structure=" + this.getKey()
                    + ", isAborted=" + this.isAborted
                    + ", animators=" + this.animators.size()
                    + ")";
            }
        }

        static final class ReadWriteAnimatorEntry extends RegisteredAnimatorEntry
        {
            private boolean isAborted = false;
            private @Nullable Animator animator;

            ReadWriteAnimatorEntry(Structure targetStructure)
            {
                super(targetStructure);
            }

            @Override
            public void abort()
            {
                final Animator current = markStopping();
                if (current != null)
                    current.abort();
            }

            @Override
            public void stop()
            {
                final Animator current = markStopping();
                if (current != null)
                    current.stopAnimation();
            }

            private synchronized @Nullable Animator markStopping()
            {
                isAborted = true;
                return animator;
            }

            @Override
            public synchronized int size()
            {
                return animator == null ? 0 : 1;
            }

            @Override
            public synchronized void addAnimator(long stamp, Animator animator)
            {
                verifyStamp(stamp);
                if (this.animator != null)
                    throw new IllegalStateException(
                        "Trying to override existing ReadWrite animator " + this.animator + " with animator: " +
                            animator);
                if (isAborted)
                    throw new IllegalStateException("Trying to register animator in aborted state: " + animator);
                this.animator = animator;
            }

            @Override
            public synchronized boolean remove(Animator animator)
            {
                if (animator != this.animator) //NOPMD - Intentional reference comparison
                {
                    final String logStr = "Trying to remove animator %s while the entry actually contains animator %s";
                    if (animator.getAnimationType().requiresWriteAccess())
                        throw new IllegalStateException(String.format(logStr, animator, this.animator));
                    log.atTrace().log(logStr, animator, this.animator);
                    return false;
                }
                isAborted = true;
                this.animator = null;
                return true;
            }

            @Override
            public synchronized Collection<Animator> getAnimators()
            {
                return animator == null ? Collections.emptyList() : List.of(animator);
            }

            @Override
            public boolean requiresWriteAccess()
            {
                return true;
            }

            @Override
            public synchronized boolean equals(final Object o)
            {
                if (o == this)
                    return true;
                if (!(o instanceof ReadWriteAnimatorEntry other))
                    return false;
                return this.isAborted != other.isAborted ||
                    this.getKey() != other.getKey() ||
                    this.getStamp() != other.getStamp() ||
                    !Objects.equals(this.animator, other.animator);
            }

            @Override
            public synchronized int hashCode()
            {
                final int prime = 31;
                int hashCode = 1;
                hashCode = hashCode * prime + Boolean.hashCode(this.isAborted);
                hashCode = hashCode * prime + Long.hashCode(this.getKey());
                hashCode = hashCode * prime + Long.hashCode(this.getStamp());
                hashCode = hashCode * prime + Objects.hashCode(this.animator);

                return hashCode;
            }

            @Override
            public synchronized String toString()
            {
                return "ReadWriteAnimatorEntry("
                    + "stamp=" + this.getStamp()
                    + ", Structure=" + this.getKey()
                    + ", isAborted=" + this.isAborted
                    + ")";
            }
        }
    }
}
