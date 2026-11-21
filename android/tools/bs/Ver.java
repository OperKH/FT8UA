import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import java.io.*; import java.util.*; import java.util.zip.*;
public class Ver {
  static List<ZipFile> zips = new ArrayList<>();
  static Map<String,String[]> info = new HashMap<>(); // name -> [super, isInterface, interfaces...]
  static String[] get(String n) {
    if (info.containsKey(n)) return info.get(n);
    String[] r = null;
    try {
      byte[] b = null;
      for (ZipFile z : zips) { ZipEntry e = z.getEntry(n + ".class"); if (e != null) { b = z.getInputStream(e).readAllBytes(); break; } }
      if (b == null) { InputStream in = ClassLoader.getSystemResourceAsStream(n + ".class"); if (in == null) { var m = ModuleLayer.boot(); } }
      if (b == null) { try { Class<?> c = Class.forName(n.replace('/', '.'), false, null); List<String> l = new ArrayList<>(); l.add(c.getSuperclass()==null?null:c.getSuperclass().getName().replace('.','/')); l.add(""+c.isInterface()); for (Class<?> i : c.getInterfaces()) l.add(i.getName().replace('.','/')); r = l.toArray(new String[0]); } catch (Throwable t) {} }
      else { ClassReader cr = new ClassReader(b); List<String> l = new ArrayList<>(); l.add(cr.getSuperName()); l.add(""+((cr.getAccess() & Opcodes.ACC_INTERFACE)!=0)); l.addAll(Arrays.asList(cr.getInterfaces())); r = l.toArray(new String[0]); }
    } catch (Throwable t) {}
    info.put(n, r); return r;
  }
  static boolean sub(String a, String b) { // is a subtype of b
    if (a == null) return false; if (a.equals(b)) return true;
    String[] i = get(a); if (i == null) { missing.add(a); return true; }
    if (sub(i[0], b)) return true;
    for (int k = 2; k < i.length; k++) if (sub(i[k], b)) return true;
    return false;
  }
  static Set<String> missing = new TreeSet<>();
  static class V extends SimpleVerifier {
    V() { super(Opcodes.ASM9, null, null, null, false); }
    @Override protected boolean isInterface(Type t) { String[] i = get(t.getInternalName()); return i != null && Boolean.parseBoolean(i[1]); }
    @Override protected Type getSuperClass(Type t) { String[] i = get(t.getInternalName()); return i == null || i[0] == null ? null : Type.getObjectType(i[0]); }
    @Override protected boolean isAssignableFrom(Type t, Type u) {
      if (t == null || u == null) return true;
      if (t.equals(u)) return true;
      if (t.getSort() == Type.ARRAY && u.getSort() == Type.ARRAY) {
        Type te = Type.getType(t.getDescriptor().substring(1)), ue = Type.getType(u.getDescriptor().substring(1));
        if (te.getSort() < Type.ARRAY || ue.getSort() < Type.ARRAY) return te.equals(ue);
        return isAssignableFrom(te, ue);
      }
      if (t.getSort() == Type.ARRAY) return false;
      if (u.getSort() == Type.ARRAY) { String n = t.getInternalName(); return n.equals("java/lang/Object")||n.equals("java/lang/Cloneable")||n.equals("java/io/Serializable"); }
      if (t.getSort()!=Type.OBJECT||u.getSort()!=Type.OBJECT) return false;
      if (t.getInternalName().equals("java/lang/Object")) return true;
      if (isInterface(t)) return true; // like JVM: interfaces are lenient
      return sub(u.getInternalName(), t.getInternalName());
    }
    @Override protected Class<?> getClass(Type t) { throw new RuntimeException("no load " + t); }
  }
  public static void main(String[] a) throws Exception {
    for (int i = 1; i < a.length; i++) zips.add(new ZipFile(a[i]));
    ZipFile z = new ZipFile(a[0]); int n=0, bad=0;
    for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements();) {
      ZipEntry en = e.nextElement(); if (!en.getName().endsWith(".class")) continue;
      ClassNode cn = new ClassNode(); new ClassReader(z.getInputStream(en).readAllBytes()).accept(cn, 0); n++;
      for (MethodNode m : cn.methods) {
        if (m.instructions.size() == 0) continue;
        try { new Analyzer<>(new V()).analyze(cn.name, m); }
        catch (Throwable t) { bad++; System.out.println(cn.name + "." + m.name + m.desc + " -> " + t); }
      }
    }
    System.out.println("classes " + n + ", failing methods " + bad + ", unresolved " + missing.size());
  }
}
