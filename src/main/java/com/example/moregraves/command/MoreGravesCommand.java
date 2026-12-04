package com.example.moregraves.command;

import com.example.moregraves.MoreGravesPlugin;
import com.example.moregraves.grave.GraveManager;
import com.example.moregraves.lang.LanguageManager;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

public final class MoreGravesCommand implements CommandExecutor, TabCompleter {

    private static final Pattern DURATION_PART_PATTERN = Pattern.compile("(\\d+)(mo|y|w|d|h|m|s)?");
    private static final long MIN_LIFETIME_SECONDS = 5L;

    private final MoreGravesPlugin plugin;
    private final GraveManager graveManager;
    private final LanguageManager languageManager;

    public MoreGravesCommand(MoreGravesPlugin plugin, GraveManager graveManager, LanguageManager languageManager) {
        this.plugin = plugin;
        this.graveManager = graveManager;
        this.languageManager = languageManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("lang")) {
            return handleLangCommand(sender, args);
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            graveManager.reload();
            plugin.getLanguageManager().load();
            sender.sendMessage(languageManager.getMessage(sender, "command.reload-success"));
            return true;
        }

        if (args.length >= 1 && args[0].equalsIgnoreCase("lifetime")) {
            return handleLifetimeCommand(sender, args);
        }

        if (args.length >= 1 && args[0].equalsIgnoreCase("access")) {
            return handleAccessCommand(sender, args);
        }

        if (args.length >= 1 && args[0].equalsIgnoreCase("admin")) {
            return handleAdminCommand(sender, args);
        }

