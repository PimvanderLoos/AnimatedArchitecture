package nl.pim16aap2.animatedarchitecture.spigot.core.animation;

import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.bukkit.Axis;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Orientable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SimpleBlockDataTest
{
    @Test
    void restoreOriginalBlock_shouldPreserveOriginalDataAfterDestinationRotation()
    {
        // setup
        final var source = new Vector3Di(3, 64, 5);
        final var destination = new Vector3Di(3, 64, 6);
        final var world = mock(World.class);
        final var sourceBlock = mock(Block.class);
        final var destinationBlock = mock(Block.class);
        final var animatedData = mock(Orientable.class);
        final var originalData = mock(Orientable.class);
        final var executor = mock(IExecutor.class);
        when(world.getBlockAt(3, 64, 5)).thenReturn(sourceBlock);
        when(world.getBlockAt(3, 64, 6)).thenReturn(destinationBlock);
        when(sourceBlock.getBlockData()).thenReturn(animatedData);
        when(animatedData.clone()).thenReturn(originalData);
        when(animatedData.getAxis()).thenReturn(Axis.Y);
        when(animatedData.getAxes()).thenReturn(Set.of(Axis.Y, Axis.Z));
        when(executor.isMainThread()).thenReturn(true);
        final var block = new SimpleBlockData(mock(AnimatedBlockDisplay.class),
            data -> data.rotateBlock(MovementDirection.NORTH), world, source, executor);
        block.putBlock(destination);

        // execute
        block.restoreOriginalBlock(source);

        // verify
        verify(animatedData).setAxis(Axis.Z);
        verify(destinationBlock).setBlockData(animatedData);
        verify(sourceBlock).setBlockData(originalData);
    }
}
