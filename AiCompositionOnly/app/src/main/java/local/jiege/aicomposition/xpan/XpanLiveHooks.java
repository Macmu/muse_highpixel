package local.jiege.aicomposition.xpan;

import android.app.Application;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.media.ExifInterface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import local.jiege.aicomposition.DexSymbolFinder;
import local.jiege.aicomposition.FeaturePrefs;
import org.json.JSONObject;

/**
 * XPan developing live photo ("XPan 显影实况照片"): attaches the 2.5 s negative-to-positive developing
 * animation clip with the camera's own XPan shutter sound to every XPan JPEG via OLiveCreator.
 */
public final class XpanLiveHooks {
    private static final String TAG = "[MuseXpanLive] ";
    private static final String MODE = "xpan";
    private static final String ASSEMBLER = "com.oplus.ocs.ipu.watermark.masterwatermark.MasterWatermarkAssembler";
    private static final String WATERMARK_PARAMS = "watermark.master.params";
    private static final String EXTENDER = "com.oplus.ocs.camera.OplusFileExtenderHelper";
    private static final long REQUEST_MS = 15_000;
    private static final long PLAIN_AFTER_MS = 5_000;
    private static final long MATCH_TIME_MS = 10_000;
    private static final long KEEP_MS = 24 * 3600_000L;
    private static final long XPAN_MARK = 81607524352L;
    private static final int MARK_MODE_SHIFT = 32;
    private static final int MARK_SCAN_BYTES = 256 * 1024;
    private static final Pattern MARK = Pattern.compile("oplus_(\\d+)");
    private static final long WRITE_WAIT_MS = 20_000;
    private static final String PLAIN = ".plain";
    private static final Pattern DATE = Pattern.compile("mDate: (\\d+)");

