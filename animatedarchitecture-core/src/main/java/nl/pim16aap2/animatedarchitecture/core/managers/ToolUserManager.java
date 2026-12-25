package nl.pim16aap2.animatedarchitecture.core.managers;

import com.google.common.flogger.StackSize;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import lombok.CustomLog;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.api.IScheduledTask;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.Restartable;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.tooluser.ToolUser;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Represents a class that manages {@link ToolUser}s.
 */
@Singleton
@CustomLog
public final class ToolUserManager extends Restartable
{
    private final Map<UUID, ToolUserEntry> toolUsers = new ConcurrentHashMap<>();
    private final IExecutor executor;

    @Inject
    ToolUserManager(
        RestartableHolder holder,
        IExecutor executor)
    {
        super(holder);
        this.executor = executor;
    }

    /**
     * Registers a {@link ToolUser} for a player.
     *
     * @param toolUser
     *     The {@link ToolUser} to register.
     */
    public void registerToolUser(ToolUser toolUser)
    {
        final @Nullable ToolUserEntry replaced =
            toolUsers.put(toolUser.getPlayer().getUUID(), new ToolUserEntry(toolUser, null));

        if (replaced != null)
        {
            log.atInfo().log("Aborting previous ToolUser for user: %s (%s) because a new ToolUser was initiated!",
                toolUser.getPlayer().getName(), toolUser.getPlayer().getUUID());
            abortEntry(replaced);
        }
    }

    /**
     * Checks if a player is currently a tool user. See {@link #isToolUser(UUID)}.
     *
     * @param player
     *     The player to check.
     * @return True if the player is a tool user.
     */
    @SuppressWarnings("unused")
    public boolean isToolUser(IPlayer player)
    {
        return isToolUser(player.getUUID());
    }

    /**
     * Checks if a player is currently a tool user. A player is a tool user if they have an active {@link ToolUser}
     * process.
     *
     * @param uuid
     *     The UUID of the player to check.
     * @return True if the player is a tool user.
     */
    public boolean isToolUser(UUID uuid)
    {
        return toolUsers.containsKey(uuid);
    }

    /**
     * Gets the {@link ToolUser} for a player. See {@link #getToolUser(UUID)}.
     *
     * @param player
     *     The player to get the {@link ToolUser} for.
     * @return The {@link ToolUser} for the player, if they are a tool user. Otherwise, an empty {@link Optional}.
     */
    @SuppressWarnings("unused")
    public Optional<ToolUser> getToolUser(IPlayer player)
    {
        return getToolUser(player.getUUID());
    }

    /**
     * Gets the {@link ToolUser} for a player.
     *
     * @param uuid
     *     The UUID of the player.
     * @return The {@link ToolUser} for the player, if they are a tool user. Otherwise, an empty {@link Optional}.
     */
    public Optional<ToolUser> getToolUser(UUID uuid)
    {
        return Optional.ofNullable(toolUsers.get(uuid)).map(ToolUserEntry::toolUser);
    }

    /**
     * Cancels an active tool user process for a player.
     *
     * @param player
     *     The player whose tool user process to cancel.
     * @return True if a process was cancelled.
     */
    public boolean cancelToolUser(IPlayer player)
    {
        return cancelToolUser(player.getUUID());
    }

    /**
     * Cancels an active tool user process for a player.
     *
     * @param uuid
     *     The UUID of the player whose tool user process to cancel.
     * @return True if a process was cancelled.
     */
    public boolean cancelToolUser(UUID uuid)
    {
        final @Nullable ToolUserEntry removed = toolUsers.remove(uuid);
        if (removed == null)
            return false;
        cancelTimeoutTask(removed.timeoutTask());
        removed.toolUser().abort();
        return true;
    }

    @Override
    public void shutDown()
    {
        for (final UUID uuid : List.copyOf(toolUsers.keySet()))
        {
            final @Nullable ToolUserEntry removed = toolUsers.remove(uuid);
            if (removed != null)
                abortEntry(removed);
        }

        if (!toolUsers.isEmpty())
        {
            log.atError().withStackTrace(StackSize.FULL).log("Failed to properly remove ToolUsers!");
            toolUsers.forEach((uuid, entry) ->
            {
                log.atError().log("Failed to abort ToolUser for user: %s", uuid);
                cancelTimeoutTask(entry.timeoutTask());
            });
            toolUsers.clear();
        }
    }

