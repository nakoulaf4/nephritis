package netbench;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Random;
import javax.crypto.Cipher;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.class_2528;
import net.minecraft.class_2529;
import net.minecraft.class_3515;

/** Test-only Fabric 1.21.1 mod. No real session or remote authentication is used. */
public final class CipherProbe implements ModInitializer {
    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                verify();
                System.out.println("Nephritis cipher probe passed");
            } catch (Exception e) {
                throw new AssertionError("Cipher test failed", e);
            }
        });
    }

    private static Object stream(Object handler) throws ReflectiveOperationException {
        for (Field field : handler.getClass().getDeclaredFields()) {
            if (!field.getType().getName().equals("net.minecraft.class_2524")) continue;
            field.setAccessible(true);
            Object base = field.get(handler);
            for (Field value : base.getClass().getDeclaredFields()) {
                if (!value.getType().getName().equals("me.nakoulaf4.nephritis.network.CipherStream")) continue;
                value.setAccessible(true);
                Object instance = value.get(base);
                if (instance != null) return instance;
            }
        }
        throw new AssertionError("Expected the Minecraft CipherBase Mixin to attach");
    }

    private static boolean usedNative(Object stream) throws ReflectiveOperationException {
        Field feedback = stream.getClass().getDeclaredField("resumeJava");
        feedback.setAccessible(true);
        return feedback.getBoolean(stream);
    }

    private static void verify() throws Exception {
        var key = class_3515.method_15239();
        Cipher expected = class_3515.method_15235(Cipher.ENCRYPT_MODE, key);
        var encoder = new class_2529(class_3515.method_15235(Cipher.ENCRYPT_MODE, key));
        var decoder = new class_2528(class_3515.method_15235(Cipher.DECRYPT_MODE, key));
        Object encrypt = stream(encoder);
        Object decrypt = stream(decoder);
        var send = new EmbeddedChannel(encoder);
        var recv = new EmbeddedChannel(decoder);
        Random random = new Random(767);
        try {
            for (int size : new int[]{9, 8192, 8193, 7, 123, 65536, 3, 1, 8191, 32768}) {
                byte[] clear = new byte[size];
                random.nextBytes(clear);
                send.writeOutbound(Unpooled.directBuffer(size).writeBytes(clear));
                ByteBuf wire = send.readOutbound();
                try {
                    if (!Arrays.equals(expected.update(clear), ByteBufUtil.getBytes(wire))
                            || usedNative(encrypt) != (size >= 8192)) throw new AssertionError("encryption " + size);
                    // Real TCP reads split the cipher stream independently of writes.
                    int offset = 0;
                    while (wire.isReadable()) {
                        int n = offset == 0 && size > 3 ? 3 : wire.readableBytes();
                        recv.writeInbound(wire.readRetainedSlice(n));
                        ByteBuf decoded = recv.readInbound();
                        try {
                            if (!Arrays.equals(ByteBufUtil.getBytes(decoded), Arrays.copyOfRange(clear, offset, offset + n))
                                    || usedNative(decrypt) != (n >= 8192)) throw new AssertionError("decryption " + n);
                        } finally {
                            decoded.release();
                        }
                        offset += n;
                    }
                } finally {
                    wire.release();
                }
            }
        } finally {
            send.finishAndReleaseAll();
            recv.finishAndReleaseAll();
        }
    }
}
