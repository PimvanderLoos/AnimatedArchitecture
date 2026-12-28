package nl.pim16aap2.animatedarchitecture.spigot.core.animation;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChain;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Dd;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import nl.pim16aap2.animatedarchitecture.spigot.util.SpigotAdapter;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.VisibleForTesting;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * Handles spawning, reusing, updating, and removing non-persistent {@link BlockDisplay} chain segments on Spigot.
 */
@Singleton
final class DrawbridgeChainDisplayPool
{
    private static final float VIEW_RANGE = 2.5F;

    private final Function<IWorld, @Nullable World> worldResolver;
    private final Supplier<BlockData> chainBlockDataSupplier;
    private final IBlockDisplaySpawner blockDisplaySpawner;

    private volatile @Nullable BlockData cachedChainBlockData;

    @Inject
    DrawbridgeChainDisplayPool()
    {
        this(
            SpigotAdapter::getBukkitWorld,
            DrawbridgeChainDisplayPool::resolveChainBlockData,
            (world, location) -> world.spawn(location, BlockDisplay.class)
        );
    }

    @VisibleForTesting
    DrawbridgeChainDisplayPool(
        Function<IWorld, @Nullable World> worldResolver,
        Supplier<BlockData> chainBlockDataSupplier,
        IBlockDisplaySpawner blockDisplaySpawner)
    {
        this.worldResolver = worldResolver;
        this.chainBlockDataSupplier = chainBlockDataSupplier;
        this.blockDisplaySpawner = blockDisplaySpawner;
    }

    /**
     * Resolves the Bukkit world for {@code coreWorld} if it exists and all anchor chunks of {@code chains} are loaded.
     *
     * @param coreWorld
     *     The core world wrapper.
     * @param chains
     *     The drawbridge chains whose anchor chunks must be loaded.
     * @return The loaded Bukkit {@link World}, or {@code null} if the world or any anchor chunk is unloaded.
     */
    @Nullable World resolveLoadedWorld(IWorld coreWorld, DrawbridgeChains chains)
    {
        final World bukkitWorld = worldResolver.apply(coreWorld);
        if (bukkitWorld == null || !areAllAnchorChunksLoaded(bukkitWorld, chains))
            return null;
        return bukkitWorld;
    }

    /**
     * Reconciles displayed chain segments for {@code chains}, reusing valid existing displays when possible and
     * removing any unneeded or stale entities.
     *
     * @param bukkitWorld
     *     The loaded Bukkit world to spawn new segments in.
     * @param chains
     *     The drawbridge chains to render.
     * @param previousChains
     *     Previously spawned chains for the same drawbridge, if any.
     * @param segmentCounter
     *     Determines the required number of 1-block segments for each chain.
     * @param interpolationDuration
     *     The interpolation duration (in ticks) applied to reused segments and configured on newly spawned segments
     *     after their initial snap transformation.
     * @return The reconciled list of {@link SpawnedChain} instances matching {@code chains}.
     */
    List<SpawnedChain> reconcileChains(
        World bukkitWorld,
        DrawbridgeChains chains,
        @Nullable List<SpawnedChain> previousChains,
        ToIntFunction<DrawbridgeChain> segmentCounter,
        int interpolationDuration)
    {
        final BlockData chainData = getChainBlockData();
        final @Nullable List<SpawnedChain> reusableChains =
            previousChains != null && previousChains.size() == chains.size() ? previousChains : null;
        if (previousChains != null && reusableChains == null)
            removeAll(previousChains);

        final List<SpawnedChain> result = new ArrayList<>(chains.size());
        for (int idx = 0; idx < chains.size(); ++idx)
        {
            final DrawbridgeChain chain = chains.chains().get(idx);
            final Vector3Dd entityOrigin = chain.fixedAnchor().toDouble();
            final Vector3Dd bridgeCenter = DrawbridgeChainGeometry.blockCenter(chain.bridgeAnchor());
            final Vector3Dd fixedCenter = DrawbridgeChainGeometry.blockCenter(chain.fixedAnchor());
            final int requiredSegments = segmentCounter.applyAsInt(chain);
            final @Nullable SpawnedChain existingChain = reusableChains == null ? null : reusableChains.get(idx);

            if (requiredSegments <= 0)
            {
                if (existingChain != null)
                    existingChain.removeAllEntities();
                result.add(new SpawnedChain(chain, entityOrigin, List.of()));
                continue;
            }

            final List<Transformation> transforms = DrawbridgeChainGeometry.computeSegmentTransformations(
                entityOrigin, bridgeCenter, fixedCenter, requiredSegments);

            final List<BlockDisplay> segments;
            if (existingChain != null && isReusable(existingChain, chain.fixedAnchor(), requiredSegments))
            {
                segments = trimAndReuseSegments(existingChain.segments(), requiredSegments);
                applyTransformations(segments, transforms, interpolationDuration);
            }
            else
            {
                if (existingChain != null)
                    existingChain.removeAllEntities();
                segments = spawnSegments(
                    bukkitWorld, chain.fixedAnchor(), chainData, transforms, interpolationDuration);
            }

            result.add(new SpawnedChain(chain, entityOrigin, segments));
        }
        return result;
    }

