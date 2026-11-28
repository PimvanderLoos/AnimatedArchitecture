package nl.pim16aap2.animatedarchitecture.spigot.core.listeners;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import nl.pim16aap2.animatedarchitecture.core.animation.StructureActivityManager;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.managers.PowerBlockManager;
import nl.pim16aap2.animatedarchitecture.spigot.util.SpigotAdapter;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Process world (un)load events.
 */
@Singleton
public final class WorldListener extends AbstractListener
{
    private final PowerBlockManager powerBlockManager;
    /** Aborts active animations before the world is saved and closed. */
    private final StructureActivityManager structureActivityManager;

    @Inject
    WorldListener(
        JavaPlugin javaPlugin,
        PowerBlockManager powerBlockManager,
        RestartableHolder restartableHolder,
        StructureActivityManager structureActivityManager)
    {
        super(restartableHolder, javaPlugin);
        this.powerBlockManager = powerBlockManager;
        this.structureActivityManager = structureActivityManager;
    }

    @Override
    public void initialize()
    {
        super.initialize();
        for (final World world : Bukkit.getWorlds())
            powerBlockManager.loadWorld(world.getName());
    }

    @EventHandler(ignoreCancelled = true)
    public void onWorldLoad(WorldLoadEvent event)
    {
        powerBlockManager.loadWorld(event.getWorld().getName());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event)
    {
        final var world = SpigotAdapter.wrapWorld(event.getWorld());
        structureActivityManager.abortAnimators(animator -> animator.getSnapshot().getWorld().equals(world));
        powerBlockManager.unloadWorld(event.getWorld().getName());
    }

}
