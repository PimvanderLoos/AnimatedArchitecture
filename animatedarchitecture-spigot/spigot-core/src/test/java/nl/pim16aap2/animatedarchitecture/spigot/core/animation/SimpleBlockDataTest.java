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
        final Vector3Di source = new Vector3Di(3, 64, 5);
        final Vector3Di destination = new Vector3Di(3, 64, 6);
        final World world = mock();
        final Block sourceBlock = mock();
        final Block destinationBlock = mock();
        final Orientable animatedData = mock();
        final Orientable originalData = mock();
        final IExecutor executor = mock();
        when(world.getBlockAt(3, 64, 5)).thenReturn(sourceBlock);
        when(world.getBlockAt(3, 64, 6)).thenReturn(destinationBlock);
        when(sourceBlock.getBlockData()).thenReturn(animatedData);
        when(animatedData.clone()).thenReturn(originalData);
        when(animatedData.getAxis()).thenReturn(Axis.Y);
        when(animatedData.getAxes()).thenReturn(Set.of(Axis.Y, Axis.Z));
        when(executor.isMainThread()).thenReturn(true);
        final SimpleBlockData block = new SimpleBlockData(
            mock(),
            data -> data.rotateBlock(MovementDirection.NORTH),
            world,
            source,
            executor
        );
        block.putBlock(destination);

        // execute
        block.restoreOriginalBlock();

        // verify
        verify(animatedData).setAxis(Axis.Z);
        verify(destinationBlock).setBlockData(animatedData);
        verify(sourceBlock).setBlockData(originalData);
    }
}
