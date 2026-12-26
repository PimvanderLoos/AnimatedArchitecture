package nl.pim16aap2.animatedarchitecture.core.exceptions;

/**
 * Tool delivery failed because there was no free inventory slot.
 */
public final class ToolInventoryFullException extends RuntimeException
{
    /**
     * Creates a failure that allows a creator to offer another delivery attempt.
     */
    public ToolInventoryFullException()
    {
        super("Cannot give a tool because the inventory is full");
    }
}
