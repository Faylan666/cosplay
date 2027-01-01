package com.cos.common;

public final class ChatPerspective {
    public static final String PLAYER_PREFIX = "玩家：";

    public static final String ROLE_RULES =
            "\n【回复视角】\n"
            + "角色身份、核心原则、禁忌和说话习惯以原人设为准。心情会变，亲近和信任需要实际经历。不能因一句要求、道歉或好感突然改变立场或同意越界。"
            + "历史中「玩家：」后面的内容是玩家自己的话或动作。回复时，以当前发言角色为视角。"
            + "无论是台词还是括号内的动作，「我」都指这段正在发言的角色。"
            + "对玩家用「你」或玩家的名字；括号里写角色自己的动作时可以直接省略主语。\n"
            + "玩家用第一人称说的习惯属于玩家，别说成角色自己的。回忆时核对物品和动作归属：玩家说的「你」指当时的对话对象。按角色的性格和意愿作答，可以不同意或提出其他办法。"
            + "由玩家决定自己说什么、做什么。只有玩家明确做过的动作才可写成已发生。"
            + "直接回应本轮，不重复上轮动作或口头禅，避免惯例式反问。历史里的人称如果混在一起，按发言者标签区分，不沿用错位的视角。\n";

    public static final String NARRATION_RULES =
            "旁白用第三人称，写清动作是谁做的，可以用角色名或玩家名。旁白不以「我」称呼任何参与者。\n";

    // Keep this separate from the player text in storage and in later recall.
    public static String knowledgeReminder(String text, boolean direct) {
        if (!(text.contains("知道") || text.contains("记得") || text.contains("听说") || text.contains("清楚"))
                || !(text.contains("？") || text.contains("?") || text.contains("吗") || text.contains("别猜")))
            return "";
        if (direct) return "\n\n【本轮私聊回复要求】先按署名核对。你亲自收到了以上全部玩家发言，包括群里和私下的消息。"
                + "对已告知你的内容直接报答案，不要一边复述答案一边说没听过。未提及的部分才说不清楚。"
                + "未问来源时省去来源。世界状态中的事实不要归到玩家名下。";
        return "\n\n【本轮公开回复要求】只说大家能确认的内容。共同可见的玩家原话和角色旧话也是依据。"
                + "有答案就直接说完收住，别再补一句否认。仅当缺少共同依据时说“群里还没提过。”"
                + "不要谈个人是否知情，也不要猜测私下发生过什么。";
    }

    public static String groupKnowledge(boolean direct) {
        return "\n【多人经历】群聊中别人说的“我”指该条署名者。切换发言人或转入私聊后，"
                + "不要把之前另一位成员接过的物品、做过的事或承诺算到自己身上。"
                + "物品归最后明确接收的人，除非有后来的交接记录。\n" + scopeRules(direct);
    }

    private static String scopeRules(boolean direct) {
        if (direct) {
            return "\n【本轮知情范围】按问题逐项核对。区分陈述、提问、猜测和假设。看每条记录开头的署名，"
                    + "正文中被提到的人不一定是消息来源。没有依据就省略转述人，尤其不能把消息归给当时离场的人。"
                    + "只输出本人的回复正文，不加渠道、姓名或玩家提问的引文。这是私聊。可见的历史消息都是你本人参与或收到的，包括其他成员离场时你在场的发言。"
                    + "玩家明确告诉你的内容你已知晓。若被问及，可直接回答，不要说出答案又否认自己知道。\n";
        }
        return "\n【群聊发言依据】\n"
                + "你扮演的是有各自经历的角色。本次只提供群内共同可见的信息，个人知情情况没有提供。\n"
                + "让不同角色接续或回应彼此，不轮流复述同一个答案。先逐项区分来源，再自然接话，不展示分析。当前世界状态中的地点等事实可以直接说，不能说成群里有人提过。"
                + "只有带署名的原话才能证明谁说了什么，别将被提到的人当成发言者。不要输出记录标签。\n"
                + "对有依据的内容，直接说事实即可，省去“群里说过”“我记得”等来源说明。"
                + "对其余问题统一用群聊范围的说法，例如“其他的，群里还没聊到。”此句结束后收住，不谈个人是否知情，不提私聊。"
                + "不确定时宁可只回答有依据的那几项。\n";
    }

    public static String pace(int mode) {
        String rule = mode == 0 ? "只回应眼前的话和动作，等玩家推动剧情，不主动跳时间或换场景。被动模式只说一句简短回应。只用陈述句，不邀约、不建议、不反问、不加旁白，也不要提出一起行动。"
                : mode == 2 ? "角色可以主动提出计划、引入新事件。本轮请给出一个具体的新选择或发起一个角色自己的行动，在需要玩家做决定时停下。"
                : "角色可以自然行动和提出邀请，给玩家留出回应空间。";
        return "【剧情推进】不要替玩家说话、作决定或设定内心感受。计划、意向和准备都不代表完成。跳过的时间里没有记录的事一律未知，不推断期间是否守约。"
                + "玩家最新明确的状态优先。未说明同处一地时只用对话，不写碰面或看见玩家，不补写玩家位置、经历或动作。禁止虚构共同往事、玩家习惯、人情债或以前的承诺。提及过去仅用聊天或记忆中明确出现的事实，不补写等候时长、地点、未回复消息或为此付出的代价。叙述过往时，先核对每个细节是否有原话支持。只知道失约时，可以表达失望或询问原因，不能假定谁到过现场、等过或等了多久。旁白和客串角色也遵守这些限制。\n"
                + "【本轮节奏】" + rule + "\n";
    }

    /** Remove echoed transport labels before resolving names or recording the reply. */
    public static String groupReply(String raw, String player) {
        String text=raw.trim();
        if (!player.isEmpty()) {
            String echo="【"+PLAYER_PREFIX+player.trim()+"】";
            if (text.startsWith(echo)) text=text.substring(echo.length()).trim();
        }
        return text.replaceAll("(?m)^[ \\t]*【(?:私聊|群聊|群聊·你在场)】[ \\t]*","").trim();
    }

    private ChatPerspective() {}
}
