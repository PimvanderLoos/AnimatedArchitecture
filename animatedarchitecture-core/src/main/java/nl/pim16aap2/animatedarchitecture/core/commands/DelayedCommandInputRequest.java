package nl.pim16aap2.animatedarchitecture.core.commands;

import com.google.errorprone.annotations.CheckReturnValue;
import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;
import lombok.CustomLog;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import lombok.experimental.ExtensionMethod;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.exceptions.InvalidCommandInputException;
import nl.pim16aap2.animatedarchitecture.core.managers.DelayedCommandInputManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.text.TextType;
import nl.pim16aap2.animatedarchitecture.core.util.CompletableFutureExtensions;
import nl.pim16aap2.animatedarchitecture.core.util.delayedinput.DelayedInputRequest;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Represents a request for delayed additional input for a command.
 * <p>
 * Taking the {@link AddOwner} command as an example, it could be initialized using a GUI, in which case it is known who
 * the {@link ICommandSender} is and what the target {@link Structure} is. However, for some GUIs (e.g. Spigot), it is
 * not yet known who the target player is and what the desired permission level is. This class can then be used to
 * retrieve the additional data that is required to execute the command.
 * <p>
 * This class manages the lifecycle of delayed command input, including registration with the
 * {@link DelayedCommandInputManager}, sending appropriate messages to the command sender, handling timeouts, and
 * executing the command once input is received.
 *
 * @param <T>
 *     The type of data that is to be retrieved from the player.
 */
@ToString(callSuper = true)
@EqualsAndHashCode(callSuper = false)
@CustomLog
@ExtensionMethod(CompletableFutureExtensions.class)
public final class DelayedCommandInputRequest<T> extends DelayedInputRequest<T>
{
    /**
     * See {@link BaseCommand#getCommandSender()}.
     */
    private final ICommandSender commandSender;

    /**
     * The {@link CommandDefinition} for which the delayed input will be retrieved.
     */
    private final CommandDefinition commandDefinition;

    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private final DelayedCommandInputManager delayedCommandInputManager;

    /**
     * The supplier used to retrieve the message that will be sent to the command sender when this request is
     * initialized (after calling {@link BaseCommand#run()}).
     * <p>
     * If the resulting message is blank, nothing will be sent to the user.
     */
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private final @Nullable Supplier<String> initMessageSupplier;

    /**
     * The class of the input object that is expected.
     */
    private final Class<T> inputClass;

    /**
     * The output of the command. See {@link BaseCommand#run()}.
     */
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private final CompletionStage<?> commandOutput;

    /**
     * Observes both the input wait and the resulting command execution.
     */
    @CheckReturnValue
    CompletionStage<?> getCommandOutput()
    {
        return commandOutput;
    }

    /**
     * Constructs a new delayed request for additional input for a command.
     *
     * @param timeout
     *     The amount of time (in milliseconds) before this request times out.
     * @param processingTimeoutSeconds
     *     The time allowed to process an accepted answer, including any subsequent structure selection.
     * @param commandSender
     *     See {@link BaseCommand#getCommandSender()}.
     * @param commandDefinition
     *     The {@link CommandDefinition} for which the delayed input will be retrieved.
     * @param executorFunction
     *     The function to execute after retrieving the delayed input from the command sender.
     * @param initMessageSupplier
     *     The supplier used to retrieve the message that will be sent to the command sender when this request is
     *     initialized (after calling {@link BaseCommand#run()}).
     *     <p>
     *     If the resulting message is blank, nothing will be sent to the user.
     * @param inputClass
     *     The class of the input object that is expected.
     */
    @AssistedInject
    DelayedCommandInputRequest(
        @Assisted long timeout,
        @Assisted int processingTimeoutSeconds,
        @Assisted ICommandSender commandSender,
        @Assisted CommandDefinition commandDefinition,
        @Assisted Function<T, CompletionStage<?>> executorFunction,
        @Assisted @Nullable Supplier<String> initMessageSupplier,
        @Assisted Class<T> inputClass,
        @Assisted @Nullable ContextProvider contextSupplier,
        IExecutor executor,
        DelayedCommandInputManager delayedCommandInputManager)
    {
        super(timeout, TimeUnit.MILLISECONDS, executor);
        this.commandSender = commandSender;
        this.commandDefinition = commandDefinition;
        this.delayedCommandInputManager = delayedCommandInputManager;
        this.initMessageSupplier = initMessageSupplier;
        this.inputClass = inputClass;

        log.atTrace().log("Started delayed input request for command: %s", this);

        final var output = constructOutput(executor, executorFunction, processingTimeoutSeconds);
        this.commandOutput = contextSupplier == null ?
            output.minimalCompletionStage() :
            output.withExceptionContext(contextSupplier::getContext).minimalCompletionStage();

        init();
    }

