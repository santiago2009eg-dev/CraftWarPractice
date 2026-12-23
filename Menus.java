package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;

/** Todos los menús GUI de CraftWarPractice. */
public final class Menus {
    private Menus() {}

    public enum Flow { BOT, QUEUE, PREF, PARTY }

    private static final Material[] LEVEL_ICONS = {
            Material.WOODEN_SWORD, Material.STONE_SWORD, Material.IRON_SWORD, Material.DIAMOND_SWORD, Material.NETHERITE_SWORD};

    public static void openMain(CraftWarPractice pl, Player p) { new Main(pl, p).open(); }

    private static String fmtTime(long secs) {
        long h = secs / 3600, m = (secs % 3600) / 60;
        return h > 0 ? h + "h " + m + "m" : m + "m " + (secs % 60) + "s";
    }

    private static void back(Menu menu, int slot, CraftWarPractice pl, Player v, java.util.function.Consumer<org.bukkit.event.inventory.InventoryClickEvent> a) {
        menu.setPublic(slot, Items.make(Material.ARROW, "<red>Volver"), a);
    }

    // ================================================================== principal

    public static final class Main extends Menu {
        public Main(CraftWarPractice pl, Player v) { super(pl, v, "<gradient:#ff5555:#ffaa00><bold>CraftWarPractice", 4); }

        @Override
        protected void build() {
            fill();
            PlayerData d = plugin.data().get(viewer);
            set(10, Items.make(Material.IRON_SWORD, "<green><bold>Practicar contra bots",
                    "<gray>Elige modalidad y nivel de dificultad.", "", "<yellow>Click para abrir"),
                    e -> new ModeSelect(plugin, viewer, Flow.BOT).open());

            if (plugin.queue().isQueued(viewer.getUniqueId())) {
                set(11, Items.make(Material.BARRIER, "<red><bold>Cancelar búsqueda", "<gray>Saldrás de la cola."), e -> {
                    plugin.queue().leave(viewer.getUniqueId());
                    refresh();
                });
            } else {
                set(11, Items.make(Material.COMPASS, "<aqua><bold>Buscar partida",
                        "<gray>Entra en la cola 1v1 contra otro jugador.", "<gray>Si no hay rival, podrás jugar contra CraftWarBot.",
                        "", "<yellow>Click para abrir"), e -> new ModeSelect(plugin, viewer, Flow.QUEUE).open());
            }

            if (plugin.parties().of(viewer) != null) {
                set(12, Items.make(Material.DRAGON_EGG, "<light_purple><bold>Mi party", "<gray>Gestiona tu party.", "", "<yellow>Click para abrir"),
                        e -> new PartyMenu(plugin, viewer).open());
            } else {
                set(12, Items.make(Material.DRAGON_EGG, "<light_purple><bold>Crear party", "<gray>Practica con tus amigos.", "", "<yellow>Click para crear"), e -> {
                    plugin.parties().create(viewer);
                    if (plugin.parties().of(viewer) != null) new PartyMenu(plugin, viewer).open();
                });
            }
            set(13, Items.make(Material.OAK_DOOR, "<gold><bold>Unirse a una party", "<gray>Parties abiertas disponibles.", "", "<yellow>Click para abrir"),
                    e -> new PartyList(plugin, viewer).open());

            Mode pm = plugin.modes().get(d.prefMode);
            set(14, Items.make(pm != null ? pm.icon : Material.DIAMOND_SWORD, "<red><bold>Modalidad PvP",
                    "<gray>Actual: <white>" + (pm != null ? pm.display : d.prefMode), "", "<yellow>Click para cambiar"),
                    e -> new ModeSelect(plugin, viewer, Flow.PREF).open());
            String lv = d.prefLevel <= 0 ? "Aleatorio" : plugin.bots() != null ? plugin.bots().profile(d.prefLevel).display : "Nivel " + d.prefLevel;
            set(15, Items.make(Material.ZOMBIE_HEAD, "<dark_green><bold>Nivel de bot",
                    "<gray>Actual: <white>" + lv, "", "<yellow>Click para cambiar"),
                    e -> new LevelSelect(plugin, viewer, Flow.PREF, null).open());
            set(16, Items.make(Material.COMPARATOR, "<white><bold>Configuración personal", "<gray>Sonidos, títulos e invitaciones.", "", "<yellow>Click para abrir"),
                    e -> new Settings(plugin, viewer).open());

            set(19, Items.make(Material.BOOK, "<yellow><bold>Estadísticas", "<gray>Tu progreso y rango.", "", "<yellow>Click para abrir"),
                    e -> new Stats(plugin, viewer, d, viewer.getName()).open());
            set(20, Items.make(Material.WRITABLE_BOOK, "<yellow><bold>Historial de partidas", "<gray>Tus últimas partidas.", "", "<yellow>Click para abrir"),
                    e -> new History(plugin, viewer).open());
            set(21, Items.make(Material.NETHER_STAR, "<gold><bold>Ranking global", "<gray>Los mejores jugadores.", "", "<yellow>Click para abrir"),
                    e -> new Leaderboard(plugin, viewer, "points").open());
            set(22, Items.make(Material.CHEST, "<light_purple><bold>Cosméticos y títulos", "<gray>Monedas: <gold>" + d.coins, "", "<yellow>Click para abrir"),
                    e -> new Cosmetics(plugin, viewer).open());
            Mode bowMode = plugin.modes().get("arco");
            if (bowMode != null) {
                set(23, Items.make(Material.BOW, "<gold><bold>Práctica de arco", "<gray>Dispara al punto rojo.", "<gray>5 niveles de dificultad.", "", "<yellow>Click para abrir"),
                        e -> MapSelect.choose(plugin, viewer, bowMode, map -> new BowLevels(plugin, viewer, bowMode, map).open()));
            }
            set(25, Items.make(Material.BARRIER, "<red>Cerrar"), e -> viewer.closeInventory());
        }
    }

