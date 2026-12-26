package nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge;

import lombok.CustomLog;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import nl.pim16aap2.animatedarchitecture.core.animation.AnimationRequestData;
import nl.pim16aap2.animatedarchitecture.core.animation.IAnimationComponent;
import nl.pim16aap2.animatedarchitecture.core.structures.IStructureComponent;
import nl.pim16aap2.animatedarchitecture.core.structures.IStructureConst;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.util.Cuboid;
import nl.pim16aap2.animatedarchitecture.core.util.MathUtil;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.Rectangle;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector2Di;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;

import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Represents a Drawbridge structure type.
 */
@CustomLog
@ToString
@EqualsAndHashCode
public class Drawbridge implements IStructureComponent
{
    @Override
    public Optional<Cuboid> getPotentialNewCoordinates(IStructureConst structure)
    {
        return getTogglePositionRotator(structure)
            .map(rotator -> structure.getCuboid().updatePositions(rotator));
    }

    @Override
    public void updatePropertiesAfterToggle(Structure structure, StructureSnapshot previousSnapshot)
    {
        final DrawbridgeChains chains = previousSnapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
        if (chains == null || chains.isEmpty())
            return;

        getTogglePositionRotator(previousSnapshot).ifPresent(
            rotator -> structure.setPropertyValue(Property.DRAWBRIDGE_CHAINS, chains.rotateBridgeAnchors(rotator)));
    }

    /**
     * Creates a position rotator that maps integer block positions of a drawbridge to their post-toggle coordinates.
     *
     * @param structure
     *     The drawbridge structure to calculate the toggle rotation for.
     * @return The position rotator, or empty if the current toggle direction is invalid for a drawbridge.
     */
    public static Optional<UnaryOperator<Vector3Di>> getTogglePositionRotator(IStructureConst structure)
    {
        final MovementDirection movementDirection = IStructureComponent.getToggleDirection(structure);
        final Vector3Di rotationPoint = structure.getRequiredPropertyValue(Property.ROTATION_POINT);
        final int quarterCircles = structure.getRequiredPropertyValue(Property.QUARTER_CIRCLES);
        return createPositionRotator(movementDirection, rotationPoint, quarterCircles, structure.getUid());
    }

    /**
     * Creates a position rotator for the given drawbridge toggle parameters.
     *
     * @param movementDirection
     *     The direction of rotation.
     * @param rotationPoint
     *     The pivot point around which the drawbridge rotates.
     * @param quarterCircles
     *     The number of quarter circles to rotate.
     * @param structureUid
     *     The UID of the structure, used for error logging.
     * @return The position rotator, or empty if {@code movementDirection} is invalid for a drawbridge.
     */
    public static Optional<UnaryOperator<Vector3Di>> createPositionRotator(
        MovementDirection movementDirection,
        Vector3Di rotationPoint,
        int quarterCircles,
        long structureUid)
    {
        if (!DrawbridgeAnimationComponent.isValidDirection(movementDirection))
        {
            log.atError().log("Invalid open direction '%s' for door: %d", movementDirection.name(), structureUid);
            return Optional.empty();
        }

        final double angle = quarterCircles * DrawbridgeAnimationComponent.getQuarterCircleAngle(movementDirection);
        if (movementDirection == MovementDirection.NORTH || movementDirection == MovementDirection.SOUTH)
            return Optional.of(vec -> vec.rotateAroundXAxis(rotationPoint, angle));

        return Optional.of(vec -> vec.rotateAroundZAxis(rotationPoint, angle));
    }

    @Override
    public IAnimationComponent constructAnimationComponent(IStructureConst structure, AnimationRequestData data)
    {
        return new DrawbridgeAnimationComponent(
            data,
            getCurrentToggleDirection(structure),
            isNorthSouthAnimated(structure),
            structure.getRequiredPropertyValue(Property.QUARTER_CIRCLES)
        );
    }

