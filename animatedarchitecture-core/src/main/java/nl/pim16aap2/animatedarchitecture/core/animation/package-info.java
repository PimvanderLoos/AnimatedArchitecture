/**
 * Moves the blocks of a structure from one position to another.
 * <p>
 * {@link StructureActivityManager} reserves the structure while {@link Animator} runs the steps
 * calculated by the structure type's {@link IAnimationComponent}.
 * <p>
 * A graceful stop completes the move at its destination. An abort restores the original blocks, for example
 * when a chunk unloads.
 * <p>
 * External plugins can {@link nl.pim16aap2.animatedarchitecture.core.api.animatedblock hook into animations}
 * at two levels. Implement {@link nl.pim16aap2.animatedarchitecture.core.api.animatedblock.IAnimationHook}
 * to react to each animation step, or {@link nl.pim16aap2.animatedarchitecture.core.api.animatedblock.IAnimatedBlockHook}
 * to react when an individual block spawns or moves. Both interfaces include registration examples.
 */
@NullMarked
package nl.pim16aap2.animatedarchitecture.core.animation;

import org.jspecify.annotations.NullMarked;