    // ================================================================== modalidades

    public static final class ModeSelect extends Menu {
        private final Flow flow;

        private final String group; // null = lista principal

        public ModeSelect(CraftWarPractice pl, Player v, Flow flow) { this(pl, v, flow, null); }

        private ModeSelect(CraftWarPractice pl, Player v, Flow flow, String group) {
            super(pl, v, modeTitle(flow), 6);
            this.flow = flow;
            this.group = group;
        }

        private int variants(String g) {
            int n = 0;
            for (Mode m : plugin.modes().enabled()) if (g.equals(m.group) && allowed(m)) n++;
            return n;
        }

        private static String modeTitle(Flow f) {
            return switch (f) {
                case QUEUE -> "Buscar partida";
                case BOT -> "Practicar contra bots";
                case PREF -> "Modalidad favorita";
                case PARTY -> "Modalidad de la party";
            };
        }

        private ItemStack header() {
            return switch (flow) {
                case QUEUE -> Items.make(Material.COMPASS, "<aqua><bold>Buscar partida", true,
                        "<dark_gray>▸ <gray>Elige una modalidad y entra en la cola.",
                        "<dark_gray>▸ <gray>Si no hay rival, jugarás contra un bot.");
                case BOT -> Items.make(Material.IRON_SWORD, "<green><bold>Practicar contra bots", true,
                        "<dark_gray>▸ <gray>Elige modalidad y dificultad.");
                case PREF -> Items.make(Material.NETHER_STAR, "<gold><bold>Modalidad favorita", true,
                        "<dark_gray>▸ <gray>Se usará por defecto en tus partidas.");
                case PARTY -> Items.make(Material.DRAGON_EGG, "<light_purple><bold>Modalidad de la party", true,
                        "<dark_gray>▸ <gray>La jugará toda tu party.");
            };
        }

        private boolean allowed(Mode m) {
            return switch (flow) {
                case QUEUE -> QueueManager.queueable(m) || EndMenu.applies(m);
                case PARTY -> !m.training;
                default -> true;
            };
        }

        @Override
        protected void build() {
            fill();
            PlayerData d = plugin.data().get(viewer);
            List<Mode> pvp = new ArrayList<>(), tech = new ArrayList<>();
            for (Mode m : plugin.modes().enabled()) {
                if (!allowed(m)) continue;
                if (group != null && !group.equals(m.group)) continue;
                // en la lista principal solo sale la modalidad "madre" de cada grupo
                if (group == null && m.group != null && !m.group.equals(m.id) && plugin.modes().get(m.group) != null) continue;
                (m.training ? tech : pvp).add(m);
            }
            set(4, header(), null);
            int row = place(pvp, 1, d);
            if (!tech.isEmpty()) {
                if (row + (int) Math.ceil(tech.size() / 7.0) < 5) row++; // fila vacía entre PvP y técnicas
                place(tech, row, d);
            }
            back(this, 49, plugin, viewer, e -> {
                if (group != null) new ModeSelect(plugin, viewer, flow).open();
                else openMain(plugin, viewer);
            });
        }

