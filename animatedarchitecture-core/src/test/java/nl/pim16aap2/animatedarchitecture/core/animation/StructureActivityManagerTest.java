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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StructureActivityManagerTest
{
    @Mock private RestartableHolder restartableHolder;
    @Mock private IAnimatedArchitectureEventFactory eventFactory;
    @Mock private IAnimatedArchitectureEventCaller eventCaller;
    @Mock private IExecutor executor;
    @Mock private DebuggableRegistry debuggableRegistry;
    @Mock private StructureDeletionManager deletionManager;

    @InjectMocks
    private StructureActivityManager manager;

    @Test
    void abortAnimators_shouldAttemptOtherMatchingAnimatorsAfterFailure()
    {
        // setup
        final Animator failing = register(1);
        final Animator matching = register(2);
        final Animator other = register(3);
        doThrow(new IllegalStateException("rollback failed")).when(failing).blockingAbort();

        // execute
        manager.abortAnimators(animator -> animator != other);

        // verify
        verify(failing).blockingAbort();
        verify(matching).blockingAbort();
        verify(other, never()).blockingAbort();
    }

    @Test
    void unregisterAnimation_shouldLeaveSuccessorWithDifferentStampRegistered()
    {
        // setup
        final Structure structure = mock();
        when(structure.getUid()).thenReturn(1L);
        final long oldStamp = manager.registerAnimation(structure, true).orElseThrow();
        manager.unregisterAnimation(1L, oldStamp);
        assertThat(manager.registerAnimation(structure, true)).isPresent();

        // execute
        manager.unregisterAnimation(1L, oldStamp);

        // verify
        assertThat(manager.registerAnimation(structure, true)).isEmpty();
    }

    @Test
    void stopAnimatorsWithWriteAccess_shouldLeaveSuccessorStartedDuringStopAlone()
    {
        // setup
        final Animator original = register(1L);
        final Structure structure = mock();
        when(structure.getUid()).thenReturn(1L);
        final Animator successor = mock();
        when(successor.getStructureUID()).thenReturn(1L);
        doAnswer(invocation ->
        {
            manager.processFinishedAnimation(original);
            manager.addAnimator(manager.registerAnimation(structure, true).orElseThrow(), successor);
            return null;
        }).when(original).stopAnimation();

        // execute
        manager.stopAnimatorsWithWriteAccess(1L);

        // verify
        assertThat(manager.getBlockMovers()).containsExactly(successor);
        verify(successor, never()).stopAnimation();
    }

    private Animator register(long uid)
    {
        final Structure structure = mock();
        when(structure.getUid()).thenReturn(uid);
        final Animator animator = mock();
        when(animator.getStructureUID()).thenReturn(uid);
        manager.addAnimator(manager.registerAnimation(structure, true).orElseThrow(), animator);
        return animator;
    }
}
