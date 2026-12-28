package nl.pim16aap2.animatedarchitecture.core.commands;

import com.google.common.flogger.StackSize;
import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;
import lombok.CustomLog;
import lombok.ToString;
import nl.pim16aap2.animatedarchitecture.core.api.HighlightedBlockSpawner;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.config.IConfig;
import nl.pim16aap2.animatedarchitecture.core.structures.PermissionLevel;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureAttribute;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.PropertyAccessLevel;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.PropertyValuePair;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetriever;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetrieverFactory;
import nl.pim16aap2.animatedarchitecture.core.text.Text;
import nl.pim16aap2.animatedarchitecture.core.text.TextArgument;
import nl.pim16aap2.animatedarchitecture.core.text.TextArgumentFactory;
import nl.pim16aap2.animatedarchitecture.core.text.TextType;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Represents the information command that provides the issuer with more information about the structure.
 */
@ToString(callSuper = true)
@CustomLog
public class Info extends StructureTargetCommand
{
    @ToString.Exclude
    private final HighlightedBlockSpawner glowingBlockSpawner;

    private final IConfig config;

    @AssistedInject
    Info(
        @Assisted ICommandSender commandSender,
        @Assisted StructureRetriever structureRetriever,
        IExecutor executor,
        HighlightedBlockSpawner glowingBlockSpawner,
        IConfig config)
    {
        super(commandSender, executor, structureRetriever, StructureAttribute.INFO);
        this.glowingBlockSpawner = glowingBlockSpawner;
        this.config = config;
    }

    @Override
    public CommandDefinition getCommand()
    {
        return CommandDefinition.INFO;
    }

    @Override
    protected CompletableFuture<?> performAction(Structure structure)
    {
        final StructureSnapshot snapshot = structure.getSnapshot();
        sendInfoMessage(snapshot);

        // A failure to highlight blocks is not critical, so we catch the exception and log it.
        try
        {
            highlightBlocks(snapshot);
        }
        catch (Exception e)
        {
            log.atError().withCause(e).log("Failed to highlight blocks for command sender: %s", getCommandSender());
        }
        return CompletableFuture.completedFuture(null);
    }

    private void decorateHeader(StructureSnapshot structure, Text text)
    {
        text.append(
                localizer.getMessage("commands.info.output.header"),
                TextType.INFO,
                arg -> arg.localizedHighlight(structure),
                arg -> arg.highlight(structure.getNameAndUid()))
            .append('\n');
    }

    private void decoratePrimeOwner(StructureSnapshot structure, Text text)
    {
        final boolean hasCreatorAccess = hasCreatorAccess(structure, getCommandSender());
        final String primeOwner = structure.getPrimeOwner().playerData().getName();

        final Function<TextArgumentFactory, TextArgument> argumentFunction =
            hasCreatorAccess ?
                arg -> arg.highlight(primeOwner) :
                arg -> arg.info(primeOwner);

        text.append(
                localizer.getMessage("commands.info.output.prime_owner"),
                TextType.INFO,
                argumentFunction.apply(text.getTextArgumentFactory()))
            .append('\n');
    }

    private void decorateCurrentPlayerAccess(StructureSnapshot structure, Text text)
    {
        final boolean hasCreatorAccess = hasCreatorAccess(structure, getCommandSender());
        if (hasCreatorAccess)
            return;

        final var player = getCommandSender().getPlayer().orElseThrow();
        final var currentOwner = structure.getOwner(player).orElseThrow();
        final var accessLevel = currentOwner.permission();

        text.append(
                localizer.getMessage("commands.info.output.your_access_level"),
                TextType.INFO,
                arg -> arg.highlight(localizer.getMessage(accessLevel.getTranslationKey())))
            .append('\n');
    }

    /**
     * Decorates the owner of the structure.
     * <p>
     * There are several cases to consider:
     * <ul>
     *     <li>The command sender is the owner of the structure.</li>
     *     <li>The command sender is a co-owner of the structure.</li>
     *     <li>The command sender is not the owner of the structure.</li>
     *     <li>The command sender is not a player</li>
     * </ul>
     *
     * @param structure
     *     The structure to decorate the owner for.
     * @param text
     *     The {@link Text} object to append the owner information to.
     */
    private void decorateOwner(StructureSnapshot structure, Text text)
    {
        // If the command sender is either not a player or the original creator,
        // we only print the line `Creator: <creator>`
        // Otherwise, we print the creator line and the line `Your Access: <access>`
        decoratePrimeOwner(structure, text);
        decorateCurrentPlayerAccess(structure, text);
    }

