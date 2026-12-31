package com.cos.common;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

/** One palette per activity. Only the wallpaper is sampled, never the window or its text. */
public final class GlassTheme {
    static final String[] STYLES = {"自适应玻璃", "液态玻璃", "柔雾玻璃", "经典模式"};
    static final String[] COLORS = {"樱花粉", "冰川蓝", "藤萝紫", "松石绿", "暖杏橙"};
    private static final int[] DAY = {0xffa33f68, 0xff275ead, 0xff6843ab, 0xff106c63, 0xffa44721};
    private static final int[] NIGHT = {0xffffadc9, 0xff9ecaff, 0xffcdb5ff, 0xff80e2cc, 0xffffbd91};

    private final float density;
    final int mode, color;
    final boolean dark;
    public final int accent, page, ink, muted, card, field;
    private final int secondary;
    private View root;
    private final Sky sky = new Sky();
    private final java.util.List<View> panels = new java.util.ArrayList<>();

    public GlassTheme(Context context, SharedPreferences prefs, boolean group) {
        this(context, prefs.getBoolean("darkMode", false), index(prefs, "glassMode", STYLES.length, 0),
                index(prefs, "themeColor", COLORS.length, group ? 1 : 0));
    }

    static int index(SharedPreferences prefs, String key, int size, int fallback) {
        int value = prefs.getInt(key, fallback);
        return value >= 0 && value < size ? value : fallback;
    }

    GlassTheme(Context context, boolean dark, int mode, int color) {
        this.density = context.getResources().getDisplayMetrics().density;
        this.mode = mode;
        this.color = color;
        this.dark = dark;
        accent = (dark ? NIGHT : DAY)[color];
        secondary = (dark ? NIGHT : DAY)[new int[]{2,3,1,1,0}[color]];
        page = blend(dark ? 0xff10121a : 0xfffcfbff, accent, dark ? .055f : .07f);
        ink = dark ? 0xfff5f5ff : 0xff191b2a;
        muted = dark ? 0xffc0c5d6 : 0xff494e65;
        card = dark ? 0xff232633 : 0xffffffff;
        field = blend(card, accent, dark ? .09f : .06f);
    }

    public boolean active() { return mode != 3; }
    int dp(float n) { return Math.round(n * density); }
    static int alpha(int color, int a) { return (color & 0xffffff) | (a << 24); }
    public static int blend(int a, int b, float f) {
        return Color.rgb(Math.round(Color.red(a)*(1-f) + Color.red(b)*f),
                Math.round(Color.green(a)*(1-f) + Color.green(b)*f),
                Math.round(Color.blue(a)*(1-f) + Color.blue(b)*f));
    }

    GradientDrawable pill(int fill, int radius) {
        GradientDrawable result = new GradientDrawable();
        result.setCornerRadius(dp(radius));
        result.setColor(fill);
        return result;
    }

