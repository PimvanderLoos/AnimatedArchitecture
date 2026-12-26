package nl.pim16aap2.animatedarchitecture.core.tooluser;

import nl.pim16aap2.animatedarchitecture.core.UnitTestUtil;
import nl.pim16aap2.animatedarchitecture.core.api.IDrawbridgeChainRenderer;
import nl.pim16aap2.animatedarchitecture.core.api.ILocation;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.api.IProtectionHookManager;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.managers.DatabaseManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.PropertyContainer;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChain;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.StructureTypeDrawbridge;
import nl.pim16aap2.animatedarchitecture.core.util.Cuboid;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import nl.pim16aap2.testing.AssistedFactoryMocker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static nl.pim16aap2.animatedarchitecture.core.UnitTestUtil.assertThatMessageable;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(1)
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DrawbridgeChainAdderTest
{
    private final Cuboid bridgeCuboid = new Cuboid(new Vector3Di(0, 64, 0), new Vector3Di(2, 68, 0));

    @Mock
    private Structure structure;

    @Mock
    private StructureSnapshot snapshot;

    @Mock
    private IWorld world;

    @Mock(answer = Answers.CALLS_REAL_METHODS)
    private IPlayer player;

    @Mock
    private IDrawbridgeChainRenderer chainRenderer;

    private IProtectionHookManager hookManager;
    private AssistedFactoryMocker<DrawbridgeChainAdder, DrawbridgeChainAdder.IFactory> assistedFactory;
    private PropertyContainer properties;

    @BeforeEach
    void init()
    {
        UnitTestUtil.initMessageable(player);

        properties = PropertyContainer.of(
            Property.DRAWBRIDGE_CHAINS, DrawbridgeChains.EMPTY, true,
            Property.OPEN_STATUS, false, true,
            Property.ROTATION_POINT, new Vector3Di(0, 64, 0), true
        );

        when(structure.getWorld()).thenReturn(world);
        when(structure.getCuboid()).thenReturn(bridgeCuboid);
        when(structure.getType()).thenReturn(StructureTypeDrawbridge.get());
        when(structure.getNameAndUid()).thenReturn("bridge (1)");
        when(structure.getSnapshot()).thenReturn(snapshot);
        when(structure.syncData()).thenReturn(CompletableFuture.completedFuture(DatabaseManager.ActionResult.SUCCESS));
        when(structure.getPropertyValue(Property.DRAWBRIDGE_CHAINS))
            .thenAnswer(inv -> properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS));
        when(structure.setPropertyValue(eq(Property.DRAWBRIDGE_CHAINS), any()))
            .thenAnswer(inv -> properties.setPropertyValue(Property.DRAWBRIDGE_CHAINS, inv.getArgument(1)));
        when(structure.withWriteLock(anyBoolean(), any(Supplier.class)))
            .thenAnswer(inv -> inv.getArgument(1, Supplier.class).get());

        when(snapshot.getUid()).thenReturn(1L);
        when(snapshot.getCuboid()).thenReturn(bridgeCuboid);
        when(snapshot.getOpenDirection()).thenReturn(MovementDirection.NORTH);
        when(snapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS))
            .thenAnswer(inv -> properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS));
        when(snapshot.getPropertyValue(Property.OPEN_STATUS))
            .thenAnswer(inv -> properties.getPropertyValue(Property.OPEN_STATUS));
        when(snapshot.getRequiredPropertyValue(Property.ROTATION_POINT)).thenReturn(new Vector3Di(0, 64, 0));
        when(snapshot.getRequiredPropertyValue(Property.QUARTER_CIRCLES)).thenReturn(1);

        hookManager = mock(IProtectionHookManager.class);
        when(hookManager.canBreakBlock(any(), any()))
            .thenReturn(CompletableFuture.completedFuture(IProtectionHookManager.HookCheckResult.allowed()));

        final ToolUser.Context context = mock(ToolUser.Context.class, Answers.RETURNS_MOCKS);
        when(context.getProtectionHookManager()).thenReturn(hookManager);
        final var tools = context.getAnimatedArchitectureToolUtil();
        when(context.getAnimatedArchitectureToolUtil()).thenReturn(tools);
        when(tools.giveToPlayer(any(), anyString(), anyString())).thenReturn(CompletableFuture.completedStage(null));
        when(tools.removeTool(any())).thenReturn(CompletableFuture.completedStage(null));
        final var stepFactory =
            new AssistedFactoryMocker<>(Step.Factory.class, Step.Factory.IFactory.class).getFactory();
        when(context.getStepFactory()).thenReturn(stepFactory);

        assistedFactory =
            new AssistedFactoryMocker<>(DrawbridgeChainAdder.class, DrawbridgeChainAdder.IFactory.class)
                .injectParameter(context)
                .injectParameter(chainRenderer);
    }

    @Test
    void handleInput_shouldAddChainSyncAndRenderForValidAnchorPair()
    {
        // setup
        final DrawbridgeChainAdder adder = assistedFactory.getFactory().create(player, structure);
        final ILocation bridgeLoc = mockLocation(world, new Vector3Di(0, 68, 0));
        final ILocation fixedLoc = mockLocation(world, new Vector3Di(0, 72, 2));

        // execute
        assertThat(adder.handleInput(bridgeLoc).toCompletableFuture().join()).isTrue();
        assertThat(adder.handleInput(fixedLoc).toCompletableFuture().join()).isTrue();

        // verify
        final DrawbridgeChain expected = new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(0, 72, 2));
        assertThat(properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value())
            .isEqualTo(new DrawbridgeChains(List.of(expected)));
        verify(structure).syncData();
        verify(chainRenderer).syncChains(snapshot);
        assertThatMessageable(player).sentSuccessMessage("tool_user.drawbridge_chain_adder.success");
    }

    @Test
    void selectBridgeAnchor_shouldRejectBlockOutsideDrawbridge()
    {
        // setup
        final DrawbridgeChainAdder adder = assistedFactory.getFactory().create(player, structure);
        final ILocation outsideLoc = mockLocation(world, new Vector3Di(10, 68, 10));

        // execute & verify
        assertThat(adder.selectBridgeAnchor(outsideLoc).join()).isFalse();
        assertThatMessageable(player).sentErrorMessage("tool_user.drawbridge_chain_adder.error.not_on_bridge");
    }

    @Test
    void selectFixedAnchor_shouldRejectAnchorInsideBridgeTooFarOrDuplicate()
    {
        // setup
        final DrawbridgeChain existingChain = new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(0, 72, 2));
        properties.setPropertyValue(Property.DRAWBRIDGE_CHAINS, new DrawbridgeChains(List.of(existingChain)));

        final DrawbridgeChainAdder adder = assistedFactory.getFactory().create(player, structure);
        assertThat(adder.selectBridgeAnchor(mockLocation(world, new Vector3Di(0, 68, 0))).join()).isTrue();

        // execute & verify - on bridge
        assertThat(adder.selectFixedAnchor(mockLocation(world, new Vector3Di(1, 66, 0))).join()).isFalse();
        assertThatMessageable(player)
            .sentErrorMessage("tool_user.drawbridge_chain_adder.error.fixed_anchor_on_bridge");

        // execute & verify - too far
        assertThat(adder.selectFixedAnchor(mockLocation(world, new Vector3Di(0, 150, 0))).join()).isFalse();
        assertThatMessageable(player).sentErrorMessage("tool_user.drawbridge_chain_adder.error.too_far");

        // execute & verify - duplicate
        assertThat(adder.selectFixedAnchor(mockLocation(world, new Vector3Di(0, 72, 2))).join()).isFalse();
        assertThatMessageable(player).sentErrorMessage("tool_user.drawbridge_chain_adder.error.duplicate");
    }

    @Test
    void selectBridgeAnchor_shouldRejectWrongWorld()
    {
        // setup
        final DrawbridgeChainAdder adder = assistedFactory.getFactory().create(player, structure);
        final ILocation wrongWorldLoc = mockLocation(mock(IWorld.class), new Vector3Di(0, 68, 0));

        // execute & verify
        assertThat(adder.selectBridgeAnchor(wrongWorldLoc).join()).isFalse();
        assertThatMessageable(player).sentErrorMessage("tool_user.drawbridge_chain_adder.error.world_mismatch");
    }

    private static ILocation mockLocation(IWorld targetWorld, Vector3Di pos)
    {
        final ILocation loc = mock(ILocation.class);
        when(loc.getWorld()).thenReturn(targetWorld);
        when(loc.getPosition()).thenReturn(pos);
        return loc;
    }
}
