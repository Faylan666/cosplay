package com.cos.common;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;
import org.json.JSONObject;
import org.json.JSONArray;
import org.json.JSONException;

public final class ArchiveFilesTest {
    private static void check(boolean result, String name) {
        if (!result) throw new AssertionError(name);
        System.out.println("PASS " + name);
    }

    private static String read(byte[] bytes) throws IOException {
        return ArchiveFiles.read(new ByteArrayInputStream(bytes));
    }

    private static void invalid(byte[] bytes, String name) throws IOException {
        try {
            read(bytes);
            throw new AssertionError(name);
        } catch (IOException expected) {
            System.out.println("PASS " + name);
        }
    }

    private static byte[] write(JSONObject data, boolean gzip) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream() {
            @Override public void close() { throw new AssertionError("caller must be able to sync after writing"); }
        };
        ArchiveFiles.write(bytes, data, gzip);
        return bytes.toByteArray();
    }

    private static byte[] compressed(int size) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] block = new byte[8192];
        Arrays.fill(block, (byte)'a');
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            for (int n = 0; n < size; n += block.length) gzip.write(block, 0, Math.min(block.length, size - n));
        }
        return bytes.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        String prefix = new String(new char[8191 - "{\"name\":\"".length()]).replace('\0', 'x');
        JSONObject data = new JSONObject().put("name", prefix + "🌙测试");
        byte[] gzip = write(data, true);
        check(read(write(data, false)).equals(data.toString()) && read(gzip).equals(data.toString()),
                "plain JSON and gzip keep emoji across writer boundaries");
        check(read(("\ufeff" + data).getBytes(StandardCharsets.UTF_8)).equals(data.toString())
                && read(data.toString().getBytes(StandardCharsets.UTF_16)).equals(data.toString()),
                "existing UTF-8 and UTF-16 BOM archives");
        invalid(Arrays.copyOf(gzip, gzip.length - 1), "truncated gzip rejected");
        gzip[gzip.length - 8] ^= 1;
        invalid(gzip, "gzip checksum mismatch rejected");
        invalid(new byte[]{(byte)0xc0, 0}, "invalid UTF-8 rejected");
        JSONArray roles = new JSONArray().put(new JSONObject().put("name", "林"))
                .put(new JSONObject().put("name", "梅"));
        JSONObject archive = new JSONObject().put("format", "cos-archive").put("version", 1)
                .put("app", "coss").put("roles", roles).put("messages", new JSONArray())
                .put("diaries", new JSONArray());
        ArchiveBackup.parse(archive.toString(), "coss");
        roles.getJSONObject(0).put("uid", "same");
        roles.getJSONObject(1).put("uid", "same");
        try {
            ArchiveBackup.parse(archive.toString(), "coss");
            throw new AssertionError("duplicate private identities accepted");
        } catch (JSONException expected) {
            check(expected.getMessage().contains("编号重复"), "legacy cast accepted, duplicate IDs rejected");
        }
        int mb = 1024 * 1024;
        check(read(compressed(17 * mb)).length() == 17 * mb, "full archive larger than ordinary text files");
        invalid(compressed(48 * mb + 1), "compressed input cannot bypass expanded limit");
    }
}
