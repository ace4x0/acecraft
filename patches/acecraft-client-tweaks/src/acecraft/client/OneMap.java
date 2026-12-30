package acecraft.client;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/**
 * One in-game map per player. JourneyMap and Distant Horizons keep their files per server NAME, and one server can have several names:
 * the desktop shortcut joins by address, which Minecraft calls "Minecraft Server"; the server list says "Acecraft", or whatever the player
 * typed. So people got two half maps of the same world. Before JourneyMap starts, this finds the halves by our world's id, makes them one,
 * and gives every entry for our server the name Acecraft. Runs at every start of the game and does nothing when all is well.
 * The old halves stay in journeymap/before-merge for 30 days.
 */
final class OneMap {
    private static final String NAME = "Acecraft", OTHER = "Minecraft Server";
    private static final String WORLD = "_1dab08ee~bf30~4cfb~a730~48a7917d7022", FAR = "lblbk5ea6hi6k@";   // our world, as the two mods call it

    record Entry(String name, String ip, int at, int end) { }   // at, end: where the name is written in the file

    static void run(Path game) throws Exception {
        Path maps = game.resolve("journeymap/data/mp"), keep = game.resolve("journeymap/before-merge"), servers = game.resolve("servers.dat");
        clean(keep);
        if (!Files.exists(servers)) return;
        byte[] data = Files.readAllBytes(servers);
        List<Entry> all = entries(data);
        List<String> found = new ArrayList<>();   // the names our world has a map under, as JourneyMap writes them
        if (Files.isDirectory(maps)) try (Stream<Path> s = Files.list(maps)) {
            for (Path p : s.sorted().toList()) { String n = p.getFileName().toString(); if (n.endsWith(WORLD)) found.add(n.substring(0, n.length() - WORLD.length())); }
        }
        // our server's addresses: the Acecraft entry, and any name of the player's own that has a map of our world and only one address
        Set<String> homes = new HashSet<>(); boolean listed = false;
        for (Entry e : all) if (e.ip != null && NAME.equalsIgnoreCase(e.name)) { homes.add(area(e.ip)); listed = true; }
        if (!listed && found.size() < 2) return;   // one name, one map
        for (String f : found) {
            if (f.equals(folder(OTHER))) continue;   // Minecraft gives this name to any server
            Set<String> at = new HashSet<>(); for (Entry e : all) if (e.ip != null && e.name != null && folder(e.name).equalsIgnoreCase(f)) at.add(area(e.ip));
            if (at.size() == 1) homes.addAll(at);
        }
        if (homes.isEmpty()) return;
        Set<String> ours = new HashSet<>(), others = new HashSet<>();   // names that lead to our server; names that only lead elsewhere
        for (Entry e : all) if (e.name != null) (e.ip != null && homes.contains(area(e.ip)) ? ours : others).add(e.name);
        others.removeAll(ours);
        Set<String> leave = new HashSet<>(); for (String n : others) leave.add(folder(n));
        mergeMaps(maps, keep, found.stream().filter(f -> !f.equalsIgnoreCase(NAME) && !leave.contains(f)).toList());
        mergeFar(game.resolve("Distant_Horizons_server_data"), others);
        rename(servers, data, all, homes);
    }
    static String folder(String name) { return name.replaceAll("\\W+", "~"); }