        /** Coloca los ítems centrados fila por fila; devuelve la siguiente fila libre. */
        private int place(List<Mode> list, int startRow, PlayerData d) {
            int rows = 0;
            for (int off = 0; off < list.size(); off += 7) {
                List<Mode> chunk = list.subList(off, Math.min(list.size(), off + 7));
                int first = 1 + (7 - chunk.size()) / 2;
                for (int j = 0; j < chunk.size(); j++) {
                    Mode m = chunk.get(j);
                    List<String> lore = new ArrayList<>();
                    for (String line : m.description) lore.add("<dark_gray>▸ <gray>" + line);
                    lore.add("");
                    lore.add(m.training ? "<aqua>Entrenamiento de técnica" : "<red>Modalidad PvP");
                    if (m.rounds > 1) lore.add("<gray>Partida a <white>" + m.rounds + " <gray>rondas");
                    if (flow == Flow.QUEUE && QueueManager.queueable(m)) {
                        lore.add("<gray>En cola: <white>" + plugin.queue().waiting(m));
                    }
                    lore.add("");
                    lore.add("<#F96506>▸ <yellow>Click para seleccionar");
                    set((startRow + rows) * 9 + first + j,
                            Items.make(m.icon, "<#F96506><bold>" + m.display, lore, m.id.equals(d.prefMode)),
                            e -> pick(m, d));
                }
                rows++;
            }
            return startRow + rows;
        }

        private void pick(Mode m, PlayerData d) {
            if (group == null && m.id.equals(m.group) && variants(m.group) > 1) {
                new ModeSelect(plugin, viewer, flow, m.group).open();
                return;
            }
            switch (flow) {
                case QUEUE -> MapSelect.choose(plugin, viewer, m, map -> {
                    if ("bow".equals(m.technique)) {
                        plugin.queue().remove(viewer.getUniqueId());
                        new BowLevels(plugin, viewer, m, map).open();
                    } else if (EndMenu.applies(m)) {
                        viewer.closeInventory();
                        plugin.matches().startBotMatch(viewer, m, 0, false, map);
                    } else {
                        viewer.closeInventory();
                        plugin.queue().join(viewer, m, map);
                    }
                });
                case BOT -> MapSelect.choose(plugin, viewer, m, map -> {
                    if ("bow".equals(m.technique)) {
                        new BowLevels(plugin, viewer, m, map).open();
                    } else if ("aim".equals(m.technique)) {
                        viewer.closeInventory();
                        plugin.matches().startBotMatch(viewer, m, 0, false, map);
                    } else {
                        new LevelSelect(plugin, viewer, Flow.BOT, m.id, map).open();
                    }
                });
                case PREF -> {
                    d.prefMode = m.id;
                    save();
                    plugin.messages().send(viewer, "pref-mode-set", "mode", m.display);
                    openMain(plugin, viewer);
                }
                case PARTY -> {
                    plugin.parties().setMode(viewer, m);
                    MapSelect.choose(plugin, viewer, m, map -> {
                        Party party = plugin.parties().of(viewer);
                        if (party != null && party.leader.equals(viewer.getUniqueId())) party.map = map;
                        new PartyMenu(plugin, viewer).open();
                    });
                }
            }
        }
    }

    // ================================================================== mapas y niveles de arco

    public static final class MapSelect extends Menu {
        private final Mode mode;
        private final java.util.function.Consumer<String> then;

        private MapSelect(CraftWarPractice pl, Player v, Mode mode, java.util.function.Consumer<String> then) {
            super(pl, v, "<dark_gray>Elige el mapa", 6);
            this.mode = mode;
            this.then = then;
        }

        /** Sin selector: el mapa se asigna solo entre los libres de la modalidad. */
        static void choose(CraftWarPractice pl, Player v, Mode mode, java.util.function.Consumer<String> then) {
            then.accept(null);
        }

        @Override
        protected void build() {
            fill();
            set(4, Items.make(Material.ENDER_EYE, "<light_purple><bold>Mapa aleatorio", "<yellow>Click para seleccionar"), e -> then.accept(null));
            int i = 0;
            for (Arena a : plugin.maps().forMode(mode.id)) {
                if (i >= 28) break;
                int slot = 10 + (i / 7) * 9 + i % 7;
                i++;
                set(slot, Items.make(a.busy ? Material.MAP : Material.FILLED_MAP, "<green><bold>" + a.name,
                        "<gray>Modalidad: <white>" + mode.display,
                        a.busy ? "<red>En mantenimiento" : a.inUse() == 0 ? "<green>Libre" : "<red>Ocupada",
                        "", "<yellow>Click para seleccionar"), e -> then.accept(a.name));
            }
            back(this, 49, plugin, viewer, e -> openMain(plugin, viewer));
        }
    }

    public static final class BowLevels extends Menu {
        private final Mode mode;
        private final String map;

        public BowLevels(CraftWarPractice pl, Player v, Mode mode, String map) {
            super(pl, v, "<dark_gray>Práctica de arco: dificultad", 4);
            this.mode = mode;
            this.map = map;
        }

