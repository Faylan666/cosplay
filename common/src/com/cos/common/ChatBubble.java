package com.cos.common;

import android.graphics.Color;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;

/** Rendering only. Never store the decorated CharSequence in the message log. */
final class ChatBubble {
    private static final int[] TINTS = {0, 0xFF31BA93, 0xFF4A90E2, 0xFF9A65D5, 0xFFE5853C};
    private static final int[] ALPHAS = {255, 230, 204};

    final int playerFill, playerInk, roleFill, roleInk, narrationInk, actionInk;

    ChatBubble(int primary, int card, int mine, int text, int narrator,
               int tint, int opacity, boolean highlight) {
        boolean dark = Color.green(card) < 128;
        boolean original = tint == 0 && opacity == 0 && !highlight;
        int accent = tint == 0 ? primary : TINTS[tint];
        // Mix with the card before applying opacity so both inks remain legible over a photo.
        playerFill = original ? primary : mix(card, accent, dark ? 4 : 8, ALPHAS[opacity]);
        roleFill = original ? card : mix(card, accent, dark ? 1 : 2, ALPHAS[opacity]);
        playerInk = original ? mine : text;
        roleInk = text;
        actionInk = !highlight ? 0 : dark ? 0xFFFFDC9C : 0xFF003257;
        narrationInk = highlight ? actionInk : narrator;
    }

    private static int mix(int base, int tint, int weight, int alpha) {
        return Color.argb(alpha,
                (Color.red(base) * (24 - weight) + Color.red(tint) * weight) / 24,
                (Color.green(base) * (24 - weight) + Color.green(tint) * weight) / 24,
                (Color.blue(base) * (24 - weight) + Color.blue(tint) * weight) / 24);
    }

    CharSequence display(String content) {
        if (actionInk == 0) return content;
        SpannableString result = null;
        int start = 0, depth = 0, spans = 0;
        // Only complete pairs get a span. Cap span work for very long streamed replies.
        for (int i = 0; i < content.length() && spans < 256; i++) {
            char ch = content.charAt(i);
            if (ch == '(' || ch == '（') {
                if (depth++ == 0) start = i;
            } else if ((ch == ')' || ch == '）') && depth > 0 && --depth == 0) {
                if (result == null) result = new SpannableString(content);
                result.setSpan(new ForegroundColorSpan(actionInk), start, i + 1,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                spans++;
            }
        }
        return result == null ? content : result;
    }
}
