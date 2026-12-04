package com.example.moregraves.grave;

import com.example.moregraves.MoreGravesPlugin;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

public final class GraveListener implements Listener {

    private final MoreGravesPlugin plugin;
    private final GraveManager graveManager;

    public GraveListener(MoreGravesPlugin plugin, GraveManager graveManager) {
        this.plugin = plugin;
        this.graveManager = graveManager;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (event.getKeepInventory()) {
            return;
        }

        Player player = event.getEntity();
        boolean created = graveManager.createGrave(
                player,
                player.getLocation(),
                graveManager.formatDeathCause(player, event.getDeathMessage()),
                event.getDroppedExp()
        );
        if (!created) {
            return;
        }

        event.getDrops().clear();
        event.setDroppedExp(0);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        Block block = event.getClickedBlock();
        if (block == null || block.getType() == Material.AIR) {
            return;
        }

        graveManager.getByLocation(block.getLocation()).ifPresent(record -> {
            Player player = event.getPlayer();
            if (!graveManager.canOpen(player, record)) {
                event.setCancelled(true);
                graveManager.notifyDenied(player);
                return;
            }

            event.setCancelled(true);
            if (player.isSneaking()) {
                graveManager.restoreGrave(player, block.getLocation());
            } else {
                graveManager.openGravePreview(player, block.getLocation());
            }
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Location location = event.getBlock().getLocation();
        graveManager.getByLocation(location).ifPresent(record -> {
            if (!graveManager.canOpen(event.getPlayer(), record)) {
                event.setCancelled(true);
                graveManager.notifyDenied(event.getPlayer());
                return;
            }
            event.setDropItems(false);
            event.setCancelled(true);
            graveManager.breakGrave(location);
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(block -> graveManager.protectFromExternalBreak(block.getLocation()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(block -> graveManager.protectFromExternalBreak(block.getLocation()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockPistonExtend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(block -> graveManager.protectFromExternalBreak(block.getLocation()))
                || graveManager.protectFromExternalBreak(event.getBlock().getRelative(event.getDirection()).getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockPistonRetract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(block -> graveManager.protectFromExternalBreak(block.getLocation()))
                || graveManager.protectFromExternalBreak(event.getBlock().getRelative(event.getDirection()).getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockFromTo(BlockFromToEvent event) {
        if (graveManager.protectFromExternalBreak(event.getBlock().getLocation())
                || graveManager.protectFromExternalBreak(event.getToBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        if (!graveManager.isPreviewInventory(player)) {
            return;
        }

        event.setCancelled(true);
        graveManager.handlePreviewClick(
                player,
                event.getClickedInventory(),
                event.getView().getTopInventory(),
                event.getRawSlot(),
                event.getClick()
        );
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !graveManager.isPreviewInventory(player)) {
            return;
        }

        event.setCancelled(true);
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            graveManager.handlePreviewClose(player, event.getInventory());
        }
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin, () -> graveManager.givePendingCompass(player));
    }
}
