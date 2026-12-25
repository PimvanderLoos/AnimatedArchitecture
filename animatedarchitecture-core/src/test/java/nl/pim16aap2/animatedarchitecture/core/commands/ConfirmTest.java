package nl.pim16aap2.animatedarchitecture.core.commands;

import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.managers.ToolUserManager;
import nl.pim16aap2.animatedarchitecture.core.tooluser.creator.Creator;
import nl.pim16aap2.animatedarchitecture.core.util.Constants;
import nl.pim16aap2.testing.AssistedFactoryMocker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(1)
@ExtendWith(MockitoExtension.class)
class ConfirmTest
{
    @Mock
    private IPlayer player;

    private AssistedFactoryMocker<Confirm, Confirm.IFactory> assistedFactoryMocker;

    @BeforeEach
    void init()
    {
        assistedFactoryMocker = AssistedFactoryMocker.injectMocksFromTestClass(Confirm.IFactory.class, this);
    }

    @Test
    void executeCommand_shouldForwardThePromptToTheCreator()
    {
        // setup
        final ToolUserManager manager = mock();
        final Creator creator = mock();
        when(manager.getToolUser(player)).thenReturn(Optional.of(creator));
        when(creator.confirm("REVIEW_RESULT")).thenReturn(CompletableFuture.completedStage(false));
        final var command = assistedFactoryMocker.injectParameter(manager).getFactory()
            .newConfirm(player, "REVIEW_RESULT");

        // execute
        CommandTestingUtil.assertCompletes(command.executeCommand(new PermissionsStatus(true, true)));

        // verify
        verify(creator).confirm("REVIEW_RESULT");
    }

    @Test
    void getDefaultTimeoutSeconds_shouldAllowForCleanupAfterConfirmation()
    {
        final var command = assistedFactoryMocker.getFactory().newConfirm(player);
        assertThat(command.getDefaultTimeoutSeconds()).isEqualTo(2 * Constants.COMMAND_EXECUTION_TIMEOUT_SECONDS);
    }

    @Test
    void getCommand_shouldReturnConfirm()
    {
        final Confirm confirm = assistedFactoryMocker.getFactory().newConfirm(player);

        assertThat(confirm.getCommand()).isEqualTo(CommandDefinition.CONFIRM);
    }
}
