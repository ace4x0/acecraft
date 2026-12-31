package acecraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import java.io.*;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.zip.*;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Keeps what Iris makes out of a shader pack, so that it is made once and not at every start: the rewritten text of each shader and its form for
 * graphics cards. Every result is kept under a hash of everything it was made from (the text, the settings, Iris itself), the same things Iris
 * compares for its own notes within one session. Something changed: another hash, so it is made again. Anything unexpected: Iris does the work
 * as if this were not here.
 *
 * File: acecraft-shaders/shaders.bin = 40 bytes (MAGIC, hash of Iris and the game), then for each result: length, hash of what it was made from, checksum, packed bytes.
 */
public final class ShaderStore {
    private static final long MAGIC = 0x41434553_48440001L, MOST = 400_000_000L;
    private static final int HEAD = 4 + 32 + 4;
    private record Key(long a, long b, long c, long d) { static Key of(byte[] h) { ByteBuffer x = ByteBuffer.wrap(h); return new Key(x.getLong(), x.getLong(), x.getLong(), x.getLong()); } }
    private record At(long pos, int len, int sum) { }

    private static final Map<Key, At> index = new ConcurrentHashMap<>();
    private static final Map<Key, byte[]> fresh = new ConcurrentHashMap<>();   // made now, not in the file yet
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "Acecraft shader store"); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY + 1); return t; });
    private static FileChannel file; private static FileLock lock; private static byte[] world; private static boolean opened; private static volatile boolean off;
    private static final AtomicInteger hits = new AtomicInteger(), made = new AtomicInteger();

    // ---- used by the mixins ----

    /** The kept result for this, or the work's, which is then kept. A result holding "same" gets it back as the very same object. */
    @SuppressWarnings("unchecked")
    public static <T> T keep(String what, Object from, Object same, Supplier<T> work) {
        Key k = key(what, from);
        if (k != null) try {
            byte[] b = get(k);
            if (b != null) { T t = (T) new Reader(b, same).read(); hits.incrementAndGet(); return t; }
        } catch (Throwable t) { fail(t); k = null; }
        T t = work.get();
        if (k != null) try { made.incrementAndGet(); Writer w = new Writer(same); w.write(t); put(k, w.out.toByteArray()); } catch (Throwable x) { fail(x); }
        return t;
    }

    /** The same for bytes outside of Java's memory; the caller frees them, as Iris does with its own. */
    public static ByteBuffer keepBytes(String what, Object from, Supplier<ByteBuffer> work) {
        Key k = key(what, from);
        if (k != null) try {
            byte[] b = get(k);
            if (b != null) { hits.incrementAndGet(); return org.lwjgl.system.MemoryUtil.memAlloc(b.length).put(b).flip(); }
        } catch (Throwable t) { fail(t); k = null; }
        ByteBuffer r = work.get();
        if (k != null && r != null) try { made.incrementAndGet(); byte[] b = new byte[r.remaining()]; r.get(r.position(), b); put(k, b); } catch (Throwable x) { fail(x); }
        return r;
    }

    /** The settings of one rewriting. Two of their fields are only notes that change while it runs. */
    public static Object settings(Object p) {
        List<Object> l = new ArrayList<>(); l.add(p.getClass().getName());
        try { for (Field f : fields(p.getClass())) if (!(f.getDeclaringClass().getSimpleName().equals("Parameters") && (f.getName().equals("type") || f.getName().equals("name")))) { l.add(f.getName()); l.add(f.get(p)); } } catch (Throwable t) { fail(t); }
        return l;
    }

    /** One part of a record of Iris, or null. */
    public static Object part(Object record, String name) {
        try { for (Field f : fields(record.getClass())) if (f.getName().equals(name)) return f.get(record); } catch (Throwable t) { /* no such part */ }
        return null;
    }

    static String counts() { return hits.getAndSet(0) + " kept ones used, " + made.getAndSet(0) + " made"; }

    private static void fail(Throwable t) {
        if (off) return;
        off = true; System.out.println("[Acecraft] Shaders are not kept this time: " + t);
    }

    // ---- the file ----

    /** At the main menu, on a thread of its own; reads all of it once, which also makes reading it again quick. */
    static synchronized void open() {
        if (opened) return;
        opened = true;
        try {
            var info = RenderSystem.getDevice().getDeviceInfo();
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            d.update((net.minecraft.SharedConstants.getCurrentVersion().name() + "|" + info.name() + "|" + info.driverInfo() + "|" + info.backendName() + "|" + info.isZZeroToOne()).getBytes(StandardCharsets.UTF_8));
            d.update(Files.readAllBytes(ModList.get().getModFileById("iris").getFile().getFilePath()));
            world = d.digest();
            Path dir = FMLPaths.GAMEDIR.get().resolve("acecraft-shaders"), p = dir.resolve("shaders.bin"); Files.createDirectories(dir);
            FileChannel guard = FileChannel.open(dir.resolve("in-use"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            lock = guard.tryLock();   // null: a second game from the same folder. It reads but does not write
            file = FileChannel.open(p, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
            long size = file.size(), good = 0;
            ByteBuffer head = ByteBuffer.allocate(40);
            if (size >= 40 && size < MOST) { all(head, 0); head.flip(); byte[] h = new byte[32]; if (head.getLong() == MAGIC) { head.get(h); if (Arrays.equals(h, world)) good = 40; } }
            if (good == 0) {   // a new Iris or a new game: nothing in it can be used again
                if (lock == null) { off = true; return; }
                file.truncate(0); file.write(ByteBuffer.allocate(40).putLong(MAGIC).put(world).flip(), 0); return;
            }
            CRC32 c = new CRC32(); ByteBuffer e = ByteBuffer.allocate(HEAD);
            while (good + HEAD <= size) {
                e.clear(); all(e, good); e.flip(); int len = e.getInt(); byte[] k = new byte[32]; e.get(k); int sum = e.getInt();
                if (len <= 0 || good + HEAD + len > size) break;
                ByteBuffer b = ByteBuffer.allocate(len); all(b, good + HEAD); c.reset(); c.update(b.array());
                if ((int) c.getValue() != sum) break;
                index.put(Key.of(k), new At(good + HEAD, len, sum)); good += HEAD + len;
            }
            if (good < size && lock != null) file.truncate(good);   // the game was closed in the middle of writing
        } catch (Throwable t) { fail(t); }
    }

    private static void all(ByteBuffer b, long at) throws IOException { while (b.hasRemaining()) { int n = file.read(b, at); if (n < 0) throw new EOFException(); at += n; } }

    private static byte[] get(Key k) throws Exception {
        byte[] f = fresh.get(k); if (f != null) return f;
        At a = index.get(k); if (a == null) return null;
        ByteBuffer b = ByteBuffer.allocate(a.len); all(b, a.pos);
        CRC32 c = new CRC32(); c.update(b.array()); if ((int) c.getValue() != a.sum) throw new IOException("the file changed");
        Inflater i = new Inflater(true);
        try { i.setInput(b.array(), 4, a.len - 4); byte[] r = new byte[b.getInt(0)]; int n = 0; while (n < r.length) { int m = i.inflate(r, n, r.length - n); if (m == 0) throw new IOException("a broken entry"); n += m; } return r; } finally { i.end(); }
    }

    private static void put(Key k, byte[] b) {
        if (off || fresh.putIfAbsent(k, b) != null) return;
        WRITER.execute(() -> {
            if (off || lock == null || index.containsKey(k)) return;
            Deflater d = new Deflater(Deflater.BEST_SPEED, true);
            try {
                d.setInput(b); d.finish(); ByteArrayOutputStream o = new ByteArrayOutputStream(b.length / 3 + 64); byte[] part = new byte[16384];
                while (!d.finished()) o.write(part, 0, d.deflate(part));
                int len = o.size() + 4; ByteBuffer e = ByteBuffer.allocate(HEAD + len);
                e.position(HEAD); e.putInt(b.length).put(o.toByteArray()); CRC32 c = new CRC32(); c.update(e.array(), HEAD, len); int sum = (int) c.getValue();
                e.clear(); e.putInt(len).putLong(k.a).putLong(k.b).putLong(k.c).putLong(k.d).putInt(sum); e.clear();
                long at = file.size(); if (at > MOST) return;
                long p = at; while (e.hasRemaining()) p += file.write(e, p);
                index.put(k, new At(at + HEAD, len, sum)); fresh.remove(k);
            } catch (Throwable t) { fail(t); } finally { d.end(); }
        });
    }

    // ---- what a result was made from ----

    private static Key key(String what, Object from) {
        if (off) return null;
        open(); if (off || world == null) return null;
        try { MessageDigest d = MessageDigest.getInstance("SHA-256"); d.update(world); text(d, what); print(d, from, 0); return Key.of(d.digest()); } catch (Throwable t) { fail(t); return null; }
    }

    private static void text(MessageDigest d, String s) { byte[] b = s.getBytes(StandardCharsets.UTF_8); number(d, b.length); d.update(b); }
    private static void number(MessageDigest d, long n) { for (int i = 56; i >= 0; i -= 8) d.update((byte) (n >> i)); }

    /** Every value inside, with its kind. The order inside maps and sets does not count, as in Java's own comparing. Something unknown is an error, never a guess. */
    private static void print(MessageDigest d, Object o, int deep) throws Exception {
        if (deep > 24) throw new IllegalStateException("too deep");
        switch (o) {
            case null -> d.update((byte) 0);
            case String s -> { d.update((byte) 1); text(d, s); }
            case Number n when n instanceof Integer || n instanceof Long || n instanceof Short || n instanceof Byte -> { d.update((byte) 2); number(d, n.longValue()); }
            case Float f -> { d.update((byte) 3); number(d, Float.floatToIntBits(f)); }
            case Double f -> { d.update((byte) 4); number(d, Double.doubleToLongBits(f)); }
            case Boolean b -> d.update((byte) (b ? 5 : 6));
            case Enum<?> e -> { d.update((byte) 7); text(d, e.getDeclaringClass().getName()); text(d, e.name()); }
            case BitSet b -> { d.update((byte) 8); text(d, b.toString()); }
            case List<?> l -> { d.update((byte) 9); number(d, l.size()); for (Object x : l) print(d, x, deep + 1); }
            case Object[] l -> { d.update((byte) 9); number(d, l.length); for (Object x : l) print(d, x, deep + 1); }
            case Set<?> s -> { d.update((byte) 10); mixed(d, s, deep); }
            case Map<?, ?> m -> { d.update((byte) 11); mixed(d, m.entrySet(), deep); }
            case Map.Entry<?, ?> e -> { print(d, e.getKey(), deep + 1); print(d, e.getValue(), deep + 1); }
            default -> {
                Class<?> c = o.getClass();
                if (!ours(c)) throw new IllegalStateException("not known: " + c.getName());
                d.update((byte) 12); text(d, c.getName());
                for (Field f : fields(c)) print(d, f.get(o), deep + 1);
            }
        }
    }
    private static void mixed(MessageDigest d, Collection<?> all, int deep) throws Exception {
        byte[][] l = new byte[all.size()][]; int i = 0;
        for (Object x : all) { MessageDigest e = MessageDigest.getInstance("SHA-256"); print(e, x, deep + 1); l[i++] = e.digest(); }
        Arrays.sort(l, Arrays::compareUnsigned); number(d, l.length); for (byte[] b : l) d.update(b);
    }

    private static boolean ours(Class<?> c) { return c.getName().startsWith("net.irisshaders.iris."); }
    private static final Map<Class<?>, Field[]> FIELDS = new ConcurrentHashMap<>();
    private static Field[] fields(Class<?> c) {
        return FIELDS.computeIfAbsent(c, x -> {
            List<Field> l = new ArrayList<>();
            for (Class<?> k = c; k != null && k != Object.class && k != Record.class; k = k.getSuperclass()) for (Field f : k.getDeclaredFields())
                if (!Modifier.isStatic(f.getModifiers()) && !f.isSynthetic()) { f.setAccessible(true); l.add(f); }
            return l.toArray(Field[]::new);
        });
    }

    // ---- results to bytes and back: texts, numbers, lists, maps, and the records and enums of Iris ----

    private static final class Writer {
        final ByteArrayOutputStream out = new ByteArrayOutputStream(65536); private final DataOutputStream o = new DataOutputStream(out); private final Object same;
        private final Map<Class<?>, Integer> names = new HashMap<>();
        Writer(Object same) { this.same = same; }
        void write(Object v) throws Exception {
            if (v != null && v == same) { o.writeByte(9); return; }
            switch (v) {
                case null -> o.writeByte(0);
                case String s -> { o.writeByte(1); byte[] b = s.getBytes(StandardCharsets.UTF_8); o.writeInt(b.length); o.write(b); }
                case Integer i -> { o.writeByte(2); o.writeInt(i); }
                case Boolean b -> { o.writeByte(3); o.writeBoolean(b); }
                case Enum<?> e -> { o.writeByte(4); name(e.getDeclaringClass()); o.writeUTF(e.name()); }
                case BitSet b -> { o.writeByte(5); long[] l = b.toLongArray(); o.writeInt(l.length); for (long x : l) o.writeLong(x); }
                case List<?> l -> { o.writeByte(6); o.writeInt(l.size()); for (Object x : l) write(x); }
                case Set<?> l -> { o.writeByte(7); o.writeInt(l.size()); for (Object x : l) write(x); }
                case Map<?, ?> m -> { o.writeByte(m instanceof EnumMap ? 10 : 8); o.writeInt(m.size()); for (var e : m.entrySet()) { write(e.getKey()); write(e.getValue()); } }
                case Record r when ours(r.getClass()) -> { o.writeByte(11); name(r.getClass()); for (Field f : fields(r.getClass())) write(f.get(r)); }
                default -> throw new IllegalStateException("not known: " + v.getClass().getName());
            }
        }
        private void name(Class<?> c) throws IOException { Integer n = names.putIfAbsent(c, names.size()); if (n != null) { o.writeShort(n); return; } o.writeShort(-1); o.writeUTF(c.getName()); }
    }

    private static final class Reader {
        private final DataInputStream i; private final byte[] all; private final Object same; private final List<Class<?>> names = new ArrayList<>();
        Reader(byte[] b, Object same) { all = b; i = new DataInputStream(new ByteArrayInputStream(b)); this.same = same; }
        Object read() throws Exception {
            int kind = i.readByte();
            switch (kind) {
                case 0: return null;
                case 1: { int n = i.readInt(); String s = new String(all, all.length - i.available(), n, StandardCharsets.UTF_8); i.skipNBytes(n); return s; }
                case 2: return i.readInt();
                case 3: return i.readBoolean();
                case 4: return one(name(), i.readUTF());
                case 5: { long[] l = new long[i.readInt()]; for (int k = 0; k < l.length; k++) l[k] = i.readLong(); return BitSet.valueOf(l); }
                case 6: { int n = i.readInt(); List<Object> l = new ArrayList<>(n); while (n-- > 0) l.add(read()); return l; }
                case 7: { int n = i.readInt(); Set<Object> l = new LinkedHashSet<>(); while (n-- > 0) l.add(read()); return l; }
                case 8: case 10: { int n = i.readInt(); Map<Object, Object> m = null; while (n-- > 0) { Object k = read(), v = read(); if (m == null) m = kind == 10 ? sorted(k) : new LinkedHashMap<>(); m.put(k, v); } return m == null ? new LinkedHashMap<>() : m; }
                case 9: return same;
                case 11: {
                    Class<?> c = name(); if (!ours(c) || !c.isRecord()) throw new IllegalStateException("not known: " + c);
                    Object[] v = new Object[fields(c).length]; for (int k = 0; k < v.length; k++) v[k] = read();
                    return MAKE.computeIfAbsent(c, Reader::make).newInstance(v);
                }
                default: throw new IOException("a broken entry");
            }
        }
        private static final Map<Class<?>, Constructor<?>> MAKE = new ConcurrentHashMap<>();
        private static Constructor<?> make(Class<?> c) {
            try { Constructor<?> k = c.getDeclaredConstructor(Arrays.stream(c.getRecordComponents()).map(RecordComponent::getType).toArray(Class[]::new)); k.setAccessible(true); return k; } catch (NoSuchMethodException e) { throw new IllegalStateException(e); }
        }
        @SuppressWarnings({ "unchecked", "rawtypes" }) private static Object one(Class c, String n) { return Enum.valueOf(c, n); }
        @SuppressWarnings({ "unchecked", "rawtypes" }) private static Map<Object, Object> sorted(Object k) { return new EnumMap(((Enum) k).getDeclaringClass()); }
        private Class<?> name() throws Exception {
            int n = i.readShort(); if (n >= 0) return names.get(n);
            String s = i.readUTF(); if (!s.startsWith("net.irisshaders.iris.")) throw new IllegalStateException("not known: " + s);
            Class<?> c = Class.forName(s, false, ShaderStore.class.getClassLoader()); names.add(c); return c;
        }
    }
}
