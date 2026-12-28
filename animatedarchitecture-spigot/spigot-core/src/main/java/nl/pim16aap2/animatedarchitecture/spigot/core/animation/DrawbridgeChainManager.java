package nl.pim16aap2.animatedarchitecture.spigot.core.animation;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import lombok.CustomLog;
import lombok.experimental.ExtensionMethod;
import nl.pim16aap2.animatedarchitecture.core.api.IDrawbridgeChainRenderer;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.debugging.DebuggableRegistry;
import nl.pim16aap2.animatedarchitecture.core.api.debugging.IDebuggable;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.Restartable;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.managers.DatabaseManager;
import nl.pim16aap2.animatedarchitecture.core.managers.StructureDeletionManager;
import nl.pim16aap2.animatedarchitecture.core.structures.IStructureConst;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureRegistry;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChain;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.StructureTypeDrawbridge;
import nl.pim16aap2.animatedarchitecture.core.util.CompletableFutureExtensions;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Dd;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.bukkit.World;
import org.jetbrains.annotations.VisibleForTesting;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Coordinates the lifecycle of non-persistent drawbridge chain displays across startup, chunk load/unload, toggle
 * animations, edits, deletion, and shutdown.
 * <p>
 * Entities are spawned with {@code persistent = false} via {@link DrawbridgeChainDisplayPool} so Minecraft never
 * persists orphaned displays into chunk NBT if a server crashes, the plugin is removed, or a drawbridge is deleted
 * while its chunks are unloaded.
 */
