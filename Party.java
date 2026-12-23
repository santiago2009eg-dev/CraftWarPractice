package com.craftwar.practice;

import java.util.LinkedHashSet;
import java.util.UUID;

public final class Party {
    public final UUID id = UUID.randomUUID();
    public UUID leader;
    public final LinkedHashSet<UUID> members = new LinkedHashSet<>();
    public boolean open;          // privacidad: abierta (cualquiera puede unirse) o solo por invitación
    public String modeId = "classic";
    public String map;            // null = mapa al azar
    public int size = 1;          // 1 = 1v1, 2 = 2v2, 4 = 4v4

    public Party(UUID leader) {
        this.leader = leader;
        members.add(leader);
    }
}
