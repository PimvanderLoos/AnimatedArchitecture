/**
 * This package contains command definitions and command factories used by this project, as well as various base command
 * classes and interfaces.
 * <p>
 * Construction of new commands is handled by the
 * {@link nl.pim16aap2.animatedarchitecture.core.commands.CommandFactory}, which can be obtained using
 * {@link nl.pim16aap2.animatedarchitecture.core.api.IAnimatedArchitecturePlatform#getCommandFactory()}.
 * <p>
 * Call {@link nl.pim16aap2.animatedarchitecture.core.commands.BaseCommand#run()} to execute a command with
 * built-in error handling. Use {@link nl.pim16aap2.animatedarchitecture.core.commands.BaseCommand#runWithRawResult()}
 * to observe failures and timeouts directly. Both methods return a read-only
 * {@link java.util.concurrent.CompletionStage}.
 * <pre>{@code
 * public CompletionStage<?> setBlocksToMove(
 *     CommandFactory commandFactory, ICommandSender commandSender, StructureRetriever retriever, int blocksToMove)
 * {
 *     return commandFactory
 *         .newSetBlocksToMove(commandSender, retriever, blocksToMove)
 *         .run();
 * }}</pre>
 * <p>
 * For situations where not all required data is available, the 'Delayed' version of the command can be used. For
 * example, when a player selects the option to change the 'blocksToMove' value of a portcullis in the GUI. In this
 * situation, you only know the target structure, but not yet the new 'blocksToMove' value. The
 * {@link nl.pim16aap2.animatedarchitecture.core.commands.SetBlocksToMoveDelayed} command can then be used to request
 * the player to specify the new value.
 * <p>
 * The delayed command owns the input timeout. Its stage covers both the wait and the resulting action.
 * A caller may use {@link java.util.concurrent.CompletionStage#toCompletableFuture()} to set a shorter deadline
 * for its own wait without changing the command's deadline.
 * <pre>{@code
 * public CompletionStage<?> setBlocksToMoveDelayed(
 *     CommandFactory commandFactory, ICommandSender commandSender, StructureRetriever retriever)
 * {
 *     return commandFactory
 *         .getSetBlocksToMoveDelayed()
 *         .runDelayed(commandSender, retriever);
 * }}</pre>
 */
@NullMarked
package nl.pim16aap2.animatedarchitecture.core.commands;

import org.jspecify.annotations.NullMarked;
