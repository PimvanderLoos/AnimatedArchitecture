package nl.pim16aap2.animatedarchitecture.core.structures;

import nl.pim16aap2.animatedarchitecture.core.animation.AnimatedBlockContainerFactory;
import nl.pim16aap2.animatedarchitecture.core.animation.AnimationRequestData;
import nl.pim16aap2.animatedarchitecture.core.animation.AnimationType;
import nl.pim16aap2.animatedarchitecture.core.animation.IAnimatedBlockContainer;
import nl.pim16aap2.animatedarchitecture.core.animation.IAnimationComponent;
import nl.pim16aap2.animatedarchitecture.core.animation.StructureActivityManager;
import nl.pim16aap2.animatedarchitecture.core.api.IChunkLoader;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.api.IProtectionHookManager;
import nl.pim16aap2.animatedarchitecture.core.api.IProtectionHookManager.HookCheckResult;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.api.debugging.DebuggableRegistry;
import nl.pim16aap2.animatedarchitecture.core.api.factories.IAnimatedArchitectureEventFactory;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.config.IConfig;
import nl.pim16aap2.animatedarchitecture.core.events.IAnimatedArchitectureEventCaller;
import nl.pim16aap2.animatedarchitecture.core.events.StructureActionCause;
import nl.pim16aap2.animatedarchitecture.core.events.StructureActionType;
import nl.pim16aap2.animatedarchitecture.core.managers.LimitsManager;
import nl.pim16aap2.animatedarchitecture.core.managers.StructureDeletionManager;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.PropertyContainer;
import nl.pim16aap2.animatedarchitecture.core.structures.types.bigdoor.StructureTypeBigDoor;
import nl.pim16aap2.animatedarchitecture.core.util.Cuboid;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StructureToggleHelperTest
{
    private static final long UID = 1;

    @Mock private RestartableHolder restartableHolder;
    @Mock(answer = Answers.RETURNS_MOCKS) private IAnimatedArchitectureEventFactory eventFactory;
    @Mock private IAnimatedArchitectureEventCaller eventCaller;
    @Mock private IExecutor executor;
    @Mock private DebuggableRegistry debuggableRegistry;
    @Mock private StructureDeletionManager deletionManager;
    @Mock private IConfig config;
    @Mock private IChunkLoader chunkLoader;
    @Mock private LimitsManager limitsManager;
    @Mock private IProtectionHookManager protectionHookManager;
    @Mock private StructureRegistry registry;
    @Mock private AnimatedBlockContainerFactory containerFactory;
    @Mock private AnimationRequestData.IFactory requestDataFactory;

    @InjectMocks
    private StructureActivityManager activityManager;

    @Test
    void toggle_shouldReleaseReservationWhenStoppedDuringProtectionCheck()
    {
        // setup
        final StructureToggleHelper toggleHelper = new StructureToggleHelper(
            activityManager,
            config,
            executor,
            mock(),
            mock(),
            protectionHookManager,
            mock(),
            eventFactory,
            registry,
            chunkLoader,
            limitsManager,
            eventCaller,
            containerFactory,
            requestDataFactory
        );
        final Structure structure = mock();
        final StructureSnapshot snapshot = mock();
        final StructureAnimationRequest request = mock();
        final AnimationRequestData data = mock();
        final IAnimationComponent component = mock();
        final IPlayer player = mock();
        final IWorld world = mock();
        final IAnimatedBlockContainer container = mock();
        final Cuboid cuboid = new Cuboid(new Vector3Di(0, 64, 0), new Vector3Di(0, 65, 0));
        final StructureTypeBigDoor type = StructureTypeBigDoor.get();
        final CompletableFuture<HookCheckResult> protectionCheck = new CompletableFuture<>();

        doAnswer(invocation -> invocation.<Supplier<?>>getArgument(0).get())
            .when(structure).withReadLock(any(Supplier.class));
        when(structure.getUid()).thenReturn(UID);
        when(structure.getType()).thenReturn(type);
        when(structure.getSnapshot()).thenReturn(snapshot);
        when(structure.getPotentialNewCoordinates()).thenReturn(Optional.of(cuboid));
        when(structure.constructAnimationComponent(data)).thenReturn(component);
        when(snapshot.getUid()).thenReturn(UID);
        when(snapshot.getCuboid()).thenReturn(cuboid);
        when(snapshot.getWorld()).thenReturn(world);
        when(snapshot.getOpenDirection()).thenReturn(MovementDirection.CLOCKWISE);
        when(snapshot.getPropertyValue(Property.OPEN_STATUS))
            .thenReturn(PropertyContainer.forType(type).getPropertyValue(Property.OPEN_STATUS));
        when(request.getCause()).thenReturn(StructureActionCause.SERVER);
        when(request.getActionType()).thenReturn(StructureActionType.TOGGLE);
        when(request.getAnimationType()).thenReturn(AnimationType.MOVE_BLOCKS);
        when(data.getStructureSnapshot()).thenReturn(snapshot);
        when(data.getCause()).thenReturn(StructureActionCause.SERVER);
        when(data.getResponsible()).thenReturn(player);
        when(data.getActionType()).thenReturn(StructureActionType.TOGGLE);
        when(data.getAnimationType()).thenReturn(AnimationType.MOVE_BLOCKS);
        when(data.getNewCuboid()).thenReturn(cuboid);
        when(data.getServerTickTime()).thenReturn(50);
        when(registry.isRegistered(structure)).thenReturn(true);
        when(config.isStructureTypeEnabled(type)).thenReturn(true);
        when(protectionHookManager.canBreakBlocksInCuboid(player, cuboid, world)).thenReturn(protectionCheck);
        when(containerFactory.newContainer(AnimationType.MOVE_BLOCKS, player)).thenReturn(container);
        when(requestDataFactory.newToggleRequestData(
            snapshot,
            StructureActionCause.SERVER,
            0.0,
            false,
            false,
            cuboid,
            player,
            AnimationType.MOVE_BLOCKS,
            StructureActionType.TOGGLE
        )).thenReturn(data);

        // execute
        final CompletableFuture<StructureToggleResult> pendingToggle = toggleHelper.toggle(structure, request, player);
        assertThat(pendingToggle).isNotDone();
        activityManager.stopAnimatorsWithWriteAccess(UID);
        protectionCheck.complete(HookCheckResult.allowed());

        // verify
        assertThat(pendingToggle.join()).isEqualTo(StructureToggleResult.ERROR);
        verify(executor, never()).runOnMainThread(any(Runnable.class));
        assertThat(toggleHelper.toggle(structure, request, player).join()).isEqualTo(StructureToggleResult.SUCCESS);
    }
}
