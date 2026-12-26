package nl.pim16aap2.animatedarchitecture.core.commands;

import nl.pim16aap2.animatedarchitecture.core.UnitTestUtil;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.debugging.DebuggableRegistry;
import nl.pim16aap2.animatedarchitecture.core.exceptions.CommandExecutionException;
import nl.pim16aap2.animatedarchitecture.core.managers.DelayedCommandInputManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetriever;
import nl.pim16aap2.animatedarchitecture.core.structures.retriever.StructureRetrieverFactory;
import nl.pim16aap2.animatedarchitecture.core.tooluser.creator.Creator;
import nl.pim16aap2.animatedarchitecture.core.util.functional.TriFunction;
import nl.pim16aap2.testing.AssistedFactoryMocker;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static nl.pim16aap2.animatedarchitecture.core.UnitTestUtil.assertThatMessageable;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(1)
@ExtendWith(MockitoExtension.class)
class DelayedCommandTest
{
    private DelayedCommandInputRequest.IFactory<Object> inputRequestFactory;

    private StructureRetriever structureRetriever;

    @InjectMocks
    private DelayedCommand.Context context;

    @InjectMocks
    private StructureRetrieverFactory structureRetrieverFactory;

    @Spy
    private final DelayedCommandInputManager delayedCommandInputManager =
        new DelayedCommandInputManager(Mockito.mock(DebuggableRegistry.class));

    @Mock
    private ICommandSender commandSender;

    @Mock
    private Structure structure;

    @Mock
    private TriFunction<ICommandSender, StructureRetriever, Object, CompletableFuture<Boolean>> delayedFunction;

    @Mock
    private IExecutor executor;

    @BeforeEach
    void init()
    {
        //noinspection unchecked
        inputRequestFactory = AssistedFactoryMocker
            .injectMocksFromTestClass(DelayedCommandInputRequest.IFactory.class, this)
            .injectParameter(delayedCommandInputManager)
            .getFactory();

        structureRetriever = structureRetrieverFactory.of(structure);
    }

    @RepeatedTest(value = 1000, failureThreshold = 1)
    void normal()
    {
        when(executor.getVirtualExecutor()).thenReturn(Executors.newVirtualThreadPerTaskExecutor());
        final DelayedCommandImpl delayedCommand = new DelayedCommandImpl(context, inputRequestFactory, delayedFunction);
        UnitTestUtil.initMessageable(commandSender);

        final var result = delayedCommand.runDelayed(commandSender, structureRetriever);
        assertThatMessageable(commandSender).sentMessage(DelayedCommandImpl.INPUT_REQUEST_MSG);
        verify(inputRequestFactory).create(anyLong(), anyInt(), any(), any(), any(), any(), any(), any());
        verify(delayedFunction, never()).apply(any(), any(), any());

        final Object input = new Object();
        when(delayedFunction.apply(commandSender, structureRetriever, input))
            .thenReturn(CompletableFuture.completedFuture(true));
        CommandTestingUtil.assertCompletes(delayedCommand.provideDelayedInput(commandSender, input));
        assertThat(result.toCompletableFuture().join()).isEqualTo(true);
        verify(delayedFunction, times(1)).apply(commandSender, structureRetriever, input);

        CommandTestingUtil.assertCompletes(delayedCommand.provideDelayedInput(commandSender, new Object()));
        assertThatMessageable(commandSender).sentErrorMessage("commands.base.error.not_waiting");
    }

    @Test
    void runDelayed_shouldIsolateCallerTimeoutWhileWaitingForInput()
        throws Exception
    {
        // setup
        when(executor.getVirtualExecutor()).thenReturn(Executors.newVirtualThreadPerTaskExecutor());
        final var command = new DelayedCommandImpl(context, inputRequestFactory, delayedFunction);
        UnitTestUtil.initMessageable(commandSender);
        final var input = new Object();
        when(delayedFunction.apply(commandSender, structureRetriever, input))
            .thenReturn(CompletableFuture.completedFuture(true));

        // execute
        final var result = command.runDelayed(commandSender, structureRetriever);
        final var impatientCaller = result.toCompletableFuture().orTimeout(1, TimeUnit.MILLISECONDS);

        // verify
        assertThatThrownBy(impatientCaller::join).hasCauseInstanceOf(TimeoutException.class);
        assertFalse(result.toCompletableFuture().isDone());
        command.provideDelayedInput(commandSender, input).toCompletableFuture().get(1, TimeUnit.SECONDS);
        assertEquals(true, result.toCompletableFuture().join());
    }

