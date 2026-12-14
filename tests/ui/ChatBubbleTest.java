package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Looper;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34})
public class ChatBubbleTest {
    private static final int PRIMARY = 0xFFBA7A7A, MAIN = 0xFF2C2525, NOTE = 0xFF7A7070;

    @Test public void defaultUnchangedAndDecorationsAreOnlySpans() {
        String text = "🌙（抬头(望天)）夜深了。(点灯)（未完";
        ChatBubble original = new ChatBubble(PRIMARY, Color.WHITE, Color.WHITE, MAIN, NOTE, 0, 0, false);
        assertSame(text, original.display(text));
        assertEquals(PRIMARY, original.playerFill);
        assertEquals(Color.WHITE, original.playerInk);
        assertEquals(Color.WHITE, original.roleFill);
        assertEquals(MAIN, original.roleInk);
        assertEquals(NOTE, original.narrationInk);
        ChatBubble accent = new ChatBubble(PRIMARY, Color.WHITE, Color.WHITE, MAIN, NOTE, 1, 2, true);
        Spanned result = (Spanned)accent.display(text);
        assertEquals(text, result.toString());
        assertEquals(204, Color.alpha(accent.playerFill));
        assertEquals(204, Color.alpha(accent.roleFill));
        assertEquals(2, result.getSpans(0, result.length(), ForegroundColorSpan.class).length);
        for (int pos = 0; pos < text.length(); pos++) {
            boolean expected = pos >= text.indexOf('（') && pos <= text.indexOf('）')
                    || pos >= text.lastIndexOf('(') && pos <= text.lastIndexOf(')');
            assertEquals(expected, result.getSpans(pos, pos + 1, ForegroundColorSpan.class).length == 1);
        }
        assertSame("（正在输入", accent.display("（正在输入"));
        StringBuilder stress = new StringBuilder();
        for (int i = 0; i < 20000; i++) stress.append("（思考）");
        Spanned many = (Spanned)accent.display(stress.toString());
        assertEquals(stress.toString(), many.toString());
        assertEquals(256, many.getSpans(0, many.length(), ForegroundColorSpan.class).length);
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }

    private static double luminance(int color) {
        return .2126 * linear(Color.red(color)) + .7152 * linear(Color.green(color))
                + .0722 * linear(Color.blue(color));
    }

    @Test public void accentAndDialogueStayReadableWithPhotos() {
        for (boolean dark : new boolean[]{false, true}) {
            for (int tint = 0; tint < 5; tint++) {
                ChatBubble colors = new ChatBubble(dark ? 0xFFC98A8A : PRIMARY,
                        dark ? 0xFF221F20 : Color.WHITE, Color.WHITE,
                        dark ? 0xFFE8E2E0 : MAIN, NOTE, tint, 2, true);
                for (int fill : new int[]{colors.playerFill, colors.roleFill}) {
                    // The darkest possible wallpaper in light mode, and vice versa.
                    int under = dark ? 51 : 0;
                    int backdrop = Color.rgb(Color.red(fill) * 4 / 5 + under,
                            Color.green(fill) * 4 / 5 + under, Color.blue(fill) * 4 / 5 + under);
                    for (int ink : new int[]{colors.playerInk, colors.roleInk, colors.actionInk}) {
                        double ratio = (luminance(ink) + .05) / (luminance(backdrop) + .05);
                        assertTrue((dark ? ratio : 1 / ratio) >= 4.5);
                    }
                }
            }
        }
    }

    private static TextView find(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView)view).getText())) return (TextView)view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView child = find(group.getChildAt(i), text);
                if (child != null) return child;
            }
        }
        return null;
    }

    @Test public void previewApplyStreamAndReset() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ScrollView scroll = new ScrollView(activity);
        LinearLayout page = new LinearLayout(activity);
        page.addView(scroll);
        ChatAppearance appearance = new ChatAppearance(activity, null, scroll, new LinearLayout(activity),
                MAIN, Color.WHITE, () -> {});
        appearance.bubbleDefaults(PRIMARY, Color.WHITE, Color.WHITE, NOTE);
        appearance.show(() -> new AlertDialog.Builder(activity), Collections.emptyMap());
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        View root = dialog.getWindow().getDecorView();
        TextView preview = find(root, "（推开窗）出去走走吗？");
        find(root, "动作与旁白  ·  默认   ▾").performClick();
        ShadowAlertDialog.getLatestAlertDialog().getListView().performItemClick(null, 1, 1);
        assertTrue(preview.getText() instanceof Spanned);
        TextView role = new TextView(activity);
        appearance.bubble(role, "（走近）你好", false, 0);
        assertFalse(role.getText() instanceof Spanned);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        appearance.stream(role, "（走近）你好！");
        assertTrue(role.getText() instanceof Spanned);
        assertEquals("（走近）你好！", role.getText().toString());
        TextView narrator = new TextView(activity);
        appearance.narrator(narrator, "旁白", -2);
        assertNotEquals(NOTE, narrator.getCurrentTextColor());
        appearance.show(() -> new AlertDialog.Builder(activity), Collections.emptyMap());
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        appearance.bubble(role, "（走近）你好！", false, 0);
        assertFalse(role.getText() instanceof Spanned);
        appearance.narrator(narrator, "旁白", -2);
        assertEquals(NOTE, narrator.getCurrentTextColor());
    }
}