        sender.sendMessage(languageManager.getMessage(sender, "command.moregraves-usage"));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("lang")) {
            if (args.length == 1) {
                return languageManager.getAvailableLanguages();
            }
            return List.of();
        }

        if (args.length == 1) {
            return List.of("reload", "lifetime", "access", "admin");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("lifetime")) {
            return List.of("show", "set", "add", "remove", "reset", "5s", "10s", "30s", "1m", "2m", "3m", "5m", "10m", "15m", "30m", "1h", "1h30m", "1d", "1w");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("access")) {
            return List.of("public", "owner", "admins");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("admin")) {
            return List.of("list", "tp", "restore", "remove", "givecompass");
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("lifetime")) {
            return List.of("5s", "10s", "15s", "30s", "45s", "1m", "2m", "3m", "5m", "10m", "15m", "20m", "30m", "45m", "1h", "1h30m", "3h", "1d", "1w", "1mo", "1y");
        }
        return List.of();
    }

    private boolean handleLangCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(languageManager.getMessage(sender, "command.player-only"));
            return true;
        }

        if (args.length != 1) {
            sender.sendMessage(languageManager.format(
                    player,
                    "command.lang-usage",
                    Map.of("languages", String.join(", ", languageManager.getAvailableLanguages()))
            ));
            return true;
        }

        String language = args[0].toLowerCase();
        if (!languageManager.setLanguage(player, language)) {
            sender.sendMessage(languageManager.format(
                    player,
                    "command.lang-invalid",
                    Map.of("languages", String.join(", ", languageManager.getAvailableLanguages()))
            ));
            return true;
        }

        sender.sendMessage(languageManager.format(player, "command.lang-changed", Map.of("language", language)));
        return true;
    }

    private boolean handleLifetimeCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("moregraves.admin")) {
            sender.sendMessage(languageManager.getMessage(sender, "command.no-permission"));
            return true;
        }

        long currentSeconds = Math.max(MIN_LIFETIME_SECONDS, plugin.getConfig().getLong("grave.lifetime-seconds", 10800L));
        if (args.length == 1) {
            sender.sendMessage(languageManager.format(sender, "command.lifetime-current", Map.of(
                    "seconds", Long.toString(currentSeconds)
            )));
            return true;
        }

        String mode = args[1].toLowerCase();
        if (mode.equals("show")) {
            sender.sendMessage(languageManager.format(sender, "command.lifetime-current", Map.of(
                    "seconds", Long.toString(currentSeconds)
            )));
            return true;
        }

        if (mode.equals("reset")) {
            long resetSeconds = 10800L;
            plugin.getConfig().set("grave.lifetime-seconds", resetSeconds);
            plugin.saveConfig();
            graveManager.reload();
            sender.sendMessage(languageManager.format(sender, "command.lifetime-updated", Map.of(
                    "input", "3h",
                    "seconds", Long.toString(resetSeconds)
            )));
            return true;
        }

        String input = args.length >= 3 ? args[2] : args[1];
        long parsedSeconds = parseDurationToSeconds(input);
        if (parsedSeconds < MIN_LIFETIME_SECONDS) {
            sender.sendMessage(languageManager.getMessage(sender, "command.lifetime-invalid"));
            return true;
        }

        long targetSeconds;
        if (mode.equals("add")) {
            targetSeconds = currentSeconds + parsedSeconds;
        } else if (mode.equals("remove")) {
            targetSeconds = Math.max(MIN_LIFETIME_SECONDS, currentSeconds - parsedSeconds);
        } else {
            targetSeconds = parsedSeconds;
        }

        plugin.getConfig().set("grave.lifetime-seconds", targetSeconds);
        plugin.saveConfig();
        graveManager.reload();
        sender.sendMessage(languageManager.format(sender, "command.lifetime-updated", Map.of(
                "input", input.toLowerCase(),
                "seconds", Long.toString(targetSeconds)
        )));
        return true;
    }

    private boolean handleAccessCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("moregraves.admin")) {
            sender.sendMessage(languageManager.getMessage(sender, "command.no-permission"));
            return true;
        }

        if (args.length < 2) {
            sender.sendMessage(languageManager.getMessage(sender, "command.access-usage"));
            return true;
        }

        String mode = args[1].toLowerCase();
        if (!mode.equals("public") && !mode.equals("owner") && !mode.equals("admins")) {
            sender.sendMessage(languageManager.getMessage(sender, "command.access-usage"));
            return true;
        }

        plugin.getConfig().set("grave.access-mode", mode);
        plugin.getConfig().set("grave.only-owner-can-open", !mode.equals("public"));
        plugin.saveConfig();
        graveManager.reload();
        sender.sendMessage(languageManager.format(sender, "command.access-updated", Map.of(
                "mode", mode
        )));
        return true;
    }

    private boolean handleAdminCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("moregraves.admin")) {
            sender.sendMessage(languageManager.getMessage(sender, "command.no-permission"));
            return true;
        }

        if (args.length < 2) {
            sender.sendMessage(languageManager.getMessage(sender, "command.admin-usage"));
            return true;
        }

        String mode = args[1].toLowerCase();
        if (mode.equals("list")) {
            sender.sendMessage(languageManager.format(sender, "command.admin-list", Map.of(
                    "count", Integer.toString(graveManager.getGraves().size())
            )));
            return true;
        }
        if (args.length < 3) {
            sender.sendMessage(languageManager.getMessage(sender, "command.admin-usage"));
            return true;
        }
        String targetName = args[2];
        return switch (mode) {
            case "tp" -> handleAdminTeleport(sender, targetName);
            case "restore" -> handleAdminRestore(sender, targetName);
            case "remove" -> handleAdminRemove(sender, targetName);
            case "givecompass" -> handleAdminCompass(sender, targetName);
            default -> {
                sender.sendMessage(languageManager.getMessage(sender, "command.admin-usage"));
                yield true;
            }
        };
    }

    private boolean handleAdminCompass(CommandSender sender, String targetName) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(languageManager.getMessage(sender, "command.player-only"));
            return true;
        }
        if (!graveManager.adminGiveCompass(player, targetName)) {
            sender.sendMessage(languageManager.format(sender, "command.admin-grave-not-found", Map.of("player", targetName)));
            return true;
        }
        sender.sendMessage(languageManager.format(sender, "command.admin-compass-success", Map.of("player", targetName)));
        return true;
    }

    private boolean handleAdminTeleport(CommandSender sender, String targetName) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(languageManager.getMessage(sender, "command.player-only"));
            return true;
        }

        if (!graveManager.adminTeleportToLatestGrave(player, targetName)) {
            sender.sendMessage(languageManager.format(sender, "command.admin-grave-not-found", Map.of("player", targetName)));
            return true;
        }

        sender.sendMessage(languageManager.format(sender, "command.admin-tp-success", Map.of("player", targetName)));
        return true;
    }

    private boolean handleAdminRestore(CommandSender sender, String targetName) {
        if (!graveManager.adminRestoreLatestGrave(targetName)) {
            sender.sendMessage(languageManager.format(sender, "command.admin-restore-failed", Map.of("player", targetName)));
            return true;
        }

        sender.sendMessage(languageManager.format(sender, "command.admin-restore-success", Map.of("player", targetName)));
        return true;
    }

    private boolean handleAdminRemove(CommandSender sender, String targetName) {
        if (!graveManager.adminRemoveLatestGrave(targetName)) {
            sender.sendMessage(languageManager.format(sender, "command.admin-grave-not-found", Map.of("player", targetName)));
            return true;
        }

        sender.sendMessage(languageManager.format(sender, "command.admin-remove-success", Map.of("player", targetName)));
        return true;
    }

    private long parseDurationToSeconds(String input) {
        String normalizedInput = input.toLowerCase();
        if (normalizedInput.isBlank()) {
            return -1L;
        }

        Matcher matcher = DURATION_PART_PATTERN.matcher(normalizedInput);
        long totalSeconds = 0L;
        int consumed = 0;
        while (matcher.find()) {
            if (matcher.start() != consumed) {
                return -1L;
            }
            consumed = matcher.end();

            long amount = Long.parseLong(matcher.group(1));
            String unit = matcher.group(2);
            totalSeconds += switch (unit == null ? "" : unit) {
                case "", "s" -> amount;
                case "m" -> amount * 60L;
                case "h" -> amount * 3600L;
                case "d" -> amount * 86400L;
                case "w" -> amount * 604800L;
                case "mo" -> amount * 2592000L;
                case "y" -> amount * 31536000L;
                default -> -1L;
            };
            if (totalSeconds < 0L) {
                return -1L;
            }
        }

        if (consumed != normalizedInput.length()) {
            return -1L;
        }
        return totalSeconds;
    }
}
