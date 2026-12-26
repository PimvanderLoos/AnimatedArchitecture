package nl.pim16aap2.animatedarchitecture.core.commands;

import nl.pim16aap2.animatedarchitecture.core.UnitTestUtil;
import nl.pim16aap2.animatedarchitecture.core.api.HighlightedBlockSpawner;
import nl.pim16aap2.animatedarchitecture.core.api.IDrawbridgeChainRenderer;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.api.IWorld;
import nl.pim16aap2.animatedarchitecture.core.config.IConfig;
import nl.pim16aap2.animatedarchitecture.core.managers.DatabaseManager;
import nl.pim16aap2.animatedarchitecture.core.managers.ToolUserManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureAttribute;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.PropertyContainer;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetriever;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetrieverFactory;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChain;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.StructureTypeDrawbridge;
import nl.pim16aap2.animatedarchitecture.core.tooluser.DrawbridgeChainAdder;
import nl.pim16aap2.animatedarchitecture.core.tooluser.DrawbridgeChainRemover;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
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
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static nl.pim16aap2.animatedarchitecture.core.UnitTestUtil.assertThatMessageable;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(2)
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChainCommandsTest
{
    @Mock(answer = Answers.CALLS_REAL_METHODS)
    private IPlayer player;

    @Mock
    private IExecutor executor;

    @Mock
    private ToolUserManager toolUserManager;

    @Mock
    private DrawbridgeChainAdder.IFactory adderFactory;

    @Mock
    private DrawbridgeChainRemover.IFactory removerFactory;

    @Mock
    private IDrawbridgeChainRenderer chainRenderer;

    @Mock
    private HighlightedBlockSpawner highlightedBlockSpawner;

    @Mock
    private IConfig config;

    @Mock
    private Structure structure;

    @Mock
    private StructureSnapshot snapshot;

    @Mock
    private IWorld world;

    private StructureRetriever retriever;
    private PropertyContainer properties;

    @BeforeEach
    void init()
    {
        final UUID uuid = UUID.randomUUID();
        UnitTestUtil.initMessageable(player);
        CommandTestingUtil.initCommandSenderPermissions(player, true, true);
        when(player.getUUID()).thenReturn(uuid);

        when(executor.getVirtualExecutor()).thenReturn(Executors.newVirtualThreadPerTaskExecutor());
        doAnswer(inv ->
        {
            inv.getArgument(0, Runnable.class).run();
            return null;
        }).when(executor).runOnMainThread(any(Runnable.class));

        when(config.primaryCommandName()).thenReturn("animatedarchitecture");

        final DrawbridgeChains initialChains = new DrawbridgeChains(List.of(
            new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(0, 72, 2)),
            new DrawbridgeChain(new Vector3Di(4, 68, 0), new Vector3Di(4, 72, 2))
        ));
        properties = PropertyContainer.of(Property.DRAWBRIDGE_CHAINS, initialChains, true);

        retriever = StructureRetrieverFactory.ofStructure(structure);
        when(structure.getUid()).thenReturn(7L);
        when(structure.getType()).thenReturn(StructureTypeDrawbridge.get());
        when(structure.getNameAndUid()).thenReturn("bridge (7)");
        when(structure.getWorld()).thenReturn(world);
        when(structure.getSnapshot()).thenReturn(snapshot);
        when(structure.isOwner(eq(uuid), any())).thenReturn(true);
        when(structure.isOwner(any(IPlayer.class), any())).thenReturn(true);
        when(structure.hasProperties(anyList())).thenReturn(true);
        when(structure.syncData()).thenReturn(CompletableFuture.completedFuture(DatabaseManager.ActionResult.SUCCESS));
        when(structure.getPropertyValue(Property.DRAWBRIDGE_CHAINS))
            .thenAnswer(inv -> properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS));
        when(structure.setPropertyValue(eq(Property.DRAWBRIDGE_CHAINS), any()))
            .thenAnswer(inv -> properties.setPropertyValue(Property.DRAWBRIDGE_CHAINS, inv.getArgument(1)));
        when(structure.withWriteLock(anyBoolean(), any(Supplier.class)))
            .thenAnswer(inv -> inv.getArgument(1, Supplier.class).get());

        when(snapshot.getUid()).thenReturn(7L);
        when(snapshot.getNameAndUid()).thenReturn("bridge (7)");
        when(snapshot.getWorld()).thenReturn(world);
        when(snapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS))
            .thenAnswer(inv -> properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS));

        final DrawbridgeChainAdder mockAdder = mock(DrawbridgeChainAdder.class);
        when(mockAdder.getInitialization()).thenReturn(CompletableFuture.completedStage(null));
        final DrawbridgeChainRemover mockRemover = mock(DrawbridgeChainRemover.class);
        when(mockRemover.getInitialization()).thenReturn(CompletableFuture.completedStage(null));
        when(adderFactory.create(any(), any())).thenReturn(mockAdder);
        when(removerFactory.create(any(), any())).thenReturn(mockRemover);
    }

    @Test
    void addChain_shouldStartToolUserForPlayerAndRejectNonPlayer()
        throws Exception
    {
        // setup
        final AddChain playerCmd = new AddChain(player, retriever, executor, toolUserManager, adderFactory);
        final IServer server = mock(IServer.class, Answers.CALLS_REAL_METHODS);
        final AddChain serverCmd = new AddChain(server, retriever, executor, toolUserManager, adderFactory);

        // execute
        playerCmd.run().toCompletableFuture().get(1, TimeUnit.SECONDS);
        serverCmd.run().toCompletableFuture().get(1, TimeUnit.SECONDS);

        // verify
        verify(toolUserManager, times(1)).startToolUser(any(DrawbridgeChainAdder.class), anyInt());
        assertThat(playerCmd.getCommand()).isEqualTo(CommandDefinition.ADD_CHAIN);
        assertThat(playerCmd.getStructureAttribute()).isEqualTo(StructureAttribute.SET_PROPERTY);
    }

    @Test
    void removeChain_shouldStartStickWhenTargetIsNull()
        throws Exception
    {
        // setup
        final RemoveChain cmd = new RemoveChain(
            player, retriever, null, executor, toolUserManager, removerFactory, chainRenderer);

        // execute
        cmd.run().toCompletableFuture().get(1, TimeUnit.SECONDS);

        // verify
        verify(toolUserManager).startToolUser(any(DrawbridgeChainRemover.class), anyInt());
    }

    @Test
    void removeChain_shouldRemoveSingleIndexAndSyncRenderer()
        throws Exception
    {
        // setup
        final RemoveChain cmd = new RemoveChain(
            player, retriever, "1", executor, toolUserManager, removerFactory, chainRenderer);

        // execute
        cmd.run().toCompletableFuture().get(1, TimeUnit.SECONDS);

        // verify
        final DrawbridgeChains remaining = properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
        assertThat(remaining).isNotNull();
        assertThat(remaining.chains()).containsExactly(
            new DrawbridgeChain(new Vector3Di(4, 68, 0), new Vector3Di(4, 72, 2)));
        verify(chainRenderer).syncChains(snapshot);
        assertThatMessageable(player).sentSuccessMessage("commands.chain.remove.success.single");
    }

    @Test
    void removeChain_shouldRemoveAllChainsAndAllowNonPlayer()
        throws Exception
    {
        // setup
        final IServer server = mock(IServer.class, Answers.CALLS_REAL_METHODS);
        UnitTestUtil.initMessageable(server);
        CommandTestingUtil.initCommandSenderPermissions(server, true, true);
        final RemoveChain cmd = new RemoveChain(
            server, retriever, "all", executor, toolUserManager, removerFactory, chainRenderer);

        // execute
        cmd.run().toCompletableFuture().get(1, TimeUnit.SECONDS);

        // verify
        assertThat(properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value())
            .isEqualTo(DrawbridgeChains.EMPTY);
        verify(chainRenderer).syncChains(snapshot);
        assertThatMessageable(server).sentSuccessMessage("commands.chain.remove.success.all");
    }

    @Test
    void removeChain_shouldReportErrorForInvalidIndex()
        throws Exception
    {
        // setup
        final RemoveChain cmd = new RemoveChain(
            player, retriever, "9", executor, toolUserManager, removerFactory, chainRenderer);

        // execute
        cmd.run().toCompletableFuture().get(1, TimeUnit.SECONDS);

        // verify
        verify(structure, never()).syncData();
        assertThatMessageable(player).sentErrorMessage("commands.chain.remove.error.invalid_index");
    }

    @Test
    void listChains_shouldSendMessageAndHighlightAnchors()
        throws Exception
    {
        // setup
        final HighlightedBlockSpawner.Builder builder =
            mock(HighlightedBlockSpawner.Builder.class, Answers.RETURNS_SELF);
        when(highlightedBlockSpawner.builder()).thenReturn(builder);

        final ListChains cmd = new ListChains(player, retriever, executor, highlightedBlockSpawner, config);

        // execute
        cmd.run().toCompletableFuture().get(1, TimeUnit.SECONDS);

        // verify: 2 chains * 2 endpoints = 4 highlighted blocks
        verify(builder, times(4)).spawn();
    }

    @Test
    void listChains_shouldReportEmptyWhenNoChainsAttached()
        throws Exception
    {
        // setup
        properties.setPropertyValue(Property.DRAWBRIDGE_CHAINS, DrawbridgeChains.EMPTY);
        final ListChains cmd = new ListChains(player, retriever, executor, highlightedBlockSpawner, config);

        // execute
        cmd.run().toCompletableFuture().get(1, TimeUnit.SECONDS);

        // verify
        assertThatMessageable(player).sentInfoMessage("commands.chain.list.empty");
        verifyNoInteractions(highlightedBlockSpawner);
    }

    @Test
    void addChain_shouldRejectStructureWithoutDrawbridgeChainsProperty()
        throws Exception
    {
        // setup
        when(structure.hasProperties(anyList())).thenReturn(false);
        final AddChain cmd = new AddChain(player, retriever, executor, toolUserManager, adderFactory);

        // execute
        cmd.run().toCompletableFuture().get(1, TimeUnit.SECONDS);

        // verify
        verifyNoInteractions(toolUserManager);
        assertThatMessageable(player).sentErrorMessage("commands.chain.error.not_supported");
    }
}