    private void decorateLocation(StructureSnapshot structure, Text text)
    {
        final Vector3Di min = structure.getMinimum();
        final Vector3Di max = structure.getMaximum();
        text.append(
                localizer.getMessage("commands.info.output.location"),
                TextType.INFO,
                arg -> arg.highlight(String.format("%d %d %d", min.x(), min.y(), min.z())),
                arg -> arg.highlight(String.format("%d %d %d", max.x(), max.y(), max.z())))
            .append('\n');
    }

    private void decorateOpenStatus(StructureSnapshot structure, Text text)
    {
        final Boolean isOpen = structure.getPropertyValue(Property.OPEN_STATUS).value();
        if (isOpen == null)
            return;

        final String localizedOpenStatus =
            localizer.getMessage(isOpen ? "constants.open_status.open" : "constants.open_status.closed");
        final String oppositeLocalizedOpenStatus =
            localizer.getMessage(isOpen ? "constants.open_status.closed" : "constants.open_status.open");

        final String cmd = getCommandSender().formatCommand(
            config.primaryCommandName(),
            "setopenstatus %s %d true",
            oppositeLocalizedOpenStatus,
            structure.getUid()
        );

        final var openStatusArgument = text.getTextArgumentFactory().clickable(
            localizedOpenStatus,
            cmd
        );

        text.append(localizer.getMessage("commands.info.output.open_status"), TextType.INFO, openStatusArgument)
            .append('\n');
    }

    private void decorateOpenDirection(StructureSnapshot structure, Text text)
    {
        final String cmd = getCommandSender().formatCommand(
            config.primaryCommandName(),
            "setopendirection %s %d true",
            localizer.getMessage(structure.getCycledOpenDirection().getLocalizationKey()),
            structure.getUid()
        );

        final var argument = text.getTextArgumentFactory().clickable(
            localizer.getMessage(structure.getOpenDirection().getLocalizationKey()),
            cmd
        );

        text.append(localizer.getMessage("commands.info.output.open_direction"), TextType.INFO, argument).append('\n');
    }

    private void decorateLockedStatus(StructureSnapshot structure, Text text)
    {
        final String localizationKey =
            structure.isLocked() ? "constants.locked_status.locked" : "constants.locked_status.unlocked";

        final String cmd = getCommandSender().formatCommand(
            config.primaryCommandName(),
            "lock %s %d true",
            !structure.isLocked(),
            structure.getUid()
        );

        final var argument = text.getTextArgumentFactory().clickable(
            localizer.getMessage(localizationKey),
            cmd
        );

        text.append(localizer.getMessage("commands.info.output.locked_status"), TextType.INFO, argument).append('\n');
    }

    private void decorateBlocksToMove(StructureSnapshot structure, Text text)
    {
        final var value = structure.getPropertyValue(Property.BLOCKS_TO_MOVE);
        final Integer blocksToMove = value.value();
        if (blocksToMove == null)
            return;

        text.append(
                localizer.getMessage("commands.info.output.blocks_to_move"),
                TextType.INFO,
                arg -> arg.highlight(blocksToMove))
            .append('\n');
    }

    private void decoratePowerBlock(StructureSnapshot structure, Text text)
    {
        final Vector3Di loc = structure.getPowerBlock();
        text.append(
                localizer.getMessage("commands.info.output.power_block_location"),
                TextType.INFO,
                arg -> arg.highlight(String.format("%d %d %d", loc.x(), loc.y(), loc.z())))
            .append('\n');
    }

    private void decorateChains(StructureSnapshot structure, Text text)
    {
        final var value = structure.getPropertyValue(Property.DRAWBRIDGE_CHAINS);
        if (!value.isSet() || value.value() == null)
            return;

        final int chainCount = value.value().size();
        final String cmd = getCommandSender().formatCommand(
            config.primaryCommandName(),
            "chain list %d",
            structure.getUid()
        );
        final var argument = text.getTextArgumentFactory().clickable(
            Integer.toString(chainCount),
            cmd,
            localizer.getMessage("commands.info.output.chains.hint")
        );

        text.append(localizer.getMessage("commands.info.output.chains"), TextType.INFO, argument).append('\n');
    }

