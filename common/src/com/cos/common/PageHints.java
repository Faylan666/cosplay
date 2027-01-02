package com.cos.common;

import android.database.Cursor;
import android.database.sqlite.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.CRC32;

/** A disposable SQLite side table. No change to lines, preferences or archive exports. */
final class PageHints implements HistoryPages.Storage {
    private static final String TABLE="page_hints_v1";
    // Version the layout AND the heading/term rules. Bind every checksum to its archive and page.
    private static final int HEADER=8+4+5*8+1;
    private static final int WIDTH=HEADER+SearchIndex.Terms.BYTES+4;
    private final SQLiteOpenHelper helper;
    private final AtomicLong writes;
    private final long revision;
    private final String token;

    PageHints(SQLiteOpenHelper helper,AtomicLong writes,String token) {
        this.helper=helper;
        this.writes=writes;
        this.token=token;
        revision=writes.get();
    }

    static boolean initialize(SQLiteDatabase db) {
        if (db.isReadOnly()) return false;
        try {
            db.beginTransaction();
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS "+TABLE+" (chat TEXT,page INTEGER,data BLOB NOT NULL,"
                        +" PRIMARY KEY(chat,page))");
                // Deletion and invalidation are atomic, including edits from an older app.
                // A new part 0 can only be appended or follow a delete of the old part 0.
                for (String event:new String[]{"DELETE","UPDATE","INSERT"}) {
                    String ref=event.equals("INSERT") ? "NEW" : "OLD";
                    db.execSQL("CREATE TRIGGER IF NOT EXISTS invalidate_"+TABLE+"_"+event
                            +" AFTER "+event+" ON lines "+(event.equals("INSERT") ? "WHEN NEW.part>0 " : "")
                            +"BEGIN DELETE FROM "+TABLE+" WHERE chat="+ref+".chat AND page="+ref+".seq/"
                            +PagedChat.PAGE+"; END");
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            return true;
        } catch (SQLiteException unavailable) { return false; }
    }

    private static int checksum(byte[] bytes) {
        CRC32 crc=new CRC32();
        crc.update(bytes,0,WIDTH-4);
        return (int)crc.getValue();
    }

    private byte[] encode(int number,HistoryPages.Summary summary) {
        ByteBuffer out=ByteBuffer.allocate(WIDTH);
        out.putLong(token.hashCode()).putInt(number).putLong(summary.players).putLong(summary.clockUsers)
                .putLong(summary.headings).putLong(summary.stars).putLong(summary.privateTargets)
                .put((byte)(summary.terms.complexCase?1:0)).put(summary.terms.bits.toByteArray());
        out.putInt(WIDTH-4,checksum(out.array()));
        return out.array();
    }

    private HistoryPages.Summary decode(int number,byte[] bytes) {
        if (bytes==null || bytes.length!=WIDTH) return null;
        ByteBuffer in=ByteBuffer.wrap(bytes);
        if (in.getLong()!=token.hashCode() || in.getInt()!=number || in.getInt(WIDTH-4)!=checksum(bytes)) return null;
        long players=in.getLong(), users=in.getLong(), heads=in.getLong(), stars=in.getLong(), targets=in.getLong();
        if (((players|users|heads|stars)&~HistoryPages.FULL)!=0 || (heads&~users)!=0) return null;
        boolean complex=in.get()!=0;
        in.limit(WIDTH-4);
        return new HistoryPages.Summary(players,users,heads,stars,targets,
                new SearchIndex.Terms(BitSet.valueOf(in),complex));
    }

    public Map<Integer,HistoryPages.Summary> load() {
        Map<Integer,HistoryPages.Summary> map=new HashMap<>();
        try (Cursor cursor=helper.getReadableDatabase().rawQuery(
                "SELECT page,data FROM "+TABLE+" WHERE chat=? AND page>=0 AND page<? AND length(data)="+WIDTH,
                new String[]{token,String.valueOf(HistoryPages.MAX_PAGES)})) {
            while (cursor.moveToNext()) {
                int page=cursor.getInt(0);
                HistoryPages.Summary hint=decode(page,cursor.getBlob(1));
                if (hint!=null) map.put(page,hint);
            }
        } catch (RuntimeException unavailable) { map.clear(); }
        return map;
    }

    public void save(Map<Integer,HistoryPages.Summary> records) {
        if (records.isEmpty() || revision!=writes.get()) return;
        try {
            SQLiteDatabase db=helper.getWritableDatabase();
            db.beginTransaction();
            try (SQLiteStatement put=db.compileStatement(
                    "INSERT OR REPLACE INTO "+TABLE+"(chat,page,data) VALUES(?,?,?)")) {
                // A scan may finish after a rewind, edit, or archive deletion.
                if (revision!=writes.get()) return;
                put.bindString(1,token);
                for (Map.Entry<Integer,HistoryPages.Summary> entry:records.entrySet()) {
                    if (Thread.currentThread().isInterrupted()) return;
                    put.bindLong(2,entry.getKey());
                    put.bindBlob(3,encode(entry.getKey(),entry.getValue()));
                    put.executeInsert();
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        } catch (RuntimeException unavailable) { /* Hints never decide whether the save succeeded. */ }
    }
}