        @Override
        protected void build() {
            fill();
            int slot = 11;
            for (BowService.Level lv : BowService.Level.values()) {
                set(slot++, Items.make(lv.icon, "<" + lv.color + "><bold>" + lv.display,
                        "<gray>" + lv.description, "", "<yellow>Click para jugar"), e -> {
                    viewer.closeInventory();
                    plugin.bow().choose(viewer, lv);
                    plugin.matches().startBotMatch(viewer, mode, 0, false, map);
                });
            }
            back(this, 31, plugin, viewer, e -> openMain(plugin, viewer));
        }
    }

    // ================================================================== niveles de bot

    public static final class LevelSelect extends Menu {
        private final Flow flow;
        private final String modeId;
        private String map;

        public LevelSelect(CraftWarPractice pl, Player v, Flow flow, String modeId, String map) {
            this(pl, v, flow, modeId);
            this.map = map;
        }

        public LevelSelect(CraftWarPractice pl, Player v, Flow flow, String modeId) {
            super(pl, v, "<dark_gray>Nivel de dificultad", 4);
            this.flow = flow;
            this.modeId = modeId;
        }

        @Override
        protected void build() {
            fill();
            BotManager bm = plugin.bots();
            for (int lvl = 1; lvl <= 5; lvl++) {
                final int level = lvl;
                String name = "Nivel " + lvl, color = "white";
                List<String> lore = new ArrayList<>();
                if (bm != null) {
                    BotProfile p = bm.profile(lvl);
                    name = p.display;
                    color = p.color;
                    lore.add("<gray>Reacción: <white>" + (int) p.reactionMs[0] + "-" + (int) p.reactionMs[1] + " ms");
                    lore.add("<gray>CPS: <white>" + (int) p.cps[0] + "-" + (int) p.cps[1]);
                    lore.add("<gray>Precisión: <white>" + (int) (p.accuracy * 100) + "%");
                }
                lore.add("");
                lore.add("<yellow>Click para seleccionar");
                set(10 + (lvl - 1), Items.make(LEVEL_ICONS[lvl - 1], "<" + color + "><bold>" + name, lore, false), e -> pick(level));
            }
            set(16, Items.make(Material.ENDER_EYE, "<light_purple><bold>Aleatorio", "<gray>Un nivel al azar.", "", "<yellow>Click para seleccionar"), e -> pick(0));
            back(this, 31, plugin, viewer, e -> {
                if (flow == Flow.PREF) openMain(plugin, viewer);
                else if (flow == Flow.PARTY) new PartyMenu(plugin, viewer).open();
                else new ModeSelect(plugin, viewer, flow).open();
            });
        }

        private void pick(int level) {
            switch (flow) {
                case BOT -> {
                    Mode m = plugin.modes().get(modeId);
                    viewer.closeInventory();
                    if (m != null) plugin.matches().startBotMatch(viewer, m, level, false, map);
                }
                case PREF -> {
                    plugin.data().get(viewer).prefLevel = level;
                    save();
                    plugin.messages().send(viewer, "pref-level-set");
                    openMain(plugin, viewer);
                }
                case PARTY -> {
                    viewer.closeInventory();
                    plugin.parties().start(viewer, true, level);
                }
                default -> { }
            }
        }
    }

    // ================================================================== party

    public static final class PartyMenu extends Menu {
        public PartyMenu(CraftWarPractice pl, Player v) { super(pl, v, "<light_purple><bold>Party", 5); }

