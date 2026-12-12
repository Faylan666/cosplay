import com.cos.common.ReplyChoices;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// Run with compiled common classes and an Android-compatible org.json implementation.
public final class ReplyChoicesTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        List<JSONObject> log = new ArrayList<>();
        log.add(new JSONObject().put("role", "user").put("content", "出去吗"));
        log.add(ReplyChoices.line("assistant", "甲", "原回复"));
        List<JSONObject> scene = new ArrayList<>();
        scene.add(ReplyChoices.line("narrator", "", "下雨了"));
        scene.add(ReplyChoices.line("assistant", "乙", "带伞吧"));
        check(ReplyChoices.choose(log, 1, scene));
        log.get(2).put("content", "带把伞");
        JSONArray restored = new JSONArray(new JSONArray(log).toString());
        log.clear();
        for (int i = 0; i < restored.length(); i++) log.add(restored.getJSONObject(i));
        check(ReplyChoices.choose(log, 0, null));
        check(log.size() == 2 && "原回复".equals(log.get(1).getString("content")));
        for (int i = 2; i < ReplyChoices.LIMIT; i++) {
            check(ReplyChoices.choose(log, i, Collections.singletonList(ReplyChoices.line("char", "", "版本" + i))));
        }
        check(!ReplyChoices.choose(log, ReplyChoices.LIMIT, scene));
        check(ReplyChoices.choose(log, 1, null));
        check(log.size() == 3 && "带把伞".equals(log.get(2).getString("content")));
        check(ReplyChoices.index(log.get(0)) == 1);
        ReplyChoices.discard(log.get(0));
        check(ReplyChoices.count(log.get(0)) == 1 && !log.toString().contains("原回复"));
        check(!ReplyChoices.choose(log, 1, Collections.singletonList(log.get(0))));
        check(!ReplyChoices.choose(log, 1, Collections.emptyList()));
        check(log.size() == 3);
        System.out.println("Reply selection, editing, restore and limits: PASS");
    }
}
