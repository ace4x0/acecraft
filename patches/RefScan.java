import java.nio.file.*; import java.util.*; import java.util.zip.*; import org.objectweb.asm.*;
/** Lists class/method/field references into net.minecraft / net.neoforged.neoforge that don't exist in the given game jars. */
public class RefScan {
  static Map<String,Set<String>> mem=new HashMap<>(); static Map<String,List<String>> sup=new HashMap<>();
  static boolean ours(String c){return c.startsWith("net/minecraft/")||c.startsWith("net/neoforged/neoforge/");}
  static Boolean has(String c,String m){ if(!mem.containsKey(c)) return ours(c)?Boolean.FALSE:null; if(mem.get(c).contains(m)) return true; boolean unk=false; for(String s:sup.get(c)){Boolean b=has(s,m); if(b==null)unk=true; else if(b)return true;} return unk?null:false; }
  public static void main(String[] a) throws Exception {
    for(String j:a[0].split(";")) try(ZipFile z=new ZipFile(j)){ for(var e:Collections.list(z.entries())) if(e.getName().endsWith(".class")){ var r=new ClassReader(z.getInputStream(e)); String n=r.getClassName(); Set<String> s=new HashSet<>(); mem.put(n,s); List<String> p=new ArrayList<>(List.of(r.getInterfaces())); if(r.getSuperName()!=null)p.add(r.getSuperName()); sup.put(n,p);
      r.accept(new ClassVisitor(Opcodes.ASM9){ public MethodVisitor visitMethod(int x,String m,String d,String g,String[] t){s.add(m+d);return null;} public FieldVisitor visitField(int x,String m,String d,String g,Object v){s.add(m+":"+d);return null;}},ClassReader.SKIP_CODE);} }
    try(var ds=Files.newDirectoryStream(Path.of(a[1]),"*.jar")){ for(Path j:ds){ TreeMap<String,TreeSet<String>> bad=new TreeMap<>();
      try(ZipFile z=new ZipFile(j.toFile())){ for(var e:Collections.list(z.entries())) if(e.getName().endsWith(".class")&&!e.getName().startsWith("META-INF/versions")){ var r=new ClassReader(z.getInputStream(e)); String me=r.getClassName();
        r.accept(new ClassVisitor(Opcodes.ASM9){ public MethodVisitor visitMethod(int x,String m,String d,String g,String[] t){ return new MethodVisitor(Opcodes.ASM9){
          void c(String o,String k){ if(o.startsWith("[")||!ours(o))return; if(!mem.containsKey(o)) bad.computeIfAbsent("CLASS "+o,q->new TreeSet<>()).add(me); else if(k!=null&&Boolean.FALSE.equals(has(o,k))) bad.computeIfAbsent("MEMBER "+o+"."+k,q->new TreeSet<>()).add(me);}
          public void visitTypeInsn(int op,String t){c(t,null);} public void visitMethodInsn(int op,String o,String m,String d,boolean i){c(o,m+d);} public void visitFieldInsn(int op,String o,String m,String d){c(o,m+":"+d);}
          public void visitInvokeDynamicInsn(String n,String d,Handle b,Object... args){ c(Type.getReturnType(d).getSort()==Type.OBJECT?Type.getReturnType(d).getInternalName():"x",null); for(Object q:args) if(q instanceof Handle h) c(h.getOwner(),h.getTag()<5?h.getName()+":"+h.getDesc():h.getName()+h.getDesc()); } }; } },0);} }
      System.out.println((bad.isEmpty()?"ok   ":"BAD "+bad.size()+" ")+j.getFileName()); int n=0; for(var b:bad.entrySet()) if(n++<14) System.out.println("     "+b.getKey()+"  <- "+b.getValue().first()+(b.getValue().size()>1?" +"+(b.getValue().size()-1):"")); } } } }
