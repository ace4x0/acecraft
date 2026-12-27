import java.nio.file.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

/**
 * Tom's Simple Storage 2.13.0: follow NeoForge 26.4.1's renames.
 * DeferredClientRegister -> DependentDeferredRegister (NeoForge PR 3799), GuiLayer -> HudLayer (no DeltaTracker argument).
 */
public class TomFix {
    static final String OLD = "net/neoforged/neoforge/client/registries/DeferredClientRegister$MenuScreen";
    static final String BASE = "net/neoforged/neoforge/client/registries/DependentDeferredRegister";
    static final String NEW = BASE + "$MenuScreen";

    public static void main(String[] a) throws Exception {
        ClassReader r = new ClassReader(Files.readAllBytes(Path.of(a[0])));
        ClassWriter w = new ClassWriter(0);
        Remapper names = new SimpleRemapper(Opcodes.ASM9, java.util.Map.of(
            "net/neoforged/neoforge/client/event/RegisterGuiLayersEvent", "net/neoforged/neoforge/client/event/RegisterHudLayersEvent",
            "net/neoforged/neoforge/client/gui/GuiLayer", "net/neoforged/neoforge/client/gui/HudLayer"));
        r.accept(new ClassVisitor(Opcodes.ASM9, new ClassRemapper(w, names)) {
            @Override public void visitInnerClass(String n, String o, String i, int acc) {
                if (n.equals(OLD)) super.visitInnerClass(NEW, BASE, i, acc); else super.visitInnerClass(n, o, i, acc);
            }
            @Override public MethodVisitor visitMethod(int acc, String n, String d, String s, String[] e) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(acc, n, d, s, e)) {
                    boolean dropDup;
                    @Override public void visitTypeInsn(int op, String t) {
                        if (op == Opcodes.NEW && t.equals(OLD)) { dropDup = true; return; }
                        super.visitTypeInsn(op, t);
                    }
                    @Override public void visitInsn(int op) {
                        if (dropDup && op == Opcodes.DUP) { dropDup = false; return; }
                        super.visitInsn(op);
                    }
                    @Override public void visitMethodInsn(int op, String o, String m, String md, boolean itf) {
                        if (!o.equals(OLD)) super.visitMethodInsn(op, o, m, md, itf);
                        else if (m.equals("<init>")) super.visitMethodInsn(Opcodes.INVOKESTATIC, BASE, "createMenuScreens", "(Ljava/lang/String;)L" + NEW + ";", false);
                        else super.visitMethodInsn(op, NEW, m, md, itf);
                    }
                    @Override public void visitInvokeDynamicInsn(String n, String d, Handle b, Object... args) {
                        if (d.endsWith("Lnet/neoforged/neoforge/client/gui/GuiLayer;")) {
                            Type t = Type.getMethodType("(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V");
                            Handle h = new Handle(Opcodes.H_INVOKESTATIC, "com/tom/storagemod/StorageModClient", "renderConfiguratorOverlay", t.getDescriptor(), false);
                            super.visitInvokeDynamicInsn(n, d, b, t, h, t);
                        } else super.visitInvokeDynamicInsn(n, d, b, args);
                    }
                    @Override public void visitLocalVariable(String n, String ld, String sg, Label b, Label en, int i) {
                        super.visitLocalVariable(n, ld.replace(OLD, NEW), sg, b, en, i);
                    }
                };
            }
        }, 0);
        Files.write(Path.of(a[1]), w.toByteArray());
    }
}
