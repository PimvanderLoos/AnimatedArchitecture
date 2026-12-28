package nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge;

import com.google.errorprone.annotations.CheckReturnValue;
import nl.pim16aap2.animatedarchitecture.core.util.Util;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.jetbrains.annotations.Contract;

import java.util.function.UnaryOperator;

/**
 * Represents a decorative chain attached between a block on a drawbridge and a fixed anchor block.
 * <p>
 * The {@code bridgeAnchor} is stored in the drawbridge's current world-space block coordinates and rotates with the
 * drawbridge whenever it toggles. The {@code fixedAnchor} stays stationary in the world.
 *
 * @param bridgeAnchor
 *     The current block position on the drawbridge to which the chain is attached.
 * @param fixedAnchor
 *     The stationary block position in the world to which the other end of the chain is attached.
 */
public record DrawbridgeChain(Vector3Di bridgeAnchor, Vector3Di fixedAnchor)
{
    /**
     * The maximum allowed Euclidean distance (in blocks) between the two anchors of a drawbridge chain.
     */
    public static final double MAX_CHAIN_DISTANCE = 64.0D;

    public DrawbridgeChain
    {
        Util.requireNonNull(bridgeAnchor, "Bridge anchor");
        Util.requireNonNull(fixedAnchor, "Fixed anchor");
    }

    /**
     * Returns a copy of this chain with its bridge anchor transformed by the provided rotator.
     *
     * @param rotator
     *     The transformation to apply to {@link #bridgeAnchor()}.
     * @return A new {@link DrawbridgeChain} with the rotated bridge anchor and the same fixed anchor.
     */
    @CheckReturnValue
    @Contract(pure = true)
    public DrawbridgeChain rotateBridgeAnchor(UnaryOperator<Vector3Di> rotator)
    {
        return new DrawbridgeChain(rotator.apply(bridgeAnchor), fixedAnchor);
    }

    /**
     * Checks whether the given block position matches either endpoint of this chain.
     *
     * @param position
     *     The block position to check.
     * @return {@code true} if {@code position} equals {@link #bridgeAnchor()} or {@link #fixedAnchor()}.
     */
    @CheckReturnValue
    @Contract(pure = true)
    public boolean matchesAnchor(Vector3Di position)
    {
        return bridgeAnchor.equals(position) || fixedAnchor.equals(position);
    }

    /**
     * Calculates the Euclidean distance in blocks between {@link #bridgeAnchor()} and {@link #fixedAnchor()}.
     *
     * @return The Euclidean distance between the two anchor blocks.
     */
    @CheckReturnValue
    @Contract(pure = true)
    public double distance()
    {
        return bridgeAnchor.getDistance(fixedAnchor);
    }
}
