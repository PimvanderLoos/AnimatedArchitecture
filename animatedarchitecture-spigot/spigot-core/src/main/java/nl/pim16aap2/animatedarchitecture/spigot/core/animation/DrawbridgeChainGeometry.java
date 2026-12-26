package nl.pim16aap2.animatedarchitecture.spigot.core.animation;

import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeAnimationComponent;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChain;
import nl.pim16aap2.animatedarchitecture.core.util.MathUtil;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.vector.IVector3D;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Dd;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure geometry helpers for positioning tiled 1-block chain {@link org.bukkit.entity.BlockDisplay} segments along a
 * drawbridge chain.
 * <p>
 * Each chain block has its vanilla axis along local {@code +Y} centered at {@code (0.5, y, 0.5)}. Segments are placed
 * end-to-end starting at the moving bridge anchor toward the stationary fixed anchor. Full segments keep a 1:1 chain
 * link scale, the final partial segment is scaled along {@code Y} to fit the remaining distance, and any surplus
 * segments beyond the fixed anchor are collapsed to zero scale inside the fixed anchor while keeping the chain's
 * orientation so interpolation slides them cleanly into the wall without spinning.
 */
public final class DrawbridgeChainGeometry
{
    private static final Vector3f UP_AXIS = new Vector3f(0F, 1F, 0F);
    private static final Vector3f CHAIN_BOTTOM_CENTER = new Vector3f(0.5F, 0F, 0.5F);
    private static final Vector3f ZERO_VECTOR = new Vector3f(0F, 0F, 0F);
    private static final double MIN_LENGTH_EPSILON = 1e-4D;
    private static final int ARC_SAMPLE_COUNT = 8;

    private DrawbridgeChainGeometry()
    {
        // Utility class
    }

    /**
     * Returns the world-space center of an integer or continuous block coordinate.
     *
     * @param blockPos
     *     The block coordinate (min corner).
     * @return The block center ({@code x + 0.5, y + 0.5, z + 0.5}).
     */
    public static Vector3Dd blockCenter(IVector3D blockPos)
    {
        return blockPos.toDouble().add(0.5D);
    }

    /**
     * Calculates how many 1-block chain segments are required to span the given Euclidean length.
     *
     * @param length
     *     The Euclidean length between the two endpoints.
     * @return The number of 1-block segments needed, or {@code 0} when {@code length} is negligible.
     */
    public static int computeSegmentCount(double length)
    {
        if (length <= MIN_LENGTH_EPSILON)
            return 0;
        return Math.max(1, (int) Math.ceil(length));
    }

    /**
     * Computes the maximum distance between a chain's moving bridge anchor and its fixed anchor across the full swing
     * arc of a drawbridge toggle.
     *
     * @param chain
     *     The chain whose endpoints are sampled.
     * @param snapshot
     *     The pre-toggle snapshot of the drawbridge.
     * @param movementDirection
     *     The direction in which the drawbridge will rotate for this toggle.
     * @return The maximum Euclidean distance in blocks across the swing arc.
     */
    public static double computeMaxDistanceOverSwing(
        DrawbridgeChain chain,
        StructureSnapshot snapshot,
        MovementDirection movementDirection)
    {
        final Vector3Di rotationPoint = snapshot.getRequiredPropertyValue(Property.ROTATION_POINT);
        final Vector3Dd rotationCenter = rotationPoint.toDouble();
        final int quarterCircles = snapshot.getRequiredPropertyValue(Property.QUARTER_CIRCLES);
        final double totalAngle =
            quarterCircles * DrawbridgeAnimationComponent.getQuarterCircleAngle(movementDirection);

        final Vector3Dd startBridge = chain.bridgeAnchor().toDouble();
        final Vector3Dd fixedCenter = blockCenter(chain.fixedAnchor());

        double maxDistance = 0.0D;
        for (int sample = 0; sample <= ARC_SAMPLE_COUNT; ++sample)
        {
            final double fraction = (double) sample / ARC_SAMPLE_COUNT;
            final double angle = MathUtil.clampAngleRad(totalAngle * fraction);
            final Vector3Dd rotatedBridge =
                DrawbridgeAnimationComponent.rotatePoint(startBridge, rotationCenter, movementDirection, angle);
            final double distance = blockCenter(rotatedBridge).getDistance(fixedCenter);
            if (distance > maxDistance)
                maxDistance = distance;
        }
        return maxDistance;
    }

