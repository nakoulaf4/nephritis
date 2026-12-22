package me.nakoulaf4.nephritis.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

/** One stream per direction. Only a successful update commits feedback bytes. */
public final class CipherStream {
    private static final Map<Cipher, SecretKeySpec> KEYS = new WeakHashMap<>();
    private static final ThreadLocal<ByteBuffer> PARAMS = ThreadLocal.withInitial(() -> ByteBuffer.allocateDirect(32));
    private final Cipher cipher;
    private final SecretKeySpec key;
    private final byte[] feedback;
    private boolean resumeJava;

    private CipherStream(Cipher cipher, SecretKeySpec key) {
        this.cipher = cipher;
        this.key = key;
        this.feedback = cipher.getIV();
    }

    public static synchronized void remember(Cipher cipher, Key key) {
        if (key instanceof SecretKeySpec secret && "AES/CFB8/NoPadding".equalsIgnoreCase(cipher.getAlgorithm())
                && cipher.getIV() != null && cipher.getIV().length == 16 && NetworkNative.available()) {
            byte[] encoded = secret.getEncoded();
            if (encoded.length == 16) KEYS.put(cipher, secret);
            Arrays.fill(encoded, (byte) 0);
        }
    }

    public static synchronized CipherStream take(Cipher cipher) {
        SecretKeySpec key = KEYS.remove(cipher);
        return key == null ? null : new CipherStream(cipher, key);
    }

    public void update(boolean encrypt, ByteBuf src, ByteBuf dst) throws GeneralSecurityException {
        int n = src.readableBytes();
        if (n == 0) return;
        dst.ensureWritable(n);
        int start = dst.writerIndex();
        ByteBuffer input = src.nioBufferCount() == 1 ? BufferViews.view(src, src.readerIndex(), n)
            : ByteBuffer.wrap(ByteBufUtil.getBytes(src));
        // A composite's nioBuffer() may be a detached copy. Never commit an index
        // without also copying the produced bytes back into the actual components.
        boolean copyOutput = dst.nioBufferCount() != 1;
        ByteBuffer output = copyOutput ? ByteBuffer.allocate(n) : BufferViews.view(dst, start, n);
        boolean nativeDone = false;
        if (n >= ZlibEncoder.LARGE && input.isDirect() && output.isDirect()) {
            ByteBuffer params = PARAMS.get().clear();
            byte[] encoded = key.getEncoded();
            try {
                params.put(encoded).put(feedback).flip();
                int op = encrypt ? NetworkNative.ENCRYPT : NetworkNative.DECRYPT;
                nativeDone = NetworkNative.invoke(op, input, output, params) == n;
            } finally {
                Arrays.fill(encoded, (byte) 0);
                params.clear().putLong(0).putLong(0).putLong(0).putLong(0);
            }
        }
        if (!nativeDone) {
            if (resumeJava) {
                cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, key, new IvParameterSpec(feedback));
            }
            if (cipher.update(input, output) != n) throw new GeneralSecurityException("Short CFB8 update");
        }
        resumeJava = nativeDone;
        if (copyOutput) dst.setBytes(start, output.flip());
        dst.writerIndex(start + n);
        int keep = Math.min(n, 16);
        if (keep < 16) System.arraycopy(feedback, keep, feedback, 0, 16 - keep);
        if (encrypt) dst.getBytes(start + n - keep, feedback, 16 - keep, keep);
        else src.getBytes(src.readerIndex() + n - keep, feedback, 16 - keep, keep);
        src.skipBytes(n);
    }
}
