package com.amirmaahan.insta;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import java.io.File;

public class MainActivity extends Activity {
    private EditText input;
    private TextView status;
    private Button download;
    private ProgressBar bar;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 96, 48, 48);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView title = new TextView(this);
        title.setText("اینستا دانلودر");
        title.setTextSize(26);
        title.setTextColor(Color.WHITE);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 56, 0, 56);
        title.setBackground(gradient());
        root.addView(title);

        input = new EditText(this);
        input.setHint("لینک ریلز یا ویدیو");
        input.setSingleLine(true);
        root.addView(input);

        Button paste = button("چسباندن لینک");
        paste.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData clip = cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0)
                input.setText(clip.getItemAt(0).coerceToText(this));
        });
        root.addView(paste);

        download = button("دانلود");
        download.setOnClickListener(v -> start());
        download.setEnabled(false);
        root.addView(download);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(bar);

        status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        status.setText("در حال آماده‌سازی…");
        root.addView(status);
        setContentView(root);

        if (Build.VERSION.SDK_INT <= 29)
            requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE"}, 1);

        new Thread(() -> {
            try {
                YoutubeDL.getInstance().init(getApplicationContext());
                FFmpeg.getInstance().init(getApplicationContext());
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(getApplicationContext(),
                            YoutubeDL.UpdateChannel._STABLE);
                } catch (Exception ignored) { }
                runOnUiThread(() -> {
                    download.setEnabled(true);
                    status.setText("آماده است. فقط محتوای خودتان یا دارای اجازه را دانلود کنید.");
                });
            } catch (Exception e) {
                show("خطا در آماده‌سازی: " + e.getMessage());
            }
        }).start();
    }

    private void start() {
        String url = input.getText().toString().trim();
        if (!url.startsWith("https://www.instagram.com/") && !url.startsWith("https://instagram.com/")) {
            show("لینک درست اینستاگرام را وارد کنید.");
            return;
        }
        download.setEnabled(false);
        bar.setProgress(0);
        show("در حال دانلود…");
        new Thread(() -> {
            try {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), "InstaDownloader");
                dir.mkdirs();
                YoutubeDLRequest request = new YoutubeDLRequest(url);
                request.addOption("-o", dir.getAbsolutePath() + "/%(id)s.%(ext)s");
                request.addOption("--merge-output-format", "mp4");
                request.addOption("--no-mtime");
                YoutubeDL.getInstance().execute(request, "download", (progress, eta, line) -> {
                    runOnUiThread(() -> bar.setProgress(Math.max(0, progress.intValue())));
                    return kotlin.Unit.INSTANCE;
                });
                File[] files = dir.listFiles();
                if (files != null)
                    for (File f : files)
                        MediaScannerConnection.scanFile(this, new String[]{f.getPath()}, null, null);
                show("ذخیره شد: Download/InstaDownloader");
            } catch (Exception e) {
                show("دانلود نشد: " + e.getMessage());
            }
            runOnUiThread(() -> download.setEnabled(true));
        }).start();
    }

    private void show(String text) {
        runOnUiThread(() -> status.setText(text));
    }

    private GradientDrawable gradient() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TR_BL,
                new int[]{0xFF833AB4, 0xFFE1306C, 0xFFF77737});
        g.setCornerRadius(36);
        return g;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setBackground(gradient());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = 28;
        b.setLayoutParams(p);
        return b;
    }
}
