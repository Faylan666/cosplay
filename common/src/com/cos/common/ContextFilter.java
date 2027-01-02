package com.cos.common;

import java.util.regex.Pattern;

/** Only clean model-facing copies of previous replies. */
public final class ContextFilter {
    private ContextFilter() {}
    private static final Pattern PUNCTUATION = Pattern.compile("[\\uff0c\\u3001\\u3002\\uff01\\uff1f\\uff1b\\uff1a\\u2026\\.\\s\\u201c\\u201d\\u2018\\u2019\\u300c\\u300d\\u300e\\u300f\\u300a\\u300b\\u3010\\u3011\\-\\u2014]+");
    private static final Pattern QUOTES = Pattern.compile("[\\u201c\\u201d\\u2018\\u2019\\u300c\\u300d\\u300e\\u300f]+");
    private static final Pattern LEADING = Pattern.compile("^[\\uff0c\\u3001\\u3002\\uff01\\uff1f\\uff1b\\uff1a\\s]+");
    // Anchor the start of the final run so long internal spacing is scanned once.
    private static final Pattern TRAILING=Pattern.compile("(?<![\\uff0c\\u3001\\uff1b\\uff1a\\s])[\\uff0c\\u3001\\uff1b\\uff1a\\s]++$");
    private static final Pattern DECORATION=Pattern.compile("[\\uff0c\\u3001\\u3002\\uff01\\uff1f\\uff1b\\uff1a\\u2026\\.\\s\\u201c\\u201d]*");
    private static final Pattern SENTENCES=Pattern.compile("(?<=[\\u3002\\uff01\\uff1f\\uff1b\\n])");
    private static final Pattern CLAUSES=Pattern.compile("(?<=[\\uff0c\\u3001])");

    private static final String[] TIC_PHRASES = {
            "这句话稳", "比之前的都重", "比之前的都轻", "比之前的都强",
            "我记下了", "我记得了", "我记住了", "这个账我记住了",
            "睡吧，我守着", "你去，我跟", "问别人还是问自己",
            "什么心思都写着", "这句话接的漂亮", "这句话我不接",
            "行，我认", "他记得这事", "这话我留着", "回去睡",
            "你这句话我记着", "认你", "我不催你", "认下来",
            "这话我记下了", "这话我收下了", "说的比谁都响",
            "认这个", "收不回去", "认得实", "你自己掂量",
            "不催", "你掂量", "我不拦", "很平", "稳",
            "比刚才重", "比刚才轻", "比刚才平", "很直", "声音没抖，但比刚才稳",
    };

    /**
     * 净化强度（设置里可调，用于真机 A/B 与回滚）：
     *   0 = 关闭：原样发送
     *   1 = 整句：剔掉「整句/整小句就是口癖」的内容（默认，最保守）
     *   2 = 密集：整句剔除后，若这条回复里口癖字数占比仍 >= 60%，整条不发
     */
    public static final int SANITIZE_OFF = 0;
    public static final int SANITIZE_SENTENCE = 1;
    public static final int SANITIZE_AGGRESSIVE = 2;

    /** 归一化后的口癖集合：两侧都去掉标点再比对，避免「行，我认」这类带逗号的写法漏匹配。 */
    private static final java.util.Set<String> TIC_NORMALIZED = buildTicSet();

    /** 去掉标点与空白，用于口癖比对。 */
    private static String normalizeForTic(String s) {
        return s == null ? ""
                : PUNCTUATION.matcher(s).replaceAll("");
    }

    private static java.util.Set<String> buildTicSet() {
        java.util.Set<String> set = new java.util.HashSet<>();
        for (String t : TIC_PHRASES) {
            String n = normalizeForTic(t);
            if (!n.isEmpty()) set.add(n);
        }
        return set;
    }

    /** 整个小句就是一句口癖时才算命中，避免误伤正常的句子。 */
    private static boolean isTicClause(String bare) {
        String n = normalizeForTic(bare);
        return !n.isEmpty() && TIC_NORMALIZED.contains(n);
    }

    /**
     * 上下文净化：把历史文本里「整句/整小句就是口癖」的内容剔掉。
     *
     * 只作用于发给模型的副本，存档原文一点不动，随时可以回看。
     * 判定顺序：先整句 → 再逐小句。归一化会去掉省略号、引号、括号等包裹字符，
     * 所以「“你去，我跟。”」「你去，我跟……」也能命中。
     */
    public static String sanitizeForContext(String text, int level) {
        if (text == null || text.isEmpty() || level <= SANITIZE_OFF) return text;
        // 原文本身没有实质文字（例如「……」这种语气停顿）→ 原样保留，不当口癖处理
        if (normalizeForTic(text).isEmpty()) return text;
        StringBuilder out = new StringBuilder();
        for (String sentence : SENTENCES.split(text)) {
            String trimmed = sentence.trim();
            if (trimmed.isEmpty()) continue;
            // 整句命中：直接丢掉
            if (isTicClause(trimmed)) continue;
            if (trimmed.indexOf('，')<0 && trimmed.indexOf('、')<0) {
                out.append(cleanupResidual(trimmed));
                continue;
            }
            StringBuilder keep = new StringBuilder();
            for (String clause : CLAUSES.split(trimmed)) {
                if (isTicClause(clause)) continue;
                keep.append(clause);
            }
            String r = cleanupResidual(keep.toString());
            if (!r.isEmpty()) out.append(r);
        }
        String result = cleanupResidual(out.toString());
        return result.isEmpty() ? "" : result;
    }

    /** 清掉剔除后残留的孤立标点/引号。 */
    private static String cleanupResidual(String s) {
        if (s == null) return "";
        String r = QUOTES.matcher(s).replaceAll("");
        r = LEADING.matcher(r).replaceAll("");
        r = TRAILING.matcher(r).replaceAll("");
        r = r.trim();
        // 只剩标点/引号的内容等于没内容
        if (DECORATION.matcher(r).matches()) return "";
        return r;
    }

    /**
     * 口癖字数占正文的比例，用于「密集」档判断。
     *
     * 用区间覆盖而不是简单累加，避免「我不催你」把「不催」重复计一次导致高估。
     */
    private static double ticDensity(String text) {
        String n = normalizeForTic(text);
        if (n.isEmpty()) return 0.0;
        boolean[] marked = new boolean[n.length()];
        for (String t : TIC_NORMALIZED) {
            if (t.isEmpty()) continue;
            int from = 0;
            while (true) {
                int idx = n.indexOf(t, from);
                if (idx < 0) break;
                for (int k = idx; k < idx + t.length(); k++) marked[k] = true;
                from = idx + 1;
            }
        }
        int hit = 0;
        for (boolean b : marked) if (b) hit++;
        return hit / (double) n.length();
    }

    /** 这一条历史回复是否该整条丢弃（只在「密集」档生效）。 */
    public static boolean dropWholeTurn(String original, int level) {
        return level == SANITIZE_AGGRESSIVE && ticDensity(original) >= 0.6;
    }
}
