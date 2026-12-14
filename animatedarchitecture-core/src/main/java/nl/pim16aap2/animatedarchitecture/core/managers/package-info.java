/**
 * Coordinates operations that span multiple structures or players.
 * <p>
 * {@link StructureTypeManager} lists registered structure types and tracks which are enabled.
 * <p>
 * {@link DatabaseManager} schedules database work.
 * <p>
 * For a player in the middle of a command, check {@link ToolUserManager} for an active tool
 * or {@link DelayedCommandInputManager} for a pending reply.
 */
@NullMarked
package nl.pim16aap2.animatedarchitecture.core.managers;

import org.jspecify.annotations.NullMarked;
