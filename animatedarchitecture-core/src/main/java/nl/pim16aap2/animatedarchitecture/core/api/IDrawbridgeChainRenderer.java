package nl.pim16aap2.animatedarchitecture.core.api;

import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;

/**
 * Platform-facing renderer responsible for synchronizing decorative drawbridge chain visuals with structure state.
 * <p>
 * Implementations keep non-persistent visual entities in sync when drawbridge chains are added, removed, or when the
 * drawbridge open status changes outside of an animation.
 */
public interface IDrawbridgeChainRenderer
{
    /**
     * No-op implementation for platforms or tests that do not render drawbridge chains.
     */
    IDrawbridgeChainRenderer NO_OP = snapshot ->
    {
    };

    /**
     * Synchronizes the rendered chains for the given structure snapshot with the world.
     * <p>
     * Implementations should display chains when the structure is an open drawbridge with configured chains in loaded
     * chunks, and remove any displayed chains otherwise.
     *
     * @param snapshot
     *     The immutable snapshot of the structure whose chains should be synchronized.
     */
    void syncChains(StructureSnapshot snapshot);
}
