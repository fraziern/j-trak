package dev.jtrack.detecttest;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Paint;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.util.Range;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Dev-only (SPEC 9.2): Camera2 at 60 fps -> the app's ball-416 model in ONNX Runtime on the phone.
 * Preprocessing (letterbox to 416, gray 114 padding, RGB 0-1 planar) and decoding (end-to-end [1,300,6]
 * head, score 0.25, cross-class merge at IoU 0.5) follow src/detect/. It answers: how many ms a detection
 * takes natively (CPU, XNNPACK, NNAPI), how often it can run at 60 fps, and how many balls it finds.
 * Shows the 416x416 letterboxed frame the detector sees, with its boxes (mirrored for the front camera).
 *
 * adb launch: am start -n dev.jtrack.detecttest/.MainActivity --es mode cpu|xnnpack|nnapi
 *   [--ei seconds 30] [--ei threads 4] [--es camera front|back]
 * Results: logcat tag detecttest.
 */
public class MainActivity extends Activity {
    private static final String TAG = "detecttest";
    private static final int S = 416;
    private static final String[] NAMES = {"red", "green", "blue", "unknown", "purple", "white", "lightblue"};
    private static final int[] COLORS = {Color.RED, Color.GREEN, Color.rgb(80, 120, 255), Color.GRAY,
            Color.rgb(180, 80, 255), Color.WHITE, Color.rgb(100, 220, 255)};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private PreviewView preview;
    private TextView statsView;
    private TextView headerView;

    private byte[] modelBytes;
    private volatile boolean running;
    private Thread worker;
    private HandlerThread camThread;
    private Handler camHandler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private OrtEnvironment env;
    private OrtSession ort;

    // Settings
    private String mode = "cpu";
    private int threads = 4;
    private boolean back = false;
    private int rotation = -1; // clockwise degrees to make the sensor image upright; -1 = guess

    // Frame slot: filled by the camera thread when empty, emptied by the detection thread.
    private final Object slotLock = new Object();
    private boolean slotFull;
    private byte[] yBuf = new byte[0];
    private byte[] uBuf = new byte[0];
    private byte[] vBuf = new byte[0];
    private int bw, bh, yRow, uRow, uPix, vRow, vPix;

    // Stats
    private final Object statLock = new Object();
    private long captured, detections, preNs, runNs, postNs;
    private final int[] boxHist = new int[7];
    private final List<Float> runMsAll = new ArrayList<>();
    private long totalCaptured, totalDet;
    private long startNs, windowStartNs, lastLogNs;
    private String initInfo = "";
    private long firstTs = -1, lastTs;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        headerView = new TextView(this);
        headerView.setTextSize(11);
        headerView.setText("Tap CPU to start the camera and the detector, then Rotate until the picture is upright.");
        statsView = new TextView(this);
        statsView.setTextSize(11);
        statsView.setTypeface(android.graphics.Typeface.MONOSPACE);
        LinearLayout row1 = new LinearLayout(this);
        row1.addView(button("CPU", v -> { autoSeconds = 0; startMode("cpu"); }));
        row1.addView(button("XNNPACK", v -> { autoSeconds = 0; startMode("xnnpack"); }));
        row1.addView(button("NNAPI", v -> { autoSeconds = 0; startMode("nnapi"); }));
        LinearLayout row2 = new LinearLayout(this);
        row2.addView(button("Stop", v -> stopAll("stopped")));
        row2.addView(button("Rotate", v -> {
            rotation = (effectiveRotation() + 90) % 360;
            log("rotation now " + rotation);
        }));
        final Button cam = button("Front", null);
        cam.setOnClickListener(v -> {
            back = !back;
            cam.setText(back ? "Back" : "Front");
            rotation = -1;
        });
        row2.addView(cam);
        left.addView(row1);
        left.addView(row2);
        left.addView(headerView);
        left.addView(statsView);
        preview = new PreviewView(this);
        root.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(preview, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        setContentView(root);
        camThread = new HandlerThread("cam");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handleIntent(i);
    }

    private Button button(String t, View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(t);
        x.setAllCaps(false);
        x.setOnClickListener(l);
        return x;
    }

    private int autoSeconds;

