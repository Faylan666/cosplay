package com.cos.common;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/**
 * Each gzip archive is a sequence of authenticated chunks, terminated by an
 * authenticated empty chunk. The app, file count, index and order are bound
 * to every chunk. No plaintext scratch file, no reliance on CipherInputStream
 * reporting authentication errors, and no buffering of the whole collection.
 */
final class EncryptedArchive {
    private static final int MAGIC = 0x43534101, CHUNK = 65536;
    private static final int MAX_ARCHIVES = 10000;
    private static final int SALT = 16;
    private final SecretKey key;
    private final byte[] header;
    private long counter;

    // The verification pass may decrypt the same file again. It cannot use
    // an existing key to write a new file or change the authenticated header.
    private EncryptedArchive(EncryptedArchive opened, byte[] header) throws IOException {
        if (!Arrays.equals(opened.header,header)) throw new IOException("备份文件已变化，请重新选择");
        this.header = header;
        key = opened.key;
    }

    private EncryptedArchive(char[] password, byte[] header) throws GeneralSecurityException {
        this.header = header;
        byte[] salt = Arrays.copyOfRange(header, 9, header.length);
        // PBKDF2-HMAC-SHA1 is available on Android 6 (SHA256 only from API 26).
        // ASCII hex gives the same UTF-8 password mapping across providers.
        byte[] utf = new String(password).getBytes(StandardCharsets.UTF_8);
        char[] hex = new char[utf.length * 2];
        String digits = "0123456789abcdef";
        for (int i=0; i<utf.length; i++) {
            hex[i*2] = digits.charAt((utf[i]&255) >> 4);
            hex[i*2+1] = digits.charAt(utf[i]&15);
        }
        PBEKeySpec spec = new PBEKeySpec(hex, salt, 1300000, 128);
        Arrays.fill(utf, (byte)0);
        Arrays.fill(hex, '\0');
        try {
            byte[] derived = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
            key = new SecretKeySpec(derived, "AES");
            Arrays.fill(derived, (byte)0);
        } finally { spec.clearPassword(); }
    }

    private byte[] crypt(int mode, int index, byte[] data, int size) throws GeneralSecurityException {
        byte[] nonce = ByteBuffer.allocate(12).putInt(index).putLong(counter++).array();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(header);
        return cipher.doFinal(data, 0, size);
    }

    interface Writer { void write(int index, OutputStream out) throws Exception; }
    interface Reader { void read(int index, InputStream in) throws Exception; }

    private static byte kind(String app) {
        if ("cos".equals(app)) return 1;
        if ("coss".equals(app)) return 2;
        throw new IllegalArgumentException();
    }

    static EncryptedArchive write(OutputStream out, String app, char[] password, int count, Writer writer) throws Exception {
        if (count < 1 || count > MAX_ARCHIVES) throw new IOException("存档数量超出范围");
        byte[] salt = new byte[SALT];
        new SecureRandom().nextBytes(salt);
        byte[] header = ByteBuffer.allocate(9+SALT).putInt(MAGIC).put(kind(app)).putInt(count).put(salt).array();
        EncryptedArchive archive = new EncryptedArchive(password, header);
        DataOutputStream target = new DataOutputStream(out);
        target.write(header);
        for (int i=0; i<count; i++) {
            final int index = i;
            OutputStream chunks = new OutputStream() {
                public void write(int b) throws IOException { write(new byte[]{(byte)b},0,1); }
                public void write(byte[] b, int off, int len) throws IOException {
                    if (len == 0) return;
                    while (len>0) {
                        int size = Math.min(CHUNK,len);
                        emit(Arrays.copyOfRange(b,off,off+size));
                        len -= size;
                        off += size;
                    }
                }
                void emit(byte[] data) throws IOException {
                    try {
                        byte[] encrypted = archive.crypt(Cipher.ENCRYPT_MODE,index,data,data.length);
                        target.writeInt(data.length);
                        target.write(encrypted);
                    } catch (GeneralSecurityException failure) { throw new IOException("无法加密存档",failure); }
                }
                public void close() throws IOException { emit(new byte[0]); }
            };
            try (BufferedOutputStream entry = new BufferedOutputStream(chunks,CHUNK)) {
                writer.write(i,entry);
            }
        }
        target.flush();
        return archive;
    }

    static EncryptedArchive read(InputStream input, String app, char[] password, Reader reader) throws Exception {
        return read(input,app,password,null,reader);
    }

    static EncryptedArchive read(InputStream input, String app, char[] password, EncryptedArchive opened,
                                  Reader reader) throws Exception {
        DataInputStream source = new DataInputStream(input);
        byte[] header = new byte[9+SALT];
        source.readFully(header);
        ByteBuffer info = ByteBuffer.wrap(header);
        if (info.getInt()!=MAGIC) throw new IOException("请选择加密备份文件");
        if (info.get()!=kind(app)) throw new IOException("请使用备份所属的应用恢复");
        int count = info.getInt();
        if (count<1 || count>MAX_ARCHIVES) throw new IOException("备份头无效");
        EncryptedArchive archive = opened==null ? new EncryptedArchive(password,header)
                : new EncryptedArchive(opened,header);
        for (int i=0; i<count; i++) {
            final int index = i;
            InputStream chunks = new InputStream() {
                byte[] plain = new byte[0];
                int pos;
                boolean eof;
                public int read() throws IOException {
                    byte[] one = new byte[1];
                    return read(one,0,1) < 0 ? -1 : one[0]&255;
                }
                public int read(byte[] b,int off,int len) throws IOException {
                    if (len==0) return 0;
                    if (eof) return -1;
                    if (pos==plain.length) {
                        int size = source.readInt();
                        if (size<0 || size>CHUNK) throw new IOException("备份分段损坏");
                        byte[] encrypted = new byte[size+16];
                        source.readFully(encrypted);
                        try {
                            plain = archive.crypt(Cipher.DECRYPT_MODE,index,encrypted,encrypted.length);
                        } catch (GeneralSecurityException invalid) {
                            throw new IOException("密码错误或文件已损坏",invalid);
                        }
                        pos = 0;
                        if (plain.length==0) { eof=true; return -1; }
                    }
                    int n = Math.min(len,plain.length-pos);
                    System.arraycopy(plain,pos,b,off,n);
                    pos+=n;
                    return n;
                }
            };
            reader.read(i,chunks);
            if (chunks.read()!=-1) throw new IOException("存档未完整读取");
        }
        if (source.read()!=-1) throw new IOException("备份末尾含有多余数据");
        return archive;
    }
}
