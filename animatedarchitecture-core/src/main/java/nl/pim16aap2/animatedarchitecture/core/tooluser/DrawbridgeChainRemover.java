package nl.pim16aap2.animatedarchitecture.core.tooluser;

import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;
import lombok.CustomLog;
import lombok.ToString;
import nl.pim16aap2.animatedarchitecture.core.api.IDrawbridgeChainRenderer;
import nl.pim16aap2.animatedarchitecture.core.api.ILocation;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.managers.DatabaseManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.text.TextType;
import nl.pim16aap2.animatedarchitecture.core.tooluser.stepexecutor.AsyncStepExecutor;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * {@link ToolUser} that lets a player remove a chain anchor pair from a drawbridge by clicking either of its two anchor
 * blocks with the tool stick.
 */
@CustomLog
@ToString(callSuper = true)
public class DrawbridgeChainRemover extends ToolUser
{
    private final Structure structure;
    @ToString.Exclude
    private final IDrawbridgeChainRenderer drawbridgeChainRenderer;

    @AssistedInject
    public DrawbridgeChainRemover(
        ToolUser.Context context,
        IDrawbridgeChainRenderer drawbridgeChainRenderer,
        @Assisted IPlayer player,
        @Assisted Structure structure)
    {
        super(context, player);
        this.structure = structure;
        this.drawbridgeChainRenderer = drawbridgeChainRenderer;

        init();
    }

    @Override
    protected CompletableFuture<Void> prepareSession()
    {
        return giveTool(
            "tool_user.base.stick_name",
            "tool_user.drawbridge_chain_remover.stick_lore",
            getPlayer().newText().append(
                localizer.getMessage("tool_user.drawbridge_chain_remover.init"),
                TextType.INFO,
                arg -> arg.highlight(structure.getNameAndUid())
            )
        );
    }

    protected CompletableFuture<Boolean> selectAnchor(ILocation loc)
    {
        if (!loc.getWorld().equals(structure.getWorld()))
        {
            getPlayer().sendError(
                "tool_user.drawbridge_chain_remover.error.world_mismatch",
                arg -> arg.localizedHighlight(structure.getType())
            );
            return CompletableFuture.completedFuture(false);
        }

        final Vector3Di pos = loc.getPosition();
        final int removedOneBasedIndex = structure.withWriteLock(true, () ->
        {
            final DrawbridgeChains current = structure.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
            if (current == null || current.isEmpty())
                return -1;

            final int idx = current.findIndexMatchingAnchor(pos);
            if (idx < 0)
                return -1;

            structure.setPropertyValue(Property.DRAWBRIDGE_CHAINS, current.withRemovedAt(idx));
            return idx + 1;
        });

        if (removedOneBasedIndex < 0)
        {
            getPlayer().sendError(
                "tool_user.drawbridge_chain_remover.error.no_chain_at_location",
                arg -> arg.highlight(structure.getNameAndUid())
            );
            return CompletableFuture.completedFuture(false);
        }

        return structure
            .syncData()
            .thenApply(result ->
            {
                if (result == DatabaseManager.ActionResult.SUCCESS)
                {
                    drawbridgeChainRenderer.syncChains(structure.getSnapshot());
                    getPlayer().sendSuccess(
                        "tool_user.drawbridge_chain_remover.success",
                        arg -> arg.highlight(removedOneBasedIndex),
                        arg -> arg.highlight(structure.getNameAndUid())
                    );
                }
                else
                {
                    getPlayer().sendError("constants.error.generic");
                }
                return true;
            })
            .exceptionally(ex ->
            {
                getPlayer().sendError("constants.error.generic");
                log.atError().withCause(ex).log("Failed to sync structure data after removing drawbridge chain.");
                return true;
            });
    }

    @Override
    protected synchronized List<Step> generateSteps()
        throws InstantiationException
    {
        final Step stepSelect = stepFactory
            .stepName(localizer, "REMOVE_DRAWBRIDGE_CHAIN_SELECT")
            .textSupplier(text -> text.append(
                localizer.getMessage("tool_user.drawbridge_chain_remover.init"),
                TextType.INFO,
                arg -> arg.highlight(structure.getNameAndUid())
            ))
            .stepExecutor(new AsyncStepExecutor<>(ILocation.class, this::selectAnchor))
            .waitForUserInput(true)
            .construct();

        return List.of(stepSelect);
    }

    /**
     * The factory interface for creating {@link DrawbridgeChainRemover} instances.
     */
    @AssistedFactory
    public interface IFactory
    {
        /**
         * Creates a new {@link DrawbridgeChainRemover} session.
         *
         * @param player
         *     The player that will use the tool.
         * @param structure
         *     The drawbridge structure to remove a chain from.
         * @return The created {@link DrawbridgeChainRemover} instance.
         */
        @SuppressWarnings("NullableProblems")
        DrawbridgeChainRemover create(IPlayer player, Structure structure);
    }
}
