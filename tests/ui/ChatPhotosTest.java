package com.cos.common;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.widget.ImageView;
import java.io.*;
import java.lang.reflect.Field;
import java.util.concurrent.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ChatPhotosTest {
    private static void drain() throws Exception {
        Field io = ChatPhotos.class.getDeclaredField("IO");
        io.setAccessible(true);
        ((ExecutorService)io.get(null)).submit(() -> {}).get(10, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static Bitmap image(ImageView view) {
        return view.getDrawable() == null ? null : ((BitmapDrawable)view.getDrawable()).getBitmap();
    }

    @Test public void photoLifecycle() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ChatPhotos photos = new ChatPhotos(activity, null);
        photos.select("one");
        photos.pick("player");
        int request = shadowOf(activity).getNextStartedActivityForResult().requestCode;
        Bundle saved = new Bundle();
        photos.save(saved);
        photos = new ChatPhotos(activity, saved);
        photos.select("one");
        ImageView view = new ImageView(activity);
        photos.bind("player", view);
        Uri uri = Uri.parse("content://test/photo");
        Bitmap bmp = Bitmap.createBitmap(2048, 1024, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(0xff448833);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out));
        shadowOf(activity.getContentResolver()).registerInputStream(uri, new ByteArrayInputStream(out.toByteArray()));
        assertTrue(photos.result(request, Activity.RESULT_OK, new Intent().setData(uri), () -> {}));
        drain();
        assertNotNull(image(view));
        assertEquals(128, image(view).getWidth());
        assertEquals(128, image(view).getHeight());
        photos.select("two");
        photos.bind("player", view);
        drain();
        assertNull(image(view));
        photos.select("one");
        photos.bind("player", view);
        drain();
        assertNotNull(image(view));
        photos.clear("player");
        drain();
        assertNull(image(view));
        photos.select("two");
        photos.select("one");
        photos.bind("player", view);
        drain();
        assertNull(image(view));
    }

    @Test public void wallpaperSurvivesBadReplacement() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ChatPhotos photos = new ChatPhotos(activity, null);
        photos.select("wall-test");
        ImageView wall = new ImageView(activity);
        photos.bind(ChatPhotos.WALL, wall);
        Uri uri = Uri.parse("content://test/wall");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Bitmap.createBitmap(2048, 1024, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, output);
        for (byte[] bytes : new byte[][]{output.toByteArray(), new byte[]{1,2,3}}) {
            photos.pick(ChatPhotos.WALL);
            int request = shadowOf(activity).getNextStartedActivityForResult().requestCode;
            shadowOf(activity.getContentResolver()).registerInputStream(uri, new ByteArrayInputStream(bytes));
            photos.result(request, Activity.RESULT_OK, new Intent().setData(uri), () -> fail("avatar changed"));
            drain();
            assertNotNull(image(wall));
            assertEquals(1024, image(wall).getWidth());
            assertEquals(512, image(wall).getHeight());
        }
        photos.delete("wall-test");
        photos.select("other");
        photos.select("wall-test");
        photos.bind(ChatPhotos.WALL, wall);
        drain();
        assertNull(image(wall));
    }

    @Test public void avatarIdentity() throws Exception {
        assertEquals("🌙", ChatAppearance.initial("🌙月", false));
        JSONObject line = new JSONObject().put("name","白").put("audience", new JSONArray().put("old"));
        assertTrue(ChatAppearance.matches(line,"old","白"));
        assertFalse(ChatAppearance.matches(line,"new","白"));
        line.put("speakerId","old");
        assertTrue(ChatAppearance.matches(line,"old","改名"));
        line.put("privateTo","private");
        assertFalse(ChatAppearance.matches(line,"old","白"));
        assertTrue(ChatAppearance.matches(line,"private","改名"));
    }
}
