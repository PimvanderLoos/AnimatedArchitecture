package nl.pim16aap2.animatedarchitecture.core.managers;

import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.util.delayedinput.DelayedInputRequest;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class StructureSpecificationManagerTest
{
    @Test
    void cancelRequest_shouldOnlyReportCancellationForPendingSelections()
    {
        // setup
        final var manager = new StructureSpecificationManager(mock());
        final IPlayer player = mock();
        final IExecutor executor = mock();
        try (var threads = Executors.newVirtualThreadPerTaskExecutor())
        {
            when(executor.getVirtualExecutor()).thenReturn(threads);
            final var answered = new DelayedInputRequest<String>(Duration.ofSeconds(5), executor) {};
            manager.placeRequest(player, answered);
            assertThat(manager.handleInput(player, "1")).isTrue();

            // execute
            final boolean cancelledAnswer = manager.cancelRequest(player);
            final var pending = new DelayedInputRequest<String>(Duration.ofSeconds(5), executor) {};
            manager.placeRequest(player, pending);
            final boolean cancelledPending = manager.cancelRequest(player);

            // verify
            assertThat(cancelledAnswer).isFalse();
            assertThat(answered.success()).isTrue();
            assertThat(cancelledPending).isTrue();
            assertThat(pending.cancelled()).isTrue();
            assertThat(manager.isActive(player)).isFalse();
        }
    }
}
