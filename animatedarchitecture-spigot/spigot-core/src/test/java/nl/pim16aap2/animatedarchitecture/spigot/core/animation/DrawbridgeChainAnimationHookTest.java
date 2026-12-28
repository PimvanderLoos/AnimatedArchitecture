package nl.pim16aap2.animatedarchitecture.spigot.core.animation;

import nl.pim16aap2.animatedarchitecture.core.animation.Animation;
import nl.pim16aap2.animatedarchitecture.core.animation.AnimationType;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.api.animatedblock.IAnimatedBlock;
import nl.pim16aap2.animatedarchitecture.core.api.animatedblock.IAnimationHook;
import nl.pim16aap2.animatedarchitecture.core.api.debugging.DebuggableRegistry;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.managers.DatabaseManager;
import nl.pim16aap2.animatedarchitecture.core.managers.StructureDeletionManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureRegistry;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.PropertyContainer;
import nl.pim16aap2.animatedarchitecture.core.structures.types.bigdoor.StructureTypeBigDoor;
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

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(1)
@ExtendWith(MockitoExtension.class)
class DrawbridgeChainAnimationHookTest
{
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
    private DrawbridgeChainAnimationHook.Factory factory;

    @BeforeEach
    void setUp()
    {
        spawnedDisplays = new ArrayList<>();
        lenient().when(coreWorld.worldName()).thenReturn("world");
        lenient().when(bukkitWorld.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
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
        factory = new DrawbridgeChainAnimationHook.Factory(manager);
    }

    @Test
    void newInstance_shouldReturnNullForNonDrawbridgePreviewOrEmptyChains()
    {
        // setup
        final Animation<IAnimatedBlock> nonDrawbridge = mock();
        when(nonDrawbridge.getStructureType()).thenReturn(StructureTypeBigDoor.get());

        final Animation<IAnimatedBlock> preview = mock();
        when(preview.getStructureType()).thenReturn(StructureTypeDrawbridge.get());
        when(preview.getAnimationType()).thenReturn(AnimationType.PREVIEW);

        final StructureSnapshot emptySnapshot = mockSnapshot(1L, false, MovementDirection.NORTH, List.of());
        final Animation<IAnimatedBlock> emptyChains = mock();
        when(emptyChains.getStructureType()).thenReturn(StructureTypeDrawbridge.get());
        when(emptyChains.getAnimationType()).thenReturn(AnimationType.MOVE_BLOCKS);
        when(emptyChains.getStructureSnapshot()).thenReturn(emptySnapshot);

        // execute & verify
        assertThat(factory.newInstance(nonDrawbridge)).isNull();
        assertThat(factory.newInstance(preview)).isNull();
        assertThat(factory.newInstance(emptyChains)).isNull();
    }

    @Test
    void openingAnimation_shouldSpawnUpdateAndPersistChainsWhenCompleted()
    {
        // setup: closed drawbridge opening NORTH, bridge anchor (0, 68, 0) -> (0, 64, -4), fixed anchor (0, 68, 0)
        final DrawbridgeChain closedChain = new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(0, 68, 0));
        final DrawbridgeChain openChain = new DrawbridgeChain(new Vector3Di(0, 64, -4), new Vector3Di(0, 68, 0));
        final StructureSnapshot preSnapshot =
            mockSnapshot(10L, false, MovementDirection.NORTH, List.of(closedChain));
        final StructureSnapshot postSnapshot =
            mockSnapshot(10L, true, MovementDirection.NORTH, List.of(openChain));

        final Structure liveStructure = mock();
        when(liveStructure.getSnapshot()).thenReturn(postSnapshot);
        when(structureRegistry.getRegisteredStructure(10L)).thenReturn(Optional.of(liveStructure));

        final Animation<IAnimatedBlock> animation = mockAnimation(preSnapshot, 4);
        final IAnimationHook hook = factory.newInstance(animation);
        assertThat(hook).isNotNull();

        // execute: prepare, animate steps 1..4, complete
        hook.onPrepare();
        assertThat(spawnedDisplays).hasSize(6);

        when(animation.getState()).thenReturn(Animation.AnimationState.ACTIVE);
        when(animation.getStepsExecuted()).thenReturn(2);
        hook.onPostAnimationStep();

        when(animation.getStepsExecuted()).thenReturn(4);
        hook.onPostAnimationStep();

        hook.onAnimationCompleted();

        // verify: displays remain active and updated (initial + 2 steps + final reconcile = 4 transforms per segment)
        assertThat(manager.getActiveStructureCount()).isEqualTo(1);
        for (final BlockDisplay display : spawnedDisplays)
        {
            verify(display, atLeast(3)).setTransformation(any());
            verify(display, never()).remove();
        }
    }

