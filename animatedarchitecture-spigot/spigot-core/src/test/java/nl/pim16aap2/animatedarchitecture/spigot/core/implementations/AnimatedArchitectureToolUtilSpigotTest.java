package nl.pim16aap2.animatedarchitecture.spigot.core.implementations;

import nl.pim16aap2.animatedarchitecture.core.api.IExecutor;
import nl.pim16aap2.animatedarchitecture.core.exceptions.CommandExecutionException;
import nl.pim16aap2.animatedarchitecture.core.exceptions.ToolInventoryFullException;
import nl.pim16aap2.animatedarchitecture.core.localization.PersonalizedLocalizer;
import nl.pim16aap2.animatedarchitecture.core.managers.ToolUserManager;
import nl.pim16aap2.animatedarchitecture.core.tooluser.ToolUser;
import nl.pim16aap2.animatedarchitecture.spigot.util.implementations.WrappedPlayer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnimatedArchitectureToolUtilSpigotTest
{
    @Mock
    private JavaPlugin plugin;

    @Mock
    private ToolUserManager manager;

    @Mock
    private IExecutor executor;

    @Mock
    private ToolUser owner;

    @Mock
    private WrappedPlayer player;

    @Mock
    private Player bukkitPlayer;

    private AnimatedArchitectureToolUtilSpigot tools;

    @BeforeEach
    void init()
    {
        when(plugin.getName()).thenReturn("AnimatedArchitecture");
        when(owner.getPlayer()).thenReturn(player);
        when(executor.runOnMainThreadWithResponse(any())).thenAnswer(invocation ->
        {
            invocation.getArgument(0, Runnable.class).run();
            return CompletableFuture.completedFuture(null);
        });
        tools = new AnimatedArchitectureToolUtilSpigot(plugin, executor, manager);
    }

    @Test
    void giveToPlayer_shouldSuppressGenericErrorForCancelledSession()
    {
        assertExpectedCancellation();
        verifyNoInteractions(player);
    }

    @Test
    void giveToPlayer_shouldSuppressGenericErrorForReplacedSession()
    {
        when(owner.isActive()).thenReturn(true);
        when(manager.getToolUser(player)).thenReturn(Optional.of(mock(ToolUser.class)));

        assertExpectedCancellation();
        verifyNoInteractions(player);
    }

    @Test
    void giveToPlayer_shouldSuppressGenericErrorAfterLogout()
    {
        when(owner.isActive()).thenReturn(true);
        when(manager.getToolUser(player)).thenReturn(Optional.of(owner));
        when(player.getBukkitPlayer()).thenReturn(bukkitPlayer);

        assertExpectedCancellation();
        verify(bukkitPlayer, never()).getInventory();
    }

    private void assertExpectedCancellation()
    {
        final var delivery = tools.giveToPlayer(owner, "name", "lore").toCompletableFuture();
        assertThatThrownBy(delivery::join).isInstanceOf(CompletionException.class)
            .cause().isInstanceOfSatisfying(CommandExecutionException.class,
                ex -> assertThat(ex.isUserInformed()).isTrue());
    }

    @Test
    void giveToPlayer_shouldReportFullInventoryWithoutReplacingHeldItem()
    {
        // setup
        when(owner.isActive()).thenReturn(true);
        when(owner.getToolId()).thenReturn(UUID.randomUUID());
        when(manager.getToolUser(player)).thenReturn(Optional.of(owner));
        when(player.getBukkitPlayer()).thenReturn(bukkitPlayer);
        when(bukkitPlayer.isOnline()).thenReturn(true);
        final var localizer = mock(PersonalizedLocalizer.class);
        when(player.getPersonalizedLocalizer()).thenReturn(localizer);
        when(localizer.getMessage("name")).thenReturn("Tool");
        when(localizer.getMessage("lore")).thenReturn("Instructions");
        final PlayerInventory inventory = mock();
        when(bukkitPlayer.getInventory()).thenReturn(inventory);
        final ItemStack held = mock();
        when(inventory.getItem(0)).thenReturn(held);
        when(inventory.addItem(any(ItemStack.class))).thenAnswer(invocation ->
        {
            final var leftovers = new HashMap<Integer, ItemStack>();
            leftovers.put(0, invocation.getArgument(0, ItemStack.class));
            return leftovers;
        });
        final ItemMeta meta = mock();
        final PersistentDataContainer data = mock();
        when(meta.getPersistentDataContainer()).thenReturn(data);
        try (var items = mockConstruction(ItemStack.class, (item, context) ->
        {
            when(item.hasItemMeta()).thenReturn(true);
            when(item.getItemMeta()).thenReturn(meta);
        }))
        {
            // execute
            final var delivery = tools.giveToPlayer(owner, "name", "lore").toCompletableFuture();

            // verify
            assertThatThrownBy(delivery::join).hasCauseInstanceOf(ToolInventoryFullException.class);
            verify(inventory, never()).setItem(anyInt(), any());
            verify(inventory).addItem(items.constructed().getFirst());
        }
    }

    @Test
    void removeTool_shouldReturnFailedStageWhenInlineInventoryAccessThrows()
    {
        // setup
        final var error = new IllegalStateException("Inventory unavailable");
        when(owner.getToolId()).thenReturn(UUID.randomUUID());
        when(player.getBukkitPlayer()).thenReturn(bukkitPlayer);
        when(bukkitPlayer.getInventory()).thenThrow(error);

        // execute
        final var removal = tools.removeTool(owner).toCompletableFuture();

        // verify
        assertThatThrownBy(removal::join).hasCause(error);
    }

    @Test
    void removeTool_shouldKeepReplacementAndOrdinaryStick()
    {
        // setup
        final UUID id = UUID.randomUUID();
        when(owner.getToolId()).thenReturn(id);
        when(player.getBukkitPlayer()).thenReturn(bukkitPlayer);
        final PlayerInventory inventory = mock();
        when(bukkitPlayer.getInventory()).thenReturn(inventory);
        final var old = stick(id);
        final var replacement = stick(UUID.randomUUID());
        final var ordinary = mock(ItemStack.class);
        when(ordinary.getType()).thenReturn(Material.STICK);
        when(inventory.iterator()).thenReturn(List.of(old, replacement, ordinary).listIterator());
        doCallRealMethod().when(inventory).forEach(any());

        // execute
        tools.removeTool(owner).toCompletableFuture().join();

        // verify
        verify(old).setAmount(0);
        verify(replacement, never()).setAmount(anyInt());
        verify(ordinary, never()).setAmount(anyInt());
    }

    private ItemStack stick(UUID id)
    {
        final ItemStack stick = mock();
        final ItemMeta meta = mock();
        final PersistentDataContainer data = mock();
        when(stick.getType()).thenReturn(Material.STICK);
        when(stick.getItemMeta()).thenReturn(meta);
        when(meta.getPersistentDataContainer()).thenReturn(data);
        when(data.get(new NamespacedKey(plugin, "ANIMATED_ARCHITECTURE_TOOL"), PersistentDataType.BYTE))
            .thenReturn((byte) 1);
        when(data.get(new NamespacedKey(plugin, "tool_session"), PersistentDataType.STRING))
            .thenReturn(id.toString());
        return stick;
    }
}
