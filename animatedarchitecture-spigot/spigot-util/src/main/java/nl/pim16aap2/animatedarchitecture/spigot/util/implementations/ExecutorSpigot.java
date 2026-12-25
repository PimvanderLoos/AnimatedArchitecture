package nl.pim16aap2.animatedarchitecture.spigot.util.implementations;

import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import lombok.CustomLog;
import lombok.experimental.ExtensionMethod;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IScheduledTask;
import nl.pim16aap2.animatedarchitecture.core.api.debugging.IDebuggable;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.IRestartable;
import nl.pim16aap2.animatedarchitecture.core.api.restartable.RestartableHolder;
import nl.pim16aap2.animatedarchitecture.core.util.CompletableFutureExtensions;
import nl.pim16aap2.animatedarchitecture.core.util.StringUtil;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Implementation of {@link IExecutor} for the Spigot platform.
 */
@Singleton
@CustomLog
@ExtensionMethod(CompletableFutureExtensions.class)
public final class ExecutorSpigot implements IExecutor, IRestartable, IDebuggable
{
    private final JavaPlugin plugin;
    private final long mainThreadId;

    private volatile ExecutorService executor = newVirtualExecutorService();

    @Inject
    public ExecutorSpigot(
        JavaPlugin plugin,
        @Named("mainThreadId") long mainThreadId,
        RestartableHolder restartableHolder)
    {
        this.plugin = plugin;
        this.mainThreadId = mainThreadId;

        restartableHolder.registerRestartable(this);
    }

    @Override
    public ExecutorService getVirtualExecutor()
    {
        return executor;
    }

    @Override
    public <T> CompletableFuture<T> scheduleOnMainThread(Supplier<T> supplier)
    {
        final CompletableFuture<T> result = new CompletableFuture<>();
        try
        {
            final int taskId = Bukkit.getScheduler().scheduleSyncDelayedTask(plugin, () ->
            {
                try
                {
                    result.complete(supplier.get());
                }
                catch (Throwable throwable)
                {
                    result.completeExceptionally(throwable);
                }
            });
            if (taskId == -1)
                result.completeExceptionally(new IllegalStateException("Main-thread task could not be scheduled"));
        }
        catch (RuntimeException e)
        {
            result.completeExceptionally(e);
        }
        return result;
    }

    @Override
    public void scheduleOnMainThread(Runnable runnable)
    {
        Bukkit.getScheduler().scheduleSyncDelayedTask(plugin, safeRunnable(runnable));
    }

    @Override
    public <T> CompletableFuture<T> supplyAsync(Supplier<T> supplier)
    {
        final CompletableFuture<T> result = new CompletableFuture<>();
        //noinspection deprecation
        Bukkit.getScheduler().scheduleAsyncDelayedTask(plugin, () -> result.complete(loggedSupplier(supplier).get()));
        return result;
    }

    @Override
    public IScheduledTask runAsync(Runnable runnable)
    {
        final BukkitTask task = Bukkit.getScheduler().runTaskAsynchronously(plugin, safeRunnable(runnable));
        return task::cancel;
    }

    @Override
    public IScheduledTask runSync(Runnable runnable)
    {
        final BukkitTask task = Bukkit.getScheduler().runTask(plugin, safeRunnable(runnable));
        return task::cancel;
    }

    private static long toTicks(long milliseconds)
    {
        return Math.round(milliseconds / 50D);
    }

    @Override
    public IScheduledTask runAsyncRepeated(Runnable runnable, long delay, long period)
    {
        final BukkitTask task = Bukkit.getScheduler()
            .runTaskTimerAsynchronously(plugin, safeRunnable(runnable), toTicks(delay), toTicks(period));
        return task::cancel;
    }

    @Override
    public IScheduledTask runSyncRepeated(Runnable runnable, long delay, long period)
    {
        final BukkitTask task = Bukkit.getScheduler()
            .runTaskTimer(plugin, safeRunnable(runnable), toTicks(delay), toTicks(period));
        return task::cancel;
    }

    @Override
    public IScheduledTask runAsyncLater(Runnable runnable, long delay)
    {
        final BukkitTask task = Bukkit.getScheduler()
            .runTaskLaterAsynchronously(plugin, safeRunnable(runnable), toTicks(delay));
        return task::cancel;
    }

    @Override
    public IScheduledTask runSyncLater(Runnable runnable, long delay)
    {
        final BukkitTask task = Bukkit.getScheduler()
            .runTaskLater(plugin, safeRunnable(runnable), toTicks(delay));
        return task::cancel;
    }

    @Override
    public boolean isMainThread(long threadId)
    {
        return threadId == mainThreadId;
    }

    private Runnable safeRunnable(Runnable runnable)
    {
        return () ->
        {
            try
            {
                runnable.run();
            }
            catch (Exception e)
            {
                log.atError().withCause(e).log("Encountered an exception while executing a runnable.");
            }
        };
    }

    private <T> Supplier<T> loggedSupplier(Supplier<T> supplier)
    {
        return () ->
        {
            try
            {
                return supplier.get();
            }
            catch (Exception e)
            {
                log.atError().withCause(e).log("Encountered an exception while executing a supplier.");
                throw new RuntimeException(e);
            }
        };
    }

    @Override
    public void initialize()
    {
        // It is already initialized and running before the first call to this method.
        if (!executor.isShutdown())
            return;
        executor = newVirtualExecutorService();
    }

    @Override
    public void shutDown()
    {
        final var executor0 = executor;
        executor0.shutdown();
        try
        {
            if (!executor0.awaitTermination(30, TimeUnit.SECONDS))
                log.atError().log("Timed out waiting to terminate General ExecutorService!");
        }
        catch (InterruptedException exception)
        {
            Thread.currentThread().interrupt();
            throw new RuntimeException(
                "Thread got interrupted waiting for General ExecutorService to terminate!",
                exception
            );
        }
    }

    /**
     * Instantiates a new virtual executor service.
     *
     * @return the executor service
     */
    private static ExecutorService newVirtualExecutorService()
    {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Override
    public String getDebugInformation()
    {
        return "General " + StringUtil.toString(executor);
    }
}
