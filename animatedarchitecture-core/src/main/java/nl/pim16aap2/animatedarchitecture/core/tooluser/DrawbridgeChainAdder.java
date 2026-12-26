package nl.pim16aap2.animatedarchitecture.core.tooluser;

import com.google.common.flogger.StackSize;
import com.google.errorprone.annotations.concurrent.GuardedBy;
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
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.Drawbridge;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChain;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.text.TextType;
import nl.pim16aap2.animatedarchitecture.core.tooluser.stepexecutor.AsyncStepExecutor;
import nl.pim16aap2.animatedarchitecture.core.util.MathUtil;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * {@link ToolUser} that lets a player attach a chain anchor pair to an existing drawbridge by clicking:
 * <ol>
 *     <li>An anchor block on the drawbridge itself, and</li>
 *     <li>A stationary anchor block outside the drawbridge.</li>
 * </ol>
 */
@CustomLog
@ToString(callSuper = true)
public class DrawbridgeChainAdder extends ToolUser
{
    private final Structure structure;
    @ToString.Exclude
    private final IDrawbridgeChainRenderer drawbridgeChainRenderer;

    @GuardedBy("this")
    private @Nullable Vector3Di bridgeAnchor;

    @AssistedInject
    public DrawbridgeChainAdder(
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
            "tool_user.drawbridge_chain_adder.stick_lore",
            getPlayer().newText().append(
                localizer.getMessage("tool_user.drawbridge_chain_adder.step_bridge"),
                TextType.INFO,
                arg -> arg.highlight(structure.getNameAndUid())
            )
        );
    }

    protected CompletableFuture<Boolean> selectBridgeAnchor(ILocation loc)
    {
        if (!isSameWorld(loc))
            return CompletableFuture.completedFuture(false);

        final Vector3Di pos = loc.getPosition();
        if (!structure.getCuboid().isPosInsideCuboid(pos))
        {
            getPlayer().sendError(
                "tool_user.drawbridge_chain_adder.error.not_on_bridge",
                arg -> arg.highlight(structure.getNameAndUid())
            );
            return CompletableFuture.completedFuture(false);
        }

        return playerHasAccessToLocation(loc)
            .thenApply(hasAccess ->
            {
                if (!hasAccess)
                    return false;

                synchronized (this)
                {
                    bridgeAnchor = pos;
                }
                return true;
            });
    }

    protected CompletableFuture<Boolean> selectFixedAnchor(ILocation loc)
    {
        if (!isSameWorld(loc))
            return CompletableFuture.completedFuture(false);

        final Vector3Di selectedBridge;
        synchronized (this)
        {
            selectedBridge = bridgeAnchor;
        }
        if (selectedBridge == null)
        {
            log.atError().withStackTrace(StackSize.FULL).log("Bridge anchor was null during fixed anchor selection!");
            getPlayer().sendError("constants.error.generic");
            return CompletableFuture.completedFuture(false);
        }

        final DrawbridgeChain candidate = new DrawbridgeChain(selectedBridge, loc.getPosition());
        if (!validateCandidate(structure.getSnapshot(), candidate))
            return CompletableFuture.completedFuture(false);

        return playerHasAccessToLocation(loc)
            .thenCompose(hasAccess ->
                hasAccess ? addChainAndSync(candidate) : CompletableFuture.completedFuture(false));
    }

    private boolean isSameWorld(ILocation loc)
    {
        if (loc.getWorld().equals(structure.getWorld()))
            return true;

        getPlayer().sendError(
            "tool_user.drawbridge_chain_adder.error.world_mismatch",
            arg -> arg.localizedHighlight(structure.getType())
        );
        return false;
    }

    private boolean validateCandidate(StructureSnapshot snapshot, DrawbridgeChain candidate)
    {
        final Vector3Di fixedPos = candidate.fixedAnchor();
        final DrawbridgeChain toggledCandidate = Drawbridge
            .getTogglePositionRotator(snapshot)
            .map(candidate::rotateBridgeAnchor)
            .orElse(null);

        final boolean overlapsBridge = snapshot.getCuboid().isPosInsideCuboid(fixedPos) ||
            (toggledCandidate != null && toggledCandidate.bridgeAnchor().equals(fixedPos));
        if (overlapsBridge)
        {
            getPlayer().sendError(
                "tool_user.drawbridge_chain_adder.error.fixed_anchor_on_bridge",
                arg -> arg.highlight(structure.getNameAndUid())
            );
            return false;
        }

        final double maxDistance = toggledCandidate == null ?
            candidate.distance() :
            Math.max(candidate.distance(), toggledCandidate.distance());
        if (maxDistance > DrawbridgeChain.MAX_CHAIN_DISTANCE)
        {
            getPlayer().sendError(
                "tool_user.drawbridge_chain_adder.error.too_far",
                arg -> arg.highlight(MathUtil.round(DrawbridgeChain.MAX_CHAIN_DISTANCE))
            );
            return false;
        }

        final DrawbridgeChains existing = snapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
        if (existing != null && existing.contains(candidate))
        {
            getPlayer().sendError("tool_user.drawbridge_chain_adder.error.duplicate");
            return false;
        }
        return true;
    }

    private CompletableFuture<Boolean> addChainAndSync(DrawbridgeChain newChain)
    {
        final boolean added = structure.withWriteLock(true, () ->
        {
            final DrawbridgeChains current = structure.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
            final DrawbridgeChains safeCurrent = current == null ? DrawbridgeChains.EMPTY : current;
            if (safeCurrent.contains(newChain))
                return false;

            structure.setPropertyValue(Property.DRAWBRIDGE_CHAINS, safeCurrent.withAdded(newChain));
            return true;
        });

        if (!added)
        {
            getPlayer().sendError("tool_user.drawbridge_chain_adder.error.duplicate");
            return CompletableFuture.completedFuture(true);
        }

        return structure
            .syncData()
            .thenApply(result ->
            {
                if (result == DatabaseManager.ActionResult.SUCCESS)
                {
                    drawbridgeChainRenderer.syncChains(structure.getSnapshot());
                    getPlayer().sendSuccess(
                        "tool_user.drawbridge_chain_adder.success",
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
                log.atError().withCause(ex).log("Failed to sync structure data after adding drawbridge chain.");
                return true;
            });
    }

    @Override
    protected synchronized List<Step> generateSteps()
        throws InstantiationException
    {
        final Step stepBridgeAnchor = stepFactory
            .stepName(localizer, "ADD_DRAWBRIDGE_CHAIN_BRIDGE_ANCHOR")
            .textSupplier(text -> text.append(
                localizer.getMessage("tool_user.drawbridge_chain_adder.step_bridge"),
                TextType.INFO,
                arg -> arg.highlight(structure.getNameAndUid())
            ))
            .stepExecutor(new AsyncStepExecutor<>(ILocation.class, this::selectBridgeAnchor))
            .waitForUserInput(true)
            .construct();

        final Step stepFixedAnchor = stepFactory
            .stepName(localizer, "ADD_DRAWBRIDGE_CHAIN_FIXED_ANCHOR")
            .messageKey("tool_user.drawbridge_chain_adder.step_fixed")
            .stepExecutor(new AsyncStepExecutor<>(ILocation.class, this::selectFixedAnchor))
            .waitForUserInput(true)
            .construct();

        return List.of(stepBridgeAnchor, stepFixedAnchor);
    }

    /**
     * The factory interface for creating {@link DrawbridgeChainAdder} instances.
     */
    @AssistedFactory
    public interface IFactory
    {
        /**
         * Creates a new {@link DrawbridgeChainAdder} session.
         *
         * @param player
         *     The player that will use the tool.
         * @param structure
         *     The drawbridge structure to attach a chain to.
         * @return The created {@link DrawbridgeChainAdder} instance.
         */
        @SuppressWarnings("NullableProblems")
        DrawbridgeChainAdder create(IPlayer player, Structure structure);
    }
}
