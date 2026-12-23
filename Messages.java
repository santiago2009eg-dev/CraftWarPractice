package com.craftwar.practice;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Messages {
    private final CraftWarPractice plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private FileConfiguration cfg, cfgEn;

    private static final Pattern HEX = Pattern.compile("&#([0-9A-Fa-f]{6})");
    private static final Pattern LEGACY = Pattern.compile("&([0-9a-fk-orA-FK-OR])");
    private static final String[] LEGACY_TAGS = {
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
            "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white"};

    /** Convierte &#RRGGBB y &c (formato clásico) a etiquetas MiniMessage. */
    static String fix(String s) {
        if (s == null || s.indexOf('&') < 0) return s;
        s = HEX.matcher(s).replaceAll("<#$1>");
        Matcher m = LEGACY.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            char c = Character.toLowerCase(m.group(1).charAt(0));
            String tag;
            if (c >= '0' && c <= '9') tag = LEGACY_TAGS[c - '0'];
            else if (c >= 'a' && c <= 'f') tag = LEGACY_TAGS[10 + (c - 'a')];
            else tag = switch (c) {
                case 'k' -> "obfuscated"; case 'l' -> "bold"; case 'm' -> "strikethrough";
                case 'n' -> "underlined"; case 'o' -> "italic"; default -> "reset";
            };
            m.appendReplacement(sb, Matcher.quoteReplacement("<" + tag + ">"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Avisos menores: llevan ⚔ en lugar del prefijo. */
    private static final java.util.Set<String> MINOR = java.util.Set.of(
            "searching", "searching-compatible", "queue-left", "queue-bot-auto", "rival-found",
            "preparing-arena", "match-found", "match-ended", "left-match", "click-ready",
            "player-ready", "party-joined", "party-left");

    public Messages(CraftWarPractice plugin) { this.plugin = plugin; }

    public void load() {
        File f = new File(plugin.getDataFolder(), "messages.yml");
        if (!f.exists()) plugin.saveResource("messages.yml", false);
        cfg = YamlConfiguration.loadConfiguration(f);
        // Los mensajes nuevos se toman del jar si el messages.yml del servidor es antiguo.
        java.io.InputStream in = plugin.getResource("messages.yml");
        if (in != null) cfg.setDefaults(YamlConfiguration.loadConfiguration(
                new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)));
        // inglés: messages_en.yml (si falta algún mensaje se usa el español)
        File fe = new File(plugin.getDataFolder(), "messages_en.yml");
        if (!fe.exists()) plugin.saveResource("messages_en.yml", false);
        cfgEn = YamlConfiguration.loadConfiguration(fe);
        java.io.InputStream inEn = plugin.getResource("messages_en.yml");
        if (inEn != null) cfgEn.setDefaults(YamlConfiguration.loadConfiguration(
                new java.io.InputStreamReader(inEn, java.nio.charset.StandardCharsets.UTF_8)));
    }

    private String raw(String lang, String key, String... kv) {
        boolean en = Lang.EN.equals(lang);
        String s = en && cfgEn != null ? cfgEn.getString(key) : null;
        if (s == null) s = cfg.getString(key);
        if (s == null) s = "<red>Mensaje faltante: " + key;
        for (int i = 0; i + 1 < kv.length; i += 2) {
            String v = en ? plugin.lang().toEnglish(kv[i + 1]) : kv[i + 1]; // modalidades, títulos, niveles...
            s = s.replace("{" + kv[i] + "}", v);
        }
        return s;
    }

    private String raw(String key, String... kv) { return raw(Lang.ES, key, kv); }

    /** Mensaje sin prefijo (títulos, etc.). */
    public Component plain(String key, String... kv) { return mm.deserialize(fix(raw(key, kv))); }

    /** Mensaje con prefijo. */
    public Component get(String key, String... kv) {
        return mm.deserialize(fix(cfg.getString("prefix", "") + raw(key, kv)));
    }

    /** Mensaje sin prefijo, en el idioma de quien lo recibe. */
    public Component plain(CommandSender to, String key, String... kv) {
        return mm.deserialize(fix(raw(plugin.lang().of(to), key, kv)));
    }

    /** Mensaje con prefijo, en el idioma de quien lo recibe. */
    public Component get(CommandSender to, String key, String... kv) {
        String prefix = MINOR.contains(key) ? "<gold>⚔ <gray>" : cfg.getString("prefix", "");
        return mm.deserialize(fix(prefix + raw(plugin.lang().of(to), key, kv)));
    }

    public void send(CommandSender to, String key, String... kv) { to.sendMessage(get(to, key, kv)); }

    public Component mini(String s) { return mm.deserialize(fix(s)); }

    /** Texto MiniMessage escrito en español, traducido al idioma de quien lo recibe. */
    public Component mini(CommandSender to, String s) { return mm.deserialize(fix(plugin.lang().tr(to, s))); }
}
