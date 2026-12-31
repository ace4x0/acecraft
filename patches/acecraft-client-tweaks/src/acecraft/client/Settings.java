package acecraft.client;

import com.mojang.serialization.Codec;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;

/** Each player's own choices for the mob spawn spots and auto torch, kept in config/acecraft-light.properties. */
public final class Settings {
    public enum View { BOTH, CROSSES, NUMBERS }
    public enum Safe { NEVER, NUMBERS, ALWAYS }
    public enum Where { DARK, NOW }
    public enum From { HOTBAR, HELD }
    public enum Paint {
        RED(0xFFFF2A2A), ORANGE(0xFFFF8A1F), YELLOW(0xFFFFD21F), GREEN(0xFF3FD45A), BLUE(0xFF1F5CFF), PURPLE(0xFF9030FF), PINK(0xFFFF7AC8), WHITE(0xFFFFFFFF);
        public final int rgb;
        Paint(int rgb) { this.rgb = rgb; }
    }

    private record Kept<T>(OptionInstance<T> option, T usual, java.util.function.Function<String, T> read) { }
    private static final Map<String, Kept<?>> ALL = new LinkedHashMap<>();
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("acecraft-light.properties");

    public static final OptionInstance<View> VIEW = choice("view", View.BOTH, View.values());
    public static final OptionInstance<Safe> SAFE = choice("safe", Safe.NUMBERS, Safe.values());
    public static final OptionInstance<Boolean> NIGHT = yesNo("night", true);
    public static final OptionInstance<Boolean> REMEMBER = yesNo("remember", false);
    public static final OptionInstance<Integer> REACH = slider("reach", 16, 4, 32, "");
    public static final OptionInstance<Integer> SIZE = slider("size", 10, 5, 13, "0%");
    public static final OptionInstance<Integer> LINES = slider("lines", 10, 5, 25, "0%");
    public static final OptionInstance<Paint> NOW_COLOR = choice("color_now", Paint.RED, Paint.values());
    public static final OptionInstance<Paint> NIGHT_COLOR = choice("color_night", Paint.YELLOW, Paint.values());
    public static final OptionInstance<Paint> SAFE_COLOR = choice("color_safe", Paint.GREEN, Paint.values());
    public static final OptionInstance<Where> TORCH_WHERE = choice("torch_where", Where.DARK, Where.values());
    public static final OptionInstance<Integer> TORCH_GAP = slider("torch_gap", 6, 1, 10, "");
    public static final OptionInstance<From> TORCH_FROM = choice("torch_from", From.HOTBAR, From.values());
    public static final OptionInstance<Boolean> TORCH_START = yesNo("torch_start", false);

    /** What was showing when the game was last closed, for "stay on after a restart". */
    private static String shown = "OFF";

    private static String key(String id) { return "acecraft_client.option." + id; }
    private static <T> OptionInstance.TooltipSupplier<T> tip(String id) { return OptionInstance.cachedConstantTooltip(Component.translatable(key(id) + ".tip")); }

    private static OptionInstance<Boolean> yesNo(String id, boolean usual) {
        return keep(id, OptionInstance.createBoolean(key(id), tip(id), usual, v -> changed()), usual, s -> s.equals("true") ? Boolean.TRUE : s.equals("false") ? Boolean.FALSE : null);
    }

    private static OptionInstance<Integer> slider(String id, int usual, int min, int max, String unit) {
        return keep(id, new OptionInstance<>(key(id), tip(id), (caption, v) -> Component.translatable("options.generic_value", caption, unit.isEmpty() ? Component.translatable(key(id) + ".value", v) : Component.literal(v + unit)),
                new OptionInstance.IntRange(min, max), usual, v -> changed()), usual, s -> { int n = Integer.parseInt(s); return n < min || n > max ? null : n; });
    }

    @SafeVarargs
    private static <E extends Enum<E>> OptionInstance<E> choice(String id, E usual, E... values) {
        Class<E> type = usual.getDeclaringClass();
        String names = type == Paint.class ? "acecraft_client.color" : key(id);
        Codec<E> codec = Codec.STRING.xmap(s -> Enum.valueOf(type, s), Enum::name);
        return keep(id, new OptionInstance<>(key(id), tip(id), (caption, v) -> {
            var name = Component.translatable(names + "." + v.name().toLowerCase(java.util.Locale.ROOT));
            return v instanceof Paint p ? name.withColor(p.rgb) : name;
        }, new OptionInstance.Enum<>(List.of(values), codec), usual, v -> changed()), usual, s -> Enum.valueOf(type, s));
    }

    private static <T> OptionInstance<T> keep(String id, OptionInstance<T> o, T usual, java.util.function.Function<String, T> read) { ALL.put(id, new Kept<>(o, usual, read)); return o; }

    private static boolean loading;
    private static void changed() { if (!loading) LightOverlay.settingsChanged(); }

    /** Once the game exists: an option cannot be set before that. */
    static void load() {
        Properties p = new Properties();
        if (Files.exists(FILE)) try (Reader r = Files.newBufferedReader(FILE)) { p.load(r); } catch (IOException | IllegalArgumentException e) { return; }
        loading = true;
        try { ALL.forEach((id, k) -> read(k, p.getProperty(id))); } finally { loading = false; }
        shown = p.getProperty("shown", "OFF");
        if (REMEMBER.get()) for (LightOverlay.Mode m : LightOverlay.Mode.values()) if (m.name().equals(shown)) LightOverlay.show(m);
    }

    /** A value that makes no sense is left at the usual one. */
    private static <T> void read(Kept<T> k, String text) {
        if (text == null) return;
        try { T v = k.read.apply(text.trim()); if (v != null) k.option.set(v); } catch (IllegalArgumentException e) { /* keep the usual one */ }
    }

    public static void save() {
        Properties p = new Properties();
        ALL.forEach((id, k) -> p.setProperty(id, String.valueOf(k.option.get())));
        p.setProperty("shown", shown);
        try { Files.createDirectories(FILE.getParent()); try (Writer w = Files.newBufferedWriter(FILE)) { p.store(w, "Acecraft: mob spawn spots and auto torch. Change these in the game with F9."); } }
        catch (IOException e) { com.mojang.logging.LogUtils.getLogger().warn("Could not save {}", FILE, e); }
    }

    static void showing(LightOverlay.Mode m) { if (!shown.equals(m.name())) { shown = m.name(); if (REMEMBER.get()) save(); } }

    public static void usual() { ALL.values().forEach(Settings::usual); }
    private static <T> void usual(Kept<T> k) { k.option.set(k.usual); }
}