    private void handleIntent(Intent i) {
        if (i == null || i.getStringExtra("mode") == null) return;
        threads = i.getIntExtra("threads", 4);
        back = "back".equals(i.getStringExtra("camera"));
        autoSeconds = i.getIntExtra("seconds", 0);
        if (i.hasExtra("rotation")) rotation = i.getIntExtra("rotation", -1);
        startMode(i.getStringExtra("mode"));
    }

    private void log(String s) {
        Log.i(TAG, s);
    }

    private int effectiveRotation() {
        return rotation >= 0 ? rotation : guessRotation();
    }

    private int guessRotation() {
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            String id = pickCamera(cm);
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            int sensor = so == null ? 0 : so;
            int disp = getWindowManager().getDefaultDisplay().getRotation() * 90;
            int dev = (360 - disp) % 360;
            return back ? (sensor + dev) % 360 : (sensor - dev + 360) % 360;
        } catch (Exception e) {
            return 0;
        }
    }

    private String pickCamera(CameraManager cm) throws Exception {
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Integer f = ch.get(CameraCharacteristics.LENS_FACING);
            if (f != null && f == (back ? CameraCharacteristics.LENS_FACING_BACK : CameraCharacteristics.LENS_FACING_FRONT)) return id;
        }
        throw new IllegalStateException("no camera");
    }

    private void startMode(String m) {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            pendingMode = m;
            requestPermissions(new String[] {Manifest.permission.CAMERA}, 1);
            return;
        }
        stopAll("restart");
        mode = m;
        running = true;
        worker = new Thread(this::runMode, "detect");
        worker.start();
    }

    private String pendingMode;

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED && pendingMode != null) {
            String m = pendingMode;
            pendingMode = null;
            startMode(m);
        }
    }

    private void stopAll(String why) {
        running = false;
        Thread w = worker;
        if (w != null) {
            synchronized (slotLock) { slotLock.notifyAll(); }
            try { w.join(3000); } catch (InterruptedException ignored) { }
        }
        worker = null;
        log("stop: " + why);
    }

    private byte[] loadModel() throws Exception {
        if (modelBytes != null) return modelBytes;
        try (InputStream in = getAssets().open("ball-416.onnx")) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            modelBytes = bos.toByteArray();
        }
        return modelBytes;
    }

    private void runMode() {
        try {
            reset();
            long t0 = System.nanoTime();
            env = OrtEnvironment.getEnvironment();
            OrtSession.SessionOptions so = new OrtSession.SessionOptions();
            so.setIntraOpNumThreads(threads);
            String applied = mode;
            try {
                if (mode.equals("xnnpack")) so.addXnnpack(Collections.singletonMap("intra_op_num_threads", String.valueOf(threads)));
                else if (mode.equals("nnapi")) so.addNnapi();
            } catch (Throwable t) {
                applied = mode + " FAILED (" + t + "), using cpu";
                log(applied);
            }
            ort = env.createSession(loadModel(), so);
            String inputName = ort.getInputNames().iterator().next();
            initInfo = String.format(Locale.US, "%s, %d threads, session %.0f ms", applied, threads, (System.nanoTime() - t0) / 1e6);
            log("session: " + initInfo);
            ui.post(() -> headerView.setText("model ball-416 | " + initInfo));
            FloatBuffer fb = ByteBuffer.allocateDirect(3 * S * S * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            OnnxTensor tensor = OnnxTensor.createTensor(env, fb, new long[] {1, 3, S, S});
            float[] chw = new float[3 * S * S];

            openCamera();
            startNs = System.nanoTime();
            windowStartNs = startNs;
            lastLogNs = startNs;
            long endNs = autoSeconds > 0 ? startNs + autoSeconds * 1_000_000_000L : Long.MAX_VALUE;
            Mapper mapper = new Mapper();
            float[] boxes = new float[300 * 6];
            while (running && System.nanoTime() < endNs) {
                synchronized (slotLock) {
                    while (running && !slotFull) slotLock.wait(100);
                    if (!running) break;
                }
                long a = System.nanoTime();
                int[] px = new int[S * S];
                mapper.convert(this, effectiveRotation(), chw, px);
                synchronized (slotLock) { slotFull = false; }
                fb.rewind();
                fb.put(chw);
                fb.rewind();
                long b = System.nanoTime();
                int n = 0;
                try (OrtSession.Result res = ort.run(Collections.singletonMap(inputName, tensor))) {
                    FloatBuffer ob = ((OnnxTensor) res.get(0)).getFloatBuffer();
                    ob.rewind();
                    ob.get(boxes, 0, Math.min(boxes.length, ob.remaining()));
                }
                long c = System.nanoTime();
                float[] kept = postprocess(boxes);
                n = kept.length / 6;
                long d = System.nanoTime();
                synchronized (statLock) {
                    detections++;
                    totalDet++;
                    preNs += b - a;
                    runNs += c - b;
                    postNs += d - c;
                    boxHist[Math.min(n, 6)]++;
                    runMsAll.add((c - b) / 1e6f);
                }
                final float[] shown = kept;
                final boolean mirror = !back;
                ui.post(() -> preview.show(px, shown, mirror));
                maybeReport(false);
            }
            maybeReport(true);
            tensor.close();
        } catch (Throwable t) {
            log("ERROR " + t);
            Log.e(TAG, "run failed", t);
        } finally {
            running = false;
            closeCamera();
            try { if (ort != null) ort.close(); } catch (Throwable ignored) { }
            ort = null;
            log("AUTO done");
        }
    }

    private void reset() {
        synchronized (statLock) {
            captured = detections = preNs = runNs = postNs = 0;
            java.util.Arrays.fill(boxHist, 0);
            runMsAll.clear();
            totalCaptured = totalDet = 0;
            firstTs = -1;
        }
        synchronized (slotLock) { slotFull = false; }
    }

    private void maybeReport(boolean force) {
        long now = System.nanoTime();
        if (!force && now - windowStartNs < 1_000_000_000L) return;
        String line;
        synchronized (statLock) {
            double sec = (now - windowStartNs) / 1e9;
            double det = Math.max(1, detections);
            int histN = 0;
            for (int h : boxHist) histN += h;
            StringBuilder hist = new StringBuilder();
            for (int i = 0; i < 7; i++) hist.append(String.format(Locale.US, "%d:%d%% ", i, histN == 0 ? 0 : Math.round(100.0 * boxHist[i] / histN)));
            List<Float> sorted = new ArrayList<>(runMsAll);
            Collections.sort(sorted);
            String pct = sorted.isEmpty() ? "-" : String.format(Locale.US, "%.1f/%.1f", sorted.get(sorted.size() / 2), sorted.get((int) (sorted.size() * 0.9)));
            double camFps = totalCaptured > 1 && lastTs > firstTs ? (totalCaptured - 1) / ((lastTs - firstTs) / 1e9) : 0;
            line = String.format(Locale.US,
                    "capture %.1f fps (camera timestamps %.1f)\ndetect %.1f/s (every %.1f frames)\npre %.1f run %.1f post %.2f ms\nrun p50/p90 %s ms (all)\nboxes/det %s\nrotation %d, %s",
                    captured / sec, camFps, detections / sec, detections == 0 ? 0 : (double) captured / detections,
                    preNs / det / 1e6, runNs / det / 1e6, postNs / det / 1e6, pct, hist, effectiveRotation(), back ? "back" : "front");
            if (force || now - lastLogNs >= 5_000_000_000L) {
                log(String.format(Locale.US, "[%s] %s | %s", mode, initInfo, line.replace("\n", " | ")));
                lastLogNs = now;
            }
            captured = detections = preNs = runNs = postNs = 0;
        }
        windowStartNs = now;
        final String shownText = line;
        ui.post(() -> statsView.setText(shownText));
    }

    /** Boxes (x1,y1,x2,y2,score,cls) of score >= 0.25, then one per ball: overlapping boxes of any class merge. */
    private static float[] postprocess(float[] o) {
        List<float[]> cand = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            float s = o[i * 6 + 4];
            if (s >= 0.25f) cand.add(new float[] {o[i * 6], o[i * 6 + 1], o[i * 6 + 2], o[i * 6 + 3], s, o[i * 6 + 5]});
        }
        Collections.sort(cand, (p, q) -> Float.compare(q[4], p[4]));
        List<float[]> kept = new ArrayList<>();
        for (float[] c : cand) {
            boolean dup = false;
            for (float[] k : kept) if (iou(c, k) > 0.5f) { dup = true; break; }
            if (!dup) kept.add(c);
        }
        float[] out = new float[kept.size() * 6];
        for (int i = 0; i < kept.size(); i++) System.arraycopy(kept.get(i), 0, out, i * 6, 6);
        return out;
    }

    private static float iou(float[] a, float[] b) {
        float ix = Math.max(0, Math.min(a[2], b[2]) - Math.max(a[0], b[0]));
        float iy = Math.max(0, Math.min(a[3], b[3]) - Math.max(a[1], b[1]));
        float inter = ix * iy;
        float u = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter;
        return u <= 0 ? 0 : inter / u;
    }

    // ---- camera ----

    private void openCamera() throws Exception {
        CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
        String id = pickCamera(cm);
        Semaphore opened = new Semaphore(0);
        Semaphore configured = new Semaphore(0);
        reader = ImageReader.newInstance(1280, 720, ImageFormat.YUV_420_888, 5);
        reader.setOnImageAvailableListener(r -> {
            Image im = r.acquireLatestImage();
            if (im == null) return;
            try {
                synchronized (statLock) {
                    captured++;
                    totalCaptured++;
                    long ts = im.getTimestamp();
                    if (firstTs < 0) firstTs = ts;
                    lastTs = ts;
                }
                synchronized (slotLock) {
                    if (slotFull) return;
                    Image.Plane[] p = im.getPlanes();
                    bw = im.getWidth();
                    bh = im.getHeight();
                    yRow = p[0].getRowStride();
                    uRow = p[1].getRowStride();
                    uPix = p[1].getPixelStride();
                    vRow = p[2].getRowStride();
                    vPix = p[2].getPixelStride();
                    yBuf = copy(p[0].getBuffer(), yBuf);
                    uBuf = copy(p[1].getBuffer(), uBuf);
                    vBuf = copy(p[2].getBuffer(), vBuf);
                    slotFull = true;
                    slotLock.notifyAll();
                }
            } finally {
                im.close();
            }
        }, camHandler);
        cm.openCamera(id, new CameraDevice.StateCallback() {
            @Override public void onOpened(CameraDevice d) { camera = d; opened.release(); }
            @Override public void onDisconnected(CameraDevice d) { d.close(); opened.release(); }
            @Override public void onError(CameraDevice d, int e) { log("camera error " + e); d.close(); opened.release(); }
        }, camHandler);
        if (!opened.tryAcquire(5, TimeUnit.SECONDS) || camera == null) throw new IllegalStateException("camera did not open");
        camera.createCaptureSession(Collections.singletonList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
            @Override public void onConfigured(CameraCaptureSession s) { session = s; configured.release(); }
            @Override public void onConfigureFailed(CameraCaptureSession s) { log("configure failed"); configured.release(); }
        }, camHandler);
        if (!configured.tryAcquire(5, TimeUnit.SECONDS) || session == null) throw new IllegalStateException("session not configured");
        CaptureRequest.Builder rb = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
        rb.addTarget(reader.getSurface());
        rb.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, new Range<>(60, 60));
        session.setRepeatingRequest(rb.build(), null, camHandler);
        log("camera " + id + (back ? " (back)" : " (front)") + " streaming 1280x720 @ [60,60]");
    }

    private void closeCamera() {
        try { if (session != null) session.close(); } catch (Throwable ignored) { }
        try { if (camera != null) camera.close(); } catch (Throwable ignored) { }
        try { if (reader != null) reader.close(); } catch (Throwable ignored) { }
        session = null;
        camera = null;
        reader = null;
    }

    private static byte[] copy(ByteBuffer src, byte[] dst) {
        ByteBuffer b = src.duplicate();
        b.rewind();
        int n = b.remaining();
        if (dst.length != n) dst = new byte[n];
        b.get(dst, 0, n);
        return dst;
    }

    // ---- preprocessing: sensor YUV -> upright letterboxed 416x416 RGB (as src/detect/letterbox.ts) ----

    private static final class Mapper {
        private String key = "";
        private int[] mapY = new int[S * S];
        private int[] mapU = new int[S * S];
        private int[] mapV = new int[S * S];

        void convert(MainActivity a, int rot, float[] chw, int[] argb) {
            String k = rot + ":" + a.bw + "x" + a.bh + ":" + a.yRow + ":" + a.uRow + ":" + a.uPix + ":" + a.vRow + ":" + a.vPix;
            if (!k.equals(key)) {
                build(a, rot);
                key = k;
            }
            final int plane = S * S;
            final byte[] y = a.yBuf, u = a.uBuf, v = a.vBuf;
            for (int i = 0; i < plane; i++) {
                int my = mapY[i];
                int r, g, b;
                if (my < 0) {
                    r = g = b = 114;
                } else {
                    int yy = y[my] & 0xff;
                    int uu = (u[mapU[i]] & 0xff) - 128;
                    int vv = (v[mapV[i]] & 0xff) - 128;
                    r = clamp(yy + ((359 * vv) >> 8));
                    g = clamp(yy - ((88 * uu + 183 * vv) >> 8));
                    b = clamp(yy + ((454 * uu) >> 8));
                }
                chw[i] = r / 255f;
                chw[plane + i] = g / 255f;
                chw[2 * plane + i] = b / 255f;
                argb[i] = 0xff000000 | (r << 16) | (g << 8) | b;
            }
        }

        private void build(MainActivity a, int rot) {
            int bw = a.bw, bh = a.bh;
            boolean swap = rot % 180 != 0;
            int uw = swap ? bh : bw, uh = swap ? bw : bh;
            double scale = Math.min((double) S / uw, (double) S / uh);
            int sw = (int) Math.rint(uw * scale), sh = (int) Math.rint(uh * scale);
            int padX = (S - sw) / 2, padY = (S - sh) / 2;
            for (int oy = 0; oy < S; oy++) {
                for (int ox = 0; ox < S; ox++) {
                    int i = oy * S + ox;
                    int sx = ox - padX, sy = oy - padY;
                    if (sx < 0 || sy < 0 || sx >= sw || sy >= sh) {
                        mapY[i] = -1;
                        continue;
                    }
                    int ux = Math.min(uw - 1, (int) ((sx + 0.5) * uw / sw));
                    int uy = Math.min(uh - 1, (int) ((sy + 0.5) * uh / sh));
                    int bx, by;
                    switch (rot) {
                        case 90: bx = uy; by = bh - 1 - ux; break;
                        case 180: bx = bw - 1 - ux; by = bh - 1 - uy; break;
                        case 270: bx = bw - 1 - uy; by = ux; break;
                        default: bx = ux; by = uy;
                    }
                    mapY[i] = by * a.yRow + bx;
                    mapU[i] = (by >> 1) * a.uRow + (bx >> 1) * a.uPix;
                    mapV[i] = (by >> 1) * a.vRow + (bx >> 1) * a.vPix;
                }
            }
        }

        private static int clamp(int x) {
            return x < 0 ? 0 : Math.min(x, 255);
        }
    }

    // ---- display ----

    private static final class PreviewView extends View {
        private final Bitmap bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Paint stroke = new Paint();
        private final Paint text = new Paint();
        private float[] boxes = new float[0];
        private boolean mirror;

        PreviewView(android.content.Context c) {
            super(c);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(3);
            text.setTextSize(22);
            text.setColor(Color.YELLOW);
        }

        void show(int[] px, float[] b, boolean m) {
            bmp.setPixels(px, 0, S, 0, 0, S, S);
            boxes = b;
            mirror = m;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float size = Math.min(getWidth(), getHeight());
            float k = size / S;
            c.save();
            if (mirror) {
                c.translate(size, 0);
                c.scale(-k, k);
            } else {
                c.scale(k, k);
            }
            c.drawBitmap(bmp, 0, 0, paint);
            c.restore();
            for (int i = 0; i < boxes.length / 6; i++) {
                float x1 = boxes[i * 6], y1 = boxes[i * 6 + 1], x2 = boxes[i * 6 + 2], y2 = boxes[i * 6 + 3];
                if (mirror) {
                    float t = S - x1;
                    x1 = S - x2;
                    x2 = t;
                }
                int cls = Math.max(0, Math.min(COLORS.length - 1, Math.round(boxes[i * 6 + 5])));
                stroke.setColor(COLORS[cls]);
                c.drawRect(x1 * k, y1 * k, x2 * k, y2 * k, stroke);
                c.drawText(NAMES[cls] + String.format(Locale.US, " %.2f", boxes[i * 6 + 4]), x1 * k, Math.max(20, y1 * k - 4), text);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopAll("destroy");
        camThread.quitSafely();
    }
}
