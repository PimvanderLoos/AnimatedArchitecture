package nl.pim16aap2.animatedarchitecture.core.commands;

import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;
import lombok.ToString;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.managers.ToolUserManager;
import nl.pim16aap2.animatedarchitecture.core.tooluser.creator.Creator;
import nl.pim16aap2.animatedarchitecture.core.util.Constants;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Represents the confirm command, which is used to confirm actions AnimatedArchitecture is waiting on.
 * <p>
 * For example, when buying something, the process might require the user to confirm that they agree to the
 * transaction.
 */
@ToString(callSuper = true)
public class Confirm extends BaseCommand
{
    @ToString.Exclude
    private final ToolUserManager toolUserManager;
    private final @Nullable String stepName;

    @AssistedInject
    Confirm(
        @Assisted ICommandSender commandSender,
        @Assisted @Nullable String stepName,
        IExecutor executor,
        ToolUserManager toolUserManager)
    {
        super(commandSender, executor);
        this.toolUserManager = toolUserManager;
        this.stepName = stepName;
    }

    @Override
    public CommandDefinition getCommand()
    {
        return CommandDefinition.CONFIRM;
    }

    @Override
    protected boolean availableForNonPlayers()
    {
        return false;
    }

    @Override
    int getDefaultTimeoutSeconds()
    {
        // The final step can still be waiting for bounded inventory cleanup after the action succeeded.
        return super.getDefaultTimeoutSeconds() + Constants.COMMAND_EXECUTION_TIMEOUT_SECONDS;
    }

    @Override
    protected CompletionStage<?> executeCommand(PermissionsStatus permissions)
    {
        final var toolUser = toolUserManager.getToolUser((IPlayer) getCommandSender()).orElse(null);
        if (toolUser instanceof Creator creator)
            return creator.confirm(stepName);

        getCommandSender().sendError("commands.confirm.error.no_confirmation_request");

        return CompletableFuture.completedFuture(null);
    }

    /**
     * The factory interface for creating {@link Confirm} commands.
     */
    @AssistedFactory
    interface IFactory
    {
        /**
         * Creates (but does not execute!) a new {@link Confirm} command.
         *
         * @param commandSender
         *     The {@link ICommandSender} for which to confirm any active processes.
         * @return The command for confirming the current prompt.
         */
        default Confirm newConfirm(ICommandSender commandSender)
        {
            return newConfirm(commandSender, null);
        }

        /**
         * Creates a confirmation for a particular prompt. A null step name confirms the current prompt.
         *
         * @param commandSender The player who received the prompt.
         * @param stepName The step named by the prompt, or null for a typed confirmation.
         * @return The confirmation command.
         */
        @SuppressWarnings("NullableProblems")
        Confirm newConfirm(ICommandSender commandSender, @Nullable String stepName);
    }
}
