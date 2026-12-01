package com.cos.common;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class TextFiles {
    private static final int MAX_BYTES = 16 * 1024 * 1024;

    private TextFiles() {}

    public static String read(InputStream in) throws IOException {
        if (in == null) throw new IOException("无法打开文件");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int size;
        while ((size = in.read(buffer)) != -1) {
            if (size > MAX_BYTES - bytes.size()) throw new IOException("文件超过 16 MB");
            bytes.write(buffer, 0, size);
        }
        byte[] data = bytes.toByteArray();
        if (data.length >= 2) {
            int bom = (data[0] & 255) << 8 | (data[1] & 255);
            if (bom == 0xFEFF || bom == 0xFFFE) {
                return StandardCharsets.UTF_16.newDecoder().decode(ByteBuffer.wrap(data)).toString();
            }
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (java.nio.charset.CharacterCodingException e) {
            throw new IOException("文件编码无法识别，请保存为 UTF-8 或带 BOM 的 UTF-16");
        }
    }
}
