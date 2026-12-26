package nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge;

import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.google.errorprone.annotations.CheckReturnValue;
import nl.pim16aap2.animatedarchitecture.core.util.Util;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Immutable collection of {@link DrawbridgeChain} attachments stored on a drawbridge structure.
 *
 * @param chains
 *     The ordered, immutable list of chains attached to the drawbridge.
 */
public record DrawbridgeChains(List<DrawbridgeChain> chains)
{
    /**
     * Shared empty instance containing no chains.
     */
    public static final DrawbridgeChains EMPTY = new DrawbridgeChains(List.of());

    public DrawbridgeChains(@Nullable List<DrawbridgeChain> chains)
    {
        this.chains = chains == null ? List.of() : List.copyOf(chains);
    }

    /**
     * Deserialization entry point for FastJSON2.
     * <p>
     * Handles both direct {@link DrawbridgeChain} elements and intermediate {@link JSONObject} entries produced when
     * deserializing nested property containers.
     *
     * @param rawChains
     *     The raw list parsed from the {@code chains} JSON array.
     * @return An immutable {@link DrawbridgeChains} instance.
     */
    @JSONCreator
    public static DrawbridgeChains fromJson(@JSONField(name = "chains") @Nullable List<?> rawChains)
    {
        if (rawChains == null || rawChains.isEmpty())
            return EMPTY;

        final List<DrawbridgeChain> parsed = new ArrayList<>(rawChains.size());
        for (final Object entry : rawChains)
        {
            if (entry instanceof DrawbridgeChain chain)
            {
                parsed.add(chain);
            }
            else if (entry instanceof JSONObject jsonObject)
            {
                final Vector3Di bridgeAnchor = jsonObject.getObject("bridgeAnchor", Vector3Di.class);
                final Vector3Di fixedAnchor = jsonObject.getObject("fixedAnchor", Vector3Di.class);
                parsed.add(new DrawbridgeChain(
                    Util.requireNonNull(bridgeAnchor, "Bridge anchor"),
                    Util.requireNonNull(fixedAnchor, "Fixed anchor")
                ));
            }
            else
            {
                throw new IllegalArgumentException("Unexpected drawbridge chain JSON entry: " + entry);
            }
        }
        return new DrawbridgeChains(parsed);
    }

    /**
     * Checks whether this collection contains no chains.
     *
     * @return {@code true} if there are no chains.
     */
    @JSONField(serialize = false)
    @CheckReturnValue
    @Contract(pure = true)
    public boolean isEmpty()
    {
        return chains.isEmpty();
    }

    /**
     * Gets the number of chains in this collection.
     *
     * @return The number of chains.
     */
    @CheckReturnValue
    @Contract(pure = true)
    public int size()
    {
        return chains.size();
    }

    /**
     * Checks whether an identical chain pair already exists in this collection.
     *
     * @param chain
     *     The chain pair to look for.
     * @return {@code true} if an equal chain pair is present.
     */
    @CheckReturnValue
    @Contract(pure = true)
    public boolean contains(DrawbridgeChain chain)
    {
        return chains.contains(chain);
    }

    /**
     * Finds the 0-based index of the first chain whose bridge anchor or fixed anchor equals {@code position}.
     *
     * @param position
     *     The block position to match.
     * @return The 0-based index of the first matching chain, or {@code -1} if none matches.
     */
    @CheckReturnValue
    @Contract(pure = true)
    public int findIndexMatchingAnchor(Vector3Di position)
    {
        for (int idx = 0; idx < chains.size(); ++idx)
        {
            if (chains.get(idx).matchesAnchor(position))
                return idx;
        }
        return -1;
    }

    /**
     * Returns a new {@link DrawbridgeChains} with {@code chain} appended.
     *
     * @param chain
     *     The chain to append.
     * @return A new {@link DrawbridgeChains} containing all existing chains followed by {@code chain}.
     */
    @CheckReturnValue
    @Contract(pure = true)
    public DrawbridgeChains withAdded(DrawbridgeChain chain)
    {
        final List<DrawbridgeChain> updated = new ArrayList<>(chains.size() + 1);
        updated.addAll(chains);
        updated.add(chain);
        return new DrawbridgeChains(updated);
    }

    /**
     * Returns a new {@link DrawbridgeChains} with the chain at {@code index} removed.
     *
     * @param index
     *     The 0-based index to remove.
     * @return A new {@link DrawbridgeChains} without the element at {@code index}.
     * @throws IndexOutOfBoundsException
     *     If {@code index} is out of bounds.
     */
    @CheckReturnValue
    @Contract(pure = true)
    public DrawbridgeChains withRemovedAt(int index)
    {
        if (index < 0 || index >= chains.size())
            throw new IndexOutOfBoundsException(
                "Chain index " + index + " out of bounds for size " + chains.size());

        if (chains.size() == 1)
            return EMPTY;

        final List<DrawbridgeChain> updated = new ArrayList<>(chains);
        updated.remove(index);
        return new DrawbridgeChains(updated);
    }

    /**
     * Returns a new {@link DrawbridgeChains} with every chain's bridge anchor transformed by {@code rotator}.
     *
     * @param rotator
     *     The transformation to apply to each chain's bridge anchor.
     * @return A new {@link DrawbridgeChains} with rotated bridge anchors, or {@code this} if empty.
     */
    @CheckReturnValue
    @Contract(pure = true)
    public DrawbridgeChains rotateBridgeAnchors(UnaryOperator<Vector3Di> rotator)
    {
        if (chains.isEmpty())
            return this;

        return new DrawbridgeChains(chains.stream().map(chain -> chain.rotateBridgeAnchor(rotator)).toList());
    }
}
