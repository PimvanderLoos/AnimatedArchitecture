package nl.pim16aap2.animatedarchitecture.core.util.delayedinput;

import nl.pim16aap2.animatedarchitecture.core.UnitTestUtil;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.managers.StructureSpecificationManager;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.types.portcullis.StructureTypePortcullis;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(3)
class DelayedStructureSpecificationInputRequestTest
{
    @Test
    void cleanup_shouldLeaveReplacementAvailableForThePlayer()
    {
        // setup
        final IPlayer player = mock();
        UnitTestUtil.initMessageable(player);
        final IExecutor executor = mock();
        final var manager = new StructureSpecificationManager(mock());
        final var factory = new DelayedStructureSpecificationInputRequest.Factory(executor, mock(), manager);
        final var options = List.of(option(1), option(2));
        try (var threads = Executors.newVirtualThreadPerTaskExecutor())
        {
            when(executor.getVirtualExecutor()).thenReturn(threads);
            final var first = factory.get(Duration.ofSeconds(2), options, player);

            // execute
            final var next = factory.get(Duration.ofSeconds(2), options, player);

            // verify
            assertThat(first.join()).isEmpty();
            assertThat(manager.handleInput(player, "2")).isTrue();
            assertThat(manager.handleInput(player, "1")).isFalse();
            assertThat(next.join()).contains(options.getLast());
            assertThat(manager.isActive(player)).isFalse();
        }
    }

    private static Structure option(long uid)
    {
        final Structure structure = mock();
        when(structure.getUid()).thenReturn(uid);
        when(structure.getType()).thenReturn(StructureTypePortcullis.get());
        when(structure.getName()).thenReturn("Gate");
        return structure;
    }
}
