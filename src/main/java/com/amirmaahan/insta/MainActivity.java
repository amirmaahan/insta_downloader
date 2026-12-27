package com.amirmaahan.insta;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.*;
import android.webkit.*;
import android.widget.*;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

public class MainActivity extends Activity {
    private WebView ui, browser;
    private LinearLayout overlay;
    private boolean ready, updating, loaded;
    private final java.util.concurrent.ExecutorService thumbPool =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile boolean appBusy, appCancelled;
    private String shared;
    private final ConcurrentHashMap<String, String> thumbs = new ConcurrentHashMap<>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFF833AB4);
        FrameLayout root = new FrameLayout(this);
        ui = new WebView(this);
        ui.setBackgroundColor(0xFF0D0820);
        ui.getSettings().setJavaScriptEnabled(true);
        ui.getSettings().setDomStorageEnabled(true);
        ui.addJavascriptInterface(new Bridge(), "App");
        ui.setWebViewClient(new WebViewClient() {
            public void onPageFinished(WebView v, String u) { loaded = true; refresh(); }
        });
        root.addView(ui);

        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setBackgroundColor(0xFFFFFFFF);
        browser = new WebView(this);
        browser.getSettings().setJavaScriptEnabled(true);
        browser.getSettings().setDomStorageEnabled(true);
        browser.setWebViewClient(new WebViewClient());
        overlay.addView(browser, new LinearLayout.LayoutParams(-1, 0, 1));
        Button get = new Button(this);
        get.setText("دانلود این ویدیو");
        get.setOnClickListener(v -> {
            String u = browser.getUrl();
            overlay.setVisibility(8);
            start(u);
            js("tab(0)");
        });
        overlay.addView(get);
        overlay.setVisibility(8);
        root.addView(overlay);
        setContentView(root);

        read(getIntent());
        ui.loadUrl("file:///android_asset/index.html");

        if (Build.VERSION.SDK_INT <= 29)
            requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE"}, 1);
        else if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
        DownloadService.listener = this::render;

        new Thread(() -> {
            try {
                YoutubeDL.getInstance().init(getApplicationContext());
                runOnUiThread(() -> { ready = true; say("آماده است."); refresh(); });
            } catch (Exception e) {
                say("خطا در آماده‌سازی: " + e.getMessage());
            }
        }).start();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        read(intent);
        overlay.setVisibility(8);
        js("tab(0)");
        refresh();
    }

    @Override
    public void onBackPressed() {
        if (overlay.getVisibility() == 0) {
            if (browser.canGoBack()) browser.goBack();
            else js("goBack()");
            return;
        }
        // اول در HTML یک قدم عقب برو؛ در صفحهٔ اصلی برنامه بسته نمی‌شود و به پس‌زمینه می‌رود
        ui.evaluateJavascript("window.goBack?goBack():false", handled -> {
            if (!"true".equals(handled)) moveTaskToBack(true);
        });
    }

    private void read(Intent intent) {
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null) return;
        for (String part : text.split("\\s+"))
            if (part.startsWith("https://")) shared = part;
    }

    private void refresh() {
        if (!loaded) return;
        js("dl.disabled=" + !ready);
        if (ready) js("msg.textContent='آماده است.'");
        if (ready && shared != null) {
            js("setUrl(" + JSONObject.quote(shared) + ")");
            shared = null;
        }
        render();
    }

    private void render() {
        runOnUiThread(() -> {
            if (loaded) js("window.svc&&svc(" + DownloadService.running + "," + DownloadService.progress
                    + "," + JSONObject.quote(DownloadService.message) + "," + DownloadService.waiting() + ")");
        });
    }

    @Override
    protected void onDestroy() {
        DownloadService.listener = null;
        thumbPool.shutdownNow();
        super.onDestroy();
    }

    private void js(String code) {
        runOnUiThread(() -> ui.evaluateJavascript(code, null));
    }

    private void say(String text) {
        js("msg.textContent=" + JSONObject.quote(text));
    }

    private File folder() {
        return DownloadService.folder();
    }

    private void start(String url) { start(url, false); }

    private void start(String url, boolean audio) {
        if (!ready || updating) { say("کمی صبر کنید."); return; }
        if (url == null || !(url.startsWith("https://www.instagram.com/")
                || url.startsWith("https://instagram.com/"))) {
            say("لینک درست اینستاگرام را وارد کنید.");
            return;
        }
        DownloadService.add(this, url, audio);
        js("setUrl('')");
    }

    private static final String ADS = "https://parmisstore.pages.dev/";

    private File adsDir() {
        File dir = new File(getFilesDir(), "ads");
        dir.mkdirs();
        return dir;
    }

    private static final String ADS_API = "https://parmis-api.parmis-afg.workers.dev/products";
    private static final java.util.regex.Pattern BAD = java.util.regex.Pattern.compile("اعتیاد");
    private static final java.util.regex.Pattern ADULT = java.util.regex.Pattern.compile(
            "زناشویی|لباس خواب|کاندو?م|تاخیری|تأخیری|جنسی|(^|\\s)(آلت|واژن)|وا\\.ژ|سینه|باسن|شورت|سوتین|تنگ کننده|بیکنی|نواحی خصوصی");

    private synchronized void syncAds() {
        try {
            File temp = new File(adsDir(), "api.tmp");
            save(ADS_API, temp);
            JSONArray products = new JSONObject(new String(bytes(temp), "UTF-8")).getJSONArray("products");
            temp.delete();
            JSONArray ready = new JSONArray();
            for (int i = 0; i < products.length(); i++) {
                try {
                    JSONObject p = products.getJSONObject(i);
                    Object active = p.opt("is_active");
                    if (Boolean.FALSE.equals(active) || Integer.valueOf(0).equals(active)) continue;
                    String title = p.optString("name").trim();
                    String all = title + " " + p.optString("category") + p.optString("categories");
                    String path = imagePath(p);
                    if (title.isEmpty() || path.isEmpty() || BAD.matcher(all).find()) continue;
                    String address = new java.net.URL(new java.net.URL(ADS), path).toString().replace(" ", "%20");
                    String name = "img" + Integer.toHexString(address.hashCode());
                    File image = new File(adsDir(), name);
                    if (!image.exists()) {
                        File part = new File(adsDir(), name + ".tmp");
                        save(address, part);
                        part.renameTo(image);
                    }
                    ready.put(new JSONObject().put("title", title)
                            .put("desc", p.isNull("description") ? "" : p.optString("description").trim())
                            .put("image", name).put("adult", ADULT.matcher(all).find()));
                    // تبلیغ‌ها منتظر پایان همهٔ دانلودها نمی‌مانند
                    if (ready.length() == 6) publishAds(ready);
                } catch (Exception ignored) { }
            }
            if (ready.length() > 0) publishAds(ready);
        } catch (Exception ignored) {
            // بدون انترنت، تبلیغ‌های ذخیره‌شدهٔ قبلی می‌مانند
        }
    }

    private void publishAds(JSONArray list) throws Exception {
        File file = new File(adsDir(), "ads.json");
        // در اولین دانلود زود نشان داده می‌شود؛ فهرست کامل قبلی با فهرست ناقص عوض نمی‌شود
        if (list.length() == 6 && file.exists()) return;
        try (java.io.OutputStream out = new java.io.FileOutputStream(file)) {
            out.write(list.toString().getBytes("UTF-8"));
        }
        js("window.adsReady&&adsReady()");
    }

    private static String imagePath(JSONObject p) throws org.json.JSONException {
        for (String key : new String[]{"image_urls", "images", "image_url", "imageUrl", "image"}) {
            Object value = p.opt(key);
            if (value instanceof String && ((String) value).trim().startsWith("["))
                value = new JSONArray((String) value);
            if (value instanceof JSONArray) value = ((JSONArray) value).opt(0);
            if (value instanceof String && !((String) value).isEmpty()) return (String) value;
        }
        return "";
    }

    private static void copy(java.io.InputStream in, java.io.OutputStream out) throws java.io.IOException {
        byte[] buffer = new byte[16384];
        int n;
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
    }

    private static byte[] bytes(File file) throws java.io.IOException {
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            copy(in, out);
            return out.toByteArray();
        }
    }

    private void save(String address, File target) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(address).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        try {
            String type = c.getContentType();
            if (c.getResponseCode() != 200 || (type != null && type.startsWith("text/html")))
                throw new java.io.IOException("not found");
            try (java.io.InputStream in = c.getInputStream();
                 java.io.OutputStream out = new java.io.FileOutputStream(target)) {
                copy(in, out);
            }
        } finally {
            c.disconnect();
        }
    }

    private void downloadApk(String id) {
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        dir.mkdirs();
        File target = new File(dir, id + ".apk");
        for (int i = 1; target.exists(); i++) target = new File(dir, id + "-" + i + ".apk");
        java.net.HttpURLConnection c = null;
        boolean ok = false, created = false;
        try {
            c = (java.net.HttpURLConnection)
                    new java.net.URL("https://amirapps.pages.dev/" + id + ".apk").openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            String type = c.getContentType();
            if (c.getResponseCode() != 200 || (type != null && type.startsWith("text/html")))
                throw new java.io.IOException("not an apk");
            long total = c.getContentLengthLong(), done = 0, shown = 0;
            try (java.io.InputStream in = c.getInputStream();
                 java.io.OutputStream out = new java.io.FileOutputStream(target)) {
                created = true;
                byte[] buffer = new byte[32768];
                int n;
                while (!appCancelled && (n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (now - shown > 300) {
                        shown = now;
                        js("appProg(" + done + "," + total + ")");
                    }
                }
            }
            ok = !appCancelled && (total < 0 || done == total);
            if (ok) {
                js("appProg(" + done + "," + done + ")");
                MediaScannerConnection.scanFile(this, new String[]{target.getPath()}, null, null);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        if (!ok && created) target.delete();
        appBusy = false;
        js("appEnd('" + (ok ? "ok" : appCancelled ? "cancel" : "error") + "',"
                + JSONObject.quote(target.getName()) + ")");
    }

    private class Bridge {
        @JavascriptInterface
        public String icon() {
            android.graphics.drawable.Drawable d = getApplicationInfo().loadIcon(getPackageManager());
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
                    256, 256, android.graphics.Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 256, 256);
            d.draw(new android.graphics.Canvas(bitmap));
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
            return "data:image/png;base64," + android.util.Base64.encodeToString(
                    out.toByteArray(), android.util.Base64.NO_WRAP);
        }

        @JavascriptInterface
        public void adsSync() {
            new Thread(() -> syncAds()).start();
        }

        @JavascriptInterface
        public String ads() {
            try {
                return new String(bytes(new File(adsDir(), "ads.json")), "UTF-8");
            } catch (Exception e) {
                return "[]";
            }
        }

        @JavascriptInterface
        public String adImage(String name) {
            try {
                File f = new File(adsDir(), new File(name).getName());
                return "data:image/*;base64," + android.util.Base64.encodeToString(
                        bytes(f), android.util.Base64.NO_WRAP);
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void paste() {
            runOnUiThread(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0)
                    js("setUrl(" + JSONObject.quote(
                            clip.getItemAt(0).coerceToText(MainActivity.this).toString()) + ")");
            });
        }

        @JavascriptInterface
        public void download(String url) {
            runOnUiThread(() -> start(url.trim()));
        }

        @JavascriptInterface
        public void audio(String url) {
            runOnUiThread(() -> start(url.trim(), true));
        }

        @JavascriptInterface
        public void cancel() {
            DownloadService.cancel();
        }

        @JavascriptInterface
        public void copy(String text) {
            runOnUiThread(() -> {
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                        .setPrimaryClip(ClipData.newPlainText("link", text));
                if (Build.VERSION.SDK_INT < 33)
                    Toast.makeText(MainActivity.this, "پیوند کپی شد", Toast.LENGTH_SHORT).show();
            });
        }

        @JavascriptInterface
        public void clearHistory() {
            getSharedPreferences("history", MODE_PRIVATE).edit().clear().apply();
        }

        @JavascriptInterface
        public String history() {
            return getSharedPreferences("history", MODE_PRIVATE).getString("list", "[]");
        }

        @JavascriptInterface
        public void logout() {
            runOnUiThread(() -> {
                CookieManager.getInstance().removeAllCookies(null);
                CookieManager.getInstance().flush();
                browser.loadUrl("https://www.instagram.com/");
                Toast.makeText(MainActivity.this, "از حساب خارج شدید", Toast.LENGTH_SHORT).show();
            });
        }

        @JavascriptInterface
        public void appDownload(String id) {
            if (!id.matches("[a-z0-9_-]+")) return;
            if (appBusy) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "یک دانلود در جریان است", Toast.LENGTH_SHORT).show());
                return;
            }
            appBusy = true;
            appCancelled = false;
            new Thread(() -> downloadApk(id)).start();
        }

        @JavascriptInterface
        public void appCancel() {
            appCancelled = true;
        }

        @JavascriptInterface
        public void showDownloads() {
            view(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS));
        }

        @JavascriptInterface
        public void browse(int navHeight) {
            runOnUiThread(() -> {
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) overlay.getLayoutParams();
                params.bottomMargin = navHeight;
                overlay.setLayoutParams(params);
                if (browser.getUrl() == null) browser.loadUrl("https://www.instagram.com/");
                overlay.setVisibility(0);
            });
        }

        @JavascriptInterface
        public void hideBrowser() {
            runOnUiThread(() -> overlay.setVisibility(8));
        }

        @JavascriptInterface
        public String files() {
            JSONArray list = new JSONArray();
            File[] all = folder().listFiles();
            if (all != null) {
                // جدیدترین‌ها اول
                Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                for (File f : all) {
                    String n = f.getName();
                    if (n.endsWith(".part") || n.endsWith(".ytdl")) continue;
                    String key = n + ":" + f.length();
                    String img = thumbs.get(key);
                    if (img == null) {
                        img = "";
                        thumbPool.execute(() -> {
                            String made = thumb(f);
                            thumbs.put(key, made);
                            js("thumb(" + JSONObject.quote(n) + "," + JSONObject.quote(made) + ")");
                        });
                    }
                    try {
                        list.put(new JSONObject().put("name", n).put("img", img));
                    } catch (org.json.JSONException ignored) { }
                }
            }
            return list.toString();
        }

        @JavascriptInterface
        public void open(String name) {
            withUri(name, uri -> view(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, type(name))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)));
        }

        @JavascriptInterface
        public void shareFile(String name) {
            withUri(name, uri -> {
                Intent send = new Intent(Intent.ACTION_SEND)
                        .setType(type(name))
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                send.setClipData(ClipData.newRawUri("video", uri));
                view(Intent.createChooser(send, null));
            });
        }

        @JavascriptInterface
        public void remove(String name, boolean pashto) {
            runOnUiThread(() -> new AlertDialog.Builder(MainActivity.this)
                    .setMessage(pashto ? "دا ویډیو ړنګه شي؟" : "این ویدیو حذف شود؟")
                    .setPositiveButton(pashto ? "ړنګول" : "حذف", (d, w) -> {
                        File file = new File(folder(), name);
                        if (file.delete()) {
                            MediaScannerConnection.scanFile(MainActivity.this,
                                    new String[]{file.getPath()}, null, null);
                            js("tab(2)");
                        } else {
                            Toast.makeText(MainActivity.this,
                                    pashto ? "ړنګ نه شو" : "حذف نشد", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton(pashto ? "لغوه" : "لغو", null)
                    .show());
        }

        @JavascriptInterface
        public void update() {
            runOnUiThread(() -> {
                if (!ready || updating || DownloadService.running) {
                    js("upd.textContent='کمی صبر کنید.'");
                    return;
                }
                updating = true;
                js("dl.disabled=true");
                new Thread(() -> {
                    String result;
                    try {
                        YoutubeDL.getInstance().updateYoutubeDL(getApplicationContext(),
                                YoutubeDL.UpdateChannel._STABLE);
                        result = "موتور دانلود به‌روز است ✓";
                    } catch (Exception e) {
                        result = "به‌روزرسانی نشد. انترنت را بررسی کنید.";
                    }
                    String text = result;
                    runOnUiThread(() -> {
                        updating = false;
                        js("dl.disabled=false;upd.textContent=" + JSONObject.quote(text));
                    });
                }).start();
            });
        }

        @JavascriptInterface
        public void share(String url) {
            view(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "اینستا دانلودر\n" + url), "اشتراک‌گذاری"));
        }

        @JavascriptInterface
        public void link(String url) {
            view(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        }
    }

    private static String type(String name) {
        return name.contains("_audio.") ? "audio/*" : "video/*";
    }

    private interface UriAction {
        void run(Uri uri);
    }

    private void withUri(String name, UriAction action) {
        String path = new File(folder(), name).getPath();
        MediaScannerConnection.scanFile(this, new String[]{path}, null, (p, uri) -> {
            if (uri != null) action.run(uri);
        });
    }

    private String thumb(File file) {
        android.media.MediaMetadataRetriever reader = new android.media.MediaMetadataRetriever();
        try {
            reader.setDataSource(file.getPath());
            android.graphics.Bitmap frame = reader.getFrameAtTime(1000000);
            android.graphics.Bitmap small = android.media.ThumbnailUtils.extractThumbnail(frame, 160, 160);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, out);
            return "data:image/jpeg;base64," + android.util.Base64.encodeToString(
                    out.toByteArray(), android.util.Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        } finally {
            try { reader.release(); } catch (Exception ignored) { }
        }
    }

    private void view(Intent intent) {
        runOnUiThread(() -> {
            try {
                startActivity(intent);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "برنامه‌ای برای باز کردن پیدا نشد", Toast.LENGTH_SHORT).show();
            }
        });
    }
}
 
