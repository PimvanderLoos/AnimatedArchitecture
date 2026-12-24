package nl.pim16aap2.animatedarchitecture.core.commands;

import nl.pim16aap2.animatedarchitecture.core.UnitTestUtil;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.api.factories.IAnimatedArchitectureEventFactory;
import nl.pim16aap2.animatedarchitecture.core.events.IStructurePrepareLockChangeEvent;
import nl.pim16aap2.animatedarchitecture.core.managers.DatabaseManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetriever;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetrieverFactory;
import nl.pim16aap2.animatedarchitecture.core.util.Constants;
import nl.pim16aap2.animatedarchitecture.core.util.delayedinput.DelayedStructureSpecificationInputRequest;
import nl.pim16aap2.testing.AssistedFactoryMocker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

import static nl.pim16aap2.animatedarchitecture.core.commands.CommandTestingUtil.initCommandSenderPermissions;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(1)
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LockTest
{
    private StructureRetriever structureRetriever;

    @Mock
    private DelayedStructureSpecificationInputRequest.Factory selectionFactory;

    @InjectMocks
    private StructureRetrieverFactory retrievers;

    @Mock
    private Structure door;

    @Mock
    private IPlayer commandSender;

    @Mock
    private IStructurePrepareLockChangeEvent event;

    private AssistedFactoryMocker<Lock, Lock.IFactory> assistedFactoryMocker;

    private Lock.IFactory factory;

    @Mock
    private IExecutor executor;

    @BeforeEach
    void init()
    {
        initCommandSenderPermissions(commandSender, true, true);
        when(door.isOwner(any(UUID.class), any())).thenReturn(true);
        when(door.isOwner(any(IPlayer.class), any())).thenReturn(true);
        structureRetriever = StructureRetrieverFactory.ofStructure(door);

        when(executor.getVirtualExecutor()).thenReturn(Executors.newVirtualThreadPerTaskExecutor());
        when(door.syncData()).thenReturn(CompletableFuture.completedFuture(DatabaseManager.ActionResult.SUCCESS));

        final IAnimatedArchitectureEventFactory eventFactory = mock(IAnimatedArchitectureEventFactory.class);
        when(eventFactory.createStructurePrepareLockChangeEvent(any(), anyBoolean(), any())).thenReturn(event);

        assistedFactoryMocker = new AssistedFactoryMocker<>(Lock.class, Lock.IFactory.class)
            .injectParameters(executor, eventFactory);

        factory = assistedFactoryMocker.getFactory();
    }

    @Test
    void getDefaultTimeoutSeconds_shouldReserveSelectionTimeOnlyForInteractiveTargets()
    {
        // setup
        when(selectionFactory.getTimeoutSeconds()).thenReturn(20);

        // execute
        final var byName = factory.newLock(commandSender, retrievers.of("Gate"), true);
        final var byId = factory.newLock(commandSender, retrievers.of(1L), true);

        // verify
        assertThat(byName.getDefaultTimeoutSeconds()).isEqualTo(Constants.COMMAND_EXECUTION_TIMEOUT_SECONDS + 20);
        assertThat(byId.getDefaultTimeoutSeconds()).isEqualTo(Constants.COMMAND_EXECUTION_TIMEOUT_SECONDS);
    }

    @Test
    void test()
    {
        final boolean lock = true;
        when(event.isCancelled()).thenReturn(true);

        UnitTestUtil.setStructureLocalization(door);

        CommandTestingUtil.assertCompletes(factory
            .newLock(commandSender, structureRetriever, lock)
            .run());
        verify(door, never()).setLocked(lock);

        when(event.isCancelled()).thenReturn(false);
        CommandTestingUtil.assertCompletes(factory
            .newLock(commandSender, structureRetriever, lock)
            .run());
        verify(door).setLocked(lock);
    }
}