    /**
     * Initializes this delayed command input request.
     * <p>
     * This method registers the request with the {@link DelayedCommandInputManager} and sends the initialization
     * message to the command sender if one is available and not blank.
     */
    private void init()
    {
        delayedCommandInputManager.register(commandSender, this);
        final String initMessage = initMessageSupplier == null ? null : initMessageSupplier.get();
        if (initMessage != null && !initMessage.isBlank())
            // We don't use sendInfo here because the msg is already localized
            commandSender.sendMessage(commandSender.newText().append(initMessage, TextType.INFO));
    }

    private CompletableFuture<?> constructOutput(
        IExecutor executor,
        Function<T, CompletionStage<?>> executorFunction,
        int processingTimeoutSeconds)
    {
        return getInputResult()
            .thenCompose(input ->
            {
                if (input.isEmpty())
                    return CompletableFuture.completedFuture(null);

                // Include invocation itself in the processing deadline, even if it blocks before returning a stage.
                return CompletableFuture.completedFuture(input.get())
                    .thenComposeAsync(value -> executorFunction.apply(value), executor.getVirtualExecutor())
                    .orTimeout(processingTimeoutSeconds, TimeUnit.SECONDS);
            })
            .withExceptionContext("Delayed input request %s", this);
    }

    private void handleIllegalInput(Object input)
    {
        commandSender.sendError(
            "commands.base.error.unexpected_input_type",
            arg -> arg.highlight(input.getClass().getName())
        );

        throw new InvalidCommandInputException(true,
            "Unexpected input type: " + input.getClass().getName() + " for request: " + this);
    }

    boolean isFor(CommandDefinition command)
    {
        return commandDefinition.equals(command);
    }

    /**
     * Supplies the input and starts the processing timeout without blocking the caller.
     *
     * @param input
     *     The input object to provide.
     * @return The command result, including failures and processing timeouts.
     *
     * @throws InvalidCommandInputException
     *     If the input object is not of the correct type.
     */
    @CheckReturnValue
    public CompletionStage<?> provide(Object input)
    {
        if (!inputClass.isInstance(input))
            handleIllegalInput(input);

        if (!trySet(inputClass.cast(input)))
        {
            commandSender.sendError("commands.base.error.not_waiting");
            return CompletableFuture.completedStage(null);
        }
        return commandOutput;
    }

    /**
     * Performs cleanup when the request is completed, timed out, or cancelled.
     * <p>
     * This method:
     * <ol>
     *     <li>Deregisters this request from the {@link DelayedCommandInputManager}</li>
     *     <li>Sends appropriate messages to the command sender about timeout or cancellation if applicable</li>
     * </ol>
     */
    @Override
    protected void cleanup()
    {
        delayedCommandInputManager.deregister(commandSender, this);
        if (getStatus() == Status.TIMED_OUT)
            commandSender.sendError(
                "commands.base.error.timed_out",
                arg -> arg.highlight(commandDefinition.getName().toLowerCase(Locale.ROOT))
            );

        if (getStatus() == Status.CANCELLED)
            commandSender.sendError(
                "commands.base.error.cancelled",
                arg -> arg.highlight(commandDefinition.getName().toLowerCase(Locale.ROOT))
            );
    }

    @FunctionalInterface
    public interface ContextProvider
    {
        String getContext();
    }

    /**
     * The factory interface for creating {@link DelayedCommandInputRequest} instances.
     *
     * @param <T>
     *     The type of data that is to be retrieved from the player
     */
    @AssistedFactory
    public interface IFactory<T>
    {
        /**
         * Creates a new {@link DelayedCommandInputRequest}.
         *
         * @param timeout
         *     The amount of time (in milliseconds) before this request times out.
         * @param processingTimeoutSeconds
         *     The time allowed to process an accepted answer, including any subsequent structure selection.
         * @param commandSender
         *     The command sender who will provide the input.
         * @param commandDefinition
         *     The command definition for which input is being requested.
         * @param executorFunction
         *     The function to execute after retrieving the delayed input.
         * @param initMessageSupplier
         *     Supplier for the initialization message (can be null).
         * @param inputClass
         *     The class of the expected input object.
         * @param contextSupplier
         *     The context to include in the exception if the future completes exceptionally (can be null).
         * @return A new DelayedCommandInputRequest instance.
         */
        @SuppressWarnings("NullableProblems")
        DelayedCommandInputRequest<T> create(
            long timeout,
            int processingTimeoutSeconds,
            ICommandSender commandSender,
            CommandDefinition commandDefinition,
            Function<T, CompletionStage<?>> executorFunction,
            @Assisted @Nullable Supplier<String> initMessageSupplier,
            Class<T> inputClass,
            @Assisted @Nullable ContextProvider contextSupplier
        );
    }
}