        @Override
        protected void build() {
            fill();
            Party party = plugin.parties().of(viewer);
            if (party == null) { openMain(plugin, viewer); return; }
            boolean leader = party.leader.equals(viewer.getUniqueId());
            int i = 0;
            for (UUID u : party.members) {
                OfflinePlayer op = Bukkit.getOfflinePlayer(u);
                boolean isLeader = u.equals(party.leader);
                String name = op.getName() == null ? "?" : op.getName();
                List<String> lore = new ArrayList<>();
                lore.add(isLeader ? "<gold>★ Líder" : "<gray>Miembro");
                if (leader && !u.equals(viewer.getUniqueId())) lore.add("<yellow>Click para gestionar");
                set(10 + i++, Items.head(op, "<white>" + name, lore.toArray(new String[0])), e -> {
                    if (leader && !u.equals(viewer.getUniqueId())) new MemberMenu(plugin, viewer, u).open();
                });
            }
            Mode mode = plugin.modes().get(party.modeId);
            if (leader) {
                set(28, Items.make(Material.PLAYER_HEAD, "<green><bold>Invitar jugador", "<gray>Elige a quién invitar.", "", "<yellow>Click para abrir"),
                        e -> new InviteMenu(plugin, viewer).open());
                set(29, Items.make(party.open ? Material.LIME_DYE : Material.RED_DYE, "<yellow><bold>Privacidad",
                        "<gray>Actual: " + (party.open ? "<green>Abierta" : "<red>Solo invitación"), "", "<yellow>Click para cambiar"), e -> {
                    plugin.parties().setOpen(viewer, !party.open);
                    refresh();
                });
                set(30, Items.make(mode != null ? mode.icon : Material.DIAMOND_SWORD, "<red><bold>Modalidad",
                        "<gray>Actual: <white>" + (mode != null ? mode.display : party.modeId), "", "<yellow>Click para cambiar"),
                        e -> new ModeSelect(plugin, viewer, Flow.PARTY).open());
                set(31, Items.make(Material.CLOCK, "<aqua><bold>Tamaño", "<gray>Actual: <white>" + party.size + "v" + party.size,
                        "<gray>Opciones: 1v1, 2v2, 4v4", "", "<yellow>Click para cambiar"), e -> {
                    plugin.parties().setSize(viewer, party.size == 1 ? 2 : party.size == 2 ? 4 : 1);
                    refresh();
                });
                set(33, Items.make(Material.IRON_SWORD, "<green><bold>Iniciar: equipos de la party",
                        "<gray>Divide a los miembros en dos equipos.", "<gray>Necesita " + (2 * party.size) + " miembros.", "", "<yellow>Click para iniciar"), e -> {
                    viewer.closeInventory();
                    plugin.parties().start(viewer, false, 0);
                });
                set(34, Items.make(Material.ZOMBIE_HEAD, "<green><bold>Iniciar: contra bots",
                        "<gray>Tu party contra un equipo de bots.", "", "<yellow>Click para elegir nivel"),
                        e -> new LevelSelect(plugin, viewer, Flow.PARTY, null).open());
                set(40, Items.make(Material.BARRIER, "<red><bold>Cerrar party", "<gray>Disuelve la party."), e -> {
                    plugin.parties().disband(viewer);
                    openMain(plugin, viewer);
                });
            } else {
                set(28, Items.make(Material.PAPER, "<gray>Modalidad: <white>" + (mode != null ? mode.display : party.modeId)), null);
                set(29, Items.make(Material.PAPER, "<gray>Tamaño: <white>" + party.size + "v" + party.size), null);
                set(40, Items.make(Material.BARRIER, "<red><bold>Abandonar party"), e -> {
                    plugin.parties().leave(viewer);
                    openMain(plugin, viewer);
                });
            }
            back(this, 36, plugin, viewer, e -> openMain(plugin, viewer));
        }
    }

    public static final class MemberMenu extends Menu {
        private final UUID target;

        public MemberMenu(CraftWarPractice pl, Player v, UUID target) {
            super(pl, v, "<light_purple>Gestionar miembro", 3);
            this.target = target;
        }

        @Override
        protected void build() {
            fill();
            OfflinePlayer op = Bukkit.getOfflinePlayer(target);
            set(4, Items.head(op, "<white>" + (op.getName() == null ? "?" : op.getName())), null);
            set(11, Items.make(Material.IRON_BOOTS, "<red><bold>Expulsar", "<gray>Saca al jugador de la party."), e -> {
                Player t = Bukkit.getPlayer(target);
                if (t != null) plugin.parties().kick(viewer, t);
                new PartyMenu(plugin, viewer).open();
            });
            set(15, Items.make(Material.GOLDEN_HELMET, "<gold><bold>Transferir liderazgo", "<gray>El jugador pasa a ser líder."), e -> {
                Player t = Bukkit.getPlayer(target);
                if (t != null) plugin.parties().transfer(viewer, t);
                new PartyMenu(plugin, viewer).open();
            });
            back(this, 18, plugin, viewer, e -> new PartyMenu(plugin, viewer).open());
        }
    }

    public static final class InviteMenu extends Menu {
        public InviteMenu(CraftWarPractice pl, Player v) { super(pl, v, "<green>Invitar jugador", 5); }

