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

    private ChatPerspective() {}
}
