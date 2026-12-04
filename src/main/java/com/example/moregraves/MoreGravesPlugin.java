package com.example.moregraves;

import com.example.moregraves.command.MoreGravesCommand;
import com.example.moregraves.grave.GraveListener;
import com.example.moregraves.grave.GraveManager;
import com.example.moregraves.lang.LanguageManager;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class MoreGravesPlugin extends JavaPlugin {

    private GraveManager graveManager;
    private LanguageManager languageManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        migrateConfigDefaults();
        this.languageManager = new LanguageManager(this);
        this.languageManager.load();

        this.graveManager = new GraveManager(this);
        this.graveManager.loadAll();
        this.graveManager.startTasks();

        getServer().getPluginManager().registerEvents(new GraveListener(this, graveManager), this);

        PluginCommand command = getCommand("moregraves");
        if (command != null) {
            MoreGravesCommand executor = new MoreGravesCommand(this, graveManager, languageManager);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }

        PluginCommand langCommand = getCommand("lang");
        if (langCommand != null) {
            MoreGravesCommand executor = new MoreGravesCommand(this, graveManager, languageManager);
            langCommand.setExecutor(executor);
            langCommand.setTabCompleter(executor);
        }
    }

    @Override
    public void onDisable() {
        if (graveManager != null) {
            graveManager.shutdown();
        }
    }

    public GraveManager getGraveManager() {
        return graveManager;
    }

    public LanguageManager getLanguageManager() {
        return languageManager;
    }

    private void migrateConfigDefaults() {
        String base = getConfig().getString("grave.block", "");
        String marker = getConfig().getString("grave.marker-block", "");
        boolean changed = false;

        if ("POLISHED_DEEPSLATE".equalsIgnoreCase(base)
                || "POLISHED_DEEPSLATE_SLAB".equalsIgnoreCase(base)
                || "WITHER_SKELETON_SKULL".equalsIgnoreCase(base)
                || base.isBlank()) {
            getConfig().set("grave.block", "PLAYER_HEAD");
            changed = true;
        }
        if ("COBBLED_DEEPSLATE_WALL".equalsIgnoreCase(marker)
                || "COBBLESTONE_WALL".equalsIgnoreCase(marker)
                || "DEEPSLATE_BRICK_WALL".equalsIgnoreCase(marker)
                || marker.isBlank()) {
            getConfig().set("grave.marker-block", "AIR");
            changed = true;
        }
        if (!getConfig().getBoolean("grave.use-custom-head", false)) {
            getConfig().set("grave.use-custom-head", true);
            changed = true;
        }
        if (Math.abs(getConfig().getDouble("grave.hologram-height", 1.7D) - 1.7D) < 0.0001D) {
            getConfig().set("grave.hologram-height", 1.55D);
            changed = true;
        }

        if (changed) {
            saveConfig();
        }
    }
}
