package nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge;

import nl.pim16aap2.animatedarchitecture.core.structures.IStructureConst;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.types.windmill.Windmill;
import nl.pim16aap2.animatedarchitecture.core.util.Cuboid;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.Rectangle;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector2Di;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DrawbridgeTest
{
    @Test
    void calculateAnimationRange_shouldIncludeEntireDrawbridgeWidthAlongXAxis()
    {
        // setup
        final IStructureConst structure = mock();
        final Vector3Di min = new Vector3Di(-64, 64, -17);
        when(structure.getCuboid()).thenReturn(new Cuboid(min, min.add(63, 3, 0)));
        when(structure.getOpenDirection()).thenReturn(MovementDirection.NORTH);
        when(structure.getRequiredPropertyValue(Property.ROTATION_POINT)).thenReturn(min);

        // execute
        final Rectangle range = new Drawbridge().calculateAnimationRange(structure);

        // verify
        assertThat(range.getMin()).isEqualTo(new Vector2Di(-64, -20));
        assertThat(range.getMax()).isEqualTo(new Vector2Di(-1, -14));
    }

    @Test
    void calculateAnimationRange_shouldBoundWindmillRotationAroundExternalPivotOnZAxis()
    {
        // setup
        final IStructureConst structure = mock();
        final Vector3Di min = new Vector3Di(-17, 64, -64);
        when(structure.getCuboid()).thenReturn(new Cuboid(min, min.add(0, 3, 63)));
        when(structure.getOpenDirection()).thenReturn(MovementDirection.WEST);
        when(structure.getRequiredPropertyValue(Property.ROTATION_POINT)).thenReturn(min.add(-4, 0, 0));

        // execute
        final Rectangle range = new Windmill().calculateAnimationRange(structure);

        // verify
        assertThat(range.getMin()).isEqualTo(new Vector2Di(-26, -64));
        assertThat(range.getMax()).isEqualTo(new Vector2Di(-16, -1));
    }
}
