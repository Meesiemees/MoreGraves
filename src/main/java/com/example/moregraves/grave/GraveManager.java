package com.example.moregraves.grave;

import com.example.moregraves.MoreGravesPlugin;
import com.example.moregraves.util.MessageUtil;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Skull;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;
import org.bukkit.util.Vector;

public final class GraveManager {

    private static final int STORAGE_SLOTS = 36;
    private static final int ARMOR_SLOTS = 4;
    private static final int BONUS_SLOTS = 4;
    private static final Map<String, String> HEAD_STYLES = Map.of(
            "tombstone", "http://textures.minecraft.net/texture/114f1e163335cd1b232747610329496286aa7d727d82dad22f79844c1a59f526",
            "grave", "http://textures.minecraft.net/texture/b7cab56c82cb81bdb9979a464bc9d3ba3e6722ba122cf6c52873010a2b59aefe",
            "dark", "http://textures.minecraft.net/texture/29f27773f08dcc685473a21f6476feb6aad89ac24a13f04ef63692b9ac9fea90"
    );
    private final MoreGravesPlugin plugin;
    private final File gravesFile;
    private final YamlConfiguration gravesConfig;
    private final Map<UUID, GraveRecord> graves = new HashMap<>();
    private final Map<UUID, UUID> holograms = new HashMap<>();
    private final Map<UUID, UUID> openPreviewGraves = new HashMap<>();
    private final Map<UUID, Inventory> openPreviewInventories = new HashMap<>();
    private final Map<UUID, UUID> pendingCompasses = new HashMap<>();
    private BukkitTask tickerTask;

    public GraveManager(MoreGravesPlugin plugin) {
        this.plugin = plugin;
        this.gravesFile = new File(plugin.getDataFolder(), "graves.yml");
        this.gravesConfig = YamlConfiguration.loadConfiguration(gravesFile);
    }

