package nl.pim16aap2.animatedarchitecture.core.commands;

import com.google.errorprone.annotations.CheckReturnValue;
import lombok.CustomLog;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.ExtensionMethod;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.exceptions.CommandExecutionException;
import nl.pim16aap2.animatedarchitecture.core.exceptions.NoStructuresForCommandException;
import nl.pim16aap2.animatedarchitecture.core.exceptions.NonPlayerExecutingPlayerCommandException;
import nl.pim16aap2.animatedarchitecture.core.exceptions.PlayerExecutingNonPlayerCommandException;
import nl.pim16aap2.animatedarchitecture.core.localization.PersonalizedLocalizer;
import nl.pim16aap2.animatedarchitecture.core.structures.PermissionLevel;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureAttribute;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetriever;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetrieverFactory;
import nl.pim16aap2.animatedarchitecture.core.util.CompletableFutureExtensions;
import nl.pim16aap2.animatedarchitecture.core.util.Constants;
import nl.pim16aap2.animatedarchitecture.core.util.Util;
import org.jetbrains.annotations.VisibleForTesting;
import org.jspecify.annotations.Nullable;
import org.slf4j.event.Level;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Represents the base AnimatedArchitecture command.
 * <p>
 * This handles all the basics shared by all commands and contains some utility methods for common actions.
 */
@ToString
@CustomLog
@ExtensionMethod(CompletableFutureExtensions.class)
public abstract class BaseCommand
{
    /**
     * The entity (e.g. player, server, or command block) that initiated the command.
     * <p>
     * This is the entity that is held responsible for the command (i.e. their permissions are checked, and they will
     * receive error/success/information messages when applicable).
     */
    @Getter
    private final ICommandSender commandSender;

    @ToString.Exclude
    protected final IExecutor executor;

    protected final PersonalizedLocalizer localizer;

    protected BaseCommand(
        ICommandSender commandSender,
        IExecutor executor)
    {
        this.commandSender = commandSender;
        this.executor = executor;
        this.localizer = commandSender.getPersonalizedLocalizer();
    }

    /**
     * Gets the {@link CommandDefinition} that contains the definition of this {@link BaseCommand}.
     *
     * @return The {@link CommandDefinition} that contains the definition of this {@link BaseCommand}.
     */
    public abstract CommandDefinition getCommand();

    /**
     * Checks if the input is valid before starting any potentially expensive tasks.
     */
    protected void validateInput()
    {
    }

    /**
     * Checks if the {@link #commandSender} has access to a given {@link StructureAttribute} for a given structure.
     *
     * @param structure
     *     The structure to check.
     * @param structureAttribute
     *     The {@link StructureAttribute} to check.
     * @param hasBypassPermission
     *     Whether the {@link #commandSender} has bypass permission or not.
     * @return True if the command sender has access to the provided attribute for the given structure.
     */
    protected boolean hasAccessToAttribute(
        Structure structure,
        StructureAttribute structureAttribute,
        boolean hasBypassPermission)
    {
        if (hasBypassPermission || !commandSender.isPlayer())
            return true;

        return commandSender.getPlayer()
            .flatMap(structure::getOwner)
            .map(doorOwner -> structureAttribute.canAccessWith(doorOwner.permission()))
            .orElse(false);
    }

    /**
     * Checks if this {@link BaseCommand} is available for {@link IPlayer}s.
     *
     * @return True if an {@link IPlayer} can execute this command.
     */
    protected boolean availableForPlayers()
    {
        return true;
    }

    /**
     * Checks if this {@link BaseCommand} is available for non-{@link IPlayer}s (e.g. the server).
     *
     * @return True if a non-{@link IPlayer} can execute this command.
     */
    protected boolean availableForNonPlayers()
    {
        return true;
    }

    /**
     * Handles an exception that occurred while running {@link #runWithRawResult()}.
     *
     * @param throwable
     *     The exception that occurred.
     * @param <T>
     *     The type of the return value.
     * @return null
     */
    @VisibleForTesting
    @SuppressWarnings("TypeParameterUnusedInFormals") // We return null always, so it's safe.
    final @Nullable <T> T handleRunException(Throwable throwable)
    {
        final boolean shouldInformUser = shouldInformUser(throwable);

        // If the user has not been informed about the issue, it's a severe issue.
        final Level level;
        if (shouldInformUser)
            level = Level.ERROR;
        else
            level = Level.DEBUG;

        log.at(level).withCause(throwable).log("Failed to execute command: %s", this);
        if (shouldInformUser && commandSender.isPlayer())
            sendGenericErrorMessage();

        return null;
    }

    /**
     * Executes the command with the default timeout. Logs failures and informs the sender when needed.
     *
     * @return A stage that completes normally after execution or failure handling.
     */
    @CheckReturnValue
    public final CompletionStage<?> run()
    {
        return runWithRawResult().exceptionally(this::handleRunException);
    }

    /**
     * Checks if the user should be informed about the exception.
     *
     * @param throwable
     *     The exception to check.
     * @return True if the user should be informed about the exception.
     */
    static boolean shouldInformUser(Throwable throwable)
    {
        final Throwable rootCause = Util.getRootCause(throwable);
        if (rootCause instanceof CommandExecutionException commandExecutionException)
        {
            return !commandExecutionException.isUserInformed();
        }

        return true;
    }

