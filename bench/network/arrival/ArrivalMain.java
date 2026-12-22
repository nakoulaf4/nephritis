import java.lang.instrument.Instrumentation;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** Test JVM only. Keep the ASM dependency private to this Java agent. */
public final class ArrivalMain {
    public static void premain(String unused, Instrumentation agents) throws Exception {
        lab.Arrivals.start();
        URL jar = ArrivalMain.class.getProtectionDomain().getCodeSource().getLocation();
        URL asm = Path.of(jar.toURI()).resolveSibling("asm.jar").toUri().toURL();
        var isolated = new URLClassLoader(new URL[]{jar, asm}, ClassLoader.getPlatformClassLoader());
        isolated.loadClass("MovementAgent").getMethod("install", Instrumentation.class).invoke(null, agents);
    }
}
