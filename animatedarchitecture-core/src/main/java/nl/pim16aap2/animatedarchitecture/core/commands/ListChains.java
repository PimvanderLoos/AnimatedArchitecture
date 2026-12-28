package nl.pim16aap2.animatedarchitecture.core.commands;

import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;
import lombok.CustomLog;
import lombok.ToString;
import nl.pim16aap2.animatedarchitecture.core.api.Color;
import nl.pim16aap2.animatedarchitecture.core.api.HighlightedBlockSpawner;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.config.IConfig;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureAttribute;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetriever;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChain;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.text.Text;
import nl.pim16aap2.animatedarchitecture.core.text.TextType;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Command that lists all configured chain anchor pairs of a drawbridge and briefly highlights their anchor blocks for
 * players.
 */
@CustomLog
@ToString(callSuper = true)
public class ListChains extends StructureTargetCommand
{
    public static final CommandDefinition COMMAND_DEFINITION = CommandDefinition.LIST_CHAINS;

    private static final List<Property<?>> REQUIRED_PROPERTIES = List.of(Property.DRAWBRIDGE_CHAINS);
    private static final Duration HIGHLIGHT_DURATION = Duration.ofSeconds(4);

    @ToString.Exclude
    private final HighlightedBlockSpawner highlightedBlockSpawner;

    private final IConfig config;

    @AssistedInject
    ListChains(
        @Assisted ICommandSender commandSender,
        @Assisted StructureRetriever structureRetriever,
        IExecutor executor,
        HighlightedBlockSpawner highlightedBlockSpawner,
        IConfig config)
    {
        super(commandSender, executor, structureRetriever, StructureAttribute.INFO);
        this.highlightedBlockSpawner = highlightedBlockSpawner;
        this.config = config;
    }

    @Override
    public CommandDefinition getCommand()
    {
        return COMMAND_DEFINITION;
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
        final StructureSnapshot snapshot = structure.getSnapshot();
        final DrawbridgeChains chains = snapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
        if (chains == null || chains.isEmpty())
        {
            getCommandSender().sendInfo(
                "commands.chain.list.empty",
                arg -> arg.highlight(snapshot.getNameAndUid())
            );
            return CompletableFuture.completedFuture(null);
        }

        final Text output = getCommandSender().newText();
        output.append(
            localizer.getMessage("commands.chain.list.header"),
            TextType.INFO,
            arg -> arg.highlight(snapshot.getNameAndUid()),
            arg -> arg.highlight(chains.size())
        );

        final List<DrawbridgeChain> chainList = chains.chains();
        for (int idx = 0; idx < chainList.size(); ++idx)
        {
            final int oneBasedIndex = idx + 1;
            final DrawbridgeChain chain = chainList.get(idx);
            final String removeCmd = getCommandSender().formatCommand(
                config.primaryCommandName(),
                "chain remove %d %d",
                snapshot.getUid(),
                oneBasedIndex
            );

            output.append('\n').append(
                localizer.getMessage("commands.chain.list.entry"),
                TextType.INFO,
                arg -> arg.highlight(oneBasedIndex),
                arg -> arg.highlight(formatPos(chain.bridgeAnchor())),
                arg -> arg.highlight(formatPos(chain.fixedAnchor())),
                arg -> arg.clickable(
                    localizer.getMessage("commands.chain.list.entry.remove_button"),
                    removeCmd,
                    localizer.getMessage("commands.chain.list.entry.remove_hint")
                )
            );
        }

        getCommandSender().sendMessage(output);
        highlightChains(snapshot, chainList);
        return CompletableFuture.completedFuture(null);
    }

    private void highlightChains(StructureSnapshot snapshot, List<DrawbridgeChain> chains)
    {
        if (!(getCommandSender() instanceof IPlayer player))
            return;

        try
        {
            executor.runOnMainThread(() ->
            {
                for (final DrawbridgeChain chain : chains)
                {
                    spawnHighlight(player, snapshot, chain.bridgeAnchor(), Color.AQUA);
                    spawnHighlight(player, snapshot, chain.fixedAnchor(), Color.GOLD);
                }
            });
        }
        catch (Exception e)
        {
            log.atError().withCause(e).log(
                "Failed to highlight chain anchors for drawbridge %d", snapshot.getUid());
        }
    }

    private void spawnHighlight(IPlayer player, StructureSnapshot snapshot, Vector3Di pos, Color color)
    {
        highlightedBlockSpawner
            .builder()
            .forPlayer(player)
            .inWorld(snapshot.getWorld())
            .atPosition(pos.x() + 0.5D, pos.y(), pos.z() + 0.5D)
            .withColor(color)
            .forDuration(HIGHLIGHT_DURATION)
            .spawn();
    }

    private static String formatPos(Vector3Di pos)
    {
        return String.format("%d, %d, %d", pos.x(), pos.y(), pos.z());
    }

    /**
     * The factory interface for creating {@link ListChains} commands.
     */
    @AssistedFactory
    interface IFactory
    {
        /**
         * Creates (but does not execute!) a new {@link ListChains} command.
         *
         * @param commandSender
         *     The {@link ICommandSender} requesting the chain list.
         * @param structureRetriever
         *     A {@link StructureRetriever} resolving the target drawbridge.
         * @return See {@link BaseCommand#run()}.
         */
        @SuppressWarnings("NullableProblems")
        ListChains newListChains(ICommandSender commandSender, StructureRetriever structureRetriever);
    }
}