        @Override
        protected void build() {
            fill();
            int i = 0;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.equals(viewer) || plugin.parties().of(p) != null || i >= 28) continue;
                int slot = 10 + (i / 7) * 9 + i % 7;
                i++;
                set(slot, Items.head(p, "<white>" + p.getName(), "<yellow>Click para invitar"), e -> {
                    plugin.parties().invite(viewer, p);
                    refresh();
                });
            }
            back(this, 36, plugin, viewer, e -> new PartyMenu(plugin, viewer).open());
        }
    }

    public static final class PartyList extends Menu {
        public PartyList(CraftWarPractice pl, Player v) { super(pl, v, "<gold>Parties abiertas", 5); }

        @Override
        protected void build() {
            fill();
            int i = 0;
            for (Party party : plugin.parties().openParties()) {
                if (i >= 28) break;
                int slot = 10 + (i / 7) * 9 + i % 7;
                i++;
                OfflinePlayer lead = Bukkit.getOfflinePlayer(party.leader);
                Mode m = plugin.modes().get(party.modeId);
                set(slot, Items.head(lead, "<white>Party de " + (lead.getName() == null ? "?" : lead.getName()),
                        "<gray>Miembros: <white>" + party.members.size(),
                        "<gray>Modalidad: <white>" + (m != null ? m.display : party.modeId),
                        "<gray>Tamaño: <white>" + party.size + "v" + party.size, "", "<yellow>Click para unirte"), e -> {
                    plugin.parties().join(viewer, party);
                    if (plugin.parties().of(viewer) != null) new PartyMenu(plugin, viewer).open();
                    else refresh();
                });
            }
            if (i == 0) set(22, Items.make(Material.BARRIER, "<red>No hay parties abiertas"), null);
            back(this, 36, plugin, viewer, e -> openMain(plugin, viewer));
        }
    }

    // ================================================================== estadísticas / historial / ranking

    public static final class Stats extends Menu {
        private final PlayerData data;
        private final String name;

        public Stats(CraftWarPractice pl, Player v, PlayerData data, String name) {
            super(pl, v, "<yellow>Estadísticas de " + name, 4);
            this.data = data;
            this.name = name;
        }

        @Override
        protected void build() {
            fill();
            Mode fav = plugin.modes().get(data.favoriteMode());
            set(11, Items.make(Material.BOOK, "<yellow><bold>Resumen de combate",
                    "<gray>Partidas jugadas: <white>" + data.played,
                    "<gray>Ganadas: <green>" + data.wins + "<gray> | Perdidas: <red>" + data.losses + "<gray> | Empates: <white>" + data.draws,
                    "<gray>Porcentaje de victorias: <white>" + String.format("%.1f", data.winRate()) + "%",
                    "<gray>Kills: <white>" + data.kills,
                    "<gray>Racha actual: <white>" + data.streak + "<gray> (mejor: <white>" + data.bestStreak + "<gray>)",
                    "<gray>Tiempo de combate: <white>" + fmtTime(data.combatSeconds),
                    "<gray>Bots derrotados: <white>" + data.botsDefeated,
                    "<gray>Dificultad máxima superada: <white>" + (data.maxBotLevel <= 0 ? "-" :
                            plugin.bots() != null ? plugin.bots().profile(data.maxBotLevel).display : "Nivel " + data.maxBotLevel),
                    "<gray>Modalidad favorita: <white>" + (fav != null ? fav.display : data.favoriteMode())), null);
            set(13, Items.make(Material.NETHER_STAR, "<gold><bold>Rango", true,
                    "<gray>Rango: " + plugin.ranking().tag(data.points),
                    "<gray>Puntos: <white>" + data.points,
                    plugin.ranking().bar(data.points),
                    "<gray>Temporada: <white>" + plugin.ranking().season()), null);
            set(15, Items.make(Material.EXPERIENCE_BOTTLE, "<green><bold>Progreso",
                    "<gray>Nivel: <white>" + data.level(), "<gray>XP: <white>" + data.xp, "<gray>Monedas: <gold>" + data.coins), null);
            back(this, 27, plugin, viewer, e -> openMain(plugin, viewer));
        }
    }

    public static final class History extends Menu {
        public History(CraftWarPractice pl, Player v) { super(pl, v, "<yellow>Historial de partidas", 4); }

        @Override
        protected void build() {
            fill();
            PlayerData d = plugin.data().get(viewer);
            int i = 0;
            for (String line : d.history) {
                if (i >= 14) break;
                String[] p = line.split(";");
                if (p.length < 6) continue;
                Mode m = plugin.modes().get(p[1]);
                String res = p[3];
                Material mat = res.equals("WIN") ? Material.EMERALD : res.equals("LOSS") ? Material.REDSTONE : Material.GOLD_NUGGET;
                String col = res.equals("WIN") ? "<green>Victoria" : res.equals("LOSS") ? "<red>Derrota" : "<yellow>Empate";
                long ago = (System.currentTimeMillis() - Long.parseLong(p[0])) / 60000;
                int slot = 10 + (i / 7) * 9 + i % 7;
                i++;
                set(slot, Items.make(mat, col + " <gray>- <white>" + (m != null ? m.display : p[1]),
                        "<gray>Rival: <white>" + p[2].replace(",", ", "),
                        "<gray>Duración: <white>" + fmtTime(Long.parseLong(p[4])),
                        "<gray>Puntos: <white>" + p[5],
                        "<gray>Hace <white>" + (ago < 60 ? ago + " min" : ago / 60 + " h")), null);
            }
            if (i == 0) set(13, Items.make(Material.BARRIER, "<red>Todavía no has jugado partidas"), null);
            back(this, 27, plugin, viewer, e -> openMain(plugin, viewer));
        }
    }

    public static final class Leaderboard extends Menu {
        // podio: 1.º arriba al centro, 2.º y 3.º debajo; del 4.º al 10.º en la última fila
        private static final int[] SLOTS = {13, 21, 23, 28, 29, 30, 31, 32, 33, 34};
        private final String category;

        public Leaderboard(CraftWarPractice pl, Player v, String category) {
            super(pl, v, "Ranking global", 5);
            this.category = category;
        }

        @Override
        protected void build() {
            fill();
            String[][] tabs = {{"points", "Puntos", "NETHER_STAR"}, {"wins", "Victorias", "EMERALD"},
                    {"kills", "Kills", "DIAMOND_SWORD"}, {"streak", "Mejor racha", "BLAZE_POWDER"}};
            int[] tabSlots = {2, 3, 5, 6};
            String label = "Puntos";
            for (int i = 0; i < tabs.length; i++) {
                String[] t = tabs[i];
                boolean sel = t[0].equals(category);
                if (sel) label = t[1];
                set(tabSlots[i], Items.make(Material.valueOf(t[2]), (sel ? "<#F96506><bold>" : "<yellow>") + t[1], sel,
                        sel ? "<gray>Viendo esta categoría." : "<yellow>Click para ver"),
                        e -> new Leaderboard(plugin, viewer, t[0]).open());
            }
            List<LeaderboardService.Entry> top = plugin.leaderboard().top(category, 10);
            if (top.isEmpty()) {
                if (!plugin.leaderboard().loaded()) {
                    set(22, Items.make(Material.CLOCK, "<gray>Cargando ranking…", "<gray>Vuelve a abrir el menú en unos segundos."), null);
                } else {
                    set(22, Items.make(Material.BARRIER, "<red>Aún no hay jugadores en el ranking",
                            "<gray>Juega partidas para aparecer aquí."), null);
                }
            }
            for (int i = 0; i < top.size() && i < SLOTS.length; i++) {
                LeaderboardService.Entry en = top.get(i);
                String medal = i == 0 ? "<gold><bold>#1" : i == 1 ? "<gray><bold>#2" : i == 2 ? "<#cd7f32><bold>#3" : "<white>#" + (i + 1);
                String name = medal + " <white>" + en.name();
                String[] lore = {
                        "<dark_gray>▸ <gray>" + (category.equals("points") ? "Puntos" : label) + ": <yellow>" + LeaderboardService.value(en, category),
                        "<dark_gray>▸ <gray>Rango: " + plugin.ranking().tag(en.points()),
                        "<dark_gray>▸ <gray>Victorias: <white>" + en.wins(),
                        "<dark_gray>▸ <gray>Kills: <white>" + en.kills()};
                ItemStack it;
                if (en.id() != null) {
                    it = Items.head(org.bukkit.Bukkit.getOfflinePlayer(en.id()), name, lore);
                } else {
                    it = Items.make(Material.PLAYER_HEAD, name, lore);
                }
                set(SLOTS[i], it, null);
            }
            back(this, 40, plugin, viewer, e -> openMain(plugin, viewer));
        }
    }

    // ================================================================== configuración personal

    public static final class Settings extends Menu {
        public Settings(CraftWarPractice pl, Player v) { super(pl, v, "<white>Configuración personal", 3); }

        @Override
        protected void build() {
            fill();
            PlayerData d = plugin.data().get(viewer);
            set(10, toggle(Material.NOTE_BLOCK, "Sonidos de partida", d.sounds), e -> { d.sounds = !d.sounds; save(); refresh(); });
            set(11, toggle(Material.OAK_SIGN, "Títulos en pantalla", d.titlesOn), e -> { d.titlesOn = !d.titlesOn; save(); refresh(); });
            set(12, toggle(Material.PAPER, "Invitaciones de party", d.partyInvites), e -> { d.partyInvites = !d.partyInvites; save(); refresh(); });
            set(13, toggle(Material.OAK_HANGING_SIGN, "Scoreboard", d.scoreboardOn), e -> { d.scoreboardOn = !d.scoreboardOn; save(); refresh(); });
            Mode pm = plugin.modes().get(d.prefMode);
            set(14, Items.make(pm != null ? pm.icon : Material.DIAMOND_SWORD, "<red><bold>Modalidad favorita",
                    "<gray>Actual: <white>" + (pm != null ? pm.display : d.prefMode), "<yellow>Click para cambiar"),
                    e -> new ModeSelect(plugin, viewer, Flow.PREF).open());
            set(15, Items.make(Material.ZOMBIE_HEAD, "<dark_green><bold>Nivel de bot favorito",
                    "<gray>Actual: <white>" + (d.prefLevel <= 0 ? "Aleatorio" : "Nivel " + d.prefLevel), "<yellow>Click para cambiar"),
                    e -> new LevelSelect(plugin, viewer, Flow.PREF, null).open());
            boolean en = Lang.EN.equals(plugin.lang().of(viewer));
            set(16, Items.make(Material.WRITABLE_BOOK, "<aqua><bold>Idioma / Language",
                    (en ? "<gray>  Español" : "<green>▸ Español"),
                    (en ? "<green>▸ English" : "<gray>  English"), "", "<yellow>Click para cambiar / Click to change"),
                    e -> {
                        d.lang = en ? Lang.ES : Lang.EN;
                        save();
                        plugin.messages().send(viewer, "lang-set");
                        new Settings(plugin, viewer).open(); // se reabre para traducir también el título
                    });
            back(this, 18, plugin, viewer, e -> openMain(plugin, viewer));
        }

        private ItemStack toggle(Material m, String name, boolean on) {
            return Items.make(m, "<yellow><bold>" + name, on, "<gray>Estado: " + (on ? "<green>Activado" : "<red>Desactivado"), "", "<yellow>Click para cambiar");
        }
    }

    // ================================================================== cosméticos

    public static final class Cosmetics extends Menu {
        public Cosmetics(CraftWarPractice pl, Player v) { super(pl, v, "<light_purple>Cosméticos y títulos", 6); }

        @Override
        protected void build() {
            fill();
            PlayerData d = plugin.data().get(viewer);
            Rewards rw = plugin.rewards();
            int i = 0;
            for (Rewards.Title t : rw.titles.values()) {
                if (i >= 14) break;
                int slot = 10 + (i / 7) * 9 + i % 7;
                i++;
                boolean owned = d.titles.contains(t.id());
                boolean equipped = t.id().equals(d.title);
                List<String> lore = new ArrayList<>();
                lore.add("<gray>Vista previa: " + t.display());
                if (owned) lore.add(equipped ? "<green>Equipado" : "<yellow>Click para equipar");
                else if (t.price() > 0) lore.add("<gold>Precio: " + t.price() + " monedas <yellow>(click para comprar)");
                else lore.add("<red>Bloqueado: " + describe(t.unlock()));
                set(slot, Items.make(owned ? Material.NAME_TAG : Material.GRAY_DYE, t.display(), lore, equipped), e -> {
                    if (owned) { d.title = t.id(); }
                    else if (t.price() > 0 && d.coins >= t.price()) { d.coins -= t.price(); d.titles.add(t.id()); d.title = t.id(); }
                    else { plugin.messages().send(viewer, t.price() > 0 ? "not-enough-coins" : "title-locked"); return; }
                    save();
                    refresh();
                });
            }
            i = 0;
            for (Rewards.Effect ef : rw.effects.values()) {
                if (i >= 14) break;
                int slot = 28 + (i / 7) * 9 + i % 7;
                i++;
                boolean owned = d.effects.contains(ef.id()) || ef.price() <= 0;
                boolean equipped = ef.id().equals(d.effect);
                List<String> lore = new ArrayList<>();
                lore.add("<gray>Efecto visual al ganar. No afecta al combate.");
                if (owned) lore.add(equipped ? "<green>Equipado" : "<yellow>Click para equipar");
                else lore.add("<gold>Precio: " + ef.price() + " monedas <yellow>(click para comprar)");
                set(slot, Items.make(owned ? Material.FIREWORK_STAR : Material.GRAY_DYE, ef.display(), lore, equipped), e -> {
                    if (owned) { d.effect = ef.id(); }
                    else if (d.coins >= ef.price()) { d.coins -= ef.price(); d.effects.add(ef.id()); d.effect = ef.id(); }
                    else { plugin.messages().send(viewer, "not-enough-coins"); return; }
                    save();
                    refresh();
                });
            }
            set(45, Items.make(Material.BARRIER, "<red>Quitar título"), e -> { d.title = ""; save(); refresh(); });
            set(46, Items.make(Material.BARRIER, "<red>Quitar efecto"), e -> { d.effect = ""; save(); refresh(); });
            set(49, Items.make(Material.GOLD_INGOT, "<gold>Monedas: " + d.coins), null);
            back(this, 53, plugin, viewer, e -> openMain(plugin, viewer));
        }

        private String describe(Map<String, Integer> unlock) {
            if (unlock.isEmpty()) return "-";
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Integer> e : unlock.entrySet()) {
                if (sb.length() > 0) sb.append(", ");
                String k = switch (e.getKey()) {
                    case "wins" -> "victorias";
                    case "kills" -> "kills";
                    case "best-streak" -> "mejor racha";
                    case "bots-defeated" -> "bots derrotados";
                    case "played" -> "partidas";
                    case "points" -> "puntos";
                    default -> e.getKey();
                };
                sb.append(e.getValue()).append(" ").append(k);
            }
            return sb.toString();
        }
    }
}
