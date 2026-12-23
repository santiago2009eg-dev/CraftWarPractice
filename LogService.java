package com.craftwar.practice;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Registro de eventos para administradores (logs/practice-AAAA-MM-DD.log). */
public final class LogService {
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final File dir;
    private final Deque<String> recent = new ConcurrentLinkedDeque<>();
    private final ExecutorService ex = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CraftWarPractice-Log");
        t.setDaemon(true);
        return t;
    });

    public LogService(CraftWarPractice plugin) {
        this.dir = new File(plugin.getDataFolder(), "logs");
        dir.mkdirs();
    }

    public void log(String msg) {
        String line = "[" + LocalDateTime.now().format(FMT) + "] " + msg;
        recent.addLast(line);
        while (recent.size() > 300) recent.pollFirst();
        final File f = new File(dir, "practice-" + LocalDate.now() + ".log");
        ex.execute(() -> {
            try {
                Files.writeString(f.toPath(), line + System.lineSeparator(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (Exception ignored) { }
        });
    }

    public List<String> tail(int n) {
        List<String> all = new ArrayList<>(recent);
        return all.subList(Math.max(0, all.size() - n), all.size());
    }

    public void close() {
        ex.shutdown();
    }
}