    public void startTasks() {
        long interval = Math.max(20L, plugin.getConfig().getLong("grave.update-interval-ticks", 20L));
        this.tickerTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, interval, interval);
    }

    public void shutdown() {
        if (tickerTask != null) {
            tickerTask.cancel();
        }
        clearHolograms();
        saveAll();
    }

    public void reload() {
        plugin.reloadConfig();
        loadAll();
        if (tickerTask != null) {
            tickerTask.cancel();
        }
        startTasks();
    }

    public void loadAll() {
        clearHolograms();
        graves.clear();
        if (!gravesFile.exists()) {
            saveAll();
            return;
        }

        ConfigurationSection section = gravesConfig.getConfigurationSection("graves");
        if (section == null) {
            return;
        }

        for (String key : section.getKeys(false)) {
            ConfigurationSection graveSection = section.getConfigurationSection(key);
            if (graveSection == null) {
                continue;
            }

            World world = getWorld(graveSection.getString("world"));
            if (world == null) {
                plugin.getLogger().warning("Skipped grave " + key + " because the world is missing.");
                continue;
            }

            Location baseLocation = new Location(
                    world,
                    graveSection.getDouble("base.x"),
                    graveSection.getDouble("base.y"),
                    graveSection.getDouble("base.z")
            );
            Location markerLocation = null;
            if (graveSection.isConfigurationSection("marker")) {
                markerLocation = new Location(
                        world,
                        graveSection.getDouble("marker.x"),
                        graveSection.getDouble("marker.y"),
                        graveSection.getDouble("marker.z")
                );
            }

            GraveRecord record = new GraveRecord(
                    UUID.fromString(key),
                    UUID.fromString(Objects.requireNonNull(graveSection.getString("owner-id"))),
                    graveSection.getString("owner-name", "Unknown"),
                    baseLocation,
                    markerLocation,
                    readFixedItems(graveSection, "storage", STORAGE_SLOTS),
                    readFixedItems(graveSection, "armor", ARMOR_SLOTS),
                    graveSection.getItemStack("offhand"),
                    readFixedItems(graveSection, "bonus", BONUS_SLOTS),
                    graveSection.getString("head-style", "tombstone"),
                    graveSection.getString("death-cause", "Onbekend"),
                    graveSection.getInt("stored-experience"),
                    graveSection.getLong("created-at"),
                    graveSection.getLong("expires-at")
            );

            graves.put(record.id(), record);
            ensureStructure(record);
            spawnOrRefreshHologram(record);
        }
    }

    public void saveAll() {
        gravesConfig.set("graves", null);
        for (GraveRecord record : graves.values()) {
            String path = "graves." + record.id();
            gravesConfig.set(path + ".owner-id", record.ownerId().toString());
            gravesConfig.set(path + ".owner-name", record.ownerName());
            gravesConfig.set(path + ".world", record.baseLocation().getWorld().getName());
            gravesConfig.set(path + ".base.x", record.baseLocation().getBlockX());
            gravesConfig.set(path + ".base.y", record.baseLocation().getBlockY());
            gravesConfig.set(path + ".base.z", record.baseLocation().getBlockZ());
            if (record.markerLocation() != null) {
                gravesConfig.set(path + ".marker.x", record.markerLocation().getBlockX());
                gravesConfig.set(path + ".marker.y", record.markerLocation().getBlockY());
                gravesConfig.set(path + ".marker.z", record.markerLocation().getBlockZ());
            } else {
                gravesConfig.set(path + ".marker", null);
            }
            gravesConfig.set(path + ".created-at", record.createdAtEpochSecond());
            gravesConfig.set(path + ".expires-at", record.expiresAtEpochSecond());
            gravesConfig.set(path + ".storage", record.storageContents());
            gravesConfig.set(path + ".armor", record.armorContents());
            gravesConfig.set(path + ".offhand", record.offHand());
            gravesConfig.set(path + ".bonus", record.bonusContents());
            gravesConfig.set(path + ".head-style", record.headStyle());
            gravesConfig.set(path + ".death-cause", record.deathCause());
            gravesConfig.set(path + ".stored-experience", record.storedExperience());
        }

        try {
            gravesConfig.save(gravesFile);
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save graves.yml: " + exception.getMessage());
        }
    }

    public Optional<GraveRecord> getByLocation(Location location) {
        return graves.values().stream()
                .filter(record -> sameBlock(record.baseLocation(), location)
                        || (record.markerLocation() != null && sameBlock(record.markerLocation(), location)))
                .findFirst();
    }

    public boolean createGrave(Player player, Location deathLocation, String deathCause, int droppedExperience) {
        if (isDisabledLocation(deathLocation)) {
            return false;
        }
        PlayerInventory inventory = player.getInventory();
        ItemStack[] storage = cloneFixed(inventory.getStorageContents(), STORAGE_SLOTS);
        ItemStack[] armor = cloneFixed(inventory.getArmorContents(), ARMOR_SLOTS);
        ItemStack offHand = cloneItem(inventory.getItemInOffHand());
        ItemStack[] bonus = new ItemStack[BONUS_SLOTS];

        if (isCompletelyEmpty(storage, armor, offHand)) {
            return false;
        }

        bonus[0] = createPlayerHead(player);

        Location baseLocation = findPlacementLocation(player, deathLocation).orElse(null);
        if (baseLocation == null) {
            return false;
        }
        Location markerLocation = findMarkerLocation(baseLocation);

        long now = Instant.now().getEpochSecond();
        long lifetime = Math.max(60L, plugin.getConfig().getLong("grave.lifetime-seconds", 10800L));
        String headStyle = pickHeadStyle();
        GraveRecord record = new GraveRecord(
                UUID.randomUUID(),
                player.getUniqueId(),
                player.getName(),
                baseLocation,
                markerLocation,
                storage,
                armor,
                offHand,
                bonus,
                headStyle,
                deathCause,
                droppedExperience,
                now,
                now + lifetime
        );

        graves.put(record.id(), record);
        placeStructure(record);
        saveAll();
        spawnOrRefreshHologram(record);
        playSound(record.baseLocation(), "create");
        inventory.clear();
        pendingCompasses.put(player.getUniqueId(), record.id());
        player.sendMessage(message(player, "grave.compass"));

        player.sendMessage(message(player, "grave.created",
                Map.of(
                        "world", baseLocation.getWorld().getName(),
                        "x", Integer.toString(baseLocation.getBlockX()),
                        "y", Integer.toString(baseLocation.getBlockY()),
                        "z", Integer.toString(baseLocation.getBlockZ())
                )));
        return true;
    }

    public boolean canOpen(Player player, GraveRecord record) {
        String mode = plugin.getConfig().getString("grave.access-mode", null);
        if (mode == null || mode.isBlank()) {
            mode = plugin.getConfig().getBoolean("grave.only-owner-can-open", true) ? "owner" : "public";
        }
        if (mode.equalsIgnoreCase("public")) {
            return true;
        }
        if (mode.equalsIgnoreCase("admins")) {
            return player.hasPermission("moregraves.open.others") || player.hasPermission("moregraves.admin");
        }
        return player.getUniqueId().equals(record.ownerId())
                || player.hasPermission("moregraves.open.others")
                || player.hasPermission("moregraves.admin");
    }

    public void notifyDenied(Player player) {
        player.sendMessage(message(player, "grave.open-denied"));
    }

    public boolean restoreGrave(Player player, Location location) {
        Optional<GraveRecord> optional = getByLocation(location);
        if (optional.isEmpty()) {
            return false;
        }

        GraveRecord record = optional.get();
        if (!canOpen(player, record)) {
            notifyDenied(player);
            return true;
        }

        consumeGrave(record, true);
        restoreToPlayer(player, record);
        playSound(player.getLocation(), "restore");
        player.sendMessage(message(player, "grave.restored"));
        return true;
    }

    public boolean openGravePreview(Player player, Location location) {
        Optional<GraveRecord> optional = getByLocation(location);
        if (optional.isEmpty()) {
            return false;
        }

        GraveRecord record = optional.get();
        if (!canOpen(player, record)) {
            notifyDenied(player);
            return true;
        }

        Inventory inventory = Bukkit.createInventory(
                null,
                54,
                message(plugin.getLanguageManager().getDefaultLanguage(), "grave.preview-title", Map.of("player", record.ownerName()))
        );
        ItemStack[] preview = buildPreviewContents(record);
        for (int slot = 0; slot < preview.length && slot < inventory.getSize(); slot++) {
            inventory.setItem(slot, preview[slot]);
        }

        openPreviewGraves.put(player.getUniqueId(), record.id());
        openPreviewInventories.put(player.getUniqueId(), inventory);
        player.openInventory(inventory);
        return true;
    }

    public boolean isPreviewInventory(Player player) {
        return openPreviewGraves.containsKey(player.getUniqueId());
    }

    public boolean isPreviewTopInventory(Player player, Inventory inventory) {
        return inventory != null && inventory.equals(openPreviewInventories.get(player.getUniqueId()));
    }

    public void handlePreviewClose(Player player, Inventory inventory) {
        Inventory trackedInventory = openPreviewInventories.get(player.getUniqueId());
        if (trackedInventory == null || !trackedInventory.equals(inventory)) {
            return;
        }

        openPreviewGraves.remove(player.getUniqueId());
        openPreviewInventories.remove(player.getUniqueId());
    }

    public boolean handlePreviewClick(Player player, Inventory clickedInventory, Inventory topInventory, int rawSlot, ClickType clickType) {
        UUID graveId = openPreviewGraves.get(player.getUniqueId());
        Inventory previewInventory = openPreviewInventories.get(player.getUniqueId());
        if (graveId == null || previewInventory == null || topInventory == null || !previewInventory.equals(topInventory)) {
            return false;
        }

        // Only the grave UI itself is interactive; player inventory stays locked while preview is open.
        if (clickedInventory == null || !clickedInventory.equals(topInventory)) {
            return true;
        }

        if (rawSlot < 0 || rawSlot >= topInventory.getSize()) {
            return true;
        }

        GraveRecord record = graves.get(graveId);
        if (record == null) {
            player.closeInventory();
            return true;
        }

        ItemStack current = getRecordItemAtPreviewSlot(record, rawSlot);
        if (current == null || current.getType() == Material.AIR) {
            return true;
        }

        int amountToTake = clickType.isRightClick() ? 1 : current.getAmount();
        amountToTake = Math.max(1, Math.min(amountToTake, current.getAmount()));

        ItemStack taken = current.clone();
        taken.setAmount(amountToTake);

        int remainingAmount = current.getAmount() - amountToTake;
        ItemStack remaining = null;
        if (remainingAmount > 0) {
            remaining = current.clone();
            remaining.setAmount(remainingAmount);
        }

        GraveRecord updated = setRecordItemAtPreviewSlot(record, rawSlot, remaining);
        graves.put(graveId, updated);
        previewInventory.setItem(rawSlot, cloneItem(remaining));
        saveAll();
        plugin.getLogger().info(player.getName() + " took " + amountToTake + "x "
                + taken.getType() + " from grave " + record.id() + " (owner: " + record.ownerName() + ")");
        playSound(player.getLocation(), "open");

        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(taken);
        leftovers.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        player.updateInventory();

        if (isCompletelyEmpty(updated.storageContents(), updated.armorContents(), updated.offHand(), updated.bonusContents())) {
            removeGrave(updated, false, true);
            player.closeInventory();
        }

        return true;
    }

    public void givePendingCompass(Player player) {
        UUID graveId = pendingCompasses.remove(player.getUniqueId());
        if (graveId == null) {
            return;
        }

        GraveRecord record = graves.get(graveId);
        if (record == null) {
            return;
        }

        giveCompass(player, record);
    }

    public void breakGrave(Location location) {
        getByLocation(location).ifPresent(this::dropAndRemove);
    }

    public boolean protectFromExternalBreak(Location location) {
        return getByLocation(location).isPresent();
    }

    public List<GraveRecord> getGraves() {
        return graves.values().stream()
                .sorted(Comparator.comparingLong(GraveRecord::createdAtEpochSecond).reversed())
                .toList();
    }

    public boolean adminGiveCompass(Player sender, String ownerName) {
        Optional<GraveRecord> optional = findLatestGraveByOwnerName(ownerName);
        if (optional.isEmpty()) {
            return false;
        }
        giveCompass(sender, optional.get());
        return true;
    }

    public boolean adminTeleportToLatestGrave(Player sender, String ownerName) {
        Optional<GraveRecord> optional = findLatestGraveByOwnerName(ownerName);
        if (optional.isEmpty()) {
            return false;
        }

        Location target = optional.get().baseLocation().clone().add(0.5D, 1.0D, 0.5D);
        sender.teleport(target);
        return true;
    }

    public boolean adminRemoveLatestGrave(String ownerName) {
        Optional<GraveRecord> optional = findLatestGraveByOwnerName(ownerName);
        if (optional.isEmpty()) {
            return false;
        }

        removeGrave(optional.get(), false, true);
        return true;
    }

    public boolean adminRestoreLatestGrave(String ownerName) {
        Optional<GraveRecord> optional = findLatestGraveByOwnerName(ownerName);
        if (optional.isEmpty()) {
            return false;
        }

        GraveRecord record = optional.get();
        Player target = Bukkit.getPlayer(record.ownerId());
        if (target == null || !target.isOnline()) {
            return false;
        }

        consumeGrave(record, true);
        restoreToPlayer(target, record);
        target.sendMessage(message(target, "grave.restored"));
        return true;
    }

    public Optional<String> getLatestGraveOwnerName(String ownerName) {
        return findLatestGraveByOwnerName(ownerName).map(GraveRecord::ownerName);
    }

    private void closePreviewViewers(UUID graveId) {
        List<UUID> viewers = openPreviewGraves.entrySet().stream()
                .filter(entry -> entry.getValue().equals(graveId))
                .map(Map.Entry::getKey)
                .toList();

        for (UUID viewerId : viewers) {
            Inventory trackedInventory = openPreviewInventories.remove(viewerId);
            openPreviewGraves.remove(viewerId);
            Player viewer = Bukkit.getPlayer(viewerId);
            if (viewer != null && viewer.isOnline() && trackedInventory != null
                    && viewer.getOpenInventory().getTopInventory().equals(trackedInventory)) {
                viewer.closeInventory();
            }
        }
    }

    private void restoreToPlayer(Player player, GraveRecord record) {
        PlayerInventory inventory = player.getInventory();
        removeMatchingCompasses(player, record);
        dropCurrentInventory(player, inventory);
        inventory.setStorageContents(cloneFixed(record.storageContents(), STORAGE_SLOTS));
        inventory.setArmorContents(cloneFixed(record.armorContents(), ARMOR_SLOTS));
        inventory.setItemInOffHand(cloneItem(record.offHand()));
        giveBonusItems(player, record.bonusContents());
        removeMatchingCompasses(player, record);
        double percent = Math.max(0.0D, Math.min(100.0D,
                plugin.getConfig().getDouble("grave.restore-xp-percent", 50.0D)));
        player.giveExp(Math.max(0, (int) Math.round(record.storedExperience() * percent / 100.0D)));
        player.updateInventory();
    }

    private void dropCurrentInventory(Player player, PlayerInventory inventory) {
        dropItems(player.getLocation(), inventory.getStorageContents());
        dropItems(player.getLocation(), inventory.getArmorContents());
        dropItems(player.getLocation(), new ItemStack[]{inventory.getItemInOffHand()});
        inventory.clear();
    }

    private void dropRecordItems(GraveRecord record) {
        Location dropLocation = record.baseLocation().clone().add(0.5, 0.4, 0.5);
        dropItems(dropLocation, record.storageContents());
        dropItems(dropLocation, record.armorContents());
        dropItems(dropLocation, new ItemStack[]{record.offHand()});
        dropItems(dropLocation, record.bonusContents());
    }

    private void dropItems(Location location, ItemStack[] items) {
        for (ItemStack item : items) {
            if (item == null || item.getType() == Material.AIR) {
                continue;
            }
            Item dropped = location.getWorld().dropItemNaturally(location, item.clone());
            dropped.setVelocity(new Vector(0, 0.1, 0));
        }
    }

    private void tick() {
        cleanupOrphanedHolograms();
        cleanupDetachedHolograms();
        List<GraveRecord> ordered = graves.values().stream()
                .sorted(Comparator.comparingLong(GraveRecord::expiresAtEpochSecond))
                .toList();

        long now = Instant.now().getEpochSecond();
        for (GraveRecord record : ordered) {
            if (record.expiresAtEpochSecond() <= now) {
                dropAndRemove(record);
            } else {
                spawnOrRefreshHologram(record);
                spawnParticles(record);
            }
        }
    }

    private void dropAndRemove(GraveRecord record) {
        dropRecordItems(record);
        Player owner = Bukkit.getPlayer(record.ownerId());
        if (owner != null && owner.isOnline()) {
            owner.sendMessage(message(owner, "grave.broken"));
        }
        playSound(record.baseLocation(), "expire");
        Bukkit.broadcastMessage(message(plugin.getLanguageManager().getDefaultLanguage(), "grave.expired",
                Map.of("player", record.ownerName())));

        removeGrave(record, false, true);
    }

    private void consumeGrave(GraveRecord record, boolean breakBlock) {
        closePreviewViewers(record.id());
        removeHologram(record.id());
        cleanupNearbyHolograms(record);
        graves.remove(record.id());
        pendingCompasses.entrySet().removeIf(entry -> entry.getValue().equals(record.id()));
        if (breakBlock) {
            clearStructure(record);
        }
        saveAll();
    }

    private void removeGrave(GraveRecord record, boolean silent, boolean breakBlock) {
        consumeGrave(record, breakBlock);
        Player owner = Bukkit.getPlayer(record.ownerId());
        if (owner != null && owner.isOnline()) {
            removeMatchingCompasses(owner, record);
        }
        if (!silent) {
            plugin.getLogger().info("Removed grave " + record.id() + " for " + record.ownerName());
        }
    }

    private void placeStructure(GraveRecord record) {
        applyBaseBlock(record.baseLocation().getBlock(), record.headStyle());
        if (record.markerLocation() != null) {
            record.markerLocation().getBlock().setType(getMarkerMaterial(), false);
        }
    }

    private void ensureStructure(GraveRecord record) {
        applyBaseBlock(record.baseLocation().getBlock(), record.headStyle());
        if (record.markerLocation() != null) {
            if (record.markerLocation().getBlock().getType() != getMarkerMaterial()) {
                record.markerLocation().getBlock().setType(getMarkerMaterial(), false);
            }
        }
    }

    private void clearStructure(GraveRecord record) {
        if (record.baseLocation().getBlock().getType() == getBaseMaterial()) {
            record.baseLocation().getBlock().setType(Material.AIR, false);
        }
        if (record.markerLocation() != null
                && record.markerLocation().getBlock().getType() != Material.AIR
                && record.markerLocation().getBlock().getType() == getMarkerMaterial()) {
            record.markerLocation().getBlock().setType(Material.AIR, false);
        }
    }

    private Optional<Location> findPlacementLocation(Player player, Location deathLocation) {
        int radius = Math.max(1, plugin.getConfig().getInt("grave.search-radius", 3));
        List<Location> candidates = new ArrayList<>();
        World world = deathLocation.getWorld();
        int deathX = deathLocation.getBlockX();
        int deathY = deathLocation.getBlockY();
        int deathZ = deathLocation.getBlockZ();

        for (int y = -2; y <= 2; y++) {
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    candidates.add(new Location(world, deathX + x, deathY + y, deathZ + z));
                }
            }
        }

        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                int worldX = deathX + x;
                int worldZ = deathZ + z;
                findSafeSurfaceLocation(world, worldX, worldZ).ifPresent(candidates::add);
            }
        }

        Optional<Location> nearby = candidates.stream()
                .filter(this::isUsableSpot)
                .min(Comparator.comparingDouble(location -> location.distanceSquared(deathLocation)));
        if (nearby.isPresent()) {
            return nearby;
        }

        int extendedRadius = Math.max(16, radius * 4);
        List<Location> extended = new ArrayList<>();
        for (int x = -extendedRadius; x <= extendedRadius; x++) {
            for (int z = -extendedRadius; z <= extendedRadius; z++) {
                int worldX = deathX + x;
                int worldZ = deathZ + z;
                findSafeSurfaceLocation(world, worldX, worldZ).ifPresent(extended::add);
            }
        }

        Optional<Location> wider = extended.stream()
                .filter(this::isUsableSpot)
                .min(Comparator.comparingDouble(location -> location.distanceSquared(deathLocation)));
        if (wider.isPresent()) {
            return wider;
        }

        Location respawn = player.getBedSpawnLocation();
        if (respawn != null && respawn.getWorld() != null) {
            if (isUsableSpot(respawn)) {
                return Optional.of(respawn);
            }
            Optional<Location> respawnSurface = findSafeSurfaceLocation(respawn.getWorld(), respawn.getBlockX(), respawn.getBlockZ());
            if (respawnSurface.isPresent() && isUsableSpot(respawnSurface.get())) {
                return respawnSurface;
            }
        }

        Location spawn = world.getSpawnLocation();
        if (spawn != null && isUsableSpot(spawn)) {
            return Optional.of(spawn);
        }
        return findSafeSurfaceLocation(world, spawn.getBlockX(), spawn.getBlockZ()).filter(this::isUsableSpot);
    }

    private Optional<Location> findSafeSurfaceLocation(World world, int x, int z) {
        int minY = world.getMinHeight() + 1;
        for (int y = world.getMaxHeight() - 2; y >= minY; y--) {
            Location candidate = new Location(world, x, y + 1, z);
            if (isUsableSpot(candidate)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    private boolean isUsableSpot(Location location) {
        if (location.getWorld().getEnvironment() == World.Environment.NETHER && location.getBlockY() >= 127) {
            return false;
        }

        Block feet = location.getBlock();
        Block head = location.clone().add(0, 1, 0).getBlock();
        Block ground = location.clone().add(0, -1, 0).getBlock();
        if (feet.isLiquid() || head.isLiquid()) {
            return false;
        }
        if (!(feet.isEmpty() || feet.isPassable())) {
            return false;
        }
        if (!(head.isEmpty() || head.isPassable())) {
            return false;
        }
        if (!ground.getType().isSolid()) {
            return false;
        }

        Material groundType = ground.getType();
        return groundType != Material.LAVA
                && groundType != Material.WATER
                && groundType != Material.FIRE
                && groundType != Material.SOUL_FIRE;
    }

    private boolean isDisabledLocation(Location location) {
        String worldName = location.getWorld().getName();
        if (plugin.getConfig().getStringList("grave.disabled-worlds").stream()
                .anyMatch(value -> value.equalsIgnoreCase(worldName))) {
            return true;
        }
        String biomeName = location.getBlock().getBiome().name();
        return plugin.getConfig().getStringList("grave.disabled-biomes").stream()
                .anyMatch(value -> value.equalsIgnoreCase(biomeName));
    }

    private void playSound(Location location, String key) {
        if (!plugin.getConfig().getBoolean("grave.sounds.enabled", true)) {
            return;
        }
        String configured = plugin.getConfig().getString("grave.sounds." + key, "");
        if (configured == null || configured.isBlank()) {
            return;
        }
        try {
            location.getWorld().playSound(location, org.bukkit.Sound.valueOf(configured.toUpperCase()), 0.8F, 1.0F);
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().warning("Unknown grave sound: " + configured);
        }
    }

    private Location findMarkerLocation(Location baseLocation) {
        if (getMarkerMaterial() == Material.AIR) {
            return null;
        }
        Location above = baseLocation.clone().add(0, 1, 0);
        return (above.getBlock().isEmpty() || above.getBlock().isPassable()) ? above : null;
    }

    private Optional<GraveRecord> findLatestGraveByOwnerName(String ownerName) {
        return graves.values().stream()
                .filter(record -> record.ownerName().equalsIgnoreCase(ownerName))
                .max(Comparator.comparingLong(GraveRecord::createdAtEpochSecond));
    }

    private void spawnOrRefreshHologram(GraveRecord record) {
        ArmorStand armorStand = null;
        UUID entityId = holograms.get(record.id());
        if (entityId != null && Bukkit.getEntity(entityId) instanceof ArmorStand existing) {
            armorStand = existing;
        }

        double height = plugin.getConfig().getDouble("grave.hologram-height", 1.7D);
        Location anchor = record.baseLocation();
        Location holoLocation = anchor.clone().add(0.5, height, 0.5);
        if (armorStand == null) {
            armorStand = (ArmorStand) anchor.getWorld().spawnEntity(holoLocation, EntityType.ARMOR_STAND);
            armorStand.setVisible(false);
            armorStand.setGravity(false);
            armorStand.setMarker(true);
            armorStand.setSmall(true);
            armorStand.setCustomNameVisible(true);
            armorStand.setInvulnerable(true);
            armorStand.setPersistent(false);
            holograms.put(record.id(), armorStand.getUniqueId());
        } else {
            armorStand.teleport(holoLocation);
        }
        armorStand.setCustomName(buildHologramText(record));
    }

    private String buildHologramText(GraveRecord record) {
        long remaining = Math.max(0L, record.expiresAtEpochSecond() - Instant.now().getEpochSecond());
        long hours = remaining / 3600;
        long minutes = (remaining % 3600) / 60;
        long seconds = remaining % 60;
        if (System.currentTimeMillis() >= 0L) {
            return message(
                    plugin.getLanguageManager().getDefaultLanguage(),
                    "grave.hologram",
                    Map.of(
                            "player", record.ownerName(),
                            "cause", record.deathCause(),
                            "time", String.format("%02d:%02d:%02d", hours, minutes, seconds)
                    )
            );
        }
        return MessageUtil.colorize("&7[&bGrave&7] &f" + record.ownerName()
                + " &8• &c" + record.deathCause()
                + " &8• &e" + String.format("%02d:%02d:%02d", hours, minutes, seconds));
    }

    private void clearHolograms() {
        Iterator<UUID> iterator = holograms.values().iterator();
        while (iterator.hasNext()) {
            UUID entityId = iterator.next();
            if (entityId != null && Bukkit.getEntity(entityId) != null) {
                Bukkit.getEntity(entityId).remove();
            }
            iterator.remove();
        }
        cleanupDetachedHolograms();
    }

    private void removeHologram(UUID graveId) {
        UUID entityId = holograms.remove(graveId);
        if (entityId != null && Bukkit.getEntity(entityId) != null) {
            Bukkit.getEntity(entityId).remove();
        }
    }

    private void cleanupOrphanedHolograms() {
        Iterator<Map.Entry<UUID, UUID>> iterator = holograms.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, UUID> entry = iterator.next();
            GraveRecord record = graves.get(entry.getKey());
            if (record == null) {
                if (Bukkit.getEntity(entry.getValue()) != null) {
                    Bukkit.getEntity(entry.getValue()).remove();
                }
                iterator.remove();
                continue;
            }

            if (Bukkit.getEntity(entry.getValue()) instanceof ArmorStand armorStand) {
                if (!isExpectedHologramSpot(record, armorStand.getLocation())) {
                    armorStand.remove();
                    iterator.remove();
                }
            } else {
                iterator.remove();
            }
        }
    }

    private void cleanupNearbyHolograms(GraveRecord record) {
        Location anchor = record.baseLocation();
        double height = plugin.getConfig().getDouble("grave.hologram-height", 1.55D);
        Location expected = anchor.clone().add(0.5, height, 0.5);
        for (ArmorStand armorStand : anchor.getWorld().getNearbyEntitiesByType(ArmorStand.class, expected, 1.2D)) {
            if (isGraveHologram(armorStand, record.ownerName())) {
                armorStand.remove();
            }
        }
    }

    private void cleanupDetachedHolograms() {
        for (World world : Bukkit.getWorlds()) {
            for (ArmorStand armorStand : world.getEntitiesByClass(ArmorStand.class)) {
                if (!isGraveHologram(armorStand, null)) {
                    continue;
                }

                boolean matchesExistingGrave = graves.values().stream()
                        .anyMatch(record -> isExpectedHologramSpot(record, armorStand.getLocation()));
                if (!matchesExistingGrave) {
                    armorStand.remove();
                }
            }
        }
    }

    private boolean isGraveHologram(ArmorStand armorStand, String ownerName) {
        if (!armorStand.isCustomNameVisible() || armorStand.getCustomName() == null) {
            return false;
        }

        String name = armorStand.getCustomName();
        boolean looksLikeGrave = name.contains("Grave") || name.contains("grave.");
        if (!looksLikeGrave) {
            return false;
        }

        return ownerName == null || name.contains(ownerName);
    }

    private boolean isExpectedHologramSpot(GraveRecord record, Location location) {
        Location anchor = record.baseLocation();
        double height = plugin.getConfig().getDouble("grave.hologram-height", 1.55D);
        Location expected = anchor.clone().add(0.5, height, 0.5);
        return expected.getWorld().equals(location.getWorld())
                && expected.distanceSquared(location) < 0.25D;
    }

    private Material getBaseMaterial() {
        if (plugin.getConfig().getBoolean("grave.use-custom-head", true)) {
            return Material.PLAYER_HEAD;
        }
        String configured = plugin.getConfig().getString("grave.block", Material.WITHER_SKELETON_SKULL.name());
        Material material = Material.matchMaterial(configured);
        if (material == null || !material.isBlock()) {
            return Material.WITHER_SKELETON_SKULL;
        }
        return material;
    }

    private Material getMarkerMaterial() {
        String configured = plugin.getConfig().getString("grave.marker-block", Material.AIR.name());
        Material material = Material.matchMaterial(configured);
        if (material == null || !material.isBlock()) {
            return Material.AIR;
        }
        return material;
    }

    private World getWorld(String worldName) {
        return worldName == null ? null : Bukkit.getWorld(worldName);
    }

    private ItemStack[] readFixedItems(ConfigurationSection section, String path, int size) {
        ItemStack[] items = new ItemStack[size];
        List<?> raw = section.getList(path, List.of());
        for (int index = 0; index < size && index < raw.size(); index++) {
            Object object = raw.get(index);
            if (object instanceof ItemStack itemStack) {
                items[index] = itemStack;
            }
        }
        return items;
    }

    private boolean sameBlock(Location first, Location second) {
        return first.getWorld().equals(second.getWorld())
                && first.getBlockX() == second.getBlockX()
                && first.getBlockY() == second.getBlockY()
                && first.getBlockZ() == second.getBlockZ();
    }

    private ItemStack[] cloneFixed(ItemStack[] source, int size) {
        ItemStack[] result = new ItemStack[size];
        if (source == null) {
            return result;
        }
        for (int index = 0; index < size && index < source.length; index++) {
            result[index] = cloneItem(source[index]);
        }
        return result;
    }

    private ItemStack cloneItem(ItemStack item) {
        return item == null ? null : item.clone();
    }

    private void giveBonusItems(Player player, ItemStack[] items) {
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(cloneNonEmpty(items));
        leftovers.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
    }

    private ItemStack[] cloneNonEmpty(ItemStack[] items) {
        return java.util.Arrays.stream(items == null ? new ItemStack[0] : items)
                .filter(Predicate.not(Objects::isNull))
                .map(ItemStack::clone)
                .filter(item -> item.getType() != Material.AIR)
                .toArray(ItemStack[]::new);
    }

    private ItemStack createPlayerHead(Player player) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta rawMeta = head.getItemMeta();
        if (rawMeta instanceof SkullMeta meta) {
            meta.setOwningPlayer(player);
            meta.setDisplayName(player.getName() + "'s Head");
            head.setItemMeta(meta);
        }
        return head;
    }

    private ItemStack[] buildPreviewContents(GraveRecord record) {
        ItemStack[] contents = new ItemStack[54];
        for (int index = 0; index < record.storageContents().length && index < 36; index++) {
            contents[index] = cloneItem(record.storageContents()[index]);
        }
        contents[45] = cloneItem(record.armorContents().length > 3 ? record.armorContents()[3] : null);
        contents[46] = cloneItem(record.armorContents().length > 2 ? record.armorContents()[2] : null);
        contents[47] = cloneItem(record.armorContents().length > 1 ? record.armorContents()[1] : null);
        contents[48] = cloneItem(record.armorContents().length > 0 ? record.armorContents()[0] : null);
        contents[49] = cloneItem(record.offHand());
        for (int index = 0; index < BONUS_SLOTS; index++) {
            contents[50 + index] = cloneItem(record.bonusContents().length > index ? record.bonusContents()[index] : null);
        }
        return contents;
    }

    private ItemStack getRecordItemAtPreviewSlot(GraveRecord record, int rawSlot) {
        if (rawSlot >= 0 && rawSlot < STORAGE_SLOTS) {
            return cloneItem(record.storageContents()[rawSlot]);
        }
        return switch (rawSlot) {
            case 45 -> cloneItem(record.armorContents().length > 3 ? record.armorContents()[3] : null);
            case 46 -> cloneItem(record.armorContents().length > 2 ? record.armorContents()[2] : null);
            case 47 -> cloneItem(record.armorContents().length > 1 ? record.armorContents()[1] : null);
            case 48 -> cloneItem(record.armorContents().length > 0 ? record.armorContents()[0] : null);
            case 49 -> cloneItem(record.offHand());
            case 50 -> cloneItem(record.bonusContents().length > 0 ? record.bonusContents()[0] : null);
            case 51 -> cloneItem(record.bonusContents().length > 1 ? record.bonusContents()[1] : null);
            case 52 -> cloneItem(record.bonusContents().length > 2 ? record.bonusContents()[2] : null);
            case 53 -> cloneItem(record.bonusContents().length > 3 ? record.bonusContents()[3] : null);
            default -> null;
        };
    }

    private GraveRecord setRecordItemAtPreviewSlot(GraveRecord record, int rawSlot, ItemStack replacement) {
        ItemStack[] storage = cloneFixed(record.storageContents(), STORAGE_SLOTS);
        ItemStack[] armor = cloneFixed(record.armorContents(), ARMOR_SLOTS);
        ItemStack offHand = cloneItem(record.offHand());
        ItemStack[] bonus = cloneFixed(record.bonusContents(), BONUS_SLOTS);

        if (rawSlot >= 0 && rawSlot < STORAGE_SLOTS) {
            storage[rawSlot] = cloneItem(replacement);
        } else {
            switch (rawSlot) {
                case 45 -> armor[3] = cloneItem(replacement);
                case 46 -> armor[2] = cloneItem(replacement);
                case 47 -> armor[1] = cloneItem(replacement);
                case 48 -> armor[0] = cloneItem(replacement);
                case 49 -> offHand = cloneItem(replacement);
                case 50 -> bonus[0] = cloneItem(replacement);
                case 51 -> bonus[1] = cloneItem(replacement);
                case 52 -> bonus[2] = cloneItem(replacement);
                case 53 -> bonus[3] = cloneItem(replacement);
                default -> {
                    return record;
                }
            }
        }

        return new GraveRecord(
                record.id(),
                record.ownerId(),
                record.ownerName(),
                record.baseLocation(),
                record.markerLocation(),
                storage,
                armor,
                offHand,
                bonus,
                record.headStyle(),
                record.deathCause(),
                record.storedExperience(),
                record.createdAtEpochSecond(),
                record.expiresAtEpochSecond()
        );
    }

    private void giveCompass(Player player, GraveRecord record) {
        ItemStack compass = new ItemStack(Material.COMPASS);
        ItemMeta rawMeta = compass.getItemMeta();
        if (!(rawMeta instanceof CompassMeta meta)) {
            player.getInventory().addItem(compass);
            return;
        }

        meta.setDisplayName(message(player, "grave.compass-item-name"));
        meta.setLore(List.of(
                message(player, "grave.compass-item-lore"),
                message(player, "grave.compass-item-location", Map.of(
                        "x", Integer.toString(record.baseLocation().getBlockX()),
                        "y", Integer.toString(record.baseLocation().getBlockY()),
                        "z", Integer.toString(record.baseLocation().getBlockZ())
                ))
        ));
        meta.setLodestone(record.baseLocation());
        meta.setLodestoneTracked(false);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        compass.setItemMeta(meta);

        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(compass);
        if (!leftovers.isEmpty()) {
            leftovers.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        }
    }

    private void removeMatchingCompasses(Player player, GraveRecord record) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack item = contents[slot];
            if (item == null || item.getType() != Material.COMPASS) {
                continue;
            }
            ItemMeta meta = item.getItemMeta();
            if (!(meta instanceof CompassMeta compassMeta)) {
                continue;
            }
            Location lodestone = compassMeta.getLodestone();
            if (lodestone == null) {
                continue;
            }
            if (sameBlock(lodestone, record.baseLocation())) {
                inventory.setItem(slot, null);
            }
        }
        ItemStack offHand = inventory.getItemInOffHand();
        if (offHand != null && offHand.getType() == Material.COMPASS) {
            ItemMeta meta = offHand.getItemMeta();
            if (meta instanceof CompassMeta compassMeta && compassMeta.getLodestone() != null
                    && sameBlock(compassMeta.getLodestone(), record.baseLocation())) {
                inventory.setItemInOffHand(null);
            }
        }
        player.updateInventory();
    }

    private void applyBaseBlock(Block block, String headStyle) {
        Material baseMaterial = getBaseMaterial();
        if (baseMaterial == Material.PLAYER_HEAD) {
            block.setType(Material.PLAYER_HEAD, false);
            if (block.getState() instanceof Skull skull) {
                String textureUrl = getHeadTextureUrl(headStyle);
                PlayerProfile profile = Bukkit.createPlayerProfile(
                        UUID.nameUUIDFromBytes(textureUrl.getBytes(StandardCharsets.UTF_8))
                );
                PlayerTextures textures = profile.getTextures();
                try {
                    textures.setSkin(new URL(textureUrl));
                    profile.setTextures(textures);
                    skull.setOwnerProfile(profile);
                } catch (MalformedURLException exception) {
                    plugin.getLogger().warning("Invalid grave head texture URL: " + exception.getMessage());
                }
                skull.update(true, false);
            }
            return;
        }
        if (block.getType() != baseMaterial) {
            block.setType(baseMaterial, false);
        }
    }

    private void spawnParticles(GraveRecord record) {
        if (!plugin.getConfig().getBoolean("grave.particles.enabled", true)) {
            return;
        }

        Particle particle;
        try {
            particle = Particle.valueOf(plugin.getConfig().getString("grave.particles.type", "SOUL_FIRE_FLAME").toUpperCase());
        } catch (IllegalArgumentException exception) {
            particle = Particle.SOUL_FIRE_FLAME;
        }

        int count = Math.max(1, plugin.getConfig().getInt("grave.particles.count", 10));
        double spread = Math.max(0.0D, plugin.getConfig().getDouble("grave.particles.spread", 0.28D));
        double extra = Math.max(0.0D, plugin.getConfig().getDouble("grave.particles.extra", 0.02D));
        Location particleLocation = record.baseLocation().clone().add(0.5, 0.45, 0.5);
        particleLocation.getWorld().spawnParticle(particle, particleLocation, count, spread, 0.2D, spread, extra);
        particleLocation.getWorld().spawnParticle(Particle.SOUL, particleLocation.clone().add(0.0D, 0.15D, 0.0D),
                Math.max(2, count / 2), spread * 0.7D, 0.12D, spread * 0.7D, 0.0D);
    }

    private String getHeadTextureUrl(String style) {
        return HEAD_STYLES.getOrDefault(style, HEAD_STYLES.get("tombstone"));
    }

    private String pickHeadStyle() {
        List<String> available = getConfiguredHeadStyles();
        if (available.isEmpty()) {
            return "tombstone";
        }
        int index = java.util.concurrent.ThreadLocalRandom.current().nextInt(available.size());
        return available.get(index);
    }

    private List<String> getConfiguredHeadStyles() {
        LinkedHashSet<String> styles = new LinkedHashSet<>();
        for (String configured : plugin.getConfig().getStringList("grave.head-styles")) {
            String normalized = configured.toLowerCase();
            if (HEAD_STYLES.containsKey(normalized)) {
                styles.add(normalized);
            }
        }

        String fallback = plugin.getConfig().getString("grave.head-style", "tombstone");
        if (fallback != null) {
            String normalized = fallback.toLowerCase();
            if (HEAD_STYLES.containsKey(normalized)) {
                styles.add(normalized);
            }
        }

        if (styles.isEmpty()) {
            styles.add("tombstone");
        }
        return List.copyOf(styles);
    }

    private boolean isCompletelyEmpty(ItemStack[] storage, ItemStack[] armor, ItemStack offHand) {
        return isCompletelyEmpty(storage, armor, offHand, new ItemStack[0]);
    }

    private boolean isCompletelyEmpty(ItemStack[] storage, ItemStack[] armor, ItemStack offHand, ItemStack[] bonus) {
        for (ItemStack item : storage) {
            if (item != null && item.getType() != Material.AIR) {
                return false;
            }
        }
        for (ItemStack item : armor) {
            if (item != null && item.getType() != Material.AIR) {
                return false;
            }
        }
        if (offHand != null && offHand.getType() != Material.AIR) {
            return false;
        }
        for (ItemStack item : bonus) {
            if (item != null && item.getType() != Material.AIR) {
                return false;
            }
        }
        return true;
    }

    public String formatDeathCause(Player player, String deathMessage) {
        if (deathMessage != null && !deathMessage.isBlank()) {
            String stripped = stripPlayerPrefix(deathMessage, player);
            if (!stripped.isBlank()) {
                return stripped;
            }
        }

        Player killer = player.getKiller();
        if (killer != null) {
            return "was slain by " + killer.getName();
        }

        if (player.getLastDamageCause() instanceof org.bukkit.event.entity.EntityDamageByEntityEvent entityEvent) {
            String name = entityEvent.getDamager().getName();
            String customName = entityEvent.getDamager().getCustomName();
            if (customName != null && !customName.isBlank()) {
                return "was killed by " + customName;
            }
            return "was killed by " + prettifyName(name, entityEvent.getDamager().getType().name());
        }

        EntityDamageEvent lastDamage = player.getLastDamageCause();
        if (lastDamage == null) {
            return "died";
        }
        return formatDamageCause(lastDamage.getCause());
    }

    private String formatDamageCause(EntityDamageEvent.DamageCause cause) {
        if (cause == null) {
            return "died";
        }

        String[] parts = cause.name().toLowerCase().split("_");
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return "died from " + builder.toString().toLowerCase();
    }

    private String message(Player player, String key) {
        return plugin.getLanguageManager().getMessage(player, key);
    }

    private String message(Player player, String key, Map<String, String> replacements) {
        return plugin.getLanguageManager().format(player, key, replacements);
    }

    private String message(String language, String key, Map<String, String> replacements) {
        String message = plugin.getLanguageManager().getMessage(language, key);
        for (Map.Entry<String, String> entry : replacements.entrySet()) {
            message = message.replace("%" + entry.getKey() + "%", entry.getValue());
        }
        return message;
    }

    private String prettifyName(String fallbackName, String enumName) {
        if (fallbackName != null && !fallbackName.isBlank() && !"entity".equalsIgnoreCase(fallbackName)) {
            return fallbackName;
        }

        String[] parts = enumName.toLowerCase().split("_");
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return builder.toString();
    }

    private String stripPlayerPrefix(String deathMessage, Player player) {
        String[] prefixes = {player.getDisplayName(), player.getName()};
        for (String prefix : prefixes) {
            if (prefix == null || prefix.isBlank()) {
                continue;
            }
            if (deathMessage.startsWith(prefix + " ")) {
                return deathMessage.substring(prefix.length()).trim();
            }
            if (deathMessage.equals(prefix)) {
                return "died";
            }
        }
        return deathMessage;
    }
}
