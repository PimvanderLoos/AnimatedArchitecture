package nl.pim16aap2.animatedarchitecture.spigot.core.animation;

import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.api.debugging.DebuggableRegistry;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.managers.DatabaseManager;
import nl.pim16aap2.animatedarchitecture.core.managers.StructureDeletionManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureRegistry;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.PropertyContainer;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChain;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.StructureTypeDrawbridge;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(1)
@ExtendWith(MockitoExtension.class)
class DrawbridgeChainManagerTest
{
    private static final String WORLD_NAME = "world";

    @Mock
    private RestartableHolder restartableHolder;

    @Mock
    private DebuggableRegistry debuggableRegistry;

    @Mock
    private StructureDeletionManager structureDeletionManager;

    @Mock
    private IExecutor executor;

    @Mock
    private DatabaseManager databaseManager;

    @Mock
    private StructureRegistry structureRegistry;

    @Mock
    private World bukkitWorld;

    @Mock
    private IWorld coreWorld;

    @Mock
    private BlockData chainBlockData;

    private List<BlockDisplay> spawnedDisplays;
    private DrawbridgeChainManager manager;

    @BeforeEach
    void setUp()
    {
        spawnedDisplays = new ArrayList<>();
        lenient().when(coreWorld.worldName()).thenReturn(WORLD_NAME);
        lenient().doAnswer(inv ->
        {
            inv.getArgument(0, Runnable.class).run();
            return null;
        }).when(executor).runOnMainThread(any(Runnable.class));

        final DrawbridgeChainDisplayPool displayPool = new DrawbridgeChainDisplayPool(
            ignored -> bukkitWorld,
            () -> chainBlockData,
            (world, loc) ->
            {
                final BlockDisplay display = mock(BlockDisplay.class);
                lenient().when(display.isValid()).thenReturn(true);
                spawnedDisplays.add(display);
                return display;
            }
        );

        manager = new DrawbridgeChainManager(
            restartableHolder,
            debuggableRegistry,
            structureDeletionManager,
            executor,
            databaseManager,
            structureRegistry,
            displayPool
        );
    }

    @Test
    void syncChains_shouldSpawnNonPersistentDisplaysWhenOpenAndRemoveWhenClosed()
    {
        // setup
        final DrawbridgeChain chain = new DrawbridgeChain(new Vector3Di(0, 64, 3), new Vector3Di(0, 68, 0));
        final StructureSnapshot openSnapshot = mockDrawbridgeSnapshot(1L, true, List.of(chain));
        final StructureSnapshot closedSnapshot = mockDrawbridgeSnapshot(1L, false, List.of(chain));
        when(bukkitWorld.isChunkLoaded(0, 0)).thenReturn(true);

        // execute - open
        manager.syncChains(openSnapshot);

        // verify - open (distance 5 -> 5 non-persistent segments)
        assertThat(manager.getActiveStructureCount()).isEqualTo(1);
        assertThat(spawnedDisplays).hasSize(5);
        for (final BlockDisplay display : spawnedDisplays)
        {
            verify(display).setPersistent(false);
            verify(display).setBlock(chainBlockData);
            verify(display).setInterpolationDuration(0);
        }

        // execute - close
        manager.syncChains(closedSnapshot);

        // verify - closed
        assertThat(manager.getActiveStructureCount()).isZero();
        for (final BlockDisplay display : spawnedDisplays)
            verify(display).remove();
    }

    @Test
    void onChunkLoaded_shouldSpawnOnceNeighboringFixedAnchorChunkLoads()
    {
        // setup: bridge anchor in chunk (0, 0), fixed anchor in chunk (1, 0)
        final DrawbridgeChain chain = new DrawbridgeChain(new Vector3Di(15, 64, 0), new Vector3Di(18, 68, 0));
        final StructureSnapshot openSnapshot = mockDrawbridgeSnapshot(2L, true, List.of(chain));
        final Structure structure = mock();
        when(structure.getSnapshot()).thenReturn(openSnapshot);
        when(structureRegistry.getRegisteredStructure(2L)).thenReturn(Optional.of(structure));

        // Chunk (0, 0) loaded, chunk (1, 0) not yet loaded
        when(bukkitWorld.isChunkLoaded(0, 0)).thenReturn(true);
        when(bukkitWorld.isChunkLoaded(1, 0)).thenReturn(false);

        // execute 1: bridge chunk loads first -> nothing spawned yet
        manager.syncChains(openSnapshot);
        assertThat(manager.getActiveStructureCount()).isZero();
        assertThat(spawnedDisplays).isEmpty();

        // execute 2: neighboring fixed anchor chunk loads -> spawns chains
        when(bukkitWorld.isChunkLoaded(1, 0)).thenReturn(true);
        manager.onChunkLoaded(WORLD_NAME, 1, 0);

        // verify
        assertThat(manager.getActiveStructureCount()).isEqualTo(1);
        assertThat(spawnedDisplays).hasSize(5);
    }

    @Test
    void onChunkUnloaded_shouldRemoveActiveEntitiesAndIgnoreAnimatingStructures()
    {
        // setup
        final DrawbridgeChain chain = new DrawbridgeChain(new Vector3Di(0, 64, 3), new Vector3Di(0, 68, 0));
        final StructureSnapshot openSnapshot = mockDrawbridgeSnapshot(3L, true, List.of(chain));
        when(bukkitWorld.isChunkLoaded(0, 0)).thenReturn(true);

        manager.syncChains(openSnapshot);
        assertThat(manager.getActiveStructureCount()).isEqualTo(1);

        // execute
        manager.onChunkUnloaded(WORLD_NAME, 0, 0);

        // verify
        assertThat(manager.getActiveStructureCount()).isZero();
        for (final BlockDisplay display : spawnedDisplays)
            verify(display).remove();
    }

