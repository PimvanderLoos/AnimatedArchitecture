package nl.pim16aap2.animatedarchitecture.core.commands;

import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.managers.ToolUserManager;
import nl.pim16aap2.animatedarchitecture.core.tooluser.PowerBlockInspector;
import nl.pim16aap2.animatedarchitecture.core.tooluser.ToolUser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

import static org.mockito.Mockito.*;

@Timeout(1)
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InspectPowerBlockTest
{
    private final CompletableFuture<Void> initialization = new CompletableFuture<>();

    @Mock(answer = Answers.CALLS_REAL_METHODS)
    private IPlayer commandSender;

    @Mock
    private ToolUser toolUser;

    @Mock
    private ToolUserManager toolUserManager;

    @Mock(answer = Answers.CALLS_REAL_METHODS)
    private InspectPowerBlock.IFactory factory;

    @Mock
    private IExecutor executor;

    @BeforeEach
    void init()
    {
        when(executor.getVirtualExecutor()).thenReturn(Executors.newVirtualThreadPerTaskExecutor());

        final UUID uuid = UUID.randomUUID();

        CommandTestingUtil.initCommandSenderPermissions(commandSender, true, true);
        when(commandSender.getUUID()).thenReturn(uuid);
        when(toolUserManager.getToolUser(uuid)).thenReturn(Optional.of(toolUser));

        final PowerBlockInspector.IFactory inspectPowerBlockFactory = mock(PowerBlockInspector.IFactory.class);
        final PowerBlockInspector inspector = mock();
        when(inspectPowerBlockFactory.create(any(), anyBoolean())).thenReturn(inspector);
        when(inspector.getInitialization()).thenReturn(initialization.minimalCompletionStage());

        when(factory
            .newInspectPowerBlock(any(ICommandSender.class)))
            .thenAnswer(invoc -> new InspectPowerBlock(
                invoc.getArgument(0, ICommandSender.class),
                executor,
                toolUserManager,
                inspectPowerBlockFactory)
            );
    }

    @Test
    void testServer()
    {
        final IServer server = mock(IServer.class, Answers.CALLS_REAL_METHODS);
        CommandTestingUtil.assertCompletes(factory.newInspectPowerBlock(server).run());
        verify(toolUserManager, Mockito.never()).startToolUser(any(), anyInt());
    }

    @Test
    void testExecution()
    {
        initialization.complete(null);
        CommandTestingUtil.assertCompletes(factory.newInspectPowerBlock(commandSender).run());
        verify(toolUserManager).startToolUser(any(), anyInt());
    }

    @Test
    void executeCommand_shouldWaitForToolDelivery()
    {
        final var command = factory.newInspectPowerBlock(commandSender);
        final var result = command.executeCommand(new PermissionsStatus(true, false));

        Assertions.assertFalse(result.isDone());
        initialization.complete(null);
        CommandTestingUtil.assertCompletes(result);
    }
}
