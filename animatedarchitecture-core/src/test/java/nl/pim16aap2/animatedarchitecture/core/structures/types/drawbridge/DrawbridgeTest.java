package nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge;

import nl.pim16aap2.animatedarchitecture.core.structures.IStructureConst;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.PropertyContainer;
import nl.pim16aap2.animatedarchitecture.core.structures.types.windmill.Windmill;
import nl.pim16aap2.animatedarchitecture.core.util.Cuboid;
import nl.pim16aap2.animatedarchitecture.core.util.MathUtil;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.Rectangle;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector2Di;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Dd;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(1)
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

    @Test
    void chains_shouldSupportAddingRemovingAndMatchingAnchors()
    {
        // setup
        final DrawbridgeChain chain1 = new DrawbridgeChain(new Vector3Di(1, 2, 3), new Vector3Di(1, 8, 0));
        final DrawbridgeChain chain2 = new DrawbridgeChain(new Vector3Di(5, 2, 3), new Vector3Di(5, 8, 0));

        // execute
        final DrawbridgeChains added = DrawbridgeChains.EMPTY.withAdded(chain1).withAdded(chain2);
        final DrawbridgeChains afterRemoveFirst = added.withRemovedAt(0);

        // verify
        assertThat(DrawbridgeChains.EMPTY.isEmpty()).isTrue();
        assertThat(added.size()).isEqualTo(2);
        assertThat(added.contains(chain1)).isTrue();
        assertThat(added.findIndexMatchingAnchor(new Vector3Di(1, 2, 3))).isEqualTo(0);
        assertThat(added.findIndexMatchingAnchor(new Vector3Di(5, 8, 0))).isEqualTo(1);
        assertThat(added.findIndexMatchingAnchor(new Vector3Di(9, 9, 9))).isEqualTo(-1);
        assertThat(afterRemoveFirst.chains()).containsExactly(chain2);
        assertThat(afterRemoveFirst.withRemovedAt(0)).isSameAs(DrawbridgeChains.EMPTY);
        assertThatThrownBy(() -> afterRemoveFirst.withRemovedAt(1))
            .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void chain_shouldCalculateEuclideanDistance()
    {
        // setup
        final DrawbridgeChain chain = new DrawbridgeChain(new Vector3Di(0, 0, 0), new Vector3Di(3, 4, 0));

        // execute & verify
        assertThat(chain.distance()).isCloseTo(5.0D, within(1e-9));
    }

    @ParameterizedTest
    @EnumSource(value = MovementDirection.class, names = {"NORTH", "SOUTH", "EAST", "WEST"})
    void updatePropertiesAfterToggle_shouldRotateBridgeAnchorsAndKeepFixedAnchors(MovementDirection openDir)
    {
        // setup
        final Drawbridge drawbridge = new Drawbridge();
        final Vector3Di rotationPoint = new Vector3Di(10, 64, 10);
        final Vector3Di bridgeAnchor = new Vector3Di(10, 68, 10);
        final Vector3Di fixedAnchor = new Vector3Di(10, 72, 8);
        final DrawbridgeChains chains =
            new DrawbridgeChains(List.of(new DrawbridgeChain(bridgeAnchor, fixedAnchor)));

        final StructureSnapshot previousSnapshot = mock();
        final PropertyContainer properties = PropertyContainer.of(
            Property.OPEN_STATUS, false, true,
            Property.DRAWBRIDGE_CHAINS, chains, true
        );
        when(previousSnapshot.getOpenDirection()).thenReturn(openDir);
        when(previousSnapshot.getPropertyValue(Property.OPEN_STATUS))
            .thenReturn(properties.getPropertyValue(Property.OPEN_STATUS));
        when(previousSnapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS))
            .thenReturn(properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS));
        when(previousSnapshot.getRequiredPropertyValue(Property.ROTATION_POINT)).thenReturn(rotationPoint);
        when(previousSnapshot.getRequiredPropertyValue(Property.QUARTER_CIRCLES)).thenReturn(1);

        final Structure structure = mock();
        final Vector3Di expectedBridgeAnchor = Drawbridge
            .createPositionRotator(openDir, rotationPoint, 1, 1L)
            .orElseThrow()
            .apply(bridgeAnchor);

        // execute
        drawbridge.updatePropertiesAfterToggle(structure, previousSnapshot);

        // verify
        final DrawbridgeChains expectedChains =
            new DrawbridgeChains(List.of(new DrawbridgeChain(expectedBridgeAnchor, fixedAnchor)));
        verify(structure).setPropertyValue(Property.DRAWBRIDGE_CHAINS, expectedChains);
        assertThat(expectedBridgeAnchor).isNotEqualTo(bridgeAnchor);
    }

    @Test
    void updatePropertiesAfterToggle_shouldDoNothingWhenNoChainsAttached()
    {
        // setup
        final Drawbridge drawbridge = new Drawbridge();
        final StructureSnapshot previousSnapshot = mock();
        final PropertyContainer properties = PropertyContainer.of(
            Property.DRAWBRIDGE_CHAINS, DrawbridgeChains.EMPTY, true);
        when(previousSnapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS))
            .thenReturn(properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS));
        final Structure structure = mock();

        // execute
        drawbridge.updatePropertiesAfterToggle(structure, previousSnapshot);

        // verify
        verifyNoInteractions(structure);
    }

    @Test
    void calculateAnimationRange_shouldExpandToIncludeFixedChainAnchors()
    {
        // setup
        final Drawbridge drawbridge = new Drawbridge();
        final Vector3Di rotationPoint = new Vector3Di(0, 64, 0);
        final Cuboid cuboid = new Cuboid(new Vector3Di(0, 64, 0), new Vector3Di(2, 68, 0));
        final DrawbridgeChains chains = new DrawbridgeChains(List.of(
            new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(-20, 72, 25))
        ));
        final PropertyContainer properties = PropertyContainer.of(Property.DRAWBRIDGE_CHAINS, chains, true);

        final StructureSnapshot snapshot = mock();
        when(snapshot.getOpenDirection()).thenReturn(MovementDirection.NORTH);
        when(snapshot.getCuboid()).thenReturn(cuboid);
        when(snapshot.getRequiredPropertyValue(Property.ROTATION_POINT)).thenReturn(rotationPoint);
        when(snapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS))
            .thenReturn(properties.getPropertyValue(Property.DRAWBRIDGE_CHAINS));

        // execute
        final Rectangle range = drawbridge.calculateAnimationRange(snapshot);

        // verify
        assertThat(range.isPosInsideRectangle(new Vector2Di(-20, 25))).isTrue();
        assertThat(range.isPosInsideRectangle(new Vector2Di(0, 0))).isTrue();
    }

    @Test
    void rotatePoint_shouldMatchQuarterCircleRotations()
    {
        // setup
        final Vector3Dd pivot = new Vector3Dd(0, 64, 0);
        final Vector3Dd top = new Vector3Dd(0, 68, 0);

        // execute
        final double northAngle = DrawbridgeAnimationComponent.getQuarterCircleAngle(MovementDirection.NORTH);
        final double southAngle = DrawbridgeAnimationComponent.getQuarterCircleAngle(MovementDirection.SOUTH);
        final Vector3Dd rotatedNorth = DrawbridgeAnimationComponent.rotatePoint(
            top, pivot, MovementDirection.NORTH, northAngle);
        final Vector3Dd rotatedSouth = DrawbridgeAnimationComponent.rotatePoint(
            top, pivot, MovementDirection.SOUTH, southAngle);
        final Vector3Dd rotatedEast = DrawbridgeAnimationComponent.rotatePoint(
            top, pivot, MovementDirection.EAST, MathUtil.HALF_PI);
        final Vector3Dd rotatedWest = DrawbridgeAnimationComponent.rotatePoint(
            top, pivot, MovementDirection.WEST, -MathUtil.HALF_PI);

        // verify
        assertThat(rotatedNorth.toInteger()).isEqualTo(new Vector3Di(0, 64, -4));
        assertThat(rotatedSouth.toInteger()).isEqualTo(new Vector3Di(0, 64, 4));
        assertThat(rotatedEast.toInteger()).isEqualTo(new Vector3Di(4, 64, 0));
        assertThat(rotatedWest.toInteger()).isEqualTo(new Vector3Di(-4, 64, 0));
    }
}