    @Test
    void onStructureDeletion_shouldRemoveActiveEntities()
    {
        // setup
        final DrawbridgeChain chain = new DrawbridgeChain(new Vector3Di(0, 64, 3), new Vector3Di(0, 68, 0));
        final StructureSnapshot openSnapshot = mockDrawbridgeSnapshot(4L, true, List.of(chain));
        when(bukkitWorld.isChunkLoaded(0, 0)).thenReturn(true);

        manager.syncChains(openSnapshot);
        assertThat(manager.getActiveStructureCount()).isEqualTo(1);

        // execute
        manager.onStructureDeletion(openSnapshot);

        // verify
        assertThat(manager.getActiveStructureCount()).isZero();
        for (final BlockDisplay display : spawnedDisplays)
            verify(display).remove();
    }

    @Test
    void prepareAndFinishAnimation_shouldReuseExistingEntitiesAndTrimOrDespawnAtEnd()
    {
        // setup: open drawbridge; closing toward SOUTH swings bridge anchor (0,64,-4) -> (0,68,0)
        final DrawbridgeChain openChain = new DrawbridgeChain(new Vector3Di(0, 64, -4), new Vector3Di(0, 68, 0));
        final StructureSnapshot openSnapshot = mockDrawbridgeSnapshot(5L, true, List.of(openChain));
        final StructureSnapshot closedSnapshot = mockDrawbridgeSnapshot(
            5L, false, List.of(new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(0, 68, 0))));
        when(bukkitWorld.isChunkLoaded(0, 0)).thenReturn(true);
        when(bukkitWorld.isChunkLoaded(0, -1)).thenReturn(true);

        manager.syncChains(openSnapshot);
        final int initialCount = spawnedDisplays.size();
        assertThat(initialCount).isEqualTo(6); // sqrt(32) = 5.656 -> 6 segments

        // execute: prepare closing animation -> should reuse the exact 6 displays without spawning new ones
        final Optional<DrawbridgeChainManager.AnimationSession> session =
            manager.prepareAnimation(openSnapshot, MovementDirection.SOUTH);

        // verify reuse
        assertThat(session).isPresent();
        assertThat(spawnedDisplays).hasSize(initialCount);

        // execute: finish animation in closed state -> despawns all displays
        final Structure liveStructure = mock();
        when(liveStructure.getSnapshot()).thenReturn(closedSnapshot);
        when(structureRegistry.getRegisteredStructure(5L)).thenReturn(Optional.of(liveStructure));
        manager.finishAnimation(5L, openSnapshot);

        // verify despawn
        assertThat(manager.getActiveStructureCount()).isZero();
        for (final BlockDisplay display : spawnedDisplays)
            verify(display).remove();
    }

    @Test
    void initializeAndShutDown_shouldSyncLoadedDrawbridgesAndClearOnShutdown()
    {
        // setup
        final DrawbridgeChain chain = new DrawbridgeChain(new Vector3Di(0, 64, 3), new Vector3Di(0, 68, 0));
        final StructureSnapshot openSnapshot = mockDrawbridgeSnapshot(6L, true, List.of(chain));
        final Structure structure = mock();
        when(structure.getSnapshot()).thenReturn(openSnapshot);
        when(databaseManager.getStructuresOfType(StructureTypeDrawbridge.get().getKey()))
            .thenReturn(CompletableFuture.completedFuture(List.of(structure)));
        when(bukkitWorld.isChunkLoaded(0, 0)).thenReturn(true);

        // execute - initialize
        manager.initialize();

        // verify - spawned
        assertThat(manager.getActiveStructureCount()).isEqualTo(1);
        assertThat(spawnedDisplays).hasSize(5);

        // execute - shutdown
        manager.shutDown();

        // verify - cleared
        assertThat(manager.getActiveStructureCount()).isZero();
        for (final BlockDisplay display : spawnedDisplays)
            verify(display).remove();
    }

    private StructureSnapshot mockDrawbridgeSnapshot(long uid, boolean isOpen, List<DrawbridgeChain> chains)
    {
        final StructureSnapshot snapshot = mock(StructureSnapshot.class);
        final PropertyContainer properties = PropertyContainer.of(
            Property.OPEN_STATUS, isOpen, true,
            Property.DRAWBRIDGE_CHAINS, new DrawbridgeChains(chains), true,
            Property.ROTATION_POINT, new Vector3Di(0, 64, 0), true
        );
        lenient().when(snapshot.getUid()).thenReturn(uid);
        lenient().when(snapshot.getType()).thenReturn(StructureTypeDrawbridge.get());
        lenient().when(snapshot.getWorld()).thenReturn(coreWorld);
        lenient().when(snapshot.getPropertyValue(Property.OPEN_STATUS))
            .thenReturn(properties.getPropertyValue(Property.OPEN_STATUS));
        lenient().when(snapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS))
            .thenReturn(properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS));
        lenient().when(snapshot.getRequiredPropertyValue(Property.ROTATION_POINT)).thenReturn(new Vector3Di(0, 64, 0));
        lenient().when(snapshot.getRequiredPropertyValue(Property.QUARTER_CIRCLES)).thenReturn(1);
        return snapshot;
    }
}
