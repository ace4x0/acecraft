package acecraft.client;

import com.google.gson.*;
import java.io.InputStream;
import java.nio.file.*;

/**
 * Settings Ace picked for everyone, each set once per player, so anyone can change them afterwards:
 * the text on JourneyMap's full screen map (3.0 instead of 1.0) and Inventory Profiles Next's Auto Refill
 * (leaves water and lava buckets alone, among others). Runs before those mods read their files.
 */
final class SharedSettings {
    private static final String REFILL = "AutoRefillSettings";
    // Inventory Profiles Next only writes down what differs from its own defaults
    private static final String OURS = """
        {"auto_refill_prefer_smaller_stacks": true,
         "autorefill_blacklist": "minecraft:water_bucket,minecraft:lava_bucket",
         "tool_damage_threshold": 1,
         "auto_refill_match_any_food": true,
         "allow_break_for_non_enchanted": {"value": true}}""";

    interface Step { void run() throws Exception; }

    static void run(Path game) {
        once(game, "acecraft-map-text.txt", "the full screen map's text size to 3.0", () -> mapText(game));
        once(game, "acecraft-auto-refill.txt", "the inventory mod's Auto Refill settings", () -> autoRefill(game));
    }

    private static void once(Path game, String mark, String what, Step step) {
        try {
            Path done = game.resolve("config").resolve(mark);
            if (Files.exists(done)) return;
            step.run();
            Files.createDirectories(done.getParent());
            Files.writeString(done, "Acecraft set " + what + " once. Delete this file to have it set again.\n");
        } catch (Throwable t) { System.out.println("[Acecraft] Could not set " + what + ": " + t); }
    }

    private static void mapText(Path game) throws Exception {
        Path file = game.resolve("journeymap/config/6.0/journeymap.fullmap.config");
        if (!Files.exists(file)) {   // first launch: JourneyMap's own defaults with the bigger text
            Files.createDirectories(file.getParent());
            try (InputStream in = SharedSettings.class.getResourceAsStream("/minimap/journeymap.fullmap.config")) { Files.copy(in, file); }
            return;
        }
        String old = Files.readString(file), now = old.replaceAll("(\"fontScale\"\\s*:\\s*)\"1\\.0\"", "$1\"3.0\"");
        if (!now.equals(old)) replace(file, now);
    }

    private static void autoRefill(Path game) throws Exception {
        Path file = game.resolve("config/inventoryprofilesnext/inventoryprofiles.json");
        JsonObject all = Files.exists(file) ? JsonParser.parseString(Files.readString(file)).getAsJsonObject() : new JsonObject();
        JsonObject mine = all.has(REFILL) ? all.getAsJsonObject(REFILL) : new JsonObject();
        // what a player already chose stays
        JsonParser.parseString(OURS).getAsJsonObject().entrySet().forEach(e -> { if (!mine.has(e.getKey())) mine.add(e.getKey(), e.getValue()); });
        all.add(REFILL, mine);
        Files.createDirectories(file.getParent());
        replace(file, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(all));
    }

    private static void replace(Path file, String text) throws Exception {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
