package com.cos.common;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ImageView;
import android.widget.Toast;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.Executor;

/** Each archive has a private directory. Only normalized, downsampled pixels are retained. */
final class ChatPhotos {
    static final String WALL = "wall";
    private static final int PICK = 8203;
    private static final Executor IO = Executors.newSingleThreadExecutor();
    private final Activity activity;
    private final Map<String, Photo> photos = new HashMap<>();
    private String archive, pendingArchive, pendingKey;

    ChatPhotos(Activity activity, Bundle state) {
        this.activity = activity;
        if (state != null) {
            pendingArchive = state.getString("photoArchive");
            pendingKey = state.getString("photoKey");
        }
    }

    void save(Bundle state) {
        state.putString("photoArchive", pendingArchive);
        state.putString("photoKey", pendingKey);
    }

    static String safeId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private File folder(String id) {
        return new File(activity.getNoBackupFilesDir(), "chat-" + safeId(id));
    }

    void select(String id) {
        if (id.equals(archive)) return;
        archive = id;
        photos.clear();
    }

    void delete(String id) {
        File dir = folder(id);
        IO.execute(() -> {
            File[] files = dir.listFiles();
            if (files != null) for (File file : files) file.delete();
            dir.delete();
        });
    }

    private static final class Photo {
        Bitmap bitmap;
        final Set<ImageView> views = Collections.newSetFromMap(new WeakHashMap<ImageView, Boolean>());
        void update(Bitmap image) {
            bitmap = image;
            for (ImageView view : views) view.setImageBitmap(image);
        }
    }

    void bind(String key, ImageView view) {
        Photo current = photos.get(key);
        if (current == null) {
            Photo photo = new Photo();
            photos.put(key, photo);
            current = photo;
            File file = new File(folder(archive), safeId(key));
            IO.execute(() -> {
                if (!file.isFile()) return;
                try {
                    Bitmap image = BitmapFactory.decodeFile(file.getPath());
                    activity.runOnUiThread(() -> {
                        if (photos.get(key) == photo) photo.update(image);
                    });
                } catch (OutOfMemoryError ignored) { /* Keep the text fallback. */ }
            });
        }
        current.views.add(view);
        view.setImageBitmap(current.bitmap);
    }

    void clear(String key) {
        File target = new File(folder(archive), safeId(key));
        Photo photo = photos.remove(key);
        if (photo != null) {
            Photo replacement = new Photo();
            replacement.views.addAll(photo.views);
            replacement.update(null);
            photos.put(key, replacement);
        }
        IO.execute(() -> target.delete());
    }

    void pick(String key) {
        pendingArchive = archive;
        pendingKey = key;
        try {
            activity.startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK);
        } catch (RuntimeException unavailable) {
            pendingArchive = pendingKey = null;
            toast("无法打开图片选择器");
        }
    }

    boolean result(int request, int result, Intent data, Runnable avatarSelected) {
        if (request != PICK) return false;
        String id = pendingArchive, key = pendingKey;
        pendingArchive = pendingKey = null;
        Uri uri = data == null ? null : data.getData();
        if (result != Activity.RESULT_OK || id == null || key == null || uri == null) return true;
        if (!"content".equals(uri.getScheme()) || !id.equals(archive)) {
            toast("无法读取图片或存档已切换");
            return true;
        }
        File dir = folder(id);
        Photo pending = photos.get(key);
        if (pending == null) photos.put(key, pending = new Photo());
        Photo target = pending;
        IO.execute(() -> {
            try {
                Bitmap image = importPhoto(uri, dir, key);
                activity.runOnUiThread(() -> {
                    if (activity.isDestroyed() || !id.equals(archive)) return;
                    if (photos.get(key) != target) return;
                    target.update(image);
                    if (!WALL.equals(key)) avatarSelected.run();
                    toast("图片已保存到当前存档");
                });
            } catch (Exception | OutOfMemoryError error) {
                activity.runOnUiThread(() -> toast("图片无法读取或过大，请换一张 32 MB 以内的图片"));
            }
        });
        return true;
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }

    static int sample(int width, int height, int limit) throws IOException {
        if (width <= 0 || height <= 0 || width > 65535 || height > 65535) throw new IOException();
        int factor = 1;
        while (Math.max(width, height) > limit * factor) factor *= 2;
        return factor;
    }

    private Bitmap importPhoto(Uri uri, File dir, String key) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException();
        File tmp = File.createTempFile("pick", ".tmp", dir);
        try {
            try (InputStream source = activity.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(tmp)) {
                if (source == null) throw new IOException();
                byte[] buffer = new byte[16384];
                int count, total = 0;
                while ((count = source.read(buffer)) != -1) {
                    if ((total += count) > 32 * 1024 * 1024) throw new IOException();
                    out.write(buffer, 0, count);
                }
            }
            String path = tmp.getPath();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, options);
            boolean wall = WALL.equals(key);
            options.inSampleSize = sample(options.outWidth, options.outHeight, wall ? 1920 : 384);
            options.inJustDecodeBounds = false;
            Bitmap image = BitmapFactory.decodeFile(path, options);
            if (image == null) throw new IOException();
            int orientation = 1;
            try {
                orientation = new ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
            } catch (IOException ignored) { /* No EXIF in many PNG files. */ }
            Matrix transform = new Matrix();
            if (orientation == 3 || orientation == 4) transform.setRotate(180);
            if (orientation == 5 || orientation == 6) transform.setRotate(90);
            if (orientation == 7 || orientation == 8) transform.setRotate(-90);
            if (orientation == 2 || orientation == 4 || orientation == 5 || orientation == 7)
                transform.postScale(-1, 1);
            int w = image.getWidth(), h = image.getHeight();
            int side = Math.min(w, h);
            image = Bitmap.createBitmap(image, wall ? 0 : (w - side) / 2, wall ? 0 : (h - side) / 2,
                    wall ? w : side, wall ? h : side, transform, true);
            try (OutputStream out = new FileOutputStream(tmp)) {
                if (!image.compress(Bitmap.CompressFormat.JPEG, 90, out)) throw new IOException();
            }
            if (!tmp.renameTo(new File(dir, safeId(key)))) throw new IOException();
            return image;
        } finally {
            tmp.delete();
        }
    }
}
