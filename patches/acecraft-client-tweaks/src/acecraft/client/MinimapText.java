package acecraft.client;

import java.io.InputStream;
import java.nio.file.*;
import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLPaths;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;

/**
 * Makes the text around JourneyMap's minimap readable: info slot font scale 3.0 instead of 1.0, on both presets.
 * Done once per player, so anyone can pick another size afterwards. All other minimap settings stay.
 * It is a mixin plugin only because those run before any mod starts, so before JourneyMap reads its files.
 */
public class MinimapText implements IMixinConfigPlugin {
    private static final String OLD = "(\"infoSlotFontScale\"\\s*:\\s*)\"1\\.0\"", NEW = "$1\"3.0\"";

    static void apply(Path game) throws Exception {
        Path done = game.resolve("config/acecraft-minimap-text.txt");
        if (Files.exists(done)) return;
        Path dir = game.resolve("journeymap/config/6.0");
        Files.createDirectories(dir);
        for (String name : List.of("journeymap.minimap.config", "journeymap.minimap2.config")) {
            Path file = dir.resolve(name);
            if (!Files.exists(file)) {   // first launch: JourneyMap's own defaults with the bigger text
                try (InputStream in = MinimapText.class.getResourceAsStream("/minimap/" + name)) { Files.copy(in, file); }
                continue;
            }
            String old = Files.readString(file), now = old.replaceAll(OLD, NEW);
            if (now.equals(old)) continue;
            Path tmp = dir.resolve(name + ".tmp");
            Files.writeString(tmp, now);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.createDirectories(done.getParent());
        Files.writeString(done, "Acecraft set the minimap text size to 3.0 once. Delete this file to have it set again.\n");
    }

    @Override public void onLoad(String mixinPackage) {
        try { apply(FMLPaths.GAMEDIR.get()); }
        catch (Throwable t) { System.out.println("[Acecraft] Could not set the minimap text size: " + t); }
        SharedSettings.run(FMLPaths.GAMEDIR.get());
        try { OneMap.run(FMLPaths.GAMEDIR.get()); }
        catch (Throwable t) { System.out.println("[Acecraft] Could not check the map folders: " + t); }
    }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) { return true; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String t, ClassNode c, String m, IMixinInfo i) { }
    @Override public void postApply(String t, ClassNode c, String m, IMixinInfo i) { }
}
