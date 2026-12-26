package nl.pim16aap2.animatedarchitecture.core.commands;

import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;
import lombok.ToString;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.managers.ToolUserManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureAttribute;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetriever;
import nl.pim16aap2.animatedarchitecture.core.tooluser.DrawbridgeChainAdder;
import nl.pim16aap2.animatedarchitecture.core.util.Constants;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Command that starts an interactive tool session to attach a chain anchor pair to a drawbridge.
 */
@ToString(callSuper = true)
public class AddChain extends StructureTargetCommand
{
    public static final CommandDefinition COMMAND_DEFINITION = CommandDefinition.ADD_CHAIN;

    private static final List<Property<?>> REQUIRED_PROPERTIES = List.of(Property.DRAWBRIDGE_CHAINS);

    @ToString.Exclude
    private final ToolUserManager toolUserManager;

    @ToString.Exclude
    private final DrawbridgeChainAdder.IFactory drawbridgeChainAdderFactory;

    @AssistedInject
    AddChain(
        @Assisted ICommandSender commandSender,
        @Assisted StructureRetriever structureRetriever,
        IExecutor executor,
        ToolUserManager toolUserManager,
        DrawbridgeChainAdder.IFactory drawbridgeChainAdderFactory)
    {
        super(commandSender, executor, structureRetriever, StructureAttribute.SET_PROPERTY);
        this.toolUserManager = toolUserManager;
        this.drawbridgeChainAdderFactory = drawbridgeChainAdderFactory;
    }

    @Override
    public CommandDefinition getCommand()
    {
        return COMMAND_DEFINITION;
    }

    @Override
    protected boolean availableForNonPlayers()
    {
        return false;
    }

    @Override
    protected List<Property<?>> getRequiredProperties()
    {
        return REQUIRED_PROPERTIES;
    }

    @Override
    protected void notifyMissingProperties(Structure structure)
    {
        getCommandSender().sendError(
            "commands.chain.error.not_supported",
            arg -> arg.localizedHighlight(structure),
            arg -> arg.highlight(structure.getNameAndUid())
        );
    }

    @Override
    protected CompletableFuture<?> performAction(Structure structure)
    {
        final var toolUser = drawbridgeChainAdderFactory.create((IPlayer) getCommandSender(), structure);
        toolUserManager.startToolUser(toolUser, Constants.STRUCTURE_CREATOR_TIME_LIMIT);
        return toolUser.getInitialization().toCompletableFuture();
    }

    /**
     * The factory interface for creating {@link AddChain} commands.
     */
    @AssistedFactory
    interface IFactory
    {
        /**
         * Creates (but does not execute!) a new {@link AddChain} command.
         *
         * @param commandSender
         *     The {@link ICommandSender} responsible for adding a chain to the drawbridge.
         * @param structureRetriever
         *     A {@link StructureRetriever} resolving the target drawbridge.
         * @return See {@link BaseCommand#run()}.
         */
        @SuppressWarnings("NullableProblems")
        AddChain newAddChain(ICommandSender commandSender, StructureRetriever structureRetriever);
    }
}
