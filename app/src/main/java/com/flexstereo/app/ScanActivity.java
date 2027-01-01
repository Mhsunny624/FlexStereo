package com.flexstereo.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Camera;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.List;

/** Scans the code on the host phone's Speakers screen. */
@SuppressWarnings("deprecation") // the old camera API is the smallest way to do this
public final class ScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {
    static final String ADDRESS = "address";
    private Camera camera;
    private SurfaceView preview;
    private FrameLayout root;
    private TextView hint;
    private HandlerThread worker;
    private Handler work;
    private boolean surface, asked, done;

    @Override protected void onCreate(Bundle b) {
        Ui.useTheme(this);
        super.onCreate(b);
        Ui ui = new Ui(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.INK);
        preview = new SurfaceView(this);
        preview.getHolder().addCallback(this);
        root.addView(preview, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        ui.fg = Ui.LIGHT;
        hint = ui.bold(ui.text("Point the camera at the code under Speakers on the host phone", 17, Ui.LIGHT));
        hint.setGravity(Gravity.CENTER);
        hint.setBackgroundColor(0xB0081211);
        hint.setPadding(ui.dp(24), ui.dp(20), ui.dp(24), ui.dp(28));
        root.addView(hint, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        ImageButton close = ui.icon(R.drawable.ic_close, "Close", 56, v -> finish());
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ui.dp(56), ui.dp(56), Gravity.TOP | Gravity.END);
        root.addView(close, l);
        Ui.edge(this, root, true, top -> { l.topMargin = top; close.requestLayout(); });
    }

    @Override protected void onResume() {
        super.onResume();
        worker = new HandlerThread("scan");
        worker.start();
        work = new Handler(worker.getLooper());
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) open();
        else if (!asked) { asked = true; requestPermissions(new String[]{Manifest.permission.CAMERA}, 1); }
        else hint.setText("Allow the camera for FlexStereo in Android settings to scan the code.");
    }
    @Override protected void onPause() {
        super.onPause();
        if (camera != null) { camera.setPreviewCallback(null); camera.stopPreview(); camera.release(); camera = null; }
        worker.quit();
    }

    private void open() {
        if (camera != null || !surface) return;
        try {
            camera = Camera.open();
            if (camera == null) throw new RuntimeException("none");
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(0, info);
            int turned = getWindowManager().getDefaultDisplay().getRotation() * 90, angle = (info.orientation - turned + 360) % 360;
            camera.setDisplayOrientation(angle);
            Camera.Parameters p = camera.getParameters();
            Camera.Size best = p.getPreviewSize();
            for (Camera.Size s : p.getSupportedPreviewSizes()) if (s.width <= 1280 && (best.width > 1280 || s.width * s.height > best.width * best.height)) best = s;
            p.setPreviewSize(best.width, best.height);
            List<String> focus = p.getSupportedFocusModes();
            if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            camera.setParameters(p);
            float w = angle % 180 == 0 ? best.width : best.height, h = angle % 180 == 0 ? best.height : best.width;
            float k = Math.max(root.getWidth() / w, root.getHeight() / h);
            ViewGroup.LayoutParams l = preview.getLayoutParams();
            l.width = Math.round(w * k); l.height = Math.round(h * k);
            preview.setLayoutParams(l);
            camera.setPreviewDisplay(preview.getHolder());
            camera.startPreview();
            camera.setOneShotPreviewCallback(this);
        } catch (java.io.IOException | RuntimeException e) {
            if (camera != null) { camera.release(); camera = null; }
            hint.setText("Couldn't open the camera. You can type the host's address instead.");
        }
    }

    @Override public void onPreviewFrame(byte[] data, Camera c) {
        Camera.Size s = c.getParameters().getPreviewSize();
        work.post(() -> {
            String found = decode(data, s.width, s.height);
            runOnUiThread(() -> {
                if (done || camera == null) return;
                if (found == null) { camera.setOneShotPreviewCallback(this); return; }
                done = true;
                Ui.tick(root);
                setResult(RESULT_OK, new Intent().putExtra(ADDRESS, found));
                finish();
            });
        });
    }

    /** @return the host's addresses, or null when this isn't a FlexStereo code */
    private static String decode(byte[] grey, int w, int h) {
        try {
            String t = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new PlanarYUVLuminanceSource(grey, w, h, 0, 0, w, h, false)))).getText();
            return t.matches(Net.MAGIC + "\\|[0-9.,]+") ? t.substring(Net.MAGIC.length() + 1) : null;
        } catch (ReaderException e) { return null; }
    }

    @Override public void surfaceCreated(SurfaceHolder h) { surface = true; root.post(() -> { if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) open(); }); }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int t) { }
    @Override public void surfaceDestroyed(SurfaceHolder h) { surface = false; }
}
