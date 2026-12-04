package com.example.moregraves.lang;

import com.example.moregraves.MoreGravesPlugin;
import com.example.moregraves.util.MessageUtil;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

public final class LanguageManager {

    private final MoreGravesPlugin plugin;
    private final File langFolder;
    private final File playerLanguageFile;
    private final YamlConfiguration playerLanguageConfig;
    private final Map<String, YamlConfiguration> languages = new HashMap<>();

    public LanguageManager(MoreGravesPlugin plugin) {
        this.plugin = plugin;
        this.langFolder = new File(plugin.getDataFolder(), "lang");
        this.playerLanguageFile = new File(plugin.getDataFolder(), "player-languages.yml");
        this.playerLanguageConfig = YamlConfiguration.loadConfiguration(playerLanguageFile);
    }

    public void load() {
        plugin.saveResource("lang/en.yml", false);
        plugin.saveResource("lang/nl.yml", false);
        plugin.saveResource("lang/de.yml", false);
        plugin.saveResource("lang/fr.yml", false);
        plugin.saveResource("lang/es.yml", false);
        plugin.saveResource("lang/pl.yml", false);

        if (!langFolder.exists()) {
            langFolder.mkdirs();
        }

        languages.clear();
        loadLanguage("en");
        loadLanguage("nl");
        loadLanguage("de");
        loadLanguage("fr");
        loadLanguage("es");
        loadLanguage("pl");
        savePlayerLanguages();
    }

    public List<String> getAvailableLanguages() {
        return languages.keySet().stream().sorted().toList();
    }

    public String getDefaultLanguage() {
        return plugin.getConfig().getString("language.default", "en").toLowerCase();
    }

    public String getLanguage(Player player) {
        return playerLanguageConfig.getString(player.getUniqueId().toString(), getDefaultLanguage()).toLowerCase();
    }

    public boolean setLanguage(Player player, String language) {
        String normalized = language.toLowerCase();
        if (!languages.containsKey(normalized)) {
            return false;
        }
        playerLanguageConfig.set(player.getUniqueId().toString(), normalized);
        savePlayerLanguages();
        return true;
    }

    public String getMessage(CommandSender sender, String key) {
        if (sender instanceof Player player) {
            return getMessage(player, key);
        }
        return getMessage(getDefaultLanguage(), key);
    }

    public String getMessage(Player player, String key) {
        return getMessage(getLanguage(player), key);
    }

    public String getMessage(String language, String key) {
        YamlConfiguration configuration = languages.getOrDefault(language, languages.get(getDefaultLanguage()));
        String value = configuration == null ? null : configuration.getString(key);
        if (value == null && !language.equals("en")) {
            YamlConfiguration english = languages.get("en");
            value = english == null ? null : english.getString(key);
        }
        return MessageUtil.colorize(value == null ? key : value);
    }

    public String format(CommandSender sender, String key, Map<String, String> replacements) {
        String message = getMessage(sender, key);
        for (Map.Entry<String, String> entry : replacements.entrySet()) {
            message = message.replace("%" + entry.getKey() + "%", entry.getValue());
        }
        return message;
    }

    public String format(Player player, String key, Map<String, String> replacements) {
        String message = getMessage(player, key);
        for (Map.Entry<String, String> entry : replacements.entrySet()) {
            message = message.replace("%" + entry.getKey() + "%", entry.getValue());
        }
        return message;
    }

    private void loadLanguage(String code) {
        File file = new File(langFolder, code + ".yml");
        if (!file.exists()) {
            return;
        }

        YamlConfiguration diskConfig = YamlConfiguration.loadConfiguration(file);
        try (InputStreamReader reader = new InputStreamReader(
                plugin.getResource("lang/" + code + ".yml"),
                StandardCharsets.UTF_8
        )) {
            YamlConfiguration bundledConfig = YamlConfiguration.loadConfiguration(reader);
            diskConfig.setDefaults(bundledConfig);
            diskConfig.options().copyDefaults(true);
            diskConfig.save(file);
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not merge defaults for language " + code + ": " + exception.getMessage());
        }

        languages.put(code, diskConfig);
    }

    private void savePlayerLanguages() {
        try {
            playerLanguageConfig.save(playerLanguageFile);
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save player-languages.yml: " + exception.getMessage());
        }
    }
}
