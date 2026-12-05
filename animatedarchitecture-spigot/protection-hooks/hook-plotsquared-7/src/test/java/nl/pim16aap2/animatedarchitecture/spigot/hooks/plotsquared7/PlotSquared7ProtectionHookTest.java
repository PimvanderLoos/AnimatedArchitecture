package nl.pim16aap2.animatedarchitecture.spigot.hooks.plotsquared7;

import com.plotsquared.bukkit.util.BukkitUtil;
import com.plotsquared.core.permissions.Permission;
import com.plotsquared.core.plot.Plot;
import com.plotsquared.core.plot.PlotArea;
import com.plotsquared.core.util.MinecraftVersion;
import net.kyori.adventure.platform.bukkit.BukkitAudiences;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.util.Cuboid;
import nl.pim16aap2.animatedarchitecture.core.util.vector.Vector3Di;
import nl.pim16aap2.animatedarchitecture.spigot.util.api.IPermissionsManagerSpigot;
import nl.pim16aap2.animatedarchitecture.spigot.util.hooks.IFakePlayer;
import nl.pim16aap2.animatedarchitecture.spigot.util.hooks.ProtectionHookContext;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlotSquared7ProtectionHookTest
{
    private final World world = mock(World.class);
    private final IPermissionsManagerSpigot permissions = mock(IPermissionsManagerSpigot.class);
    private final IExecutor executor = mock(IExecutor.class);
    private final PlotSquared7ProtectionHook hook = new PlotSquared7ProtectionHook(
        new ProtectionHookContext(null, null, permissions, executor));

    @BeforeAll
    static void initializeBukkitUtil() throws ClassNotFoundException
    {
        // Initialize server-bound static helpers before mocking BukkitUtil.adapt().
        try (
            final var versions = mockStatic(MinecraftVersion.class);
            final var plugins = mockStatic(JavaPlugin.class);
            final var audiences = mockStatic(BukkitAudiences.class))
        {
            versions.when(MinecraftVersion::current).thenReturn(new MinecraftVersion(21, 0, 0));
            Class.forName(BukkitUtil.class.getName());
        }
    }

    private CompletableFuture<Boolean> check(Player player, boolean cuboid)
    {
        if (cuboid)
            return hook.canBreakBlocksInCuboid(player, world, new Cuboid(
                new Vector3Di(381, 63, -419), new Vector3Di(381, 63, -418)));
        return hook.canBreakBlock(player, new Location(world, 381, 63, -419));
    }

    @ParameterizedTest
    @CsvSource({
        "true, true, true", "true, true, false", "true, false, true", "true, false, false",
        "false, true, true", "false, true, false", "false, false, true", "false, false, false"
    })
    void offlinePermissionsFinishBeforeMainThreadChecks(boolean fake, boolean cuboid, boolean allowed)
    {
        final Player player = fake ? mock(Player.class, withSettings().extraInterfaces(IFakePlayer.class)) :
            mock(Player.class);
        // Fake players may report online, as in the reported stack trace.
        when(player.isOnline()).thenReturn(fake);
        final CompletableFuture<Boolean> roadPermission = new CompletableFuture<>();
        when(permissions.hasPermissionOffline(eq(world), eq(player), anyString()))
            .thenAnswer(invocation -> Permission.PERMISSION_ADMIN_DESTROY_ROAD.toString()
                .equals(invocation.getArgument(2)) ? roadPermission : CompletableFuture.completedFuture(false));
        final Queue<Runnable> mainThreadTasks = new ArrayDeque<>();
        when(executor.runOnMainThread(org.mockito.ArgumentMatchers.<Supplier<Boolean>>any()))
            .thenAnswer(invocation ->
            {
                final Supplier<Boolean> task = invocation.getArgument(0);
                final CompletableFuture<Boolean> result = new CompletableFuture<>();
                mainThreadTasks.add(() -> result.complete(task.get()));
                return result;
            });

        final var psLocation = mock(com.plotsquared.core.location.Location.class);
        final PlotArea area = mock(PlotArea.class);
        when(psLocation.getPlotArea()).thenReturn(area);
        when(area.getMinBuildHeight()).thenReturn(0);
        when(area.getMaxBuildHeight()).thenReturn(256);
        try (final var bukkitUtil = mockStatic(BukkitUtil.class))
        {
            bukkitUtil.when(() -> BukkitUtil.adapt(any(Location.class))).thenReturn(psLocation);
            final CompletableFuture<Boolean> result = check(player, cuboid);
            assertFalse(result.isDone());
            verifyNoInteractions(executor);
            bukkitUtil.verifyNoInteractions();

            roadPermission.complete(allowed);
            assertFalse(result.isDone());
            assertEquals(1, mainThreadTasks.size());
            bukkitUtil.verifyNoInteractions();
            mainThreadTasks.remove().run();
            assertEquals(allowed, result.join());
            verify(permissions, times(6)).hasPermissionOffline(eq(world), eq(player), anyString());
            verify(permissions, never()).hasPermission(any(Player.class), anyString());
        }
    }

    @ParameterizedTest
    @CsvSource({"true, true", "true, false", "false, true", "false, false"})
    void unownedPlotsUseTheirOwnPermission(boolean cuboid, boolean allowed)
    {
        final Player player = mock(Player.class, withSettings().extraInterfaces(IFakePlayer.class));
        when(permissions.hasPermissionOffline(eq(world), eq(player), anyString()))
            .thenAnswer(invocation -> CompletableFuture.completedFuture(allowed &&
                Permission.PERMISSION_ADMIN_DESTROY_UNOWNED.toString().equals(invocation.getArgument(2))));
        when(executor.runOnMainThread(org.mockito.ArgumentMatchers.<Supplier<Boolean>>any()))
            .thenAnswer(invocation -> CompletableFuture.completedFuture(
                invocation.<Supplier<Boolean>>getArgument(0).get()));
        final var psLocation = mock(com.plotsquared.core.location.Location.class);
        final PlotArea area = mock(PlotArea.class);
        when(psLocation.getPlotArea()).thenReturn(area);
        when(area.getMinBuildHeight()).thenReturn(0);
        when(area.getMaxBuildHeight()).thenReturn(256);
        when(area.getPlot(psLocation)).thenReturn(mock(Plot.class));
        try (final var bukkitUtil = mockStatic(BukkitUtil.class))
        {
            bukkitUtil.when(() -> BukkitUtil.adapt(any(Location.class))).thenReturn(psLocation);
            assertEquals(allowed, check(player, cuboid).join());
            verify(permissions, never()).hasPermission(any(Player.class), anyString());
        }
    }

    @Test
    void permissionFailureDoesNotAllowOrRunWorldChecks()
    {
        final Player player = mock(Player.class, withSettings().extraInterfaces(IFakePlayer.class));
        when(permissions.hasPermissionOffline(eq(world), eq(player), anyString()))
            .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Permission provider failed")));

        assertThrows(CompletionException.class, () -> check(player, true).join());
        verifyNoInteractions(executor);
    }

    @Test
    void onlinePlayersKeepSynchronousPermissionChecks()
    {
        final Player player = mock(Player.class);
        when(player.isOnline()).thenReturn(true);
        when(executor.runOnMainThread(org.mockito.ArgumentMatchers.<Supplier<Boolean>>any()))
            .thenAnswer(invocation -> CompletableFuture.completedFuture(
                invocation.<Supplier<Boolean>>getArgument(0).get()));
        when(permissions.hasPermission(player, Permission.PERMISSION_ADMIN_DESTROY_ROAD.toString()))
            .thenReturn(false);
        final var psLocation = mock(com.plotsquared.core.location.Location.class);
        when(psLocation.getPlotArea()).thenReturn(mock(PlotArea.class));
        try (final var bukkitUtil = mockStatic(BukkitUtil.class))
        {
            bukkitUtil.when(() -> BukkitUtil.adapt(any(Location.class))).thenReturn(psLocation);
            assertFalse(check(player, false).join());
            verify(permissions).hasPermission(player, Permission.PERMISSION_ADMIN_DESTROY_ROAD.toString());
            verify(permissions, never()).hasPermissionOffline(any(), any(), anyString());
        }
    }
}
