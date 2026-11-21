import com.android.tools.smali.baksmali.*;
import com.android.tools.smali.dexlib2.*;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import java.io.File;
import java.nio.file.Files;
public class Bs {
  public static void main(String[] a) throws Exception {
    byte[] b = Files.readAllBytes(new File(a[0]).toPath());
    DexBackedDexFile d = new DexBackedDexFile(null, b, 0);
    Baksmali.disassembleDexFile(d, new File(a[1]), 1, new BaksmaliOptions());
    System.out.println("baksmali ok");
  }
}
