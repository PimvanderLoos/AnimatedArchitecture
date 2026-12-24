package nl.pim16aap2.animatedarchitecture.spigot.core.implementations;

import com.google.common.flogger.StackSize;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import lombok.CustomLog;
import nl.pim16aap2.animatedarchitecture.core.api.IAnimatedArchitectureToolUtil;
import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.api.IPlayer;
import nl.pim16aap2.animatedarchitecture.core.exceptions.CommandExecutionException;
import nl.pim16aap2.animatedarchitecture.core.managers.ToolUserManager;
import nl.pim16aap2.animatedarchitecture.core.tooluser.ToolUser;
import nl.pim16aap2.util.reflection.ReflectionBuilder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Implementation of {@link IAnimatedArchitectureToolUtil} for Spigot.
 * <p>
 * This class is responsible for giving the player the Animated Architecture tool and removing it from the player.
 */
@Singleton
@CustomLog
public class AnimatedArchitectureToolUtilSpigot implements IAnimatedArchitectureToolUtil
{
    private static final Material TOOL_MATERIAL = Material.STICK;

    private static final Enchantment TOOL_ENCHANTMENT = ReflectionBuilder
        .findField()
        .inClass(Enchantment.class)
        .withName("LUCK", "LUCK_OF_THE_SEA")
        .ofType(Enchantment.class)
        .get(null);

    private final NamespacedKey animatedArchitectureToolKey;
    private final NamespacedKey sessionKey;
    private final IExecutor executor;
    private final ToolUserManager toolUsers;

    @Inject
    public AnimatedArchitectureToolUtilSpigot(JavaPlugin javaPlugin, IExecutor executor, ToolUserManager toolUsers)
    {
        animatedArchitectureToolKey = new NamespacedKey(javaPlugin, "ANIMATED_ARCHITECTURE_TOOL");
        sessionKey = new NamespacedKey(javaPlugin, "tool_session");
        this.executor = executor;
        this.toolUsers = toolUsers;
    }

    @Override
    public CompletionStage<Void> giveToPlayer(ToolUser owner, String nameKey, String loreKey)
    {
        return onMainThread(() -> giveTool(owner, nameKey, loreKey));
    }

    private CompletionStage<Void> onMainThread(Runnable action)
    {
        try
        {
            return executor.runOnMainThreadWithResponse(action).minimalCompletionStage();
        }
        catch (RuntimeException e)
        {
            // The executor invokes the action inline when already on the main thread.
            return CompletableFuture.failedStage(e);
        }
    }

    @SuppressWarnings("ReferenceEquality")
    private void giveTool(ToolUser owner, String nameKey, String loreKey)
    {
        final IPlayer player = owner.getPlayer();
        if (!owner.isActive() || toolUsers.getToolUser(player).orElse(null) != owner) //NOPMD - Session identity
            throw new IllegalStateException("Tool session is no longer active");
        final Player spigotPlayer = PlayerFactorySpigot.unwrapPlayer(player);
        if (spigotPlayer == null || !spigotPlayer.isOnline())
            throw new IllegalStateException("Cannot give a tool to an offline player");

        final ItemStack tool = new ItemStack(TOOL_MATERIAL, 1);
        tool.addUnsafeEnchantment(TOOL_ENCHANTMENT, 1);

        final ItemMeta itemMeta = tool.hasItemMeta() ?
            tool.getItemMeta() :
            Bukkit.getItemFactory().getItemMeta(tool.getType());

        if (itemMeta == null)
            throw new IllegalArgumentException("Tried to create tool from invalid item: " + tool);

        final var localizer = player.getPersonalizedLocalizer();
        itemMeta.getPersistentDataContainer().set(animatedArchitectureToolKey, PersistentDataType.BYTE, (byte) 1);
        itemMeta.getPersistentDataContainer().set(sessionKey, PersistentDataType.STRING, owner.getToolId().toString());
        itemMeta.setDisplayName(localizer.getMessage(nameKey));
        itemMeta.setLore(Arrays.asList(localizer.getMessage(loreKey).split("\n")));
        itemMeta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        tool.setItemMeta(itemMeta);

        // An older session's queued removal may not have run yet.
        removeTools(spigotPlayer, null);
        final var inventory = spigotPlayer.getInventory();
        final int heldSlot = inventory.getHeldItemSlot();
        if (inventory.getItem(heldSlot) == null)
            inventory.setItem(heldSlot, tool);
        else if (!inventory.addItem(tool).isEmpty())
        {
            player.sendError("tool_user.base.error.inventory_full");
            throw new CommandExecutionException(true, "Cannot give a tool because the inventory is full");
        }
    }

    @Override
    public CompletionStage<Void> removeTool(ToolUser owner)
    {
        return onMainThread(() ->
        {
            final Player player = PlayerFactorySpigot.unwrapPlayer(owner.getPlayer());
            if (player != null)
                removeTools(player, owner.getToolId().toString());
        });
    }

    private void removeTools(Player player, @Nullable String session)
    {
        player.getInventory().forEach(item ->
        {
            if (item == null || item.getType() != TOOL_MATERIAL)
                return;
            final ItemMeta meta = item.getItemMeta();
            if (meta == null || !isToolMeta(meta))
                return;
            final String toolSession = meta.getPersistentDataContainer().get(sessionKey, PersistentDataType.STRING);
            if (session == null || session.equals(toolSession))
                item.setAmount(0);
        });
    }

    public boolean isTool(@Nullable ItemStack item)
    {
        if (item == null || item.getType() != TOOL_MATERIAL)
            return false;

        final ItemMeta itemMeta = item.getItemMeta();
        return itemMeta != null && isToolMeta(itemMeta);
    }

    private boolean isToolMeta(ItemMeta itemMeta)
    {
        return itemMeta.getPersistentDataContainer().get(animatedArchitectureToolKey, PersistentDataType.BYTE) != null;
    }

    @Override
    public boolean isPlayerHoldingTool(IPlayer player)
    {
        final Player spigotPlayer = PlayerFactorySpigot.unwrapPlayer(player);
        if (spigotPlayer == null)
        {
            log.atError().withStackTrace(StackSize.FULL).log("Failed to obtain Spigot player: '%s'", player.getUUID());
            return false;
        }

        return isPlayerHoldingTool(spigotPlayer);
    }

    public boolean isPlayerHoldingTool(Player player)
    {
        return isTool(player.getInventory().getItemInMainHand());
    }
}