    @Test
    void skipAnimation_shouldSpawnChainsWhenOpeningAndRemoveWhenClosing()
    {
        // setup: opening skipped -> no onPrepare or onPostAnimationStep, only onAnimationCompleted
        final DrawbridgeChain closedChain = new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(0, 68, 1));
        final DrawbridgeChain openChain = new DrawbridgeChain(new Vector3Di(0, 64, -4), new Vector3Di(0, 68, 1));
        final StructureSnapshot preOpen = mockSnapshot(11L, false, MovementDirection.NORTH, List.of(closedChain));
        final StructureSnapshot postOpen = mockSnapshot(11L, true, MovementDirection.NORTH, List.of(openChain));

        final Structure liveStructure = mock();
        when(liveStructure.getSnapshot()).thenReturn(postOpen);
        when(structureRegistry.getRegisteredStructure(11L)).thenReturn(Optional.of(liveStructure));

        final Animation<IAnimatedBlock> openAnim = mockAnimation(preOpen, 4);
        final IAnimationHook openHook = factory.newInstance(openAnim);
        assertThat(openHook).isNotNull();

        // execute - skipped open
        openHook.onAnimationCompleted();
        assertThat(manager.getActiveStructureCount()).isEqualTo(1);
        assertThat(spawnedDisplays).isNotEmpty();

        // execute - skipped close
        when(liveStructure.getSnapshot()).thenReturn(preOpen);
        final Animation<IAnimatedBlock> closeAnim = mockAnimation(postOpen, 4);
        final IAnimationHook closeHook = factory.newInstance(closeAnim);
        assertThat(closeHook).isNotNull();
        closeHook.onAnimationCompleted();

        // verify - closed removes all displays
        assertThat(manager.getActiveStructureCount()).isZero();
        for (final BlockDisplay display : spawnedDisplays)
            verify(display).remove();
    }

    @Test
    void abortWhileOpening_shouldCleanUpTemporaryDisplays()
    {
        // setup: closed drawbridge starts opening then aborts before coordinates update
        final DrawbridgeChain closedChain = new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(0, 68, 1));
        final StructureSnapshot closedSnapshot =
            mockSnapshot(12L, false, MovementDirection.NORTH, List.of(closedChain));

        final Structure liveStructure = mock();
        when(liveStructure.getSnapshot()).thenReturn(closedSnapshot);
        when(structureRegistry.getRegisteredStructure(12L)).thenReturn(Optional.of(liveStructure));

        final Animation<IAnimatedBlock> animation = mockAnimation(closedSnapshot, 4);
        final IAnimationHook hook = factory.newInstance(animation);
        assertThat(hook).isNotNull();

        // execute
        hook.onPrepare();
        assertThat(manager.getActiveStructureCount()).isEqualTo(1);

        hook.onAnimationCompleted();
        hook.onAnimationAborted();

        // verify
        assertThat(manager.getActiveStructureCount()).isZero();
        for (final BlockDisplay display : spawnedDisplays)
            verify(display).remove();
    }

    private Animation<IAnimatedBlock> mockAnimation(StructureSnapshot snapshot, int duration)
    {
        final Animation<IAnimatedBlock> animation = mock();
        lenient().when(animation.getStructureType()).thenReturn(StructureTypeDrawbridge.get());
        lenient().when(animation.getAnimationType()).thenReturn(AnimationType.MOVE_BLOCKS);
        lenient().when(animation.getStructureSnapshot()).thenReturn(snapshot);
        lenient().when(animation.getDuration()).thenReturn(duration);
        return animation;
    }

    private StructureSnapshot mockSnapshot(
        long uid,
        boolean isOpen,
        MovementDirection openDir,
        List<DrawbridgeChain> chains)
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
        lenient().when(snapshot.getOpenDirection()).thenReturn(openDir);
        lenient().when(snapshot.getPropertyValue(Property.OPEN_STATUS))
            .thenReturn(properties.getPropertyValue(Property.OPEN_STATUS));
        lenient().when(snapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS))
            .thenReturn(properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS));
        lenient().when(snapshot.getRequiredPropertyValue(Property.ROTATION_POINT)).thenReturn(new Vector3Di(0, 64, 0));
        lenient().when(snapshot.getRequiredPropertyValue(Property.QUARTER_CIRCLES)).thenReturn(1);
        return snapshot;
    }
}
