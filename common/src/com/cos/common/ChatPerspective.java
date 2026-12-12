package com.cos.common;

public final class ChatPerspective {
    public static final String PLAYER_PREFIX = "玩家：";

    public static final String ROLE_RULES =
            "\n【回复视角】\n"
            + "历史中「玩家：」后面的内容是玩家自己的话或动作。回复时，以当前发言角色为视角。"
            + "无论是台词还是括号内的动作，「我」都指这段正在发言的角色。"
            + "对玩家用「你」或玩家的名字；括号里写角色自己的动作时可以直接省略主语。\n"
            + "由玩家决定自己说什么、做什么。可以邀请或等待玩家行动，只有玩家明确做过的动作才可写成已发生。"
            + "历史里的人称如果混在一起，按发言者标签区分，不沿用错位的视角。\n";

    public static final String NARRATION_RULES =
            "旁白用第三人称，写清动作是谁做的，可以用角色名或玩家名。旁白不以「我」称呼任何参与者。\n";

    public static String pace(int mode) {
        String rule = mode == 0 ? "只回应眼前的话和动作，等玩家推动剧情，不主动跳时间或换场景。"
                : mode == 2 ? "角色可以主动提出计划、引入新事件，在需要玩家做决定时停下。"
                : "角色可以自然行动和提出邀请，给玩家留出回应空间。";
        return "【剧情推进】" + rule + "不要替玩家说话、作决定或设定内心感受。计划、意向和准备都不代表完成。"
                + "例如玩家说饿了，可以问想吃什么，不能直接写玩家吃完饭。旁白和客串角色也遵守这些限制。\n";
    }

    private ChatPerspective() {}
}
