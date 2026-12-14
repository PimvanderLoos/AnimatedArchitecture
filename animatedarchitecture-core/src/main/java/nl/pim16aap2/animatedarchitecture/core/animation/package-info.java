/**
 * Moves the blocks of a structure from one position to another. {@link StructureActivityManager} reserves
 * the structure while {@link Animator} runs the steps calculated by an {@link IAnimationComponent}.
 * <p>
 * A graceful stop completes the move at its destination. An abort restores the original blocks, for example
 * when a chunk unloads. See {@link nl.pim16aap2.animatedarchitecture.core.api.animatedblock} for hooks
 * that observe an entire animation or an individual block.
 */
@NullMarked
package nl.pim16aap2.animatedarchitecture.core.animation;

import org.jspecify.annotations.NullMarked;
