package nl.pim16aap2.animatedarchitecture.core.commands;

import nl.pim16aap2.animatedarchitecture.core.UnitTestUtil;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.managers.DelayedCommandInputManager;
import nl.pim16aap2.animatedarchitecture.core.managers.StructureSpecificationManager;
import nl.pim16aap2.animatedarchitecture.core.managers.ToolUserManager;
import nl.pim16aap2.testing.AssistedFactoryMocker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.concurrent.Executors;

import static nl.pim16aap2.animatedarchitecture.core.commands.CommandTestingUtil.initCommandSenderPermissions;
import static org.mockito.Mockito.*;

@Timeout(1)
@ExtendWith(MockitoExtension.class)
class CancelTest
{
    @Mock
    private IPlayer commandSender;

    private AssistedFactoryMocker<Cancel, Cancel.IFactory> factory;

    @BeforeEach
    void init()
    {
        factory = AssistedFactoryMocker.injectMocksFromTestClass(Cancel.IFactory.class, this);
    }

    @Test
    void cancelPlayer_shouldCancelToolUser()
    {
        // Setup
        final ToolUserManager toolUserManager = mock();
        final var cancel = factory.injectParameter(toolUserManager).getFactory().newCancel(commandSender);
        when(toolUserManager.cancelToolUser(commandSender)).thenReturn(true);

        // Execute
        cancel.cancelPlayer(commandSender);

        // Verify
        UnitTestUtil.assertThatMessageable(commandSender).sentSuccessMessage("commands.cancel.success");
    }

    @Test
    void cancelPlayer_shouldAlsoCancelAnOutstandingInputPrompt()
    {
        // setup
        final DelayedCommandInputManager inputs = mock();
        final DelayedCommandInputRequest<?> input = mock();
        doReturn(Optional.of(input)).when(inputs).getInputRequest(commandSender);
        final var cancel = factory.injectParameter(inputs).getFactory().newCancel(commandSender);

        // execute
        cancel.cancelPlayer(commandSender);

        // verify
        verify(input).cancel();
        UnitTestUtil.assertThatMessageable(commandSender).sentSuccessMessage("commands.cancel.success");
    }

    @Test
    void cancelPlayer_shouldCancelRequest()
    {
        // Setup
        final StructureSpecificationManager structureSpecificationManager = mock();
        final var cancel = factory.injectParameter(structureSpecificationManager).getFactory().newCancel(commandSender);
        when(structureSpecificationManager.cancelRequest(commandSender)).thenReturn(true);

        // Execute
        cancel.cancelPlayer(commandSender);

        // Verify
        UnitTestUtil.assertThatMessageable(commandSender).sentSuccessMessage("commands.cancel.success");
    }

    @Test
    void cancelPlayer_shouldSendErrorWhenNothingToCancel()
    {
        // Setup
        final var cancel = factory.getFactory().newCancel(commandSender);

        // Execute
        cancel.cancelPlayer(commandSender);

        // Verify
        UnitTestUtil.assertThatMessageable(commandSender).sentErrorMessage("commands.cancel.no_process");
    }

    @Test
    void run_shouldCancelIfNeeded()
    {
        // Setup
        final IExecutor executor = mock();
        final ToolUserManager toolUserManager = mock();

        when(executor.getVirtualExecutor()).thenReturn(Executors.newVirtualThreadPerTaskExecutor());
        when(toolUserManager.cancelToolUser(commandSender)).thenReturn(true);
        when(commandSender.getPlayer()).thenReturn(Optional.of(commandSender));
        initCommandSenderPermissions(commandSender, true, true);

        // Execute
        CommandTestingUtil.assertCompletes(factory
            .injectParameters(executor, toolUserManager)
            .getFactory()
            .newCancel(commandSender)
            .run());

        // Verify
        verify(toolUserManager).cancelToolUser(commandSender);
        UnitTestUtil.assertThatMessageable(commandSender).sentSuccessMessage("commands.cancel.success");
    }
}