    /**
     * Decorates a property of the structure.
     *
     * @param text
     *     The {@link Text} object to append the property to.
     * @param propertyValuePair
     *     The property-value pair to decorate.
     */
    // TODO: Remove this placeholder method and implement a decorator pattern for properties.
    private void decorateProperty(Text text, PropertyValuePair<?> propertyValuePair)
    {
        // These properties are handled separately.
        if (propertyValuePair.property().equals(Property.OPEN_STATUS) ||
            propertyValuePair.property().equals(Property.BLOCKS_TO_MOVE) ||
            propertyValuePair.property().equals(Property.DRAWBRIDGE_CHAINS))
            return;

        text.append(
                propertyValuePair.property().getFullKey() + ": {0}",
                TextType.INFO,
                arg -> arg.highlight(Objects.toString(propertyValuePair.propertyValue())))
            .append('\n');
    }

    /**
     * Decorates the properties of the structure.
     * <p>
     * The properties that are handled separately are ignored (i.e. {@link Property#OPEN_STATUS},
     * {@link Property#BLOCKS_TO_MOVE}, and {@link Property#DRAWBRIDGE_CHAINS}).
     *
     * @param structure
     *     The structure to decorate the properties for.
     * @param text
     *     The {@link Text} object to append the properties to.
     */
    private void decorateProperties(StructureSnapshot structure, Text text)
    {
        final boolean isAdmin =
            getCommandSender()
                .getPlayer()
                .flatMap(structure::getOwner)
                .map(owner -> owner.permission().isLowerThanOrEquals(PermissionLevel.ADMIN))
                .orElse(false);

        final Predicate<Property<?>> accessChecker = isAdmin ?
            property -> property.adminHasAccessLevel(PropertyAccessLevel.READ) :
            property -> property.userHasAccessLevel(PropertyAccessLevel.READ);

        structure
            .getPropertyContainerSnapshot()
            .stream()
            .filter(entry -> accessChecker.test(entry.property()))
            .forEach(entry -> decorateProperty(text, entry));
    }

    // TODO: Implement a decorator pattern properties.
    protected void sendInfoMessage(StructureSnapshot structure)
    {
        final Text output = getCommandSender().newText();

        decorateHeader(structure, output);
        decorateOwner(structure, output);
        decorateLocation(structure, output);
        decorateOpenStatus(structure, output);
        decorateOpenDirection(structure, output);
        decorateLockedStatus(structure, output);
        decorateBlocksToMove(structure, output);
        decoratePowerBlock(structure, output);
        decorateChains(structure, output);

        decorateProperties(structure, output);

        getCommandSender().sendMessage(output);
    }

    protected void highlightBlocks(StructureSnapshot structure)
    {
        if (!(getCommandSender() instanceof IPlayer player))
        {
            // Most parts of the command can be handled for any type of command sender, so this is not an error.
            log.atTrace().withStackTrace(StackSize.FULL).log(
                "Not highlighting blocks for non-player command sender '%s'.",
                getCommandSender()
            );
            return;
        }
        glowingBlockSpawner.spawnHighlightedBlocks(structure, player, Duration.ofSeconds(3));
    }

    /**
     * Checks if the command sender has creator access to the structure.
     * <p>
     * A command sender has creator access if:
     * <ul>
     *     <li>The command sender is a player and the prime creator of the structure.</li>
     *     <li>The command sender is not a player (i.e. the server/command block.)</li>
     * <ul>
     *
     * @param structure
     *     The structure to check against.
     * @param commandSender
     *     The command sender to check against.
     * @return {@code true} if the command sender has creator access to the structure.
     */
    static boolean hasCreatorAccess(StructureSnapshot structure, ICommandSender commandSender)
    {
        return commandSender
            .getPlayer()
            .map(player -> structure.getPrimeOwner().matches(player))
            .orElse(true);
    }

    /**
     * The factory interface for creating {@link Info} commands.
     */
    @AssistedFactory
    interface IFactory
    {
        /**
         * Creates (but does not execute!) a new {@link Info} command.
         *
         * @param commandSender
         *     The {@link ICommandSender} responsible for retrieving the structure info and the receiver of the
         *     structure's information.
         * @param structureRetriever
         *     A {@link StructureRetrieverFactory} representing the {@link Structure} for which the information will be
         *     retrieved.
         * @return See {@link BaseCommand#run()}.
         */
        @SuppressWarnings("NullableProblems")
        Info newInfo(ICommandSender commandSender, StructureRetriever structureRetriever);
    }
}