    /**
     * Updates segment transformations for an animating drawbridge without modifying interpolation duration.
     *
     * @param spawnedChains
     *     The spawned chains belonging to the active animation session.
     * @param rotatedBridgeCenters
     *     The world-space center of each chain's moving bridge anchor for the current tick.
     */
    void updateSegments(List<SpawnedChain> spawnedChains, List<Vector3Dd> rotatedBridgeCenters)
    {
        final int count = Math.min(spawnedChains.size(), rotatedBridgeCenters.size());
        for (int idx = 0; idx < count; ++idx)
        {
            final SpawnedChain spawnedChain = spawnedChains.get(idx);
            final Vector3Dd fixedCenter = DrawbridgeChainGeometry.blockCenter(spawnedChain.chain().fixedAnchor());
            final List<Transformation> transforms = DrawbridgeChainGeometry.computeSegmentTransformations(
                spawnedChain.entityOrigin(),
                rotatedBridgeCenters.get(idx),
                fixedCenter,
                spawnedChain.segments().size()
            );
            applyTransformations(spawnedChain.segments(), transforms, null);
        }
    }

    /**
     * Removes every {@link BlockDisplay} entity across all provided {@link SpawnedChain} instances.
     *
     * @param chains
     *     The spawned chains whose entities should be removed.
     */
    static void removeAll(List<SpawnedChain> chains)
    {
        for (final SpawnedChain chain : chains)
            chain.removeAllEntities();
    }

    /**
     * Resolves the chain block data across Minecraft versions ({@code IRON_CHAIN} on 1.21.9+ / 26.x, falling back to
     * {@code CHAIN} on 1.20–1.21.8).
     *
     * @return The resolved chain {@link BlockData}.
     */
    static BlockData resolveChainBlockData()
    {
        Material material = Material.matchMaterial("IRON_CHAIN");
        if (material == null)
            material = Material.matchMaterial("CHAIN");
        if (material == null)
            throw new IllegalStateException("Neither IRON_CHAIN nor CHAIN material is available on this server!");
        return material.createBlockData();
    }

    private List<BlockDisplay> spawnSegments(
        World bukkitWorld,
        Vector3Di fixedAnchor,
        BlockData chainData,
        List<Transformation> initialTransforms,
        int postSpawnInterpolationDuration)
    {
        final Location spawnLoc = new Location(bukkitWorld, fixedAnchor.x(), fixedAnchor.y(), fixedAnchor.z());
        final List<BlockDisplay> segments = new ArrayList<>(initialTransforms.size());
        for (final Transformation transform : initialTransforms)
        {
            final BlockDisplay display = blockDisplaySpawner.spawn(bukkitWorld, spawnLoc);
            display.setBlock(chainData);
            display.setPersistent(false);
            display.setViewRange(VIEW_RANGE);
            display.setInterpolationDuration(0);
            display.setInterpolationDelay(0);
            display.setTransformation(transform);
            if (postSpawnInterpolationDuration != 0)
                display.setInterpolationDuration(postSpawnInterpolationDuration);
            segments.add(display);
        }
        return segments;
    }

    private BlockData getChainBlockData()
    {
        BlockData data = cachedChainBlockData;
        if (data == null)
        {
            data = chainBlockDataSupplier.get();
            cachedChainBlockData = data;
        }
        return data;
    }

    private static boolean areAllAnchorChunksLoaded(World world, DrawbridgeChains chains)
    {
        for (final DrawbridgeChain chain : chains.chains())
        {
            if (!world.isChunkLoaded(chain.fixedAnchor().x() >> 4, chain.fixedAnchor().z() >> 4))
                return false;
            if (!world.isChunkLoaded(chain.bridgeAnchor().x() >> 4, chain.bridgeAnchor().z() >> 4))
                return false;
        }
        return true;
    }

    private static boolean isReusable(SpawnedChain existing, Vector3Di expectedFixedAnchor, int requiredSegments)
    {
        if (!existing.chain().fixedAnchor().equals(expectedFixedAnchor))
            return false;

        final List<BlockDisplay> segments = existing.segments();
        if (segments.size() < requiredSegments)
            return false;

        for (int idx = 0; idx < requiredSegments; ++idx)
        {
            if (!segments.get(idx).isValid())
                return false;
        }
        return true;
    }

    private static List<BlockDisplay> trimAndReuseSegments(List<BlockDisplay> existing, int requiredSegments)
    {
        for (int idx = requiredSegments; idx < existing.size(); ++idx)
            existing.get(idx).remove();

        return new ArrayList<>(existing.subList(0, requiredSegments));
    }

    private static void applyTransformations(
        List<BlockDisplay> segments,
        List<Transformation> transforms,
        @Nullable Integer interpolationDuration)
    {
        final int count = Math.min(segments.size(), transforms.size());
        for (int idx = 0; idx < count; ++idx)
        {
            final BlockDisplay segment = segments.get(idx);
            if (!segment.isValid())
                continue;

            if (interpolationDuration != null)
                segment.setInterpolationDuration(interpolationDuration);
            segment.setInterpolationDelay(0);
            segment.setTransformation(transforms.get(idx));
        }
    }

    /**
     * Functional interface for spawning {@link BlockDisplay} entities in a Bukkit world.
     */
    @FunctionalInterface
    interface IBlockDisplaySpawner
    {
        BlockDisplay spawn(World world, Location location);
    }

    /**
     * Represents a single spawned drawbridge chain and its segment displays.
     */
    record SpawnedChain(DrawbridgeChain chain, Vector3Dd entityOrigin, List<BlockDisplay> segments)
    {
        SpawnedChain
        {
            segments = List.copyOf(segments);
        }

        void removeAllEntities()
        {
            for (final BlockDisplay segment : segments)
                segment.remove();
        }
    }
}