    @Override
    public double calculateAnimationCycleDistance(IStructureConst structure)
    {
        final Vector3Di rotationPoint = structure.getRequiredPropertyValue(Property.ROTATION_POINT);
        final int quarterCircles = structure.getRequiredPropertyValue(Property.QUARTER_CIRCLES);

        final double maxRadius = getMaxRadius(isNorthSouthAnimated(structure), structure.getCuboid(), rotationPoint);
        return quarterCircles * maxRadius * MathUtil.HALF_PI;
    }

    @Override
    public Rectangle calculateAnimationRange(IStructureConst structure)
    {
        final Rectangle baseRange = calculateRotationRange(
            isNorthSouthAnimated(structure),
            structure.getCuboid(),
            structure.getRequiredPropertyValue(Property.ROTATION_POINT));
        final var chainsValue = structure.getPropertyValue(Property.DRAWBRIDGE_CHAINS);
        final DrawbridgeChains chains = chainsValue == null ? null : chainsValue.value();
        if (chains == null || chains.isEmpty())
            return baseRange;

        return expandRangeWithChains(baseRange, chains);
    }

    private static Rectangle expandRangeWithChains(Rectangle baseRange, DrawbridgeChains chains)
    {
        int minX = baseRange.getMin().x();
        int minZ = baseRange.getMin().y();
        int maxX = baseRange.getMax().x();
        int maxZ = baseRange.getMax().y();

        for (final DrawbridgeChain chain : chains.chains())
        {
            final Vector3Di fixed = chain.fixedAnchor();
            final Vector3Di bridge = chain.bridgeAnchor();
            minX = Math.min(minX, Math.min(fixed.x(), bridge.x()));
            minZ = Math.min(minZ, Math.min(fixed.z(), bridge.z()));
            maxX = Math.max(maxX, Math.max(fixed.x(), bridge.x()));
            maxZ = Math.max(maxZ, Math.max(fixed.z(), bridge.z()));
        }

        return new Rectangle(new Vector2Di(minX, minZ), new Vector2Di(maxX, maxZ));
    }

    /**
     * Bounds a rotation around a horizontal axis. Blocks keep their coordinates along the axis, and their positions
     * across it are bounded by the furthest block's distance from the pivot.
     *
     * @param northSouthAligned
     *     True for movement north or south around the X axis, false for rotation around the Z axis.
     * @param cuboid
     *     The cuboid that describes this door.
     * @param pivot
     *     The point around which the structure rotates.
     * @return The animation range.
     */
    public static Rectangle calculateRotationRange(boolean northSouthAligned, Cuboid cuboid, Vector3Di pivot)
    {
        final int radius = MathUtil.ceil(getMaxRadius(northSouthAligned, cuboid, pivot));
        if (northSouthAligned)
            return new Rectangle(
                new Vector2Di(cuboid.getMin().x(), pivot.z() - radius),
                new Vector2Di(cuboid.getMax().x(), pivot.z() + radius));
        return new Rectangle(
            new Vector2Di(pivot.x() - radius, cuboid.getMin().z()),
            new Vector2Di(pivot.x() + radius, cuboid.getMax().z()));
    }

    /**
     * Calculates the longest possible radius from the rotation point of a drawbridge to another point that is still
     * part of the drawbridge.
     *
     * @param cuboid
     *     The cuboid that describes this drawbridge.
     * @param rotationPoint
     *     The rotation point of the drawbridge.
     * @return The radius between the rotation point of the drawbridge and the animated block furthest from it.
     */
    public static double getMaxRadius(boolean northSouthAligned, Cuboid cuboid, Vector3Di rotationPoint)
    {
        return Stream
            .of(cuboid.getCorners())
            .mapToDouble(val ->
                DrawbridgeAnimationComponent.getRadius(northSouthAligned, rotationPoint, val.x(), val.y(), val.z()))
            .max()
            .orElseThrow();
    }
}
