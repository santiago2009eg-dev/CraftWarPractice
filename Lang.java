package com.craftwar.practice;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Idiomas del plugin (es / en). Cada jugador elige el suyo en Configuración personal.
 * Los mensajes salen de messages.yml / messages_en.yml; el resto de textos (menús, ítems, HUD,
 * scoreboard, modalidades...) se traducen con el diccionario lang-en.yml (fragmentos español -> inglés).
 */
public final class Lang {
    public static final String ES = "es", EN = "en";

    private final CraftWarPractice plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private Pattern pattern;
    private Map<String, String> dict = new HashMap<>();

    public Lang(CraftWarPractice plugin) { this.plugin = plugin; }

    /** Los textos tienen puntos ("Sin datos."): se usa un separador de rutas que no aparece en ningún texto. */
    private YamlConfiguration yaml(java.io.Reader r) {
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('\u0001');
        try {
            y.load(r);
        } catch (Exception e) {
            plugin.getLogger().warning("No se pudo leer lang-en.yml: " + e.getMessage());
        }
        return y;
    }

    public void load() {
        Map<String, String> m = new HashMap<>();
        try {
            File f = new File(plugin.getDataFolder(), "lang-en.yml");
            if (!f.exists()) plugin.saveResource("lang-en.yml", false);
            // primero lo que trae el .jar (por si el archivo del servidor es antiguo), luego lo del servidor
            var in = plugin.getResource("lang-en.yml");
            if (in != null) read(yaml(new InputStreamReader(in, StandardCharsets.UTF_8)), m);
            if (f.exists()) {
                try (var r = new java.io.InputStreamReader(new java.io.FileInputStream(f), StandardCharsets.UTF_8)) {
                    read(yaml(r), m);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("No se pudo cargar lang-en.yml (el inglés quedará parcial): " + e);
        }
        dict = m;
        List<String> keys = new ArrayList<>(m.keySet());
        keys.sort((a, b) -> Integer.compare(b.length(), a.length())); // los fragmentos largos primero
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            if (k.isEmpty()) continue;
            if (sb.length() > 0) sb.append('|');
            sb.append(Pattern.quote(k));
        }
        pattern = sb.length() == 0 ? null : Pattern.compile(sb.toString());
    }

    private static void read(YamlConfiguration y, Map<String, String> out) {
        for (String k : y.getKeys(false)) {
            String v = y.getString(k);
            if (v != null) out.put(k, v);
        }
    }

    /** Idioma por defecto del servidor (config: language.default). */
    public String defaultLang() {
        return EN.equalsIgnoreCase(plugin.getConfig().getString("language.default", ES)) ? EN : ES;
    }

    public String of(CommandSender s) {
        if (s instanceof Player p) return of(p);
        return ES;
    }

    public String of(Player p) {
        PlayerData d = plugin.data() == null ? null : plugin.data().cached(p.getUniqueId());
        if (d == null || d.lang == null || d.lang.isEmpty()) return defaultLang();
        return d.lang;
    }

    public boolean isEn(CommandSender s) { return EN.equals(of(s)); }

    /** Traduce un texto (con o sin etiquetas MiniMessage) al idioma del jugador. Español = sin cambios. */
    public String tr(CommandSender who, String text) {
        return isEn(who) ? toEnglish(text) : text;
    }

    public String toEnglish(String text) {
        if (text == null || text.isEmpty() || pattern == null) return text;
        Matcher m = pattern.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(dict.getOrDefault(m.group(), m.group())));
        m.appendTail(sb);
        return sb.toString();
    }

    /** Traduce el nombre y la descripción de un ítem para el jugador (los menús se construyen en español). */
    public ItemStack tr(CommandSender who, ItemStack it) {
        if (it == null || !isEn(who) || !it.hasItemMeta()) return it;
        ItemMeta meta = it.getItemMeta();
        if (meta.hasDisplayName()) meta.displayName(tr(meta.displayName()));
        List<Component> lore = meta.lore();
        if (lore != null) {
            List<Component> out = new ArrayList<>(lore.size());
            for (Component c : lore) out.add(tr(c));
            meta.lore(out);
        }
        it.setItemMeta(meta);
        return it;
    }

    private Component tr(Component c) {
        if (c == null) return null;
        return mm.deserialize(toEnglish(mm.serialize(c)));
    }
}