    /**
     * Computes the {@link Transformation} for each of the {@code segmentCount} chain {@code BlockDisplay} entities
     * spawned at {@code entityOrigin} so they form a continuous tiled chain from {@code bridgeEndWorld} to
     * {@code fixedEndWorld}.
     *
     * @param entityOrigin
     *     The world-space origin (location) where the {@code BlockDisplay} entities are spawned.
     * @param bridgeEndWorld
     *     The world-space center of the moving bridge anchor.
     * @param fixedEndWorld
     *     The world-space center of the stationary fixed anchor.
     * @param segmentCount
     *     The number of segment entities to produce transformations for.
     * @return A list of {@code segmentCount} transformations in order from bridge anchor to fixed anchor.
     */
    public static List<Transformation> computeSegmentTransformations(
        Vector3Dd entityOrigin,
        Vector3Dd bridgeEndWorld,
        Vector3Dd fixedEndWorld,
        int segmentCount)
    {
        if (segmentCount <= 0)
            return List.of();

        final double dx = fixedEndWorld.x() - bridgeEndWorld.x();
        final double dy = fixedEndWorld.y() - bridgeEndWorld.y();
        final double dz = fixedEndWorld.z() - bridgeEndWorld.z();
        final double length = Math.sqrt(dx * dx + dy * dy + dz * dz);

        final Vector3f hiddenPos = new Vector3f(
            (float) (fixedEndWorld.x() - entityOrigin.x()),
            (float) (fixedEndWorld.y() - entityOrigin.y()),
            (float) (fixedEndWorld.z() - entityOrigin.z())
        );

        final List<Transformation> transforms = new ArrayList<>(segmentCount);
        if (length <= MIN_LENGTH_EPSILON)
        {
            for (int idx = 0; idx < segmentCount; ++idx)
            {
                transforms.add(new Transformation(
                    new Vector3f(hiddenPos),
                    new Quaternionf(),
                    new Vector3f(ZERO_VECTOR),
                    new Quaternionf()
                ));
            }
            return transforms;
        }

        final Vector3f unitDir = new Vector3f(
            (float) (dx / length),
            (float) (dy / length),
            (float) (dz / length)
        );
        final Quaternionf leftRotation = new Quaternionf().rotationTo(UP_AXIS, unitDir);
        final Vector3f rotatedBottomOffset = leftRotation.transform(new Vector3f(CHAIN_BOTTOM_CENTER));

        for (int idx = 0; idx < segmentCount; ++idx)
        {
            final double remaining = length - idx;
            if (remaining <= MIN_LENGTH_EPSILON)
            {
                transforms.add(new Transformation(
                    new Vector3f(hiddenPos),
                    new Quaternionf(leftRotation),
                    new Vector3f(ZERO_VECTOR),
                    new Quaternionf()
                ));
                continue;
            }

            final float segLength = (float) Math.min(1.0D, remaining);
            final double px = bridgeEndWorld.x() + unitDir.x * idx;
            final double py = bridgeEndWorld.y() + unitDir.y * idx;
            final double pz = bridgeEndWorld.z() + unitDir.z * idx;

            final Vector3f translation = new Vector3f(
                (float) (px - entityOrigin.x()),
                (float) (py - entityOrigin.y()),
                (float) (pz - entityOrigin.z())
            ).sub(rotatedBottomOffset);

            transforms.add(new Transformation(
                translation,
                new Quaternionf(leftRotation),
                new Vector3f(1F, segLength, 1F),
                new Quaternionf()
            ));
        }
        return transforms;
    }
}
