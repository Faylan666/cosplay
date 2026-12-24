package com.cos.common;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/**
 * Rebuildable lookup for the portable journal in memories_<id>. No text, API
 * credentials, or duplicate transcripts are kept here. A failed upgrade never
 * replaces the journal or the previous committed index.
 */
final class MemoryIndex extends SQLiteOpenHelper {
    static final String PUBLIC = "shared", PRIVATE = "personal", UNKNOWN = "pending";
    private final boolean group;

    MemoryIndex(Context context, boolean group) {
        super(context.getApplicationContext(), "memory.db", null, 1);
        this.group = group;
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE revision (archive TEXT PRIMARY KEY, digest TEXT NOT NULL)");
        db.execSQL("CREATE TABLE knowledge (archive TEXT, seq INTEGER, visibility TEXT NOT NULL,"
                + " owner TEXT NOT NULL, source INTEGER, day TEXT, PRIMARY KEY(archive,seq))");
        db.execSQL("CREATE INDEX by_member ON knowledge(archive,visibility,owner)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        throw new IllegalStateException("不支持的记忆索引版本");
    }

    static String scope(JSONObject row, boolean group) {
        String flag = ChatApi.string(row, "visibility");
        String uid = ChatApi.string(row, "ownerId");
        if (PRIVATE.equals(flag) && !uid.isEmpty()) return PRIVATE;
        if (row.has("ownerId")) return UNKNOWN;
        if (PUBLIC.equals(flag) || (!group && !row.has("visibility"))) return PUBLIC;
        return UNKNOWN;
    }

    static boolean visible(JSONObject row, boolean group, String direct) {
        String flag = scope(row, group);
        return PUBLIC.equals(flag) || PRIVATE.equals(flag) && !direct.isEmpty()
                && direct.equals(ChatApi.string(row, "ownerId"));
    }

    private static String digest(JSONArray rows) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(rows.toString().getBytes(StandardCharsets.UTF_8));
            return new java.math.BigInteger(1, sha.digest()).toString(16);
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static void remove(SQLiteDatabase db, String id) {
        db.delete("revision", "archive=?", new String[]{id});
        db.delete("knowledge", "archive=?", new String[]{id});
    }

    void forget(String id) {
        try { remove(getWritableDatabase(), id); }
        catch (android.database.SQLException ignored) { /* Rechecked against the journal on access. */ }
    }

    private void rebuild(SQLiteDatabase db, String id, JSONArray rows, String hash) throws JSONException {
        db.beginTransaction();
        try {
            remove(db, id);
            for (int i=0; i<rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                db.execSQL("INSERT INTO knowledge VALUES(?,?,?,?,?,?)", new Object[]{id, i, scope(row,group),
                        ChatApi.string(row,"ownerId"), row.optInt("sourceLine"), ChatApi.string(row,"storyDay")});
            }
            try (Cursor c = db.rawQuery("SELECT seq,visibility,owner,source,day FROM knowledge "
                    + "WHERE archive=? ORDER BY seq", new String[]{id})) {
                if (c.getCount() != rows.length()) throw new JSONException("记忆数量不符");
                for (int i=0; i<rows.length(); i++) {
                    JSONObject row = rows.getJSONObject(i);
                    if (!c.moveToNext() || i != c.getInt(0) || !scope(row,group).equals(c.getString(1))
                            || !ChatApi.string(row,"ownerId").equals(c.getString(2))
                            || row.optInt("sourceLine") != c.getInt(3)
                            || !ChatApi.string(row,"storyDay").equals(c.getString(4)))
                        throw new JSONException("记忆归属校验失败");
                }
            }
            db.execSQL("INSERT INTO revision VALUES(?,?)", new Object[]{id,hash});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    JSONArray select(String id, JSONArray rows, String direct) {
        if (rows.length() == 0) return rows;
        JSONArray result = new JSONArray();
        try {
            SQLiteDatabase db = getWritableDatabase();
            String hash = digest(rows);
            boolean current;
            try (Cursor c = db.rawQuery("SELECT digest FROM revision WHERE archive=?", new String[]{id})) {
                current = c.moveToFirst() && hash.equals(c.getString(0));
            }
            if (!current) rebuild(db, id, rows, hash);
            try (Cursor c = db.rawQuery("SELECT seq FROM knowledge WHERE archive=? AND "
                    + "(visibility='shared' OR (visibility='personal' AND owner=?)) ORDER BY seq",
                    new String[]{id,direct})) {
                while (c.moveToNext()) {
                    JSONObject row = rows.getJSONObject(c.getInt(0));
                    // Never grant access based only on a cached index.
                    if (visible(row,group,direct)) result.put(row);
                }
            }
        } catch (JSONException | android.database.SQLException failure) {
            result = new JSONArray();
            for (int i=0; i<rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row != null && visible(row,group,direct)) result.put(row);
            }
        }
        return result;
    }
}