    private static volatile long requestedAt;
    private static volatile long requestedWall;
    private static volatile long composedFor;
    private static long largestFor;
    private static long largestArea;
    private static final ThreadLocal<Probe> PROBE = new ThreadLocal<>();
    private static final Set<String> IN_PROGRESS = ConcurrentHashMap.newKeySet();
    private static final ScheduledExecutorService WORKER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "MuseXpanLive");
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });

    private static final class Probe {
        Bitmap clean;
        int outputWidth;
        int outputHeight;
        int photoX = -1;
        int photoY = -1;
    }

    private static final class Clean {
        final byte[] jpeg;
        final Rect area;
        final byte[] source;
        final File[] captures;

        Clean(byte[] jpeg, Rect area, byte[] source, File[] captures) {
            this.jpeg = jpeg;
            this.area = area;
            this.source = source;
            this.captures = captures;
        }
    }

    private XpanLiveHooks() {}

    public static void installCamera(ClassLoader loader, DexSymbolFinder.CameraSymbols syms) {
        if (!FeaturePrefs.xpanLiveEnabled()) {
            XposedBridge.log(TAG + "disabled by config; keeping stock XPan capture");
            return;
        }
        try {
            install(loader, syms);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "install failed: " + t);
        }
    }

    private static void install(final ClassLoader loader, DexSymbolFinder.CameraSymbols syms) throws Throwable {
        if (syms.xpanMode == null || syms.modeHeicCodecFormat == null
                || syms.xpanRequestCaptureOrigin == null || syms.storageUpdateQuick == null
                || syms.storageUpdateImage == null) {
            XposedBridge.log(TAG + "missing required symbols; skipping XPan live photo");
            return;
        }

        final Class<?> xpanMode = syms.xpanMode;
        XposedBridge.hookMethod(syms.modeHeicCodecFormat, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (FeaturePrefs.xpanLiveEnabled() && xpanMode.isInstance(param.thisObject)) {
                    param.setResult(null);
                }
            }
        });
        XposedBridge.hookMethod(syms.xpanRequestCaptureOrigin, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!FeaturePrefs.xpanLiveEnabled()) return;
                long request = SystemClock.elapsedRealtime();
                long wall = System.currentTimeMillis();
                requestedAt = request;
                requestedWall = wall;
                WORKER.schedule(() -> markPlain(loader, request, wall), PLAIN_AFTER_MS, TimeUnit.MILLISECONDS);
            }
        });

        final Class<?> assembler = XposedHelpers.findClass(ASSEMBLER, loader);
        Method assemble = null;
        for (Method m : assembler.getDeclaredMethods()) {
            if ("assemble".equals(m.getName()) && m.getParameterTypes().length == 5) assemble = m;
        }
        if (assemble == null) throw new NoSuchMethodException(ASSEMBLER + ".assemble");
        XposedBridge.hookMethod(assemble, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!FeaturePrefs.xpanLiveEnabled()) return;
                long request = requestedAt;
                if (request == 0 || SystemClock.elapsedRealtime() - request > REQUEST_MS) return;
                composedFor = request;
                try {
                    Bitmap clean = origin(assembler, param.args[2]);
                    long area = (long) clean.getWidth() * clean.getHeight();
                    synchronized (XpanLiveHooks.class) {
                        if (largestFor == request && largestArea >= area) return;
                        largestFor = request;
                        largestArea = area;
                    }
                    Probe probe = new Probe();
                    probe.clean = clean;
                    PROBE.set(probe);
                } catch (Throwable error) {
                    XposedBridge.log(TAG + "clean photo unreadable: " + error);
                }
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                Probe probe = PROBE.get();
                if (probe == null) return;
                PROBE.remove();
                if (param.hasThrowable() || probe.outputWidth <= 0 || probe.photoX < 0) return;
                save(loader, probe, requestedWall);
            }
        });
        XposedBridge.hookMethod(XposedHelpers.findMethodExact(assembler, "hardwareBufferAllocate", int.class, int.class, int.class),
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        Probe probe = PROBE.get();
                        if (probe == null || probe.outputWidth > 0) return;
                        probe.outputWidth = (Integer) param.args[0];
                        probe.outputHeight = (Integer) param.args[1];
                    }
                });
        XposedBridge.hookMethod(XposedHelpers.findMethodExact(assembler, "copyBufferToCoord", long.class, long.class, int.class, int.class),
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        Probe probe = PROBE.get();
                        if (probe == null) return;
                        probe.photoX = (Integer) param.args[2];
                        probe.photoY = (Integer) param.args[3];
                    }
                });

        XC_MethodHook written = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || !FeaturePrefs.xpanLiveEnabled()) return;
                try {
                    long now = SystemClock.elapsedRealtime();
                    if (FeaturePrefs.diagLog() && requestedAt != 0 && now - requestedAt < REQUEST_MS) {
                        XposedBridge.log(TAG + "storage callback " + param.method.getName());
                    }
                    schedule(loader, param.args[0]);
                } catch (Throwable error) {
                    XposedBridge.log(TAG + "save callback failed: " + error);
                }
            }
        };
        XposedBridge.hookMethod(syms.storageUpdateQuick, written);
        XposedBridge.hookMethod(syms.storageUpdateImage, written);
        XposedBridge.log(TAG + "installed");
    }

    private static Bitmap origin(Class<?> assembler, Object origin) {
        Bitmap clean;
        if (origin instanceof Bitmap) {
            clean = ((Bitmap) origin).copy(Bitmap.Config.ARGB_8888, false);
        } else {
            long buffer = origin instanceof Long ? (Long) origin : Long.parseLong((String) origin);
            Bitmap view = (Bitmap) XposedHelpers.callStaticMethod(assembler, "hardwareBufferToBitmap8Bit", buffer);
            clean = view == null ? null : view.copy(Bitmap.Config.ARGB_8888, false);
        }
        if (clean == null) throw new IllegalStateException("origin unreadable: " + origin);
        return clean;
    }

    private static File store(Application app) {
        return new File(app.getFilesDir(), "muse/xpan_live");
    }

    private static Application app(ClassLoader loader) {
        return (Application) XposedHelpers.callStaticMethod(
                XposedHelpers.findClass("android.app.ActivityThread", loader), "currentApplication");
    }

    private static void markPlain(ClassLoader loader, long request, long wall) {
        if (composedFor == request) return;
        try {
            File dir = store(app(loader));
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("cannot create " + dir);
            Files.write(new File(dir, wall + PLAIN).toPath(), new byte[0]);
            if (FeaturePrefs.diagLog()) XposedBridge.log(TAG + "capture " + wall + " without watermark");
        } catch (Throwable error) {
            XposedBridge.log(TAG + "plain capture mark failed: " + error);
        }
    }

    private static void save(ClassLoader loader, Probe probe, long wall) {
        Application app = app(loader);
        WORKER.execute(() -> {
            File dir = new File(store(app), Long.toString(wall));
            File tmp = new File(store(app), wall + ".tmp");
            try {
                deleteTree(tmp);
                if (!tmp.mkdirs()) throw new IllegalStateException("cannot create " + tmp);
                try (FileOutputStream out = new FileOutputStream(new File(tmp, "clean.jpg"))) {
                    if (!probe.clean.compress(Bitmap.CompressFormat.JPEG, 97, out)) {
                        throw new IllegalStateException("JPEG encode failed");
                    }
                }
                Matrix landscape = new Matrix();
                landscape.postRotate(270);
                Bitmap source = Bitmap.createBitmap(probe.clean, 0, 0, probe.clean.getWidth(), probe.clean.getHeight(), landscape, false);
                File sourceFile = new File(tmp, "src.jpg");
                try (FileOutputStream out = new FileOutputStream(sourceFile)) {
                    if (!source.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                        throw new IllegalStateException("JPEG encode failed");
                    }
                } finally {
                    source.recycle();
                }
                ExifInterface exif = new ExifInterface(sourceFile.getAbsolutePath());
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, Integer.toString(ExifInterface.ORIENTATION_ROTATE_90));
                exif.saveAttributes();
                JSONObject meta = new JSONObject().put("x", probe.photoX).put("y", probe.photoY)
                        .put("outputWidth", probe.outputWidth).put("outputHeight", probe.outputHeight);
                Files.write(new File(tmp, "meta.json").toPath(), meta.toString().getBytes(StandardCharsets.UTF_8));
                deleteTree(dir);
                if (!tmp.renameTo(dir)) throw new IllegalStateException("cannot publish " + dir);
            } catch (Throwable error) {
                XposedBridge.log(TAG + "saving capture " + wall + " failed: " + error);
            } finally {
                probe.clean.recycle();
            }
        });
    }

    private static void schedule(ClassLoader loader, Object picture) throws Exception {
        if (picture == null) return;
        Application app = app(loader);
        String path = path(app, picture);
        if (path == null) return;
        long takenAt = 0;
        boolean xpanPicture = isXpanJpeg(picture);
        if (xpanPicture) {
            Matcher date = DATE.matcher(picture.toString());
            if (date.find()) takenAt = Long.parseLong(date.group(1));
        }
        if (takenAt == 0) {
            // Some camera builds tag the saved CameraPicture as xpan_mode/jpg instead of xpan/jpeg;
            // fall back to the XPan capture marker in the JPEG itself when a request is recent.
            if (requestedAt == 0 || SystemClock.elapsedRealtime() - requestedAt > REQUEST_MS) return;
            File saved = new File(path);
            if (saved.isFile() && !isXpanPhoto(saved)) return;
            takenAt = requestedWall > 0 ? requestedWall : saved.lastModified();
            if (FeaturePrefs.diagLog()) XposedBridge.log(TAG + "xpan fallback scheduled for " + saved.getName());
        }
        if (!IN_PROGRESS.add(path)) return;
        final long captureTime = takenAt;
        final String filePath = path;
        Runnable job = () -> {
            try {
                attach(app, loader, new File(filePath), captureTime);
            } catch (Throwable error) {
                XposedBridge.log(TAG + "XPAN live photo failed: " + filePath + " -> " + error);
            } finally {
                IN_PROGRESS.remove(filePath);
            }
        };
        // markPlain is scheduled at request+PLAIN_AFTER_MS on the same single-thread executor;
        // delay attach until after it so the watermark-free plain capture is visible.
        long delay = 0;
        if (requestedAt != 0) {
            delay = PLAIN_AFTER_MS + 1_500 - (SystemClock.elapsedRealtime() - requestedAt);
            if (delay > PLAIN_AFTER_MS + 1_500) delay = PLAIN_AFTER_MS + 1_500;
        }
        if (delay > 0) WORKER.schedule(job, delay, TimeUnit.MILLISECONDS);
        else WORKER.execute(job);
    }

    private static String path(Application app, Object picture) throws IllegalAccessException {
        String path = (String) XposedHelpers.getObjectField(picture, "mPath");
        if (path != null) return path;
        for (Field field : picture.getClass().getDeclaredFields()) {
            if (field.getType() != Uri.class) continue;
            field.setAccessible(true);
            Uri uri = (Uri) field.get(picture);
            if (uri == null) continue;
            try (Cursor cursor = app.getContentResolver().query(uri, new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
            } catch (Throwable ignored) {
            }
        }
        // Scoped storage can hide MediaStore._data while updateQuick runs; the CameraPicture still
        // carries mTitle and the file is already renamed into DCIM/Camera by this point.
        Matcher title = Pattern.compile("mTitle: ([^,\\]]+)").matcher(String.valueOf(picture));
        if (title.find()) {
            String name = title.group(1).trim();
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Camera");
            File first = null;
            for (String ext : new String[]{".jpg", ".jpeg", ".heic", ".heif"}) {
                File candidate = new File(dir, name + ext);
                if (first == null) first = candidate;
                if (candidate.isFile()) return candidate.getAbsolutePath();
            }
            if (first != null) return first.getAbsolutePath();
        }
        return null;
    }

    private static boolean isXpanJpeg(Object picture) throws IllegalAccessException {
        boolean xpan = false;
        boolean jpeg = false;
        for (Field field : picture.getClass().getDeclaredFields()) {
            if (field.getType() != String.class || Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            Object value = field.get(picture);
            if (MODE.equals(value)) xpan = true;
            if ("jpeg".equals(value)) jpeg = true;
        }
        return xpan && jpeg;
    }

    private static void attach(Application app, ClassLoader loader, File jpeg, long takenAt) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        for (long until = SystemClock.elapsedRealtime() + WRITE_WAIT_MS; ; Thread.sleep(250)) {
            BitmapFactory.decodeFile(jpeg.getAbsolutePath(), bounds);
            if (bounds.outWidth > 0 || SystemClock.elapsedRealtime() > until) break;
        }
        if (bounds.outWidth <= 0) throw new IllegalStateException("unreadable " + jpeg);
        if (!isXpanPhoto(jpeg)) return;
        Clean clean = cleanPhoto(app, jpeg, bounds.outWidth, bounds.outHeight, takenAt);
        if (clean == null) {
            XposedBridge.log(TAG + "skipped: no clean/plain capture for " + jpeg.getName());
            return;
        }

        File cache = new File(app.getCacheDir(), "muse_xpan_live");
        if (!cache.isDirectory() && !cache.mkdirs()) throw new IllegalStateException("no cache dir " + cache);
        pruneTempCache(cache);
        File silent = File.createTempFile("silent_", ".mp4", cache);
        File video = File.createTempFile("live_", ".mp4", cache);
        File staged = new File(jpeg.getParentFile(), ".live_" + jpeg.getName());
        try {
            int orientation = XpanDevelopingVideo.orientation(jpeg);
            XpanDevelopingVideo.Clip clip = XpanDevelopingVideo.encode(jpeg, bounds.outWidth, bounds.outHeight,
                    clean.jpeg, clean.area, orientation, silent);
            XpanShutterAudio.mux(app, silent, video, clip.rotation);
            XpanLiveExtension.write(video, clip);
            long modified = jpeg.lastModified();
            Files.copy(jpeg.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (clean.source != null) writeSourceImage(app, loader, staged, clean.source);
            writeVideoDisplayRect(app, loader, staged, clip.display);
            Class<?> creatorType = XposedHelpers.findClass("com.oplus.gallery.olive_editor.OLiveCreator", loader);
            Object creator = XposedHelpers.callStaticMethod(creatorType, "create", app, staged.getAbsolutePath());
            if (creator == null) throw new IllegalStateException("OLiveCreator rejected " + staged);
            int result;
            try (FileInputStream input = new FileInputStream(video)) {
                result = (Integer) XposedHelpers.callMethod(creator, "setVideoData", input, clip.coverUs, "video/mp4", "oplus");
            }
            if (result == 6) return;
            if (result != 0) throw new IllegalStateException("OLiveCreator.setVideoData returned " + result);
            Files.move(staged.toPath(), jpeg.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            jpeg.setLastModified(modified);
            MediaScannerConnection.scanFile(app, new String[]{jpeg.getAbsolutePath()}, new String[]{"image/jpeg"}, null);
            if (clean.captures != null) {
                for (File capture : clean.captures) deleteTree(capture);
            }
            XposedBridge.log(TAG + "live photo saved: " + jpeg.getName() + " (" + bounds.outWidth + "x" + bounds.outHeight
                    + "), clip " + clip.width + "x" + clip.height + " " + clip.mime + ", " + video.length() + " bytes");
        } finally {
            Files.deleteIfExists(staged.toPath());
            Files.deleteIfExists(silent.toPath());
            Files.deleteIfExists(video.toPath());
        }
    }

    private static void writeSourceImage(Application app, ClassLoader loader, File file, byte[] clean) {
        Class<?> extender = XposedHelpers.findClass(EXTENDER, loader);
        Object helper = XposedHelpers.callStaticMethod(extender, "creator", app.getContentResolver(), Uri.fromFile(file));
        XposedHelpers.callMethod(helper, "setExtensionData", "src.image", clean);
        XposedHelpers.callMethod(helper, "close");
    }

    private static void writeVideoDisplayRect(Application app, ClassLoader loader, File file, Rect display) {
        Class<?> extender = XposedHelpers.findClass(EXTENDER, loader);
        Object helper = XposedHelpers.callStaticMethod(extender, "creator", app.getContentResolver(), Uri.fromFile(file));
        try {
            byte[] params = (byte[]) XposedHelpers.callMethod(helper, "getExtensionDataByteArray", WATERMARK_PARAMS);
            int rect = videoDisplayRectOffset(params);
            if (rect < 0) return;
            ByteBuffer buffer = ByteBuffer.wrap(params).order(ByteOrder.LITTLE_ENDIAN);
            if (buffer.getFloat(rect + 8) <= buffer.getFloat(rect) || buffer.getFloat(rect + 12) <= buffer.getFloat(rect + 4)) return;
            buffer.putFloat(rect, display.left).putFloat(rect + 4, display.top)
                    .putFloat(rect + 8, display.right).putFloat(rect + 12, display.bottom);
            XposedHelpers.callMethod(helper, "setExtensionData", WATERMARK_PARAMS, params);
        } finally {
            XposedHelpers.callMethod(helper, "close");
        }
    }

    private static int videoDisplayRectOffset(byte[] params) {
        if (params == null) return -1;
        ByteBuffer buffer = ByteBuffer.wrap(params).order(ByteOrder.LITTLE_ENDIAN);
        try {
            int pos = 4 + 64 + 2 + 16 + 128;
            int bitmaps = buffer.getShort(pos);
            pos += 2;
            for (int i = 0; i < bitmaps; i++) {
                int texts = buffer.getInt(pos);
                pos += 4 + Math.max(texts, 0) * (4 + 2 + 512 + 512 + 256 + 2 + 256 + 1) + 16;
                pos += 4 + Math.max(buffer.getInt(pos), 0);
                pos += 4 + Math.max(buffer.getInt(pos), 0);
                pos += 4;
            }
            pos += 16;
            return pos + 16 <= params.length ? pos : -1;
        } catch (IndexOutOfBoundsException malformed) {
            return -1;
        }
    }

    private static Clean cleanPhoto(Application app, File jpeg, int width, int height, long takenAt) throws Exception {
        File[] entries = store(app).listFiles();
        if (entries == null) entries = new File[0];
        long now = System.currentTimeMillis();
        File best = null;
        File plain = null;
        for (File entry : entries) {
            String name = entry.getName();
            boolean isPlain = name.endsWith(PLAIN);
            long at;
            try {
                at = Long.parseLong(isPlain ? name.substring(0, name.length() - PLAIN.length()) : name);
            } catch (NumberFormatException notCapture) {
                if (now - entry.lastModified() > KEEP_MS) deleteTree(entry);
                continue;
            }
            if (now - at > KEEP_MS) {
                deleteTree(entry);
                continue;
            }
            long distance = Math.abs(at - takenAt);
            if (distance > MATCH_TIME_MS) continue;
            if (isPlain) {
                if (plain == null || distance < Math.abs(stamp(plain) - takenAt)) plain = entry;
            } else if (best == null || distance < Math.abs(stamp(best) - takenAt)) {
                best = entry;
            }
        }
        if (best != null) {
            JSONObject meta = new JSONObject(new String(Files.readAllBytes(new File(best, "meta.json").toPath()), StandardCharsets.UTF_8));
            int outputWidth = meta.getInt("outputWidth");
            int outputHeight = meta.getInt("outputHeight");
            float aspect = width / (float) height;
            float outputAspect = outputWidth / (float) outputHeight;
            if (Math.abs(aspect - outputAspect) > aspect * 0.01f) return null;
            File cleanFile = new File(best, "clean.jpg");
            BitmapFactory.Options cleanBounds = new BitmapFactory.Options();
            cleanBounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(cleanFile.getAbsolutePath(), cleanBounds);
            float scale = width / (float) outputWidth;
            int x = meta.getInt("x");
            int y = meta.getInt("y");
            Rect area = new Rect(Math.round(x * scale), Math.round(y * scale),
                    Math.round((x + cleanBounds.outWidth) * scale), Math.round((y + cleanBounds.outHeight) * scale));
            return new Clean(Files.readAllBytes(cleanFile.toPath()), area,
                    Files.readAllBytes(new File(best, "src.jpg").toPath()), new File[]{best});
        }
        if (plain != null) {
            return new Clean(Files.readAllBytes(jpeg.toPath()), new Rect(0, 0, width, height), null, new File[]{plain});
        }
        return null;
    }

    private static void pruneTempCache(File cache) {
        File[] stale = cache.listFiles();
        if (stale == null) return;
        long cutoff = System.currentTimeMillis() - KEEP_MS;
        for (File file : stale) {
            if (file.lastModified() < cutoff) deleteTree(file);
        }
    }

    private static long stamp(File entry) {
        return Long.parseLong(entry.getName().replace(PLAIN, ""));
    }

    private static boolean isXpanPhoto(File jpeg) throws IOException {
        byte[] head = new byte[MARK_SCAN_BYTES];
        int read;
        try (FileInputStream in = new FileInputStream(jpeg)) {
            read = in.read(head);
        }
        Matcher mark = MARK.matcher(new String(head, 0, Math.max(read, 0), StandardCharsets.ISO_8859_1));
        return mark.find() && (Long.parseLong(mark.group(1)) >>> MARK_MODE_SHIFT) == (XPAN_MARK >>> MARK_MODE_SHIFT);
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