    Drawable tap(Drawable base, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(alpha(accent, 52)), base, pill(Color.WHITE, radius));
    }

    // A full-resolution background plus one small, filtered backdrop shared by the fixed panels.
    private final class Sky extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF target = new RectF();
        private Bitmap photo, frost;
        private int strength;
        private Shader first, second, glow;

        @Override protected void onBoundsChange(Rect b) {
            float w = b.width(), h = b.height();
            if (w <= 0 || h <= 0) return;
            float radius = Math.max(w, h) * .7f;
            first = new RadialGradient(w*.06f, h*.12f, radius, alpha(accent, dark ? 56 : 54),
                    alpha(accent, 0), Shader.TileMode.CLAMP);
            second = new RadialGradient(w*.94f, h*.52f, radius, alpha(secondary, mode == 1 ? 78 : 52),
                    alpha(secondary, 0), Shader.TileMode.CLAMP);
            glow = new RadialGradient(w*.2f, h*.82f,radius*.68f,alpha(accent,mode == 1 ? 54 : 34),
                    alpha(accent,0),Shader.TileMode.CLAMP);
            if (photo != null) {
                float scale = Math.max(w / photo.getWidth(), h / photo.getHeight());
                float x = (w - photo.getWidth()*scale)/2, y = (h - photo.getHeight()*scale)/2;
                target.set(x, y, w-x, h-y);
            }
            float scale = (mode == 2 ? 38 : mode == 1 ? 112 : 72) / Math.max(w,h);
            frost = Bitmap.createBitmap(Math.max(1,Math.round(w*scale)), Math.max(1,Math.round(h*scale)),
                    Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(frost);
            c.scale(frost.getWidth()/w, frost.getHeight()/h);
            draw(c);
            for (View panel : panels) panel.invalidate();
        }

        @Override public void draw(Canvas c) {
            paint.setColor(page);
            c.drawRect(getBounds(), paint);
            paint.setShader(first);
            c.drawRect(getBounds(), paint);
            paint.setShader(glow);
            c.drawRect(getBounds(),paint);
            paint.setShader(second);
            c.drawRect(getBounds(), paint);
            paint.setShader(null);
            if (photo != null) {
                paint.setAlpha(strength);
                c.drawBitmap(photo, null, target, paint);
                paint.setAlpha(255);
            }
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    // A bright photo under light text (or the reverse) needs a denser backing.
    int opacity = 178;
    void wallpaper(Bitmap image, float amount) {
        if (!active() || (sky.photo == image && sky.strength == Math.round(255*amount))) return;
        sky.photo = image;
        sky.strength = Math.round(255*amount);
        opacity = mode == 1 ? 120 : mode == 2 ? 220 : 178;
        if (mode == 0 && image != null) {
            int light = 0;
            for (int y = 1; y < 16; y += 2) for (int x = 1; x < 16; x += 2) {
                int rgb = image.getPixel(image.getWidth()*x/16, image.getHeight()*y/16);
                light += (Color.red(rgb)*3 + Color.green(rgb)*6 + Color.blue(rgb))/10;
            }
            int conflict = dark ? light/64 : 255 - light/64;
            opacity = 144 + conflict * 78 / 255;
        }
        sky.onBoundsChange(sky.getBounds());
        sky.invalidateSelf();
        for (View panel : panels) panel.invalidate();
    }

    // Slight magnification, directional gloss and a narrow, two-tone rim.
    private final class Panel extends Drawable {
        private final View host;
        private final float radius;
        private final RectF rect = new RectF(), texture = new RectF();
        private final Path clip = new Path();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final int[] pos = new int[2], origin = new int[2];
        private Shader edge, shine;
        private final Shader glint = new RadialGradient(0,0,dp(72),0x60ffffff,0x00ffffff,Shader.TileMode.CLAMP);
        private final Matrix matrix = new Matrix();
        private final android.animation.ValueAnimator fade = android.animation.ValueAnimator.ofFloat(1,0);
        private float gleam;
        private void follow(View button) {
            if (mode == 2) return;
            button.setOnTouchListener((v, event) -> {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                    if (fade.isRunning()) fade.cancel();
                    gleam = 1;
                    matrix.setTranslate(v.getLeft()+event.getX(),v.getTop()+event.getY());
                    glint.setLocalMatrix(matrix);
                    invalidateSelf();
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    fade.start();
                }
                // The original view handles clicks, long press, cursor movement and scrolling.
                return false;
            });
        }
        Panel(View host, int radius) {
            this.host = host;
            this.radius = dp(radius);
            fade.setDuration(340);
            fade.addUpdateListener(a -> {
                gleam = (float)a.getAnimatedValue();
                invalidateSelf();
            });
        }
        @Override protected void onBoundsChange(Rect b) {
            if (b.isEmpty()) return;
            rect.set(b);
            rect.inset(density*.55f,density*.55f);
            clip.reset();
            clip.addRoundRect(rect,radius,radius,Path.Direction.CW);
            int pearl = dark ? 0x75ffffff : 0xf5ffffff;
            edge = new LinearGradient(0,0,b.width(),b.height(), new int[]{pearl,alpha(accent,38),
                    alpha(accent,12),pearl}, null, Shader.TileMode.CLAMP);
            shine = new LinearGradient(0,0,0,b.height(), dark ? 0x12ffffff : 0x54ffffff,
                    0x00ffffff, Shader.TileMode.CLAMP);
        }
        @Override public void draw(Canvas c) {
            if (rect.isEmpty()) return;
            c.save();
            c.clipPath(clip);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            if (sky.frost != null) {
                host.getLocationInWindow(pos);
                root.getLocationInWindow(origin);
                texture.set(sky.getBounds());
                texture.offset(origin[0]-pos[0],origin[1]-pos[1]);
                c.save();
                float zoom = mode == 1 ? 1.13f : 1.04f;
                c.scale(zoom,zoom,rect.centerX(),rect.centerY());
                paint.setAlpha(255);
                c.drawBitmap(sky.frost,null,texture,paint);
                c.restore();
            }
            paint.setColor(alpha(card, opacity));
            c.drawRect(rect,paint);
            paint.setColor(Color.WHITE);
            paint.setShader(shine);
            c.drawRect(rect,paint);
            if (gleam > 0) {
                paint.setShader(glint);
                paint.setAlpha((int)(gleam * (dark ? 104 : 240)));
                c.drawRect(rect,paint);
                paint.setAlpha(255);
            }
            c.restore();
            paint.setShader(edge);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(density);
            c.drawRoundRect(rect,radius,radius,paint);
        }
        @Override public void getOutline(Outline outline) { outline.setRoundRect(getBounds(),radius); }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private void panel(View v, int radius, int side, int top, int bottom) {
        panels.add(v);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams)v.getLayoutParams();
        lp.setMargins(dp(side),dp(top),dp(side),dp(bottom));
        v.setLayoutParams(lp);
        Panel surface = new Panel(v,radius);
        v.setBackground(surface);
        if (v instanceof LinearLayout) {
            LinearLayout row = (LinearLayout)v;
            for (int i=0;i<row.getChildCount();i++) surface.follow(row.getChildAt(i));
        }
        v.setElevation(dp(3));
    }

    private View.OnLayoutChangeListener titleResize;

    // Leave the archive name visible when a narrow window cannot fit the app prefix.
    public void title(TextView view, String app, String name) {
        String full = name.isEmpty() ? app : app + " · " + name;
        view.setContentDescription(full + "，点按查找聊天，长按查看收藏");
        if (titleResize != null) view.removeOnLayoutChangeListener(titleResize);
        if (!active() || name.isEmpty()) {
            view.setText(full);
            return;
        }
        Runnable fit = () -> {
            int space = view.getWidth() - view.getCompoundPaddingLeft() - view.getCompoundPaddingRight();
            String text = space > 0 && view.getPaint().measureText(full) > space ? name : full;
            if (!text.contentEquals(view.getText())) view.setText(text);
        };
        titleResize = (v,l,t,r,b,ol,ot,or,ob) -> fit.run();
        view.addOnLayoutChangeListener(titleResize);
        fit.run();
    }

    public void mount(LinearLayout root, LinearLayout bar, TextView cast, View divider, View bottom,
                      LinearLayout composer, EditText input, ImageButton send) {
        if (!active()) return;
        this.root = root;
        root.setBackground(sky);
        root.setClipChildren(false);
        divider.setBackgroundColor(Color.TRANSPARENT);
        bottom.setBackgroundColor(Color.TRANSPARENT);
        bar.setPadding(dp(13),dp(4),dp(6),dp(4));
        panel(bar, 25, 10, 9, cast == null ? 4 : 0);
        for (int i = 1; i < bar.getChildCount(); i++) {
            TextView action = (TextView)bar.getChildAt(i);
            action.setTextSize(11);
            action.setSingleLine(true);
            action.setEllipsize(android.text.TextUtils.TruncateAt.END);
            action.setMaxWidth(dp(57));
            action.setTextColor(accent);
            action.setGravity(Gravity.CENTER);
            action.setPadding(dp(2),dp(4),dp(2),dp(4));
            action.setMinWidth(dp(48));
            action.setMinHeight(dp(48));
            action.setCompoundDrawablePadding(dp(3));
            action.setCompoundDrawables(null,new NavIcon(action.getText().toString(),accent,dp(20)),null,null);
            action.setBackground(tap(null,16));
        }
        if (cast != null) {
            panel(cast,13,21,5,1);
            cast.setPadding(dp(12),dp(4),dp(12),dp(4));
        }
        panel(composer,28,10,4,10);
        composer.setPadding(dp(6),dp(6),dp(6),dp(6));
        composer.setGravity(Gravity.CENTER_VERTICAL);
        input.setBackground(pill(alpha(field,155),23));
        input.setMinimumHeight(Math.max(input.getMinimumHeight(), dp(46)));
        input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        input.setPadding(dp(15),dp(10),dp(13),dp(10));
        send.setBackground(new RippleDrawable(ColorStateList.valueOf(0x66ffffff),
                finish(accent,24,true),pill(Color.WHITE,24)));
        send.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        send.setElevation(dp(2));
    }

    GradientDrawable finish(int color, int radius, boolean solid) {
        int amount = solid ? Color.alpha(color) : (opacity+18) * Color.alpha(color) / 255;
        int top = alpha(blend(color,Color.WHITE,dark ? .06f : .04f),amount);
        int base = alpha(blend(color,accent,solid ? .03f : .055f),amount);
        GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{top,base});
        surface.setCornerRadius(dp(radius));
        surface.setStroke(Math.max(1,dp(.8f)), dark ? 0x35ffffff : 0xc0ffffff);
        return surface;
    }

    void dialog(AlertDialog dialog) {
        Window window = dialog.getWindow();
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{alpha(blend(page,accent,.085f),250),alpha(page,245),alpha(blend(page,secondary,.045f),250)});
        glass.setCornerRadius(dp(26));
        glass.setStroke(Math.max(1,dp(1)),dark ? 0x47ffffff : 0xddffffff);
        window.setBackgroundDrawable(new InsetDrawable(glass,dp(12)));
        window.setDimAmount(dark ? .52f : .28f);
        for (int i = -1; i >= -3; i--) {
            Button b = dialog.getButton(i);
            if (b != null) b.setTextColor(accent);
        }
        ListView list = dialog.getListView();
        if (list != null) {
            list.setDivider(new ColorDrawable(alpha(accent,30)));
            list.setDividerHeight(Math.max(1,dp(.65f)));
            list.setSelector(tap(pill(alpha(card,30),14),14));
        }
        View content = dialog.findViewById(android.R.id.custom);
        if (content != null) controls(content);
    }

    private void controls(View view) {
        if (view instanceof CompoundButton) {
            ((CompoundButton)view).setButtonTintList(new ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked},new int[0]},new int[]{accent,muted}));
            ((CompoundButton)view).setTextColor(ink);
        } else if (view instanceof Button) {
            // Protocol tabs already carry a selected/unselected style in the current theme.
            if (view.getTag() instanceof ModelProtocol) return;
            Button button = (Button)view;
            button.setBackgroundTintList(null);
            button.setBackground(new InsetDrawable(tap(pill(alpha(accent,dark ? 34 : 21),14),14),0,dp(3),0,dp(3)));
            button.setPadding(dp(12),dp(8),dp(12),dp(8));
            button.setMinHeight(dp(48));
            button.setTextColor(accent);
            button.setStateListAnimator(null);
            button.setElevation(0);
        } else if (view instanceof EditText) {
            EditText input = (EditText)view;
            input.setTextColor(ink);
            input.setHintTextColor(muted);
            input.setBackground(pill(field,13));
            input.setMinimumHeight(Math.max(input.getMinimumHeight(), dp(46)));
            input.setPadding(dp(12),dp(10),dp(12),dp(10));
        } else if (view instanceof ViewGroup && !(view instanceof AdapterView)) {
            ViewGroup children = (ViewGroup)view;
            for (int i=0;i<children.getChildCount();i++) controls(children.getChildAt(i));
        }
    }

    public void arrive(LinearLayout list) {
        if (!active() || list.getChildCount() == 0) return;
        View v = list.getChildAt(list.getChildCount()-1);
        v.setTranslationY(dp(7));
        v.setAlpha(.45f);
        v.animate().alpha(1).translationY(0).setDuration(175).start();
    }
}
