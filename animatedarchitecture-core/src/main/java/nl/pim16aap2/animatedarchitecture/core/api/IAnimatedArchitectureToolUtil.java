package nl.pim16aap2.animatedarchitecture.core.api;

import nl.pim16aap2.animatedarchitecture.core.exceptions.ToolInventoryFullException;
import nl.pim16aap2.animatedarchitecture.core.tooluser.ToolUser;
import org.jetbrains.annotations.CheckReturnValue;

import java.util.concurrent.CompletionStage;

/**
 * Represents a set of utility functions around the tool used by {@link ToolUser}s.
 */
public interface IAnimatedArchitectureToolUtil
{
    /**
     * Gives the current session its tool on the server thread. Complete exceptionally with
     * {@link ToolInventoryFullException} when no inventory slot is available. The session
     * decides whether the player can retry.
     *
     * @param owner The session requesting the tool.
     * @param nameKey
     *     The localization key for name of the tool.
     * @param loreKey
     *     The localization key for lore of the tool.
     * @return Completes after delivery or fails if the session can no longer receive a tool.
     */
    @CheckReturnValue
    CompletionStage<Void> giveToPlayer(ToolUser owner, String nameKey, String loreKey);

    /**
     * Removes this session's tool on the server thread. A replacement session keeps its own tool.
     *
     * @param owner The session being cleaned up.
     * @return Completes once removal has finished or there is nothing to remove.
     */
    @CheckReturnValue
    CompletionStage<Void> removeTool(ToolUser owner);

    /**
     * Checks if a player is currently holding a AnimatedArchitecture tool in their main hand.
     *
     * @param player
     *     The player to check.
     * @return True if they are currently holding a AnimatedArchitecture tool in their main hand.
     */
    boolean isPlayerHoldingTool(IPlayer player);
}