    /**
     * Starts a timer for a {@link ToolUser}. After the provided number of milliseconds have passed, the
     * {@link ToolUser} will be aborted if it is still registered.
     *
     * @param toolUser
     *     The {@link ToolUser} for which to start the timer.
     * @param time
     *     The amount of time (in milliseconds).
     */
    public void startToolUser(ToolUser toolUser, int time)
    {
        // Initial tool delivery can fail and abort the session before the command starts its timer.
        if (!toolUser.isActive())
            return;

        final UUID playerUuid = toolUser.getPlayer().getUUID();
        final @Nullable ToolUserEntry existing = toolUsers.get(playerUuid);
        if (existing == null || existing.toolUser() != toolUser) //NOPMD - Intentional reference comparison
        {
            if (toolUser.isActive())
                log.atDebug().log(
                    "Skipping timer start for ToolUser %s because it is no longer the active registration.",
                    toolUser
                );
            return;
        }

        if (existing.timeoutTask() != null)
        {
            log.atError().withStackTrace(StackSize.FULL).log(
                "Trying to create a timer for a tool user even though it already has one! Aborting...");
            abortToolUser(toolUser);
            return;
        }

        final IScheduledTask timeoutTask = executor.runSyncLater(() -> handleTimeout(toolUser), time);

        final AtomicBoolean attached = new AtomicBoolean(false);
        final AtomicBoolean alreadyHasTimer = new AtomicBoolean(false);
        toolUsers.computeIfPresent(playerUuid, (uuid, entry) ->
        {
            if (entry.toolUser() != toolUser) //NOPMD - Intentional reference comparison
                return entry;

            if (entry.timeoutTask() != null)
            {
                alreadyHasTimer.set(true);
                return entry;
            }

            attached.set(true);
            return new ToolUserEntry(toolUser, timeoutTask);
        });

        if (!attached.get())
        {
            timeoutTask.cancel();
            if (alreadyHasTimer.get())
            {
                log.atError().withStackTrace(StackSize.FULL).log(
                    "Trying to create a timer for a tool user even though it already has one! Aborting...");
                abortToolUser(toolUser);
            }
        }
    }

    /**
     * Stops and removes a player (defined by their {@link UUID}) if it is currently active. "Stop" here means that it
     * will make sure to properly clean up the {@link ToolUser}.
     * <p>
     * If no {@link ToolUser} is active for the given player, nothing happens.
     *
     * @param playerUUID
     *     The {@link UUID} of the player whose {@link ToolUser} to stop and remove.
     */
    public void abortToolUser(UUID playerUUID)
    {
        abortEntry(toolUsers.remove(playerUUID));
    }

    /**
     * Stops and removes a {@link ToolUser}. "Stop" here means that it will make sure to properly clean up the
     * {@link ToolUser}.
     *
     * @param toolUser
     *     The {@link ToolUser} to stop and remove.
     */
    public void abortToolUser(ToolUser toolUser)
    {
        final @Nullable ToolUserEntry removedEntry = removeMatchingEntry(toolUser);
        if (removedEntry == null)
            abortEntry(toolUser, null);
        else
            abortEntry(removedEntry);
    }

    private void handleTimeout(ToolUser toolUser)
    {
        final @Nullable ToolUserEntry removed = removeMatchingEntry(toolUser);
        if (removed == null)
            return;

        cancelTimeoutTask(removed.timeoutTask());
        if (!toolUser.isActive())
            return;

        toolUser.getPlayer().sendError("creator.base.error.timed_out");
        toolUser.abort();
    }

    private @Nullable ToolUserEntry removeMatchingEntry(ToolUser toolUser)
    {
        final AtomicReference<@Nullable ToolUserEntry> removed = new AtomicReference<>();
        toolUsers.computeIfPresent(toolUser.getPlayer().getUUID(), (uuid, entry) ->
        {
            // Make sure we remove the specific ToolUser instance we want to remove, and not some other
            // ToolUser that might have been registered in the meantime.
            if (entry.toolUser() != toolUser) //NOPMD - Intentional reference comparison
                return entry;

            removed.set(entry);
            return null;
        });
        return removed.get();
    }

    /**
     * Aborts a {@link ToolUserEntry}.
     * <p>
     * See {@link #abortEntry(ToolUser, IScheduledTask)}.
     *
     * @param entry
     *     The {@link ToolUserEntry} to abort. If the entry is null, nothing happens.
     */
    private void abortEntry(@Nullable ToolUserEntry entry)
    {
        if (entry == null)
            return;
        abortEntry(entry.toolUser(), entry.timeoutTask());
    }

    /**
     * Aborts a {@link ToolUser} process.
     * <p>
     * If the {@link ToolUser} is active, the player will be notified that the process was cancelled and the process
     * will be aborted.
     * <p>
     * If a scheduled timeout task is provided, it will be cancelled.
     *
     * @param toolUser
     *     The {@link ToolUser} to abort.
     * @param timeoutTask
     *     The scheduled timeout task to cancel.
     */
    private void abortEntry(ToolUser toolUser, @Nullable IScheduledTask timeoutTask)
    {
        cancelTimeoutTask(timeoutTask);

        if (!toolUser.isActive())
            return;

        toolUser.getPlayer().sendError("creator.base.error.creation_cancelled");
        toolUser.abort();
    }

    private static void cancelTimeoutTask(@Nullable IScheduledTask timeoutTask)
    {
        if (timeoutTask != null)
            timeoutTask.cancel();
    }

    private record ToolUserEntry(ToolUser toolUser, @Nullable IScheduledTask timeoutTask)
    {
    }
}
