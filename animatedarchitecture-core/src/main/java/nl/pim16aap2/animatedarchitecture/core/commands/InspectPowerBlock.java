package nl.pim16aap2.animatedarchitecture.core.commands;

import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;
import lombok.ToString;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.managers.ToolUserManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.tooluser.PowerBlockInspector;
import nl.pim16aap2.animatedarchitecture.core.util.Constants;

import java.util.concurrent.CompletableFuture;

/**
 * Represents the command to inspect a location to check if there are any powerblocks registered there.
 */
@ToString(callSuper = true)
public class InspectPowerBlock extends BaseCommand
{
    @ToString.Exclude
    private final ToolUserManager toolUserManager;

    @ToString.Exclude
    private final PowerBlockInspector.IFactory inspectPowerBlockFactory;

    @AssistedInject
    InspectPowerBlock(
        @Assisted ICommandSender commandSender,
        IExecutor executor,
        ToolUserManager toolUserManager,
        PowerBlockInspector.IFactory inspectPowerBlockFactory)
    {
        super(commandSender, executor);
        this.toolUserManager = toolUserManager;
        this.inspectPowerBlockFactory = inspectPowerBlockFactory;
    }

    @Override
    public CommandDefinition getCommand()
    {
        return CommandDefinition.INSPECT_POWER_BLOCK;
    }

    @Override
    protected boolean availableForNonPlayers()
    {
        return false;
    }

    @Override
    protected CompletableFuture<?> executeCommand(PermissionsStatus permissions)
    {
        final var toolUser = inspectPowerBlockFactory.create(
            (IPlayer) getCommandSender(), permissions.hasAdminPermission());
        toolUserManager.startToolUser(toolUser, Constants.STRUCTURE_CREATOR_TIME_LIMIT);
        return toolUser.getInitialization().toCompletableFuture();
    }

    /**
     * The factory interface for creating {@link InspectPowerBlock} commands.
     */
    @AssistedFactory
    interface IFactory
    {
        /**
         * Creates (but does not execute!) a new {@link InspectPowerBlock} command.
         *
         * @param commandSender
         *     The {@link ICommandSender} responsible for inspecting the powerblocks.
         *     <p>
         *     They can only discover {@link Structure}s attached to specific locations if they both have access to the
         *     specific location and access to the specific structure(s).
         * @return See {@link BaseCommand#run()}.
         */
        @SuppressWarnings("NullableProblems")
        InspectPowerBlock newInspectPowerBlock(ICommandSender commandSender);
    }
}
