import org.objectweb.asm.*; import org.objectweb.asm.tree.*; import java.util.*; import java.util.zip.*;
public class Res {
  static List<ZipFile> zips=new ArrayList<>(); static Map<String,ClassNode> cache=new HashMap<>();
  static ClassNode load(String n){ if(cache.containsKey(n))return cache.get(n); ClassNode cn=null;
    try{for(ZipFile z:zips){ZipEntry e=z.getEntry(n+".class"); if(e!=null){cn=new ClassNode(); new ClassReader(z.getInputStream(e).readAllBytes()).accept(cn,ClassReader.SKIP_CODE); break;}}}catch(Exception x){}
    cache.put(n,cn); return cn;}
  static int has(String o,String name,String desc,boolean m){ // 1 yes, 0 no, -1 unknown
    ClassNode c=load(o); if(c==null) return -1;
    if(m){for(MethodNode x:c.methods) if(x.name.equals(name)&&x.desc.equals(desc)) return 1;}
    else {for(FieldNode x:c.fields) if(x.name.equals(name)&&x.desc.equals(desc)) return 1;}
    List<String> sup=new ArrayList<>(); if(c.superName!=null)sup.add(c.superName); sup.addAll(c.interfaces);
    int r=0; for(String s:sup){int h=has(s,name,desc,m); if(h==1)return 1; if(h==-1)r=-1;} return r;}
  public static void main(String[] a)throws Exception{ for(String s:a)zips.add(new ZipFile(s));
    ZipFile z=new ZipFile(a[0]); Set<String> out=new TreeSet<>();
    for(Enumeration<? extends ZipEntry> e=z.entries();e.hasMoreElements();){ZipEntry en=e.nextElement(); if(!en.getName().endsWith(".class"))continue;
      ClassNode cn=new ClassNode(); new ClassReader(z.getInputStream(en).readAllBytes()).accept(cn,0);
      for(MethodNode m:cn.methods) for(AbstractInsnNode i:m.instructions){
        if(i instanceof MethodInsnNode){MethodInsnNode mi=(MethodInsnNode)i; if(mi.owner.startsWith("[")) continue; int h=has(mi.owner,mi.name,mi.desc,true); if(h!=1) out.add((h==0?"MISSING ":"? ")+mi.owner+"."+mi.name+mi.desc+"  <- "+cn.name);}
        else if(i instanceof FieldInsnNode){FieldInsnNode f=(FieldInsnNode)i; int h=has(f.owner,f.name,f.desc,false); if(h!=1) out.add((h==0?"MISSING F ":"? F ")+f.owner+"."+f.name+" "+f.desc+"  <- "+cn.name);}
      }}
    for(String s:out) if(!s.startsWith("? ")||s.contains("bg7yoz")) System.out.println(s);
  }}
