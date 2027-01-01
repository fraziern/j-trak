package dev.jtrack.fpstest;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Surface;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Dev-only (SPEC 9.2): measures the frame rate a phone's cameras really deliver to a native app
 * through Camera2 (720p YUV, as the app's detector would use), for several AE target ranges.
 * Chrome's getUserMedia gives 30 fps (front) and 24 fps (back) on the Galaxy Z Fold 7.
 * Results go to the screen and to logcat (tag fpstest).
 */
public class MainActivity extends Activity {
    private static final String TAG = "fpstest";
    private static final int MEASURE_MS = 4000;

    private TextView out;
    private Button go;
    private HandlerThread thread;
    private Handler handler;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        go = new Button(this);
        go.setText("Run (about 1 minute)");
        out = new TextView(this);
        out.setTextSize(12);
        out.setTypeface(android.graphics.Typeface.MONOSPACE);
        ScrollView sv = new ScrollView(this);
        sv.addView(out);
        root.addView(go, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        thread = new HandlerThread("cam");
        thread.start();
        handler = new Handler(thread.getLooper());
        go.setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] {Manifest.permission.CAMERA}, 1);
                return;
            }
            start();
        });
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) start();
        else log("Camera permission denied");
    }

    private void log(String s) {
        Log.i(TAG, s);
        runOnUiThread(() -> out.append(s + "\n"));
    }

    private void start() {
        go.setEnabled(false);
        runOnUiThread(() -> out.setText(""));
        new Thread(() -> {
            try {
                runAll();
            } catch (Throwable t) {
                log("ERROR " + t);
            }
            log("done");
            runOnUiThread(() -> go.setEnabled(true));
        }).start();
    }

    private void runAll() throws Exception {
        CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
        log("Android " + android.os.Build.VERSION.RELEASE + " " + android.os.Build.MODEL);
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
            String f = facing == null ? "?" : (facing == CameraCharacteristics.LENS_FACING_FRONT ? "front" : facing == CameraCharacteristics.LENS_FACING_BACK ? "back" : "external");
            Range<Integer>[] ranges = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size want = new Size(1280, 720);
            boolean has720 = false;
            if (map != null) for (Size s : map.getOutputSizes(ImageFormat.YUV_420_888)) if (s.equals(want)) has720 = true;
            log("== camera " + id + " (" + f + "), 720p YUV " + has720 + ", AE ranges " + Arrays.toString(ranges));
            if (!has720 || facing == null || facing == CameraCharacteristics.LENS_FACING_EXTERNAL) continue;
            List<Range<Integer>> tries = new ArrayList<>();
            for (int[] r : new int[][] {{60, 60}, {30, 60}, {30, 30}}) {
                if (ranges == null) continue;
                for (Range<Integer> a : ranges) if (a.getLower() == r[0] && a.getUpper() == r[1]) tries.add(a);
            }
            for (Range<Integer> r : tries) measure(cm, id, want, r);
        }
    }

    private void measure(CameraManager cm, String id, Size size, Range<Integer> range) {
        String name = "camera " + id + " range " + range;
        Semaphore opened = new Semaphore(0);
        Semaphore configured = new Semaphore(0);
        final CameraDevice[] dev = new CameraDevice[1];
        final CameraCaptureSession[] sess = new CameraCaptureSession[1];
        ImageReader reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 4);
        List<Long> imageTs = Collections.synchronizedList(new ArrayList<>());
        List<Long> resultTs = Collections.synchronizedList(new ArrayList<>());
        List<Long> exposureNs = Collections.synchronizedList(new ArrayList<>());
        final Range<Integer>[] reported = new Range[1];
        reader.setOnImageAvailableListener(r -> {
            Image im = r.acquireLatestImage();
            if (im != null) {
                imageTs.add(im.getTimestamp());
                im.close();
            }
        }, handler);
        try {
            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { dev[0] = d; opened.release(); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); opened.release(); }
                @Override public void onError(CameraDevice d, int e) { log(name + ": open error " + e); d.close(); opened.release(); }
            }, handler);
            if (!opened.tryAcquire(5, TimeUnit.SECONDS) || dev[0] == null) {
                log(name + ": could not open");
                reader.close();
                return;
            }
            Surface surface = reader.getSurface();
            dev[0].createCaptureSession(Collections.singletonList(surface), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) { sess[0] = s; configured.release(); }
                @Override public void onConfigureFailed(CameraCaptureSession s) { log(name + ": configure failed"); configured.release(); }
            }, handler);
            if (!configured.tryAcquire(5, TimeUnit.SECONDS) || sess[0] == null) {
                dev[0].close();
                reader.close();
                return;
            }
            CaptureRequest.Builder rb = dev[0].createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
            rb.addTarget(surface);
            rb.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range);
            sess[0].setRepeatingRequest(rb.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest req, TotalCaptureResult res) {
                    Long t = res.get(CaptureResult.SENSOR_TIMESTAMP);
                    if (t != null) resultTs.add(t);
                    Long e = res.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                    if (e != null) exposureNs.add(e);
                    reported[0] = res.get(CaptureResult.CONTROL_AE_TARGET_FPS_RANGE);
                }
            }, handler);
            Thread.sleep(1000); // let auto exposure settle
            imageTs.clear();
            resultTs.clear();
            exposureNs.clear();
            Thread.sleep(MEASURE_MS);
            log(name + ": images " + fps(imageTs) + " fps, results " + fps(resultTs) + " fps, exposure median "
                    + median(exposureNs) / 1000000.0 + " ms, result range " + reported[0]);
        } catch (Exception e) {
            log(name + ": " + e);
        } finally {
            try { if (sess[0] != null) sess[0].close(); } catch (Exception ignored) { }
            if (dev[0] != null) dev[0].close();
            reader.close();
            try { Thread.sleep(500); } catch (InterruptedException ignored) { }
        }
    }

    private static String fps(List<Long> ts) {
        List<Long> t;
        synchronized (ts) { t = new ArrayList<>(ts); }
        if (t.size() < 2) return "0.0 (" + t.size() + " frames)";
        double sec = (t.get(t.size() - 1) - t.get(0)) / 1e9;
        return String.format("%.1f (%d frames)", (t.size() - 1) / sec, t.size());
    }

    private static double median(List<Long> v) {
        List<Long> t;
        synchronized (v) { t = new ArrayList<>(v); }
        if (t.isEmpty()) return 0;
        Collections.sort(t);
        return t.get(t.size() / 2);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        thread.quitSafely();
    }
}
