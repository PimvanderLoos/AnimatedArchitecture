package nl.pim16aap2.animatedarchitecture.core.commands;

import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;
import lombok.ToString;
import nl.pim16aap2.animatedarchitecture.core.api.IDrawbridgeChainRenderer;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.managers.DatabaseManager;
import nl.pim16aap2.animatedarchitecture.core.managers.ToolUserManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureAttribute;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetriever;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.tooluser.DrawbridgeChainRemover;
import nl.pim16aap2.animatedarchitecture.core.util.Constants;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Command that removes chain anchor pairs from a drawbridge either by 1-based index, {@code "all"}, or interactively
 * via a {@link DrawbridgeChainRemover} tool stick when no target argument is supplied.
 */
@ToString(callSuper = true)
public class RemoveChain extends StructureTargetCommand
{
    public static final CommandDefinition COMMAND_DEFINITION = CommandDefinition.REMOVE_CHAIN;

    private static final List<Property<?>> REQUIRED_PROPERTIES = List.of(Property.DRAWBRIDGE_CHAINS);

    private final @Nullable String target;

    @ToString.Exclude
    private final ToolUserManager toolUserManager;

    @ToString.Exclude
    private final DrawbridgeChainRemover.IFactory drawbridgeChainRemoverFactory;

    @ToString.Exclude
    private final IDrawbridgeChainRenderer drawbridgeChainRenderer;

    @AssistedInject
    RemoveChain(
        @Assisted ICommandSender commandSender,
        @Assisted StructureRetriever structureRetriever,
        @Assisted @Nullable String target,
        IExecutor executor,
        ToolUserManager toolUserManager,
        DrawbridgeChainRemover.IFactory drawbridgeChainRemoverFactory,
        IDrawbridgeChainRenderer drawbridgeChainRenderer)
    {
        super(commandSender, executor, structureRetriever, StructureAttribute.SET_PROPERTY);
        this.target = target;
        this.toolUserManager = toolUserManager;
        this.drawbridgeChainRemoverFactory = drawbridgeChainRemoverFactory;
        this.drawbridgeChainRenderer = drawbridgeChainRenderer;
    }

    @Override
    public CommandDefinition getCommand()
    {
        return COMMAND_DEFINITION;
    }

    @Override
    protected boolean availableForNonPlayers()
    {
        return target != null;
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
        final DrawbridgeChains currentChains = structure.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
        if (currentChains == null || currentChains.isEmpty())
        {
            getCommandSender().sendError(
                "commands.chain.remove.error.no_chains",
                arg -> arg.highlight(structure.getNameAndUid())
            );
            return CompletableFuture.completedFuture(null);
        }

        if (target == null)
        {
            final var toolUser = drawbridgeChainRemoverFactory.create((IPlayer) getCommandSender(), structure);
            toolUserManager.startToolUser(toolUser, Constants.STRUCTURE_CREATOR_TIME_LIMIT);
            return toolUser.getInitialization().toCompletableFuture();
        }

        if ("all".equalsIgnoreCase(target))
            return removeAllChains(structure);

        return removeSingleChain(structure, target);
    }

    private CompletableFuture<?> removeAllChains(Structure structure)
    {
        final int removedCount = structure.withWriteLock(true, () ->
        {
            final DrawbridgeChains current = structure.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
            if (current == null || current.isEmpty())
                return 0;

            structure.setPropertyValue(Property.DRAWBRIDGE_CHAINS, DrawbridgeChains.EMPTY);
            return current.size();
        });

        if (removedCount == 0)
        {
            getCommandSender().sendError(
                "commands.chain.remove.error.no_chains",
                arg -> arg.highlight(structure.getNameAndUid())
            );
            return CompletableFuture.completedFuture(null);
        }

        return syncAndNotify(structure, () -> getCommandSender().sendSuccess(
            "commands.chain.remove.success.all",
            arg -> arg.highlight(removedCount),
            arg -> arg.highlight(structure.getNameAndUid())
        ));
    }

    private CompletableFuture<?> removeSingleChain(Structure structure, String rawIndex)
    {
        final int oneBasedIndex;
        try
        {
            oneBasedIndex = Integer.parseInt(rawIndex);
        }
        catch (NumberFormatException ignored)
        {
            final DrawbridgeChains current = structure.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
            sendInvalidIndexError(rawIndex, current == null ? 0 : current.size());
            return CompletableFuture.completedFuture(null);
        }

        final RemovalResult result = structure.withWriteLock(true, () ->
        {
            final DrawbridgeChains current = structure.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
            final int size = current == null ? 0 : current.size();
            if (current == null || oneBasedIndex < 1 || oneBasedIndex > size)
                return new RemovalResult(false, size);

            structure.setPropertyValue(Property.DRAWBRIDGE_CHAINS, current.withRemovedAt(oneBasedIndex - 1));
            return new RemovalResult(true, size);
        });

        if (!result.removed())
        {
            sendInvalidIndexError(rawIndex, result.size());
            return CompletableFuture.completedFuture(null);
        }

        return syncAndNotify(structure, () -> getCommandSender().sendSuccess(
            "commands.chain.remove.success.single",
            arg -> arg.highlight(oneBasedIndex),
            arg -> arg.highlight(structure.getNameAndUid())
        ));
    }

    private void sendInvalidIndexError(String rawIndex, int size)
    {
        getCommandSender().sendError(
            "commands.chain.remove.error.invalid_index",
            arg -> arg.highlight(rawIndex),
            arg -> arg.highlight(size)
        );
    }

    private CompletableFuture<?> syncAndNotify(Structure structure, Runnable onSuccess)
    {
        return structure
            .syncData()
            .thenAccept(result ->
            {
                if (result == DatabaseManager.ActionResult.SUCCESS)
                {
                    drawbridgeChainRenderer.syncChains(structure.getSnapshot());
                    onSuccess.run();
                }
                else
                {
                    handleDatabaseActionResult(result, structure);
                }
            });
    }

    private record RemovalResult(boolean removed, int size)
    {
    }

    /**
     * The factory interface for creating {@link RemoveChain} commands.
     */
    @AssistedFactory
    interface IFactory
    {
        /**
         * Creates (but does not execute!) a new {@link RemoveChain} command.
         *
         * @param commandSender
         *     The {@link ICommandSender} responsible for removing chain(s) from the drawbridge.
         * @param structureRetriever
         *     A {@link StructureRetriever} resolving the target drawbridge.
         * @param target
         *     Optional removal target: {@code null} for interactive stick removal, {@code "all"} to clear all chains,
         *     or a 1-based index string.
         * @return See {@link BaseCommand#run()}.
         */
        @SuppressWarnings("NullableProblems")
        RemoveChain newRemoveChain(
            ICommandSender commandSender,
            StructureRetriever structureRetriever,
            @Nullable String target
        );
    }
}