    /**
     * Executes the command with a timeout.
     * <p>
     * This method does not handle exceptions. This is useful if you want to handle exceptions yourself.
     *
     * @param timeout
     *     The timeout.
     * @param timeUnit
     *     The time unit of the timeout.
     * @return A read-only view of the execution, including failures and timeouts. A timeout does not cancel
     * work already in progress.
     */
    @CheckReturnValue
    public final CompletionStage<?> runWithRawResult(int timeout, TimeUnit timeUnit)
    {
        return CompletableFuture.completedFuture(null)
            .thenComposeAsync(ignored -> runWithRawResult0(), executor.getVirtualExecutor())
            .orTimeout(timeout, timeUnit)
            .minimalCompletionStage();
    }

    /**
     * Executes the command with the default processing timeout plus time reserved for structure selection.
     * <p>
     * This method is the same as {@link #run()}, but it does not handle exceptions. This is useful if you want to
     * handle exceptions yourself.
     *
     * @return The result of the execution.
     */
    @CheckReturnValue
    public final CompletionStage<?> runWithRawResult()
    {
        return runWithRawResult(getDefaultTimeoutSeconds(), TimeUnit.SECONDS);
    }

    int getDefaultTimeoutSeconds()
    {
        return Constants.COMMAND_EXECUTION_TIMEOUT_SECONDS;
    }

    private CompletableFuture<?> runWithRawResult0()
    {
        log();

        validateInput();

        final Supplier<String> exceptionContext = () -> String.format("Execute command: %s", this);

        final boolean isPlayer = commandSender instanceof IPlayer;
        if (isPlayer && !availableForPlayers())
        {
            log.atDebug().log("Command not allowed for players: %s", this);
            commandSender.sendError("commands.base.error.no_permission_for_command");
            return CompletableFuture
                .failedFuture(new PlayerExecutingNonPlayerCommandException(true))
                .withExceptionContext(exceptionContext);
        }
        if (!isPlayer && !availableForNonPlayers())
        {
            log.atDebug().log("Command not allowed for non-players: %s", this);
            commandSender.sendError("commands.base.error.only_available_for_players");
            return CompletableFuture
                .failedFuture(new NonPlayerExecutingPlayerCommandException(true))
                .withExceptionContext(exceptionContext);
        }

        return startExecution()
            .withExceptionContext(exceptionContext);
    }

    protected final void sendGenericErrorMessage()
    {
        commandSender.sendError("commands.base.error.generic");
    }

    /**
     * Starts the execution of this command. It performs the permission check (See {@link #hasPermission()}) and runs
     * {@link #executeCommand(PermissionsStatus)} if the {@link ICommandSender} has access to either the user or the
     * admin permission.
     */
    protected final CompletableFuture<?> startExecution()
    {
        return hasPermission().copy()
            .orTimeout(Constants.COMMAND_EXECUTION_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .thenComposeAsync(this::handlePermissionResult, executor.getVirtualExecutor());
    }

    @VisibleForTesting
    final CompletionStage<?> handlePermissionResult(PermissionsStatus permissionResult)
    {
        if (!permissionResult.hasAnyPermission())
        {
            log.atDebug().log("Permission for command: %s: %s", this, permissionResult);
            commandSender.sendError("commands.base.error.no_permission_for_command");
            throw new CommandExecutionException(
                true,
                String.format("CommandSender %s does not have permission to run command: %s", commandSender, this)
            );
        }
        return executeCommand(permissionResult);
    }

    /**
     * Executes the command. This method is only called if {@link #validateInput()} and {@link #hasPermission()} are
     * true.
     * <p>
     * Note that this method is called asynchronously.
     *
     * @param permissions
     *     Whether the {@link ICommandSender} has user and/or admin permissions.
     * @return The stage that completes when the command has finished.
     */
    protected abstract CompletionStage<?> executeCommand(PermissionsStatus permissions);

    /**
     * Ensures the command is logged.
     */
    private void log()
    {
        log.atTrace().log("Running command %s: %s", getCommand().getName(), this);
    }

    /**
     * Attempts to get an {@link Structure} based on the provided {@link StructureRetrieverFactory} and the current
     * {@link ICommandSender}.
     * <p>
     * If no structure is found, the {@link ICommandSender} will be informed.
     *
     * @param structureRetriever
     *     The {@link StructureRetrieverFactory} to use
     * @param permissionLevel
     *     The minimum {@link PermissionLevel} required to retrieve the structure.
     * @return The {@link Structure} if one could be retrieved.
     */
    protected CompletableFuture<Structure> getStructure(
        StructureRetriever structureRetriever,
        PermissionLevel permissionLevel)
    {
        return commandSender
            .getPlayer()
            .map(player -> structureRetriever.getStructureInteractive(player, permissionLevel))
            .orElseGet(structureRetriever::getStructure)
            .withExceptionContext(
                "Get structure from retriever '%s' with permission level '%s' for command: %s",
                structureRetriever,
                permissionLevel,
                this
            )
            .thenApply(structure ->
            {
                log.atDebug().log("Retrieved structure %s for command: %s", structure, this);
                if (structure.isPresent())
                    return structure.get();

                commandSender.sendError("commands.base.error.cannot_find_target_structure");
                throw new NoStructuresForCommandException(true);
            });
    }

    /**
     * Checks if the {@link ICommandSender} has the required permissions to use this command. See
     * {@link CommandDefinition#getUserPermission()} and {@link CommandDefinition#getAdminPermission()}.
     *
     * @return A pair of booleans that indicates whether the user has access to the user and admin permission nodes
     * respectively. For both, true indicates that they do have access to the node and false that they do not.
     */
    protected CompletableFuture<PermissionsStatus> hasPermission()
    {
        return commandSender.hasPermission(getCommand());
    }
}
