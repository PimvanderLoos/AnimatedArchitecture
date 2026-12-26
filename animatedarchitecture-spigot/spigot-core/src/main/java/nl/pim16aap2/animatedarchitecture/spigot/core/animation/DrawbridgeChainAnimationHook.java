package nl.pim16aap2.animatedarchitecture.spigot.core.animation;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import lombok.CustomLog;
import nl.pim16aap2.animatedarchitecture.core.animation.Animation;
import nl.pim16aap2.animatedarchitecture.core.api.animatedblock.IAnimatedBlock;
import nl.pim16aap2.animatedarchitecture.core.api.animatedblock.IAnimationHook;
import nl.pim16aap2.animatedarchitecture.core.api.animatedblock.IAnimationHookFactory;
import nl.pim16aap2.animatedarchitecture.core.structures.IStructureComponent;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureSnapshot;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeAnimationComponent;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.DrawbridgeChains;
import nl.pim16aap2.animatedarchitecture.core.structures.types.drawbridge.StructureTypeDrawbridge;
import nl.pim16aap2.animatedarchitecture.core.util.MathUtil;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Dd;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link IAnimationHook} that animates decorative drawbridge chains in lockstep with
 * {@link DrawbridgeAnimationComponent} and reconciles their final visibility when the toggle finishes or aborts.
 */
@CustomLog
public final class DrawbridgeChainAnimationHook implements IAnimationHook
{
    private final Animation<IAnimatedBlock> animation;
    private final DrawbridgeChainManager chainManager;
    private final StructureSnapshot snapshot;
    private final MovementDirection movementDirection;
    private final Vector3Dd rotationCenter;
    private final double stepAngle;
    private final double finalAngle;

    private volatile DrawbridgeChainManager.@Nullable AnimationSession session;

    private DrawbridgeChainAnimationHook(
        Animation<IAnimatedBlock> animation,
        DrawbridgeChainManager chainManager,
        StructureSnapshot snapshot,
        MovementDirection movementDirection,
        Vector3Dd rotationCenter,
        double stepAngle,
        double finalAngle)
    {
        this.animation = animation;
        this.chainManager = chainManager;
        this.snapshot = snapshot;
        this.movementDirection = movementDirection;
        this.rotationCenter = rotationCenter;
        this.stepAngle = stepAngle;
        this.finalAngle = finalAngle;
    }

    @Override
    public String getName()
    {
        return "AnimatedArchitecture_DrawbridgeChain_Hook";
    }

    @Override
    public void onPrepare()
    {
        this.session = chainManager.prepareAnimation(snapshot, movementDirection).orElse(null);
    }

    @Override
    public void onPostAnimationStep()
    {
        final DrawbridgeChainManager.AnimationSession activeSession = this.session;
        if (activeSession == null)
            return;

        final Animation.AnimationState state = animation.getState();
        final double angle;
        if (state == Animation.AnimationState.ACTIVE)
            angle = MathUtil.clampAngleRad(stepAngle * animation.getStepsExecuted());
        else if (state == Animation.AnimationState.FINISHING)
            angle = finalAngle;
        else
            return;

        final List<DrawbridgeChainDisplayPool.SpawnedChain> spawnedChains = activeSession.chains();
        final List<Vector3Dd> rotatedBridgeCenters = new ArrayList<>(spawnedChains.size());
        for (final DrawbridgeChainDisplayPool.SpawnedChain spawnedChain : spawnedChains)
        {
            final Vector3Dd rotatedPos = DrawbridgeAnimationComponent.rotatePoint(
                spawnedChain.chain().bridgeAnchor().toDouble(),
                rotationCenter,
                movementDirection,
                angle
            );
            rotatedBridgeCenters.add(DrawbridgeChainGeometry.blockCenter(rotatedPos));
        }

        chainManager.updateAnimationStep(activeSession, rotatedBridgeCenters);
    }

    @Override
    public void onAnimationCompleted()
    {
        this.session = null;
        chainManager.finishAnimation(snapshot.getUid(), snapshot);
    }

    @Override
    public void onAnimationAborted()
    {
        this.session = null;
        chainManager.finishAnimation(snapshot.getUid(), snapshot);
    }

    /**
     * Factory for creating {@link DrawbridgeChainAnimationHook} instances for write-access drawbridge animations that
     * have configured chains.
     */
    @Singleton
    public static final class Factory implements IAnimationHookFactory<IAnimatedBlock>
    {
        private final DrawbridgeChainManager chainManager;

        @Inject
        Factory(DrawbridgeChainManager chainManager)
        {
            this.chainManager = chainManager;
        }

        @Override
        public @Nullable IAnimationHook newInstance(Animation<IAnimatedBlock> animation)
        {
            if (!StructureTypeDrawbridge.get().equals(animation.getStructureType()))
                return null;

            if (!animation.getAnimationType().requiresWriteAccess())
                return null;

            final StructureSnapshot snapshot = animation.getStructureSnapshot();
            final DrawbridgeChains chains = snapshot.getPropertyValue(Property.DRAWBRIDGE_CHAINS).value();
            if (chains == null || chains.isEmpty())
                return null;

            final MovementDirection movementDirection = IStructureComponent.getToggleDirection(snapshot);
            if (!DrawbridgeAnimationComponent.isValidDirection(movementDirection))
            {
                log.atWarn().log(
                    "Skipping drawbridge chain hook for structure %d with invalid direction '%s'.",
                    snapshot.getUid(),
                    movementDirection
                );
                return null;
            }

            final Vector3Di rotationPoint = snapshot.getRequiredPropertyValue(Property.ROTATION_POINT);
            final int quarterCircles = snapshot.getRequiredPropertyValue(Property.QUARTER_CIRCLES);
            final double quarterCircleAngle = DrawbridgeAnimationComponent.getQuarterCircleAngle(movementDirection);
            final int duration = animation.getDuration();
            final double stepAngle = duration > 0 ? (quarterCircles * quarterCircleAngle / duration) : 0.0D;
            final double finalAngle = MathUtil.clampAngleRad((quarterCircles % 4) * quarterCircleAngle);

            return new DrawbridgeChainAnimationHook(
                animation,
                chainManager,
                snapshot,
                movementDirection,
                rotationPoint.toDouble(),
                stepAngle,
                finalAngle
            );
        }
    }
}
