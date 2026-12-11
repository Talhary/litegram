package com.litegram.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ImageLoader {
    private static final int MAX_DIM = 1080;
    private final LruCache<String, Bitmap> memCache;
    private final File diskDir;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());

    public ImageLoader(Context ctx) {
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        int cacheKb = Math.max(4096, maxKb / 8);
        memCache = new LruCache<String, Bitmap>(cacheKb) {
            @Override
            protected int sizeOf(String key, Bitmap bmp) {
                return bmp.getByteCount() / 1024;
            }
        };
        diskDir = new File(ctx.getCacheDir(), "img");
        if (!diskDir.exists()) diskDir.mkdirs();
    }

    public void load(final String url, final ImageView target, final int maxPx) {
        if (url == null || url.isEmpty()) {
            target.setTag(null);
            target.setImageBitmap(null);
            return;
        }
        final String key = url + "#" + maxPx;
        target.setTag(key);

        Bitmap cached = memCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }

        target.setImageBitmap(null);
        pool.execute(() -> {
            Bitmap bmp = loadFromDiskOrNet(url, maxPx > 0 ? maxPx : MAX_DIM);
            if (bmp != null) {
                memCache.put(key, bmp);
                main.post(() -> {
                    if (key.equals(target.getTag())) {
                        target.setImageBitmap(bmp);
                    }
                });
            }
        });
    }

    public void preload(final String url, final int maxPx) {
        if (url == null || url.isEmpty()) return;
        final String key = url + "#" + maxPx;
        if (memCache.get(key) != null) return;
        pool.execute(() -> {
            if (memCache.get(key) != null) return;
            Bitmap bmp = loadFromDiskOrNet(url, maxPx > 0 ? maxPx : MAX_DIM);
            if (bmp != null) {
                memCache.put(key, bmp);
            }
        });
    }

    private Bitmap loadFromDiskOrNet(String url, int maxPx) {
        try {
            File f = new File(diskDir, hash(url));
            byte[] data;
            if (f.exists() && f.length() > 0) {
                data = readFile(f);
            } else {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(10000);
                c.setRequestProperty("User-Agent", IgApi.USER_AGENT);
                if (c.getResponseCode() != 200) {
                    c.disconnect();
                    return null;
                }
                data = readStream(c.getInputStream());
                c.disconnect();
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    fos.write(data);
                } catch (Exception ignored) {
                }
            }
            return decodeSampled(data, maxPx);
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap decodeSampled(byte[] data, int maxPx) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int sample = 1;
        while (o.outWidth / sample > maxPx || o.outHeight / sample > maxPx) {
            sample *= 2;
        }
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }

    private static byte[] readFile(File f) throws Exception {
        try (InputStream is = new java.io.FileInputStream(f)) {
            return readStream(is);
        }
    }

    private static byte[] readStream(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(32);
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
