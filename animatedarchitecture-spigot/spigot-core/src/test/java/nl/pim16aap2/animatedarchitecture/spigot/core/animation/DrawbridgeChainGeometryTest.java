package nl.pim16aap2.animatedarchitecture.spigot.core.animation;

import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChain;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Dd;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.bukkit.util.Transformation;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(1)
class DrawbridgeChainGeometryTest
{
    @Test
    void computeSegmentTransformations_shouldTileEndToEndAlongDiagonalLine()
    {
        // setup
        final Vector3Dd origin = new Vector3Dd(0, 10, 0);
        final Vector3Dd bridgeEnd = new Vector3Dd(0.5, 6.5, 3.5);
        final Vector3Dd fixedEnd = new Vector3Dd(0.5, 10.5, 0.5);
        // Distance = sqrt(0 + 4^2 + (-3)^2) = 5.0 -> 5 exact 1-block segments
        final int segmentCount = DrawbridgeChainGeometry.computeSegmentCount(bridgeEnd.getDistance(fixedEnd));

        // execute
        final List<Transformation> transforms =
            DrawbridgeChainGeometry.computeSegmentTransformations(origin, bridgeEnd, fixedEnd, segmentCount);

        // verify
        assertThat(segmentCount).isEqualTo(5);
        assertThat(transforms).hasSize(5);

        final Vector3f prevTop = transformPoint(origin, transforms.getFirst(), new Vector3f(0.5F, 0F, 0.5F));
        assertVectorClose(prevTop, bridgeEnd);

        Vector3f expectedStart = new Vector3f((float) bridgeEnd.x(), (float) bridgeEnd.y(), (float) bridgeEnd.z());
        for (final Transformation transform : transforms)
        {
            final Vector3f bottom = transformPoint(origin, transform, new Vector3f(0.5F, 0F, 0.5F));
            final Vector3f top = transformPoint(origin, transform, new Vector3f(0.5F, 1F, 0.5F));

            assertVectorClose(bottom, expectedStart);
            assertThat(transform.getScale().x).isCloseTo(1F, within(1e-5F));
            assertThat(transform.getScale().y).isCloseTo(1F, within(1e-5F));
            assertThat(transform.getScale().z).isCloseTo(1F, within(1e-5F));
            expectedStart = top;
        }
        assertVectorClose(expectedStart, fixedEnd);
    }

    @Test
    void computeSegmentTransformations_shouldScalePartialSegmentAndHideSurplusSegments()
    {
        // setup
        final Vector3Dd origin = new Vector3Dd(10, 64, 10);
        final Vector3Dd bridgeEnd = new Vector3Dd(10.5, 64.5, 12.0);
        final Vector3Dd fixedEnd = new Vector3Dd(10.5, 64.5, 10.5);
        // Distance = 1.5 along -Z, with 4 preallocated segments -> [1.0, 0.5, hidden, hidden]

        // execute
        final List<Transformation> transforms =
            DrawbridgeChainGeometry.computeSegmentTransformations(origin, bridgeEnd, fixedEnd, 4);

        // verify
        assertThat(transforms).hasSize(4);
        assertThat(transforms.get(0).getScale().y).isCloseTo(1.0F, within(1e-5F));
        assertThat(transforms.get(1).getScale().y).isCloseTo(0.5F, within(1e-5F));
        assertThat(transforms.get(2).getScale()).isEqualTo(new Vector3f(0F, 0F, 0F));
        assertThat(transforms.get(3).getScale()).isEqualTo(new Vector3f(0F, 0F, 0F));

        // Surplus segments preserve chain orientation so interpolation slides cleanly without spinning.
        assertThat(transforms.get(2).getLeftRotation()).isEqualTo(transforms.get(0).getLeftRotation());
        assertVectorClose(transformPoint(origin, transforms.get(1), new Vector3f(0.5F, 1F, 0.5F)), fixedEnd);
    }

    @Test
    void computeSegmentTransformations_shouldHandleStraightDownAntiParallelVector()
    {
        // setup
        final Vector3Dd origin = new Vector3Dd(0, 60, 0);
        final Vector3Dd bridgeEnd = new Vector3Dd(0.5, 64.5, 0.5);
        final Vector3Dd fixedEnd = new Vector3Dd(0.5, 61.5, 0.5);

        // execute
        final List<Transformation> transforms =
            DrawbridgeChainGeometry.computeSegmentTransformations(origin, bridgeEnd, fixedEnd, 3);

        // verify
        assertThat(transforms).hasSize(3);
        assertVectorClose(transformPoint(origin, transforms.get(0), new Vector3f(0.5F, 0F, 0.5F)), bridgeEnd);
        assertVectorClose(transformPoint(origin, transforms.get(2), new Vector3f(0.5F, 1F, 0.5F)), fixedEnd);
    }

    @Test
    void computeSegmentTransformations_shouldHideAllSegmentsForZeroLength()
    {
        // setup
        final Vector3Dd origin = new Vector3Dd(5, 64, 5);
        final Vector3Dd point = new Vector3Dd(5.5, 64.5, 5.5);

        // execute
        final List<Transformation> transforms =
            DrawbridgeChainGeometry.computeSegmentTransformations(origin, point, point, 3);

        // verify
        assertThat(transforms).hasSize(3);
        for (final Transformation transform : transforms)
            assertThat(transform.getScale()).isEqualTo(new Vector3f(0F, 0F, 0F));
    }

    @Test
    void computeMaxDistanceOverSwing_shouldCoverFullSwingArc()
    {
        // setup
        final DrawbridgeChain chain = new DrawbridgeChain(new Vector3Di(0, 68, 0), new Vector3Di(0, 68, 0));
        final StructureSnapshot snapshot = mock();
        when(snapshot.getRequiredPropertyValue(Property.ROTATION_POINT)).thenReturn(new Vector3Di(0, 64, 0));
        when(snapshot.getRequiredPropertyValue(Property.QUARTER_CIRCLES)).thenReturn(1);

        // execute
        final double maxDistance =
            DrawbridgeChainGeometry.computeMaxDistanceOverSwing(chain, snapshot, MovementDirection.NORTH);

        // verify
        // At 90 degrees north, (0, 68, 0) moves to (0, 64, -4), distance sqrt(4^2 + 4^2) = 5.6568...
        assertThat(maxDistance).isCloseTo(Math.sqrt(32.0D), within(1e-6));
    }

    private static Vector3f transformPoint(Vector3Dd origin, Transformation transformation, Vector3f localPoint)
    {
        final Vector3f scaled = new Vector3f(localPoint).mul(transformation.getScale());
        final Vector3f rotated = transformation.getLeftRotation().transform(scaled);
        return rotated
            .add(transformation.getTranslation())
            .add((float) origin.x(), (float) origin.y(), (float) origin.z());
    }

    private static void assertVectorClose(Vector3f actual, Vector3Dd expected)
    {
        assertThat(actual.x).isCloseTo((float) expected.x(), within(1e-4F));
        assertThat(actual.y).isCloseTo((float) expected.y(), within(1e-4F));
        assertThat(actual.z).isCloseTo((float) expected.z(), within(1e-4F));
    }

    private static void assertVectorClose(Vector3f actual, Vector3f expected)
    {
        assertThat(actual.x).isCloseTo(expected.x, within(1e-4F));
        assertThat(actual.y).isCloseTo(expected.y, within(1e-4F));
        assertThat(actual.z).isCloseTo(expected.z, within(1e-4F));
    }
}
