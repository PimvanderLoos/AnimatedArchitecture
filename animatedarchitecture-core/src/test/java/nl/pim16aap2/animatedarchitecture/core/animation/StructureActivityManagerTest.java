package nl.pim16aap2.animatedarchitecture.core.animation;

import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.debugging.DebuggableRegistry;
import nl.pim16aap2.animatedarchitecture.core.api.factories.IAnimatedArchitectureEventFactory;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.events.IAnimatedArchitectureEventCaller;
import nl.pim16aap2.animatedarchitecture.core.managers.StructureDeletionManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StructureActivityManagerTest
{
    @Test
    void abortAnimators_shouldAttemptOtherMatchingAnimatorsAfterFailure()
    {
        // setup
        final var manager = new StructureActivityManager(
            mock(RestartableHolder.class), mock(IAnimatedArchitectureEventFactory.class),
            mock(IAnimatedArchitectureEventCaller.class), mock(IExecutor.class), mock(DebuggableRegistry.class),
            mock(StructureDeletionManager.class));
        final var failing = register(manager, 1);
        final var matching = register(manager, 2);
        final var other = register(manager, 3);
        doThrow(new IllegalStateException("rollback failed")).when(failing).blockingAbort();

        // execute
        manager.abortAnimators(animator -> animator != other);

        // verify
        verify(failing).blockingAbort();
        verify(matching).blockingAbort();
        verify(other, never()).blockingAbort();
    }

    private static Animator register(StructureActivityManager manager, long uid)
    {
        final var structure = mock(Structure.class);
        when(structure.getUid()).thenReturn(uid);
        final var animator = mock(Animator.class);
        when(animator.getStructureUID()).thenReturn(uid);
        manager.addAnimator(manager.registerAnimation(structure, true).orElseThrow(), animator);
        return animator;
    }
}