    // ---- the map (JourneyMap) ----
    static void mergeMaps(Path maps, Path keep, List<String> names) throws Exception {
        Path a = maps.resolve(NAME + WORLD), ready = maps.resolveSibling("acecraft-merged"), left = maps.resolveSibling("acecraft-left");
        if (Files.isDirectory(left)) merge(a, left, keep);
        if (Files.isDirectory(ready)) { move(ready, left); merge(a, left, keep); }   // the last start stopped in the middle: nothing in it may get lost
        for (String n : names) merge(a, maps.resolve(n + WORLD), keep);
    }
    private static void merge(Path a, Path b, Path keep) throws Exception {
        Path data = a.getParent().getParent(), half = data.resolve("acecraft-merging"), ready = data.resolve("acecraft-merged");   // half = being made, ready = complete
        delete(half);
        if (!Files.isDirectory(a)) { move(b, a); say("your map has the name " + NAME + " now"); return; }
        copy(a, half);
        for (Path from : files(b)) {
            Path rel = b.relativize(from), to = half.resolve(rel.toString()), first = a.resolve(rel.toString()); String n = from.getFileName().toString();
            if (n.endsWith(".jmd") || n.endsWith(".jmm")) continue;
            if (rel.startsWith("waypoints") && !n.equals("WaypointData.dat")) continue;
            Files.createDirectories(to.getParent());
            if (!Files.exists(first)) Files.copy(from, to, StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.REPLACE_EXISTING);
            else if (n.endsWith(".png")) picture(first, from, to);
            else if (n.endsWith(".jmc")) chunks(first, from, to);
            else if (n.equals("WaypointData.dat") && Files.size(from) > Files.size(first)) Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);   // the one with more in it
        }
        // the zoomed-out pictures: JourneyMap makes them again from the others
        for (Path p : files(half)) { String n = p.getFileName().toString(); if (n.endsWith(".jmd") || n.endsWith(".jmm")) Files.delete(p); }
        move(half, ready);
        Path old = keep.resolve(String.valueOf(System.currentTimeMillis())); Files.createDirectories(old);
        Path oldA = old.resolve(a.getFileName()), oldB = old.resolve(b.getFileName());
        try { move(b, oldB); move(a, oldA); move(ready, a); }
        catch (IOException e) {   // put both halves back, the next start tries again
            if (!Files.exists(a) && Files.exists(oldA)) move(oldA, a);
            if (!Files.exists(b) && Files.exists(oldB)) move(oldB, b);
            throw e;
        }
        say("two halves of your map are one again");
    }
    private static boolean newer(Path a, Path b) throws IOException { return Files.getLastModifiedTime(a).compareTo(Files.getLastModifiedTime(b)) > 0; }
    // the newer picture on top; where it is empty, the older one shows
    private static void picture(Path a, Path b, Path to) throws IOException {
        Path top = newer(a, b) ? a : b, low = top == a ? b : a; BufferedImage x = ImageIO.read(low.toFile()), y = ImageIO.read(top.toFile());
        if (x == null || y == null || x.getWidth() != y.getWidth() || x.getHeight() != y.getHeight()) throw new IOException("unknown picture " + a);
        int w = x.getWidth(), h = x.getHeight(); int[] p = x.getRGB(0, 0, w, h, null, 0, w), q = y.getRGB(0, 0, w, h, null, 0, w);
        for (int i = 0; i < p.length; i++) if (q[i] >>> 24 != 0) p[i] = q[i];
        BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); o.setRGB(0, 0, w, h, p, 0, w);
        if (!ImageIO.write(o, "png", to.toFile())) throw new IOException("could not write " + to);
    }
    // .jmc: 16 bytes, 1024 places, 1024 lengths, then the chunks
    private static void chunks(Path a, Path b, Path to) throws IOException {
        byte[][] d = newer(a, b) ? new byte[][] { Files.readAllBytes(a), Files.readAllBytes(b) } : new byte[][] { Files.readAllBytes(b), Files.readAllBytes(a) };
        for (byte[] f : d) if (f.length < 8208 || f[0] != 'J' || f[1] != 'M' || f[2] != 'C' || f[3] != 'A' || f[4] != 1 || f[5] != 1) throw new IOException("unknown map file " + a);
        ByteBuffer head = ByteBuffer.allocate(8208); head.put(d[0], 0, 16); ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (int i = 0; i < 1024; i++) for (byte[] f : d) {
            ByteBuffer r = ByteBuffer.wrap(f); int at = r.getInt(16 + i * 4), n = r.getInt(4112 + i * 4);
            if (at < 8208 || n <= 0 || (long) at + n > f.length) continue;
            head.putInt(16 + i * 4, 8208 + body.size()); head.putInt(4112 + i * 4, n); body.write(f, at, n); break;
        }
        try (OutputStream o = Files.newOutputStream(to)) { o.write(head.array()); body.writeTo(o); }
    }

    // ---- far land (Distant Horizons): only a copy of what the server has, so the bigger one stays and the server fills in the rest ----
    static void mergeFar(Path dir, Set<String> others) throws Exception {
        if (!Files.isDirectory(dir)) return;
        Set<String> leave = new HashSet<>(); for (String n : others) leave.add(n.replace(' ', '+'));
        List<Path> all; try (Stream<Path> s = Files.list(dir)) { all = s.filter(Files::isDirectory).toList(); }
        for (Path b : all) { String n = b.getFileName().toString(); if (!n.equalsIgnoreCase(NAME) && !leave.contains(n)) far(dir.resolve(NAME), b); }
    }
    private static void far(Path a, Path b) throws Exception {
        List<Path> ours; try (Stream<Path> s = Files.list(b)) { ours = s.filter(p -> p.getFileName().toString().startsWith(FAR)).toList(); }
        if (ours.isEmpty()) return;
        for (Path from : ours) {
            Path to = a.resolve(from.getFileName().toString());
            if (Files.exists(to)) { if (size(to) >= size(from)) { delete(from); continue; } delete(to); }
            Files.createDirectories(a); move(from, to);
        }
        try (Stream<Path> s = Files.list(b)) { if (s.findAny().isPresent()) return; }
        Files.delete(b);
    }

    // ---- servers.dat ----
    static void rename(Path file, byte[] d, List<Entry> all, Set<String> homes) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); int at = 0; byte[] n = NAME.getBytes(StandardCharsets.UTF_8);
        for (Entry e : all) if (e.name != null && !NAME.equals(e.name) && e.ip != null && homes.contains(area(e.ip))) { o.write(d, at, e.at - at); o.write(0); o.write(n.length); o.write(n); at = e.end; }
        if (at == 0) return;
        o.write(d, at, d.length - at); Path tmp = file.resolveSibling("servers.dat.acecraft-tmp"); Files.write(tmp, o.toByteArray()); move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        say("every entry for our server is called " + NAME + " now");
    }
    // "a.example.com:25565" -> "example.com"; a numeric address stays whole
    static String area(String ip) {
        String h = ip.trim().toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", "").replaceFirst("\\.$", ""); if (h.matches("[\\d.]+") || h.contains(":")) return h;
        String[] p = h.split("\\."); return p.length < 3 ? h : p[p.length - 2] + "." + p[p.length - 1];
    }
    static List<Entry> entries(byte[] d) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(d); List<Entry> r = new ArrayList<>(); if (b.get() != 10) throw new IOException("unknown servers.dat"); text(b);
        for (int t; (t = b.get()) != 0;) {
            if (!text(b).equals("servers") || t != 9) { skip(b, t); continue; }
            int kind = b.get(), n = b.getInt(); if (n > 0 && kind != 10) throw new IOException("unknown servers.dat");
            for (int i = 0; i < n; i++) {
                String name = null, ip = null; int at = 0, end = 0;
                for (int k; (k = b.get()) != 0;) { String q = text(b); if (k == 8 && q.equals("name")) { at = b.position(); name = text(b); end = b.position(); } else if (k == 8 && q.equals("ip")) ip = text(b); else skip(b, k); }
                r.add(new Entry(name, ip, at, end));
            }
        }
        return r;
    }
    private static String text(ByteBuffer b) { byte[] s = new byte[b.getShort() & 65535]; b.get(s); return new String(s, StandardCharsets.UTF_8); }
    private static void skip(ByteBuffer b, int t) throws IOException {
        switch (t) {
            case 1 -> b.get(); case 2 -> b.getShort(); case 3, 5 -> b.getInt(); case 4, 6 -> b.getLong(); case 8 -> text(b);
            case 7 -> jump(b, 1); case 11 -> jump(b, 4); case 12 -> jump(b, 8);
            case 9 -> { int k = b.get(), n = b.getInt(); for (int i = 0; i < n; i++) skip(b, k); }
            case 10 -> { for (int k; (k = b.get()) != 0;) { text(b); skip(b, k); } }
            default -> throw new IOException("unknown servers.dat");
        }
    }
    private static void jump(ByteBuffer b, int size) { int n = b.getInt(); b.position(b.position() + n * size); }

    // ---- files ----
    // Windows refuses for a moment while something (a virus scanner) still looks at new files: try for up to 10 seconds
    private static void move(Path a, Path b, CopyOption... how) throws IOException {
        for (int i = 0; ; i++) try { Files.move(a, b, how); return; }
        catch (FileSystemException e) { if (i >= 40) throw e; try { Thread.sleep(250); } catch (InterruptedException x) { throw e; } }
    }
    private static void clean(Path keep) throws IOException {
        if (!Files.isDirectory(keep)) return; long old = System.currentTimeMillis() - 30L * 86400000;
        List<Path> l; try (Stream<Path> s = Files.list(keep)) { l = s.toList(); }
        for (Path p : l) if (p.getFileName().toString().matches("\\d{13}") && Long.parseLong(p.getFileName().toString()) < old) delete(p);
        try (Stream<Path> s = Files.list(keep)) { if (s.findAny().isPresent()) return; }
        Files.delete(keep);
    }
    private static List<Path> files(Path d) throws IOException { try (Stream<Path> s = Files.walk(d)) { return s.filter(Files::isRegularFile).toList(); } }
    private static long size(Path d) throws IOException { long n = 0; for (Path p : files(d)) n += Files.size(p); return n; }
    private static void copy(Path a, Path b) throws IOException {
        List<Path> l; try (Stream<Path> s = Files.walk(a)) { l = s.toList(); }
        for (Path p : l) { Path t = b.resolve(a.relativize(p).toString()); if (Files.isDirectory(p)) Files.createDirectories(t); else Files.copy(p, t, StandardCopyOption.COPY_ATTRIBUTES); }
    }
    private static void delete(Path d) throws IOException {
        if (!Files.exists(d)) return; List<Path> l; try (Stream<Path> s = Files.walk(d)) { l = s.sorted(Comparator.reverseOrder()).toList(); }
        for (Path p : l) Files.delete(p);
    }
    private static void say(String s) { System.out.println("[Acecraft] " + s); }
}
