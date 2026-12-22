package netbench;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerLoginNetworking;
import net.minecraft.class_2535;
import net.minecraft.class_2960;
import net.minecraft.class_3248;
import net.minecraft.class_3515;

/**
 * Test-only Fabric 1.21.1 fixture. Exercise both of the game's cipher handlers
 * over real loopback sockets after Login Start. Each synthetic client has a
 * new single-use test key. No changes to the game's authentication or packet code.
 */
public final class SessionProbe implements ModInitializer {
    @Override
    public void onInitialize() {
        Properties props = new Properties();
        try (var in = Files.newInputStream(Path.of("server.properties"))) {
            props.load(in);
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
        if (!"127.0.0.1".equals(props.getProperty("server-ip"))
                || !"32658".equals(props.getProperty("server-port"))
                || !"false".equals(props.getProperty("online-mode"))
                || !"false".equals(props.getProperty("enable-rcon"))
                || !"false".equals(props.getProperty("enable-query"))) {
            throw new IllegalStateException("Requires the isolated netbench fixture");
        }
        String keys = System.getenv("NEPH_BENCH_LOCAL_CIPHERS");
        if (keys == null || !keys.matches("(?:[a-f0-9]{32}){2,16}")) {
            throw new IllegalStateException("Use the benchmark launcher");
        }
        var pending = new ConcurrentHashMap<String, SecretKeySpec>();
        for (int i = 0; i < keys.length() / 32; i++) {
            byte[] bytes = HexFormat.of().parseHex(keys, i * 32, i * 32 + 32);
            pending.put("NetTest" + i, new SecretKeySpec(bytes, "AES"));
            Arrays.fill(bytes, (byte) 0);
        }
        Field socket = field("field_14158");
        Field username = field("field_45028");
        // The final login query provides an explicit stream boundary even when
        // another Fabric component has sent earlier unencrypted login queries.
        var ready = class_2960.method_60655("nephritis_session_probe", "ready");
        ServerLoginConnectionEvents.QUERY_START.addPhaseOrdering(Event.DEFAULT_PHASE, ready);
        ServerLoginConnectionEvents.QUERY_START.register(ready, (handler, server, sender, synchronizer) ->
            sender.sendPacket(ready, PacketByteBufs.empty()));
        ServerLoginNetworking.registerGlobalReceiver(ready, (server, handler, accepted, data, sync, sender) -> {
            try {
                if (!accepted) throw new IllegalStateException("Missing test acknowledgement");
                var connection = (class_2535) socket.get(handler);
                if (!(connection.method_10755() instanceof InetSocketAddress peer)
                        || !peer.getAddress().isLoopbackAddress()) {
                    throw new IllegalStateException("Local synthetic connections only");
                }
                var key = pending.remove(username.get(handler));
                if (key == null) throw new IllegalStateException("Unexpected test player");
                connection.method_10746(class_3515.method_15235(Cipher.DECRYPT_MODE, key),
                                        class_3515.method_15235(Cipher.ENCRYPT_MODE, key));
                System.out.println("NetBench local cipher active");
            } catch (Exception failure) {
                throw new IllegalStateException("Unable to start the cipher fixture", failure);
            }
        });
    }

    private static Field field(String name) {
        try {
            Field field = class_3248.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
