import com.cos.common.*;
import org.json.*;
import java.util.*;

public class DiaryBatchTest {
    private static JSONObject line(int i, String who) throws Exception {
        return new JSONObject().put("who", who).put("content", "line-" + i);
    }

    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
    }

    private static List<DiaryBatch> plan(List<JSONObject> rows, int anchor, String uid) throws Exception {
        return DiaryBatch.plan(rows, anchor, rows.size(), 20, "梅", uid, 5);
    }

    public static void main(String[] args) throws Exception {
        List<JSONObject> rows = new ArrayList<>();
        for (int i = 0; i < 10003; i++) rows.add(line(i, i % 3 == 0 ? "user" : "char"));
        int cursor = 0;
        while (cursor < rows.size()) {
            List<DiaryBatch> batches = plan(rows, cursor, null);
            check(!batches.isEmpty() && batches.size() <= 5, "bounded catch-up");
            for (DiaryBatch batch : batches) {
                check(batch.transcript.length() <= 20 && (batch.end % 3 == 0 || batch.end == rows.size()),
                        "complete turns when possible");
                check(batch.transcript.toString().equals(DiarySource.resolve(rows, batch.sources, "梅", false).toString()),
                        "verified source mismatch");
                for (int i = 0; i < batch.transcript.length(); i++)
                    check(batch.transcript.getJSONObject(i).getString("内容").equals("line-" + cursor++), "skipped/repeated");
                check(cursor == batch.end, "cursor");
            }
        }
        check(cursor == 10003 && plan(rows, cursor, null).isEmpty(), "no duplicates after final batch");
        check(DiaryBatch.plan(rows, 1, 4, 20, "梅", null, 1).get(0).end == 4, "frozen cutoff");
        check(DiaryBatch.plan(rows, 5, 4, 20, "梅", null, 1).isEmpty(), "older cutoff cannot rewind cursor");
        check(DiaryBatch.plan(rows, 0, rows.size(), 200, "梅", null, 1).size() == 1, "one auto request");
        System.out.println("PASS 10,003 messages in order, whole turns, source verification and frozen cutoff");

        rows.clear();
        for (int i = 0; i < 65; i++) rows.add(line(i, i == 0 ? "user" : "char"));
        List<DiaryBatch> large = plan(rows, 0, null);
        check(large.size() == 4 && large.get(0).end == 20 && large.get(3).end == 65, "oversized exchange");
        DiaryBatch failed = large.get(1);
        check(plan(rows, large.get(0).end, null).get(0).sources.toString().equals(failed.sources.toString()),
                "resume first uncommitted segment after failure");
        JSONArray refs = large.get(0).sources;
        DiarySource.appendDistinct(refs, failed.sources);
        DiarySource.appendDistinct(refs, failed.sources);
        check(DiarySource.resolve(rows, refs, "梅", false).length() == 40, "duplicate text preserves distinct evidence");
        JSONArray merged = DiarySource.capture(rows, 0, 20);
        DiarySource.appendDistinct(merged, DiarySource.capture(rows, 40, 60));
        merged.put(DiarySource.capture(rows, 20, 40).get(0));
        check(DiarySource.resolve(rows, merged, "梅", false).toString().equals(
                DiarySource.transcript(rows, 0, 60, "梅", false).toString()), "merged duplicate sources in log order");
        merged.put(DiarySource.capture(rows, 55, 65).get(0));
        check(DiarySource.resolve(rows, merged, "梅", false).length() == 0, "overlapping ranges rejected");
        System.out.println("PASS oversized exchange, retry and duplicate evidence");

        rows.clear();
        for (int i = 0; i < 150; i++) {
            JSONObject row = line(i, i % 5 == 0 ? "narrator" : "assistant");
            if (i < 100 || i % 2 == 0) SceneAccess.stamp(row, new JSONArray().put("other"), "other");
            else if (i % 3 == 0) SceneAccess.stamp(row, new JSONArray().put("me"), "me");
            else SceneAccess.stamp(row, new JSONArray().put("me").put("other"), "");
            rows.add(row);
        }
        int pending = DiaryBatch.pending(rows, 0, "me");
        List<DiaryBatch> group = plan(rows, 0, "me");
        check(pending == 20 && group.size() == 1 && group.get(0).end == 150, "visible limit skips holes");
        DiaryBatch one = group.get(0);
        List<JSONObject> personal = SceneAccess.view(rows, Collections.singleton("me"), "me", true);
        check(one.transcript.toString().equals(DiarySource.transcript(personal, 0, rows.size(), "梅", true).toString()),
                "visible transcript only");
        check(DiarySource.resolve(personal, one.sources, "梅", true).length() == pending, "personal source");
        List<JSONObject> publicLog = SceneAccess.view(rows, Arrays.asList("me", "other"), "", true);
        check(DiarySource.resolve(publicLog, one.sources, "梅", true).length() == 0, "private diary stays private");
        check(plan(rows, 0, "absent").isEmpty(), "absent member");
        check(DiaryBatch.pending(rows, one.end, "me") == 0, "nothing pending");
        rows.clear();
        rows.add(new JSONObject().put("role", "user").put("content", "晚安"));
        rows.add(new JSONObject().put("role", "narrator").put("content", "旁白"));
        check(DiaryBatch.pending(rows, 0, "me") == 1 && plan(rows, 0, "me").get(0).transcript.length() == 1,
                "legacy narrator excluded from group diaries");
        check(plan(rows, 0, null).get(0).transcript.getJSONObject(1).getString("发言者").equals("旁白"),
                "legacy narrator preserved in solo diaries");
        System.out.println("PASS private, absent, narrator and sparse group scopes");

        rows.clear();
        rows.add(line(1, "assistant").put("name", "旧名字").put("speakerId", "me"));
        rows.add(line(2, "assistant").put("name", "梅").put("speakerId", "other"));
        DiaryBatch renamed = plan(rows, 0, "me").get(0);
        check("我".equals(renamed.transcript.getJSONObject(0).getString("发言者")), "renamed author");
        check(!"我".equals(renamed.transcript.getJSONObject(1).getString("发言者")), "different member");
        check(renamed.transcript.toString().equals(DiarySource.resolve(rows, renamed.sources, "梅", true, "me").toString()),
                "rebuilding the same transcript after a rename");
        check("好…".equals(DiaryMemory.excerpt("好🌙晚安", 2)), "avoid splitting emoji");
        System.out.println("PASS stable member IDs for diary authors and Unicode excerpts");
    }
}