@Singleton
@CustomLog
@ExtensionMethod(CompletableFutureExtensions.class)
public final class DrawbridgeChainManager
    extends Restartable
    implements IDrawbridgeChainRenderer, StructureDeletionManager.IDeletionListener, IDebuggable
{
    /**
     * Interpolation duration in ticks applied while a drawbridge is actively animating, matching
     * {@link BlockDisplayHelper}.
     */
    static final int ANIMATION_INTERPOLATION_TICKS = 3;

    private final Object lock = new Object();

    @GuardedBy("lock")
    private final Map<Long, List<DrawbridgeChainDisplayPool.SpawnedChain>> activeChainsByUid = new HashMap<>();

    @GuardedBy("lock")
    private final Set<Long> animatingStructureUids = new HashSet<>();

    @GuardedBy("lock")
    private final ChunkIndex activeChunkIndex = new ChunkIndex();

    @GuardedBy("lock")
    private final ChunkIndex knownChunkIndex = new ChunkIndex();

    private final IExecutor executor;
    private final DatabaseManager databaseManager;
    private final StructureRegistry structureRegistry;
    private final DrawbridgeChainDisplayPool displayPool;

    @Inject
    DrawbridgeChainManager(
        RestartableHolder restartableHolder,
        DebuggableRegistry debuggableRegistry,
        StructureDeletionManager structureDeletionManager,
        IExecutor executor,
        DatabaseManager databaseManager,
        StructureRegistry structureRegistry,
        DrawbridgeChainDisplayPool displayPool)
    {
        super(restartableHolder);
        this.executor = executor;
        this.databaseManager = databaseManager;
        this.structureRegistry = structureRegistry;
        this.displayPool = displayPool;

        structureDeletionManager.registerDeletionListener(this);
        debuggableRegistry.registerDebuggable(this);
    }

    @Override
    public void initialize()
    {
        databaseManager
            .getStructuresOfType(StructureTypeDrawbridge.get().getKey())
            .thenAccept(this::syncDrawbridgesWithChains)
            .handleExceptional(ex ->
                log.atError().withCause(ex).log("Failed to initialize drawbridge chains on startup!"));
    }

    @Override
    public void shutDown()
    {
        executor.runOnMainThread(this::clearAllOnMainThread);
    }

    @Override
    public void syncChains(StructureSnapshot snapshot)
    {
        if (!isDrawbridge(snapshot))
            return;

        updateKnownChunks(snapshot);
        executor.runOnMainThread(() -> syncChainsOnMainThread(snapshot));
    }

    @Override
    public void onStructureDeletion(IStructureConst structure)
    {
        final long uid = structure.getUid();
        synchronized (lock)
        {
            knownChunkIndex.remove(uid);
        }
        executor.runOnMainThread(() -> removeActiveChainsOnMainThread(uid));
    }

    /**
     * Synchronizes chains for drawbridges returned when a chunk finishes loading.
     *
     * @param structures
     *     The structures discovered in the loaded chunk.
     */
    public void onStructuresChunkLoaded(List<Structure> structures)
    {
        syncDrawbridgesWithChains(structures);
    }

    /**
     * Synchronizes any known drawbridges that have a chain anchor in the newly loaded chunk.
     * <p>
     * This covers the case where a fixed wall anchor lies in a neighboring chunk that loads after the drawbridge's own
     * chunk.
     *
     * @param worldName
     *     The name of the world containing the chunk.
     * @param chunkX
     *     The chunk X coordinate.
     * @param chunkZ
     *     The chunk Z coordinate.
     */
    public void onChunkLoaded(String worldName, int chunkX, int chunkZ)
    {
        final Set<Long> uids;
        synchronized (lock)
        {
            uids = knownChunkIndex.getUidsInChunk(new ChunkKey(worldName, chunkX, chunkZ));
        }

        for (final long uid : uids)
            syncByUid(uid);
    }

    /**
     * Removes any active non-animating chain entities associated with the unloading chunk so no detached displays
     * remain tracked after unload.
     *
     * @param worldName
     *     The name of the world containing the unloading chunk.
     * @param chunkX
     *     The chunk X coordinate.
     * @param chunkZ
     *     The chunk Z coordinate.
     */
    public void onChunkUnloaded(String worldName, int chunkX, int chunkZ)
    {
        final List<List<DrawbridgeChainDisplayPool.SpawnedChain>> toRemove = new ArrayList<>();
        synchronized (lock)
        {
            for (final long uid : activeChunkIndex.getUidsInChunk(new ChunkKey(worldName, chunkX, chunkZ)))
            {
                if (animatingStructureUids.contains(uid))
                    continue;

                final List<DrawbridgeChainDisplayPool.SpawnedChain> removed = detachActiveLocked(uid);
                if (removed != null)
                    toRemove.add(removed);
            }
        }

        if (!toRemove.isEmpty())
            executor.runOnMainThread(() -> toRemove.forEach(DrawbridgeChainDisplayPool::removeAll));
    }

    /**
     * Prepares chain entities for a drawbridge toggle animation on the main thread.
     * <p>
     * Reuses already-spawned entities when closing an open drawbridge (avoiding flicker) and preallocates enough
     * segments to span the maximum chord length across the full swing arc.
     *
     * @param snapshot
     *     The pre-toggle snapshot of the drawbridge.
     * @param movementDirection
     *     The rotation direction of this animation.
     * @return An animation session handle if chains are active for this drawbridge, or empty if no chains could be
     * prepared.
     */
    Optional<AnimationSession> prepareAnimation(StructureSnapshot snapshot, MovementDirection movementDirection)
    {
        executor.assertMainThread("Drawbridge chains must be prepared on the main thread!");

        if (!isDrawbridge(snapshot))
            return Optional.empty();

        final DrawbridgeChains chains = getChains(snapshot);
        if (chains.isEmpty())
            return Optional.empty();

        updateKnownChunks(snapshot);

        final World bukkitWorld = displayPool.resolveLoadedWorld(snapshot.getWorld(), chains);
        if (bukkitWorld == null)
            return Optional.empty();

        final long uid = snapshot.getUid();
        final @Nullable List<DrawbridgeChainDisplayPool.SpawnedChain> existing;
        synchronized (lock)
        {
            animatingStructureUids.add(uid);
            existing = detachActiveLocked(uid);
        }

        final List<DrawbridgeChainDisplayPool.SpawnedChain> preparedChains;
        try
        {
            preparedChains = displayPool.reconcileChains(
                bukkitWorld,
                chains,
                existing,
                chain -> Math.max(1, DrawbridgeChainGeometry.computeSegmentCount(
                    DrawbridgeChainGeometry.computeMaxDistanceOverSwing(chain, snapshot, movementDirection))),
                ANIMATION_INTERPOLATION_TICKS
            );
        }
        catch (RuntimeException e)
        {
            synchronized (lock)
            {
                animatingStructureUids.remove(uid);
            }
            throw e;
        }

        final Set<ChunkKey> chunks = collectAnchorChunks(snapshot.getWorld().worldName(), chains);
        synchronized (lock)
        {
            attachActiveLocked(uid, preparedChains, chunks);
        }

        return Optional.of(new AnimationSession(uid, preparedChains));
    }

    /**
     * Updates the transformations of all chain segments in an active animation session for the current animation tick.
     *
     * @param session
     *     The active animation session returned by {@link #prepareAnimation(StructureSnapshot, MovementDirection)}.
     * @param rotatedBridgeCenters
     *     The world-space center of each chain's moving bridge anchor for the current tick, in the same order as
     *     {@link AnimationSession#chains()}.
     */
    void updateAnimationStep(AnimationSession session, List<Vector3Dd> rotatedBridgeCenters)
    {
        synchronized (lock)
        {
            if (!animatingStructureUids.contains(session.structureUid()))
                return;
        }

        displayPool.updateSegments(session.chains(), rotatedBridgeCenters);
    }

    /**
     * Completes or rolls back an animation for the given structure by reconciling rendered chains with the structure's
     * authoritative current state.
     * <p>
     * Idempotent: safe to invoke on both {@code onAnimationCompleted} and {@code onAnimationAborted}.
     *
     * @param structureUid
     *     The UID of the drawbridge whose animation finished or aborted.
     * @param fallbackSnapshot
     *     The snapshot captured before the animation, used only if the structure is no longer cached in
     *     {@link StructureRegistry}.
     */
    void finishAnimation(long structureUid, StructureSnapshot fallbackSnapshot)
    {
        synchronized (lock)
        {
            animatingStructureUids.remove(structureUid);
        }

        final StructureSnapshot liveSnapshot = structureRegistry
            .getRegisteredStructure(structureUid)
            .map(Structure::getSnapshot)
            .orElse(fallbackSnapshot);

        updateKnownChunks(liveSnapshot);
        executor.runOnMainThread(() -> syncChainsOnMainThread(liveSnapshot));
    }

    @VisibleForTesting
    void syncChainsOnMainThread(StructureSnapshot snapshot)
    {
        executor.assertMainThread("Drawbridge chains must be synchronized on the main thread!");

        if (!isDrawbridge(snapshot))
            return;

        final long uid = snapshot.getUid();
        synchronized (lock)
        {
            if (animatingStructureUids.contains(uid))
                return;
        }

        final DrawbridgeChains chains = getChains(snapshot);
        final boolean isOpen = Boolean.TRUE.equals(snapshot.getPropertyValue(Property.OPEN_STATUS).value());
        final World bukkitWorld = isOpen && !chains.isEmpty() ?
            displayPool.resolveLoadedWorld(snapshot.getWorld(), chains) :
            null;
        if (bukkitWorld == null)
        {
            removeActiveChainsOnMainThread(uid);
            return;
        }

        final @Nullable List<DrawbridgeChainDisplayPool.SpawnedChain> existing;
        synchronized (lock)
        {
            if (animatingStructureUids.contains(uid))
                return;
            existing = detachActiveLocked(uid);
        }

        final List<DrawbridgeChainDisplayPool.SpawnedChain> syncedChains = displayPool.reconcileChains(
            bukkitWorld,
            chains,
            existing,
            chain -> DrawbridgeChainGeometry.computeSegmentCount(chain.distance()),
            0
        );

        final Set<ChunkKey> chunks = collectAnchorChunks(snapshot.getWorld().worldName(), chains);
        synchronized (lock)
        {
            if (animatingStructureUids.contains(uid))
            {
                DrawbridgeChainDisplayPool.removeAll(syncedChains);
                return;
            }
            attachActiveLocked(uid, syncedChains, chunks);
        }
    }

    private void syncDrawbridgesWithChains(List<Structure> structures)
    {
        for (final Structure structure : structures)
        {
            final StructureSnapshot snapshot = structure.getSnapshot();
            if (isDrawbridge(snapshot) && !getChains(snapshot).isEmpty())
                syncChains(snapshot);
        }
    }

    private void syncByUid(long uid)
    {
        final Optional<Structure> cached = structureRegistry.getRegisteredStructure(uid);
        if (cached.isPresent())
        {
            syncChains(cached.get().getSnapshot());
            return;
        }

        databaseManager
            .getStructure(uid)
            .thenAccept(opt -> opt.ifPresent(structure -> syncChains(structure.getSnapshot())))
            .handleExceptional(ex ->
                log.atError().withCause(ex).log("Failed to load drawbridge %d for chain chunk sync!", uid));
    }

    private void removeActiveChainsOnMainThread(long uid)
    {
        executor.assertMainThread("Drawbridge chains must be removed on the main thread!");

        final @Nullable List<DrawbridgeChainDisplayPool.SpawnedChain> removed;
        synchronized (lock)
        {
            removed = detachActiveLocked(uid);
        }
        if (removed != null)
            DrawbridgeChainDisplayPool.removeAll(removed);
    }

    private void clearAllOnMainThread()
    {
        executor.assertMainThread("Drawbridge chains must be cleared on the main thread!");

        final List<List<DrawbridgeChainDisplayPool.SpawnedChain>> allActive;
        synchronized (lock)
        {
            allActive = new ArrayList<>(activeChainsByUid.values());
            activeChainsByUid.clear();
            activeChunkIndex.clear();
            animatingStructureUids.clear();
            knownChunkIndex.clear();
        }
        allActive.forEach(DrawbridgeChainDisplayPool::removeAll);
    }

    private void updateKnownChunks(StructureSnapshot snapshot)
    {
        final long uid = snapshot.getUid();
        final DrawbridgeChains chains = getChains(snapshot);
        final Set<ChunkKey> newChunks = chains.isEmpty() ?
            Set.of() :
            collectAnchorChunks(snapshot.getWorld().worldName(), chains);

        synchronized (lock)
        {
            if (newChunks.isEmpty())
                knownChunkIndex.remove(uid);
            else
                knownChunkIndex.put(uid, newChunks);
        }
    }

    @GuardedBy("lock")
    private void attachActiveLocked(
        long uid,
        List<DrawbridgeChainDisplayPool.SpawnedChain> chains,
        Set<ChunkKey> chunks)
    {
        activeChainsByUid.put(uid, chains);
        activeChunkIndex.put(uid, chunks);
    }

    @GuardedBy("lock")
    private @Nullable List<DrawbridgeChainDisplayPool.SpawnedChain> detachActiveLocked(long uid)
    {
        activeChunkIndex.remove(uid);
        return activeChainsByUid.remove(uid);
    }

    private static boolean isDrawbridge(StructureSnapshot snapshot)
    {
        return StructureTypeDrawbridge.get().equals(snapshot.getType());
    }

    private static DrawbridgeChains getChains(StructureSnapshot snapshot)
    {
        final DrawbridgeChains chains = snapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
        return chains == null ? DrawbridgeChains.EMPTY : chains;
    }

    private static Set<ChunkKey> collectAnchorChunks(String worldName, DrawbridgeChains chains)
    {
        final Set<ChunkKey> chunks = new HashSet<>();
        for (final DrawbridgeChain chain : chains.chains())
        {
            chunks.add(ChunkKey.ofBlock(worldName, chain.fixedAnchor()));
            chunks.add(ChunkKey.ofBlock(worldName, chain.bridgeAnchor()));
        }
        return Set.copyOf(chunks);
    }

    @VisibleForTesting
    int getActiveStructureCount()
    {
        synchronized (lock)
        {
            return activeChainsByUid.size();
        }
    }

    @Override
    public String getDebugInformation()
    {
        synchronized (lock)
        {
            return String.format(
                "DrawbridgeChainManager: activeStructures=%d, animatingStructures=%d, trackedKnownStructures=%d",
                activeChainsByUid.size(),
                animatingStructureUids.size(),
                knownChunkIndex.size()
            );
        }
    }

    /**
     * Handle passed to the animation hook for updating active chain segments each animation tick.
     */
    record AnimationSession(long structureUid, List<DrawbridgeChainDisplayPool.SpawnedChain> chains)
    {
        AnimationSession
        {
            chains = List.copyOf(chains);
        }
    }

    private record ChunkKey(String worldName, int chunkX, int chunkZ)
    {
        static ChunkKey ofBlock(String worldName, Vector3Di blockPos)
        {
            return new ChunkKey(worldName, blockPos.x() >> 4, blockPos.z() >> 4);
        }
    }

    /**
     * Bidirectional index between structure UIDs and the chunks containing their chain anchors.
     * <p>
     * Callers must synchronize externally.
     */
    private static final class ChunkIndex
    {
        private final Map<Long, Set<ChunkKey>> chunksByUid = new HashMap<>();
        private final Map<ChunkKey, Set<Long>> uidsByChunk = new HashMap<>();

        void put(long uid, Set<ChunkKey> chunks)
        {
            remove(uid);
            chunksByUid.put(uid, chunks);
            for (final ChunkKey key : chunks)
                uidsByChunk.computeIfAbsent(key, __ -> new HashSet<>()).add(uid);
        }

        void remove(long uid)
        {
            final Set<ChunkKey> previous = chunksByUid.remove(uid);
            if (previous == null)
                return;

            for (final ChunkKey key : previous)
            {
                final Set<Long> indexed = uidsByChunk.get(key);
                if (indexed != null)
                {
                    indexed.remove(uid);
                    if (indexed.isEmpty())
                        uidsByChunk.remove(key);
                }
            }
        }

        Set<Long> getUidsInChunk(ChunkKey key)
        {
            final Set<Long> indexed = uidsByChunk.get(key);
            return indexed == null || indexed.isEmpty() ? Set.of() : Set.copyOf(indexed);
        }

        int size()
        {
            return chunksByUid.size();
        }

        void clear()
        {
            chunksByUid.clear();
            uidsByChunk.clear();
        }
    }
}
