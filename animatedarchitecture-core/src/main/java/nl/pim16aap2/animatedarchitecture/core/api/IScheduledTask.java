package nl.pim16aap2.animatedarchitecture.core.api;

/**
 * Represents a handle for a specific task scheduled through {@link IExecutor}.
 * <p>
 * Calling {@link #cancel()} cancels any future execution of that scheduled task. Cancellation is safe to repeat; work
 * that is already running may finish.
 */
@FunctionalInterface
public interface IScheduledTask
{
    /**
     * Cancels future execution of this scheduled task.
     * <p>
     * Calling this method more than once has no additional effect.
     */
    void cancel();
}
