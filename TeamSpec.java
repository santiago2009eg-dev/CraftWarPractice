package com.craftwar.practice;

import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** Composición de un equipo: jugadores humanos y bots. */
public record TeamSpec(List<Player> players, List<BotSpec> bots) {
    public static TeamSpec humans(List<Player> players) { return new TeamSpec(players, new ArrayList<>()); }
    public static TeamSpec of(Player p) { return humans(new ArrayList<>(List.of(p))); }
    public static TeamSpec bots(List<BotSpec> bots) { return new TeamSpec(new ArrayList<>(), bots); }
    public int size() { return players.size() + bots.size(); }
}