    @Test
    void runDelayed_shouldAbortCreatorWhenInputExpires()
    {
        // setup
        when(executor.getVirtualExecutor()).thenReturn(Executors.newVirtualThreadPerTaskExecutor());
        UnitTestUtil.initMessageable(commandSender);
        final Creator creator = mock();
        final var command = new DelayedCommandImpl(
            context,
            (timeout, processing, sender, definition, action, message, type, provider) ->
                inputRequestFactory.create(100, processing, sender, definition, action, message, type, provider),
            delayedFunction);

        // execute
        final var result = command.runDelayed(commandSender, creator, creator::handleInput, null);

        // verify
        CommandTestingUtil.assertCompletes(result);
        assertThatMessageable(commandSender).sentErrorMessage("commands.base.error.timed_out");
        assertThat(delayedCommandInputManager.getInputRequest(commandSender)).isEmpty();
        verify(creator).abort();
        verify(creator, never()).handleInput(any());
    }

    @Test
    void runDelayed_shouldKeepCreatorActiveWhenReplacingRequest()
    {
        // setup
        when(executor.getVirtualExecutor()).thenReturn(Executors.newVirtualThreadPerTaskExecutor());
        UnitTestUtil.initMessageable(commandSender);
        final Creator creator = mock();
        final var command = new DelayedCommandImpl(context, inputRequestFactory, delayedFunction);
        final var previous = command.runDelayed(commandSender, creator, creator::handleInput, null);

        // execute
        final var next = command.runDelayed(commandSender, creator, creator::handleInput, null);

        // verify
        CommandTestingUtil.assertCompletes(previous);
        assertThat(next.toCompletableFuture()).isNotDone();
        verify(creator, never()).abort();
        delayedCommandInputManager.cancelAll(commandSender);
        CommandTestingUtil.assertCompletes(next);
    }

    @Test
    void notWaiting()
    {
        final DelayedCommandImpl delayedCommand = new DelayedCommandImpl(context, inputRequestFactory, delayedFunction);
        UnitTestUtil.initMessageable(commandSender);

        CommandTestingUtil.assertCompletes(delayedCommand.provideDelayedInput(commandSender, new Object()));
        assertThatMessageable(commandSender).sentErrorMessage("commands.base.error.not_waiting");
    }

    @Test
    void exception()
    {
        when(executor.getVirtualExecutor()).thenReturn(Executors.newVirtualThreadPerTaskExecutor());
        when(delayedFunction.apply(any(), any(), any())).thenThrow(RuntimeException.class);
        UnitTestUtil.initMessageable(commandSender);
        final DelayedCommandImpl delayedCommand = new DelayedCommandImpl(context, inputRequestFactory, delayedFunction);
        var result = delayedCommand.runDelayed(commandSender, structureRetriever);

        final var provideException = assertThrows(
            Throwable.class,
            () -> delayedCommand.provideDelayedInput(commandSender, new Object())
                .toCompletableFuture().get(1, TimeUnit.SECONDS)
        );

        final var resultException = assertThrows(CompletionException.class, result.toCompletableFuture()::join);

        assertEquals(provideException.getCause().getCause(), resultException.getCause());

        Throwable cause = resultException.getCause();
        while (!(cause instanceof CommandExecutionException) && cause.getCause() != null)
            cause = cause.getCause();

        assertThat(cause)
            .isNotNull()
            .extracting(Throwable::getMessage, InstanceOfAssertFactories.STRING)
            .startsWith("Failed to execute delayed command 'DelayedCommand(");
    }

    static final class DelayedCommandImpl extends DelayedCommand<Object>
    {
        public static final CommandDefinition COMMAND_DEFINITION =
            new CommandDefinition("DelayedCommandImpl", null, null);

        public static final String INPUT_REQUEST_MSG = "DelayedCommandImpl INPUT REQUEST MSG";

        private final TriFunction<ICommandSender, StructureRetriever, Object, CompletableFuture<Boolean>> delayedFun;

        DelayedCommandImpl(
            Context context,
            DelayedCommandInputRequest.IFactory<Object> inputRequestFactory,
            TriFunction<ICommandSender, StructureRetriever, Object, CompletableFuture<Boolean>> delayedFun)
        {
            super(context, inputRequestFactory, Object.class);
            this.delayedFun = delayedFun;
        }

        @Override
        protected CommandDefinition getCommandDefinition()
        {
            return COMMAND_DEFINITION;
        }

        @Override
        protected CompletableFuture<?> delayedInputExecutor(
            ICommandSender commandSender,
            StructureRetriever structureRetriever,
            Object delayedInput)
        {
            return delayedFun.apply(commandSender, structureRetriever, delayedInput);
        }

        @Override
        protected String inputRequestMessage(
            ICommandSender commandSender,
            StructureRetriever structureRetriever)
        {
            return INPUT_REQUEST_MSG;
        }
    }
}
