package com.cos.common;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.json.JSONObject;
import org.json.JSONArray;
import java.util.Iterator;

/** Only full-archive transfers use the larger limit. Check both physical and expanded size. */
public final class ArchiveFiles {
    private static final int LIMIT = 48 * 1024 * 1024;
    private ArchiveFiles() {}

    private static IOException tooLarge() {
        return new IOException("存档解压后不能超过 48 MB");
    }

    private static InputStream bounded(InputStream stream, int limit) {
        return new FilterInputStream(stream) {
            int remaining = limit;
            @Override public int read() throws IOException {
                int value = super.read();
                if (value >= 0 && --remaining < 0) throw tooLarge();
                return value;
            }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                int n = super.read(b, off, Math.min(len, remaining + 1));
                if (n > 0 && (remaining -= n) < 0) throw tooLarge();
                return n;
            }
        };
    }

    private static int header(BufferedInputStream input) throws IOException {
        input.mark(2);
        int word = input.read() << 8 | input.read();
        input.reset();
        return word;
    }

    static Reader reader(InputStream in) throws IOException {
        if (in == null) throw new IOException("无法打开存档");
        // Allow gzip headers and minor compression overhead on incompressible data.
        BufferedInputStream raw = new BufferedInputStream(bounded(in, LIMIT + 1024 * 1024));
        InputStream decoded = header(raw) == 0x1f8b ? new GZIPInputStream(raw,32768) : raw;
        BufferedInputStream content = new BufferedInputStream(bounded(decoded, LIMIT));
        int bom = header(content);
        Charset charset = (bom == 0xfeff || bom == 0xfffe) ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8;
        return new InputStreamReader(content, charset.newDecoder());
    }

    public static String read(InputStream in) throws IOException {
        try (Reader reader = reader(in)) {
            StringBuilder text = new StringBuilder();
            char[] chunk = new char[8192];
            int n;
            while ((n = reader.read(chunk)) != -1) text.append(chunk, 0, n);
            if (text.length() > 0 && text.charAt(0) == '\ufeff') text.deleteCharAt(0);
            return text.toString();
        }
    }

    /** Leave the caller's output open so a recovery file can be synced before atomic rename. */
    public static void write(OutputStream out, JSONObject data, boolean gzip) throws IOException {
        write(out, data, gzip, count -> {});
    }

    interface Progress { void update(int count) throws IOException; }

    static void write(OutputStream out, JSONObject data, boolean gzip, Progress progress) throws IOException {
        write(out, data, gzip, progress, null);
    }

    interface Messages { void write(Writer out,Progress progress) throws IOException; }

    static void write(OutputStream out, JSONObject data, boolean gzip, Progress progress,
                      Messages messages) throws IOException {
        if (out == null || data == null) throw new IOException("无法写入存档");
        OutputStream sink = new FilterOutputStream(out) {
            @Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); }
            @Override public void close() throws IOException { flush(); }
        };
        OutputStream encoded = gzip ? new GZIPOutputStream(sink,32768) : sink;
        // Convert punctuation and adjacent small rows in one UTF-8 batch.
        // Keep the limit on encoded bytes, before compression.
        try (Writer writer = new BufferedWriter(new OutputStreamWriter(new OutputStream() {
            int remaining = LIMIT;
            @Override public void write(int b) throws IOException {
                if (--remaining < 0) throw tooLarge();
                encoded.write(b);
            }
            @Override public void write(byte[] b, int off, int len) throws IOException {
                if ((remaining -= len) < 0) throw tooLarge();
                encoded.write(b, off, len);
            }
            @Override public void close() throws IOException { encoded.close(); }
        }, StandardCharsets.UTF_8),32768)) {
            writer.write('{');
            Iterator<String> keys = data.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                writer.write(JSONObject.quote(key));
                writer.write(':');
                Object value = data.opt(key);
                if (value instanceof JSONArray) {
                    JSONArray array = (JSONArray) value;
                    writer.write('[');
                    if (messages != null && "messages".equals(key)) messages.write(writer,progress);
                    else for (int i = 0; i < array.length(); i++) {
                        if ((i & 255) == 0 && "messages".equals(key)) progress.update(i);
                        if (i > 0) writer.write(',');
                        writeValue(writer, array.opt(i));
                    }
                    writer.write(']');
                } else writeValue(writer, value);
                if (keys.hasNext()) writer.write(',');
            }
            writer.write('}');
        }
    }

    private static void writeValue(Writer writer, Object value) throws IOException {
        String json = value instanceof String ? JSONObject.quote((String)value) : String.valueOf(value);
        if (json == null) throw new IOException("存档数据无效");
        writer.write(json);
    }
}
