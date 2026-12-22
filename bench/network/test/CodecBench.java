package me.nakoulaf4.nephritis.network;

import com.sun.management.ThreadMXBean;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import java.io.DataInputStream;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.Deflater;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Local component comparison, outside a running server. Use the full-stack tests for MSPT. */
public final class CodecBench {
    private static final ThreadMXBean THREAD = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private static final Random RANDOM = new Random(767);
    private static volatile int result;

    @FunctionalInterface interface Action { int run() throws GeneralSecurityException; }

    private static void bench(String name, int iterations, int work, Action action) throws Exception {
        double[] cpu = new double[7], wall = new double[7], alloc = new double[7];
        for (int round = -3; round < 7; round++) {
            long bytes = THREAD.getCurrentThreadAllocatedBytes();
            long start = THREAD.getCurrentThreadCpuTime();
            long clock = System.nanoTime();
            int checksum = 0;
            for (int i = 0; i < iterations; i++) checksum += action.run();
            long nanos = System.nanoTime() - clock;
            long elapsed = THREAD.getCurrentThreadCpuTime() - start;
            long allocated = THREAD.getCurrentThreadAllocatedBytes() - bytes;
            result = checksum;
            if (round >= 0) {
                cpu[round] = elapsed / (double) iterations / work;
                wall[round] = nanos / (double) iterations / work;
                alloc[round] = allocated / (double) iterations / work;
            }
        }
        Arrays.sort(cpu);
        Arrays.sort(wall);
        Arrays.sort(alloc);
        System.out.printf(java.util.Locale.ROOT, "%s,%.2f,%.2f,%.2f,%d%n", name, cpu[3], wall[3], alloc[3], result);
    }

    public static void main(String[] args) throws Exception {
        if (!NetworkNative.available()) throw new IllegalStateException("Use -PwithNetworkNative");
        System.out.println("path,cpu_ns_op,wall_ns_op,allocated_B_op,checksum");
        int[] ints = new int[8192];
        for (int i = 0; i < ints.length; i++) {
            ints[i] = switch (i & 7) {
                case 0 -> RANDOM.nextInt();
                case 1, 2 -> RANDOM.nextInt(16384);
                default -> RANDOM.nextInt(128);
            };
        }
        ByteBuf dst = PooledByteBufAllocator.DEFAULT.directBuffer(131072);
        ByteBuf src = PooledByteBufAllocator.DEFAULT.directBuffer(65536);
        Deflater d = new Deflater();
        try {
            bench("varint_loop", 12000, ints.length, () -> {
                dst.clear();
                for (int value : ints) {
                    while ((value & ~127) != 0) {
                        dst.writeByte((value & 127) | 128);
                        value >>>= 7;
                    }
                    dst.writeByte(value);
                }
                return dst.writerIndex();
            });
            bench("varint_packed", 12000, ints.length, () -> {
                dst.clear();
                for (int value : ints) WireIntegers.write(dst, value);
                return dst.writerIndex();
            });
            // Deterministic palette-like data. Distinct from actual chunk traffic in load.py.
            byte[] sample = new byte[65536];
            for (int i = 0; i < sample.length; i += 16) {
                if (RANDOM.nextInt(5) == 0) {
                    for (int j = 0; j < 16; j++) sample[i+j] = (byte) RANDOM.nextInt(8);
                }
            }
            src.writeBytes(sample);
            for (int n : new int[]{1024, 8192, 65536}) {
                int iterations = (n == 65536 ? 16 : 40) * 1024 * 1024 / n;
                byte[] scratch = new byte[8192];
                bench("array_zlib_" + n, iterations, 1, () -> {
                    byte[] input = new byte[n];
                    src.getBytes(0, input);
                    d.setInput(input);
                    d.finish();
                    WireIntegers.write(dst.clear(), n);
                    while (!d.finished()) dst.writeBytes(scratch, 0, d.deflate(scratch));
                    d.reset();
                    return dst.writerIndex();
                });
                for (boolean useNative : new boolean[]{false, true}) {
                    if (useNative && n < ZlibEncoder.LARGE) continue;
                    bench((useNative ? "libdeflate_" : "nio_zlib_") + n, iterations, 1, () -> {
                        if (!ZlibEncoder.encode(src.setIndex(0, n), dst.clear(), d, 256, useNative, false))
                            throw new AssertionError();
                        return dst.writerIndex();
                    });
                }
            }
            byte[] clear = new byte[sample.length];
            var key = new SecretKeySpec(new byte[16], "AES");
            for (int mode : new int[]{Cipher.ENCRYPT_MODE, Cipher.DECRYPT_MODE}) {
                Cipher jce = Cipher.getInstance("AES/CFB8/NoPadding");
                Cipher other = Cipher.getInstance("AES/CFB8/NoPadding");
                jce.init(mode, key, new IvParameterSpec(new byte[16]));
                other.init(mode, key, new IvParameterSpec(new byte[16]));
                CipherStream.remember(other, key);
                CipherStream cipher = CipherStream.take(other);
                String suffix = mode == Cipher.ENCRYPT_MODE ? "_encrypt" : "_decrypt";
                bench("jce" + suffix, 128, 1, () -> jce.update(sample, 0, sample.length, clear));
                bench("panama" + suffix, 128, 1, () -> {
                    cipher.update(mode == Cipher.ENCRYPT_MODE, src.setIndex(0, sample.length), dst.clear());
                    return dst.writerIndex();
                });
                if (!Arrays.equals(clear, io.netty.buffer.ByteBufUtil.getBytes(dst))) throw new AssertionError();
            }
        } finally {
            d.end();
            src.release();
            dst.release();
        }
        if (args.length == 1) replay(Path.of(args[0]));
    }

    // Reuse exactly the same clientbound bytes for each codec and layout.
    private static void replay(Path path) throws Exception {
        var frames = new ArrayList<ByteBuffer>();
        try (var stream = new DataInputStream(Files.newInputStream(path))) {
            while (stream.available() != 0) {
                int size = stream.readInt();
                if (size < 1 || size > 4096 || frames.size() == 256) throw new IllegalArgumentException("trace size");
                ByteBuffer row = ByteBuffer.allocateDirect(size);
                row.put(stream.readNBytes(size)).flip();
                if (row.remaining() != size) throw new IllegalArgumentException("incomplete trace");
                frames.add(row);
            }
        }
        if (frames.isEmpty()) throw new IllegalArgumentException("missing frames");
        ByteBuffer encoded = ByteBuffer.allocateDirect(8192);
        for (int op : new int[]{NetworkNative.ZSTD, NetworkNative.CLASSIFIED_ZSTD,
                                NetworkNative.LZ4, NetworkNative.CLASSIFIED_LZ4}) {
            int total = 0;
            for (var frame : frames) {
                int n = NetworkNative.invoke(op, frame, encoded, null);
                if (n <= 0) throw new AssertionError();
                total += n + BatchEncoder.HEADER;
            }
            System.out.printf("# op %d, %d batches, %d bytes including headers%n", op, frames.size(), total);
            bench("trace_" + op, 500, frames.size(), () -> {
                int n = 0;
                for (int i = 0; i < frames.size(); i++) n += NetworkNative.invoke(op, frames.get(i), encoded, null);
                return n;
            });
        }
    }
}
