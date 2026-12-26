package nl.pim16aap2.animatedarchitecture.core.tooluser;

import nl.pim16aap2.animatedarchitecture.core.UnitTestUtil;
import nl.pim16aap2.animatedarchitecture.core.api.IDrawbridgeChainRenderer;
import nl.pim16aap2.animatedarchitecture.core.api.ILocation;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.managers.DatabaseManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.PropertyContainer;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChain;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.StructureTypeDrawbridge;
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
class DrawbridgeChainRemoverTest
{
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

    private AssistedFactoryMocker<DrawbridgeChainRemover, DrawbridgeChainRemover.IFactory> assistedFactory;
    private PropertyContainer properties;

    @BeforeEach
    void init()
    {
        UnitTestUtil.initMessageable(player);

        final DrawbridgeChains initialChains = new DrawbridgeChains(List.of(
            new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(0, 72, 2)),
            new DrawbridgeChain(new Vector3Di(4, 68, 0), new Vector3Di(4, 72, 2))
        ));
        properties = PropertyContainer.of(Property.DRAWBRIDGE_CHAINS, initialChains, true);

        when(structure.getWorld()).thenReturn(world);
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

        final ToolUser.Context context = mock(ToolUser.Context.class, Answers.RETURNS_MOCKS);
        final var tools = context.getAnimatedArchitectureToolUtil();
        when(context.getAnimatedArchitectureToolUtil()).thenReturn(tools);
        when(tools.giveToPlayer(any(), anyString(), anyString())).thenReturn(CompletableFuture.completedStage(null));
        when(tools.removeTool(any())).thenReturn(CompletableFuture.completedStage(null));
        final var stepFactory =
            new AssistedFactoryMocker<>(Step.Factory.class, Step.Factory.IFactory.class).getFactory();
        when(context.getStepFactory()).thenReturn(stepFactory);

        assistedFactory =
            new AssistedFactoryMocker<>(DrawbridgeChainRemover.class, DrawbridgeChainRemover.IFactory.class)
                .injectParameter(context)
                .injectParameter(chainRenderer);
    }

    @Test
    void handleInput_shouldRemoveMatchingChainWhenClickingFixedAnchor()
    {
        // setup
        final DrawbridgeChainRemover remover = assistedFactory.getFactory().create(player, structure);
        final ILocation fixedAnchorLoc = mockLocation(world, new Vector3Di(4, 72, 2));

        // execute
        assertThat(remover.handleInput(fixedAnchorLoc).toCompletableFuture().join()).isTrue();

        // verify
        final DrawbridgeChains remaining = properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
        assertThat(remaining).isNotNull();
        assertThat(remaining.chains()).containsExactly(
            new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(0, 72, 2)));
        verify(structure).syncData();
        verify(chainRenderer).syncChains(snapshot);
        assertThatMessageable(player).sentSuccessMessage("tool_user.drawbridge_chain_remover.success");
    }

    @Test
    void selectAnchor_shouldRejectBlockWithoutMatchingAnchor()
    {
        // setup
        final DrawbridgeChainRemover remover = assistedFactory.getFactory().create(player, structure);
        final ILocation randomLoc = mockLocation(world, new Vector3Di(99, 64, 99));

        // execute & verify
        assertThat(remover.selectAnchor(randomLoc).join()).isFalse();
        assertThatMessageable(player)
            .sentErrorMessage("tool_user.drawbridge_chain_remover.error.no_chain_at_location");
        verify(structure, never()).syncData();
    }

    @Test
    void selectAnchor_shouldRejectWrongWorld()
    {
        // setup
        final DrawbridgeChainRemover remover = assistedFactory.getFactory().create(player, structure);
        final ILocation wrongWorldLoc = mockLocation(mock(IWorld.class), new Vector3Di(0, 68, 0));

        // execute & verify
        assertThat(remover.selectAnchor(wrongWorldLoc).join()).isFalse();
        assertThatMessageable(player).sentErrorMessage("tool_user.drawbridge_chain_remover.error.world_mismatch");
    }

    private static ILocation mockLocation(IWorld targetWorld, Vector3Di pos)
    {
        final ILocation loc = mock(ILocation.class);
        when(loc.getWorld()).thenReturn(targetWorld);
        when(loc.getPosition()).thenReturn(pos);
        return loc;
    }
}
