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
    private boolean ready, busy, loaded;
    private String shared;
    private final ConcurrentHashMap<String, String> thumbs = new ConcurrentHashMap<>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFF833AB4);
        FrameLayout root = new FrameLayout(this);
        ui = new WebView(this);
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
            else overlay.setVisibility(8);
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
        js("dl.disabled=" + (!ready || busy));
        if (ready && !busy) js("msg.textContent='آماده است.'");
        if (ready && shared != null) {
            js("setUrl(" + JSONObject.quote(shared) + ")");
            shared = null;
        }
    }

    private void js(String code) {
        runOnUiThread(() -> ui.evaluateJavascript(code, null));
    }

    private void say(String text) {
        js("msg.textContent=" + JSONObject.quote(text));
    }

    private File folder() {
        File dir = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS), "InstaDownloader");
        dir.mkdirs();
        return dir;
    }

    private void start(String url) {
        if (!ready || busy) { say("کمی صبر کنید."); return; }
        if (url == null || !(url.startsWith("https://www.instagram.com/")
                || url.startsWith("https://instagram.com/"))) {
            say("لینک درست اینستاگرام را وارد کنید.");
            return;
        }
        busy = true;
        js("dl.disabled=true;bar.value=0;bar.style.display='block'");
        say("در حال دانلود…");
        new Thread(() -> {
            String result;
            try {
                try {
                    fetch(url);
                } catch (Exception first) {
                    // موتور فقط وقتی دانلود ناموفق شود به‌روز می‌شود (حداکثر روزی یک بار)
                    SharedPreferences prefs = getPreferences(MODE_PRIVATE);
                    long now = System.currentTimeMillis();
                    if (now - prefs.getLong("lastUpdate", 0) <= 86400000L) throw first;
                    say("در حال به‌روزرسانی…");
                    YoutubeDL.getInstance().updateYoutubeDL(getApplicationContext(),
                            YoutubeDL.UpdateChannel._STABLE);
                    prefs.edit().putLong("lastUpdate", now).apply();
                    say("در حال دانلود…");
                    fetch(url);
                }
                File[] files = folder().listFiles();
                if (files != null)
                    for (File f : files)
                        MediaScannerConnection.scanFile(this, new String[]{f.getPath()}, null, null);
                result = "ذخیره شد ✓";
            } catch (Exception e) {
                result = "دانلود نشد: " + e.getMessage();
            }
            String text = result;
            runOnUiThread(() -> {
                busy = false;
                js("dl.disabled=false;bar.style.display='none'");
                say(text);
            });
        }).start();
    }

    private void fetch(String url) throws Exception {
        YoutubeDLRequest request = new YoutubeDLRequest(url);
        request.addOption("-o", folder().getAbsolutePath() + "/%(title).40s_%(id)s.%(ext)s");
        request.addOption("-f", "b[ext=mp4]/b");
        request.addOption("--no-mtime");
        YoutubeDL.getInstance().execute(request, "download", (progress, eta, line) -> {
            js("bar.value=" + Math.max(0, progress.intValue()));
            return kotlin.Unit.INSTANCE;
        });
    }

    private class Bridge {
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
        public void preview(String link) {
            new Thread(() -> {
                String image = "", title = "";
                try {
                    if (ready && (link.startsWith("https://www.instagram.com/")
                            || link.startsWith("https://instagram.com/"))) {
                        YoutubeDLRequest request = new YoutubeDLRequest(link);
                        request.addOption("--playlist-items", "1");
                        com.yausername.youtubedl_android.mapper.VideoInfo info =
                                YoutubeDL.getInstance().getInfo(request);
                        title = info.getTitle() == null ? "" : info.getTitle();
                        android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeStream(
                                new java.net.URL(info.getThumbnail()).openStream());
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 75, out);
                        image = "data:image/jpeg;base64," + android.util.Base64.encodeToString(
                                out.toByteArray(), android.util.Base64.NO_WRAP);
                    }
                } catch (Exception e) {
                    image = "";
                }
                js("showPreview(" + JSONObject.quote(link) + "," + JSONObject.quote(image)
                        + "," + JSONObject.quote(title) + ")");
            }).start();
        }

        @JavascriptInterface
        public void download(String url) {
            runOnUiThread(() -> start(url.trim()));
        }

        @JavascriptInterface
        public void browse() {
            runOnUiThread(() -> {
                if (browser.getUrl() == null) browser.loadUrl("https://www.instagram.com/");
                overlay.setVisibility(0);
            });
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
                        img = thumb(f);
                        thumbs.put(key, img);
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
                    .setDataAndType(uri, "video/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)));
        }

        @JavascriptInterface
        public void shareFile(String name) {
            withUri(name, uri -> {
                Intent send = new Intent(Intent.ACTION_SEND)
                        .setType("video/*")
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
                if (!ready || busy) {
                    js("upd.textContent='کمی صبر کنید.'");
                    return;
                }
                busy = true;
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
                        busy = false;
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
 ignored) { }
                }
            }
            return list.toString();
        }

        @JavascriptInterface
        public void open(String name) {
            String path = new File(folder(), name).getPath();
            MediaScannerConnection.scanFile(MainActivity.this, new String[]{path}, null, (p, uri) -> {
                if (uri != null) view(new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "video/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            });
        }

        @JavascriptInterface
        public void update() {
            runOnUiThread(() -> {
                if (!ready || busy) {
                    js("upd.textContent='کمی صبر کنید.'");
                    return;
                }
                busy = true;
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
                        busy = false;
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
