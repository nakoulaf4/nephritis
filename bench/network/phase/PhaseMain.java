import java.lang.instrument.Instrumentation;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** Keep the measurement agent's ASM classes off both loader classpaths. */
public final class PhaseMain {
    public static void premain(String args, Instrumentation instrumentation) throws Exception {
        URL agent = PhaseMain.class.getProtectionDomain().getCodeSource().getLocation();
        URL asm = Path.of(agent.toURI()).resolveSibling("asm.jar").toUri().toURL();
        var isolated = new URLClassLoader(new URL[]{agent, asm}, ClassLoader.getPlatformClassLoader());
        isolated.loadClass("PhaseAgent").getMethod("premain", String.class, Instrumentation.class)
            .invoke(null, args, instrumentation);
    }
}
