/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.impl.android;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.media.Image;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;

import com.codename1.camera.CameraFacing;
import com.codename1.camera.CameraFrame;
import com.codename1.camera.CameraInfo;
import com.codename1.camera.CameraSessionOptions;
import com.codename1.camera.CapturedPhoto;
import com.codename1.camera.FlashMode;
import com.codename1.camera.FrameFormat;
import com.codename1.camera.FrameListener;
import com.codename1.camera.PhotoCaptureOptions;
import com.codename1.impl.CameraImpl;
import com.codename1.io.FileSystemStorage;
import com.codename1.ui.Display;
import com.codename1.ui.PeerComponent;
import com.codename1.ui.geom.Dimension;
import com.codename1.util.AsyncResource;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/// Android implementation of `CameraImpl` backed by CameraX
/// (`androidx.camera:camera-core` + `camera-camera2` + `camera-lifecycle`
/// + `camera-view` + `camera-video`). Those dependencies are added to the
/// end-user app's `build.gradle` automatically by
/// `AiDependencyTable` (entry "com/codename1/camera/").
///
/// The port itself does not have CameraX on its compile classpath, so every
/// CameraX call goes through [CameraXBackend], implemented in the
/// `camerax` package that the builder keeps, and the generated stub registers
/// ([#setBackend(CameraXBackend)]), only when the app bundles CameraX.
///
/// @hidden
public class AndroidCameraImpl extends CameraImpl {

    private static final String TAG = "AndroidCameraImpl";

    // The CameraX calls, registered by the generated stub when the app bundles
    // CameraX; null means CameraX is absent.
    private static volatile CameraXBackend backend;

    private final Activity activity;
    private Object cameraProvider;
    private Object camera;
    // A focus asked for before CameraX bound, applied once it has; NaN when
    // none is pending. Without it a scanner's first center focus is dropped
    // and the next one is seconds away.
    private volatile float pendingFocusX = Float.NaN;
    private volatile float pendingFocusY = Float.NaN;
    private Object preview;
    private Object imageCapture;
    private Object imageAnalysis;
    private View previewView;
    private final AtomicBoolean listenerBusy = new AtomicBoolean();
    /**
     * The NV21 array of the last frame, handed back to the converter for the
     * next one. Only touched while listenerBusy is held, which is one frame
     * at a time. CameraFrame documents its arrays as valid only during
     * onFrame, which is what makes handing the same one out again legal.
     */
    private byte[] nv21Buffer;
    private volatile FrameListener frameListener;
    private volatile FrameFormat frameFormat = FrameFormat.JPEG;
    private volatile long frameIntervalNanos;
    private long lastFrameNanos;
    private CameraInfo info;
    private CameraSessionOptions options;
    private ExecutorService cameraExecutor;
    private boolean isFrontFacing;
    private volatile boolean closed;
    // The selector the session was bound with, kept so pause/resume and video
    // recording can bind and unbind use cases against the same camera.
    private Object cameraSelector;
    // True between pause() and resume(): the use cases are unbound and CameraX
    // has released the device.
    private volatile boolean paused;
    // Video recording state. VideoCapture is bound only while a recording runs;
    // see startVideoRecording for why it is not bound with the other use cases.
    private Object videoCapture;
    private Object recording;
    private String recordingPath;
    private boolean imageCaptureDroppedForVideo;
    private final Object recordingLock = new Object();
    private AsyncResource<String> pendingStop;
    private Throwable recordingFailure;
    private boolean recordingFinalized;

    public AndroidCameraImpl(Activity activity) {
        this.activity = activity;
    }

    /// Installs the CameraX calls. Called by the generated stub.
    ///
    /// #### Parameters
    ///
    /// - `b`: the backend, or null for none
    public static void setBackend(CameraXBackend b) {
        backend = b;
    }

    private static boolean ensureCameraXResolved() {
        return backend != null;
    }

    // --------------------------------------------------------------------
    // CameraImpl
    // --------------------------------------------------------------------

    @Override
    public CameraInfo[] enumerateCameras() {
        if (!ensureCameraXResolved()) {
            return new CameraInfo[] {
                new CameraInfo("back", CameraFacing.BACK,
                        new Dimension[0], new Dimension[0], false, true)
            };
        }
        CameraInfo[] real = enumerateFromCamera2();
        if (real != null && real.length > 0) {
            return real;
        }
        return new CameraInfo[] {
            new CameraInfo("back", CameraFacing.BACK,
                    new Dimension[] { new Dimension(1920, 1080), new Dimension(1280, 720) },
                    new Dimension[] { new Dimension(1280, 720),  new Dimension(640, 480) },
                    true, true),
            new CameraInfo("front", CameraFacing.FRONT,
                    new Dimension[] { new Dimension(1280, 720),  new Dimension(640, 480) },
                    new Dimension[] { new Dimension(1280, 720) },
                    false, true)
        };
    }

    /// The device's real cameras, as Camera2 reports them: one entry per lens
    /// facing CameraX can select ("back" and "front", the ids open() reads),
    /// taken from the first Camera2 device with that facing -- the one CameraX
    /// picks for `requireLensFacing`. Flash and auto focus are what the device
    /// reports, so a fixed-focus front camera says so instead of claiming focus.
    /// Null when Camera2 cannot be queried; the caller then falls back to a
    /// conservative table.
    private CameraInfo[] enumerateFromCamera2() {
        try {
            android.hardware.camera2.CameraManager mgr =
                    (android.hardware.camera2.CameraManager) activity.getSystemService(Context.CAMERA_SERVICE);
            if (mgr == null) {
                return null;
            }
            CameraInfo back = null;
            CameraInfo front = null;
            String[] ids = mgr.getCameraIdList();
            for (int i = 0; i < ids.length; i++) {
                android.hardware.camera2.CameraCharacteristics cc = mgr.getCameraCharacteristics(ids[i]);
                Integer facing = cc.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING);
                if (facing == null) {
                    continue;
                }
                boolean isFront = facing.intValue()
                        == android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT;
                boolean isBack = facing.intValue()
                        == android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK;
                if ((isFront && front != null) || (isBack && back != null) || (!isFront && !isBack)) {
                    continue;
                }
                CameraInfo ci = camera2Info(isFront ? "front" : "back",
                        isFront ? CameraFacing.FRONT : CameraFacing.BACK, cc);
                if (isFront) {
                    front = ci;
                } else {
                    back = ci;
                }
            }
            java.util.List<CameraInfo> out = new java.util.ArrayList<CameraInfo>(2);
            if (back != null) {
                out.add(back);
            }
            if (front != null) {
                out.add(front);
            }
            return out.toArray(new CameraInfo[out.size()]);
        } catch (Throwable t) {
            Log.w(TAG, "Could not enumerate cameras through Camera2: " + t);
            return null;
        }
    }

    private static CameraInfo camera2Info(String id, CameraFacing facing,
                                          android.hardware.camera2.CameraCharacteristics cc) {
        Boolean flash = cc.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE);
        Float minFocus = cc.get(android.hardware.camera2.CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        int[] afModes = cc.get(android.hardware.camera2.CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        // A fixed-focus lens reports a minimum focus distance of 0 and offers
        // only CONTROL_AF_MODE_OFF.
        boolean autoFocus = false;
        if (minFocus != null && minFocus.floatValue() > 0f && afModes != null) {
            for (int i = 0; i < afModes.length; i++) {
                if (afModes[i] != android.hardware.camera2.CameraMetadata.CONTROL_AF_MODE_OFF) {
                    autoFocus = true;
                    break;
                }
            }
        }
        Dimension[] photo = new Dimension[0];
        Dimension[] previewSizes = new Dimension[0];
        android.hardware.camera2.params.StreamConfigurationMap map =
                cc.get(android.hardware.camera2.CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map != null) {
            photo = toDimensions(map.getOutputSizes(ImageFormat.JPEG));
            previewSizes = toDimensions(map.getOutputSizes(android.graphics.SurfaceTexture.class));
        }
        return new CameraInfo(id, facing, photo, previewSizes,
                flash != null && flash.booleanValue(), autoFocus);
    }

    private static Dimension[] toDimensions(android.util.Size[] sizes) {
        if (sizes == null) {
            return new Dimension[0];
        }
        Dimension[] out = new Dimension[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            out[i] = new Dimension(sizes[i].getWidth(), sizes[i].getHeight());
        }
        return out;
    }

    @Override
    public void open(String cameraId, CameraSessionOptions opts) throws IOException {
        this.options = opts == null ? new CameraSessionOptions() : opts;
        this.isFrontFacing = "front".equals(cameraId);
        this.info = null;
        CameraInfo[] all = enumerateCameras();
        for (int i = 0; i < all.length; i++) {
            if (all[i].getFacing() == (isFrontFacing ? CameraFacing.FRONT : CameraFacing.BACK)) {
                this.info = all[i];
                break;
            }
        }
        if (this.info == null) {
            if (!"__permission_probe__".equals(cameraId)) {
                throw new IOException("This device has no " + (isFrontFacing ? "front" : "back") + " camera");
            }
            this.info = all.length > 0 ? all[0]
                    : new CameraInfo(cameraId, CameraFacing.BACK, new Dimension[0], new Dimension[0], false, false);
        }

        if ("__permission_probe__".equals(cameraId)) {
            requireCameraPermission();
            if (options.isCaptureAudio()) requireAudioPermission();
            return;
        }

        if (!ensureCameraXResolved()) {
            throw new IOException("CameraX is not on the runtime classpath. "
                    + "Make sure the build server injected the androidx.camera deps.");
        }

        requireCameraPermission();
        if (options.isCaptureAudio()) requireAudioPermission();

        cameraExecutor = Executors.newSingleThreadExecutor();

        try {
            final CameraXBackend cx = backend;
            // Build a CameraSelector for our facing.
            Object selector = cx.createSelector(isFrontFacing);
            cameraSelector = selector;

            preview = cx.createPreview();
            imageCapture = cx.createImageCapture();

            // ImageAnalysis, keeping only the latest frame.
            android.util.Size target = analysisTargetSize(options);
            imageAnalysis = cx.createImageAnalysis(target.getWidth(), target.getHeight());

            installFrameAnalyzer();

            // Get the singleton ProcessCameraProvider asynchronously and bind.
            final Object cameraSelectorFinal = selector;
            final IOException[] openErr = new IOException[1];
            final Object lock = new Object();
            final boolean[] done = new boolean[1];
            final Object[] futureProvider = new Object[1];
            // The listener reads the future under the lock, so it cannot see the
            // slot before this assignment even when the future is already done.
            synchronized (lock) {
            futureProvider[0] = cx.requestProvider(activity.getApplicationContext(), new Runnable() {
                @Override public void run() {
                    try {
                        if (closed) {
                            throw new IOException("Camera closed before binding");
                        }
                        // CameraX checks Android's main thread in both PreviewView and
                        // setSurfaceProvider. The caller is normally the CN1 EDT.
                        // Attach the provider before binding, so the camera cannot start
                        // opening with a Preview that has no surface provider.
                        preparePreview();
                        Object future;
                        synchronized (lock) {
                            future = futureProvider[0];
                        }
                        cameraProvider = cx.getProvider(future);
                        camera = cx.bind(cameraProvider, cameraSelectorFinal,
                                new Object[] { preview, imageCapture, imageAnalysis });
                        float fx = pendingFocusX;
                        float fy = pendingFocusY;
                        pendingFocusX = Float.NaN;
                        if (!Float.isNaN(fx)) {
                            focus(fx, fy);
                        }
                    } catch (Throwable t) {
                        openErr[0] = new IOException("CameraX bind failed: " + t.getMessage(), t);
                    } finally {
                        synchronized (lock) { done[0] = true; lock.notifyAll(); }
                    }
                }
            }, mainExecutor());
            }

            // Wait up to 5s for binding.
            synchronized (lock) {
                long deadline = System.currentTimeMillis() + 5000;
                while (!done[0] && System.currentTimeMillis() < deadline) {
                    try { lock.wait(200); } catch (InterruptedException ignored) { }
                }
            }
            if (openErr[0] != null) throw openErr[0];
            if (camera == null) throw new IOException("CameraX bind timed out");
        } catch (IOException e) {
            close();
            throw e;
        } catch (Throwable t) {
            close();
            throw new IOException("Could not open Android camera: " + t.getMessage(), t);
        }
    }

    // Called only by the main-executor binding callback. Keep the native View
    // setup here, but create the CN1 peer on the calling (CN1 EDT) thread.
    private void preparePreview() throws Exception {
        previewView = backend.createPreviewView(activity, preview);
    }

    @Override
    public PeerComponent createPreviewPeer() {
        return closed || previewView == null ? null : PeerComponent.create(previewView);
    }

    @Override
    public void takePhoto(final PhotoCaptureOptions opts, final AsyncResource<CapturedPhoto> result) {
        if (imageCapture == null) {
            result.error(new IllegalStateException("Camera not opened"));
            return;
        }
        if (imageCaptureDroppedForVideo) {
            result.error(new IllegalStateException("This device cannot take a photo while it records video"));
            return;
        }
        if (paused) {
            result.error(new IllegalStateException("Camera session is paused"));
            return;
        }
        // The to-file takePicture overload; the JPEG is read back into memory
        // before the AsyncResource resolves.
        try {
            final String filePath = opts.getFilePath() != null
                    ? opts.getFilePath()
                    : tempPhotoPath();
            final File outputFile = new File(absolutePath(filePath));
            backend.takePicture(imageCapture, outputFile, cameraExecutor,
                    new ImageSavedHandler(outputFile, filePath, result));
        } catch (Throwable t) {
            result.error(t);
        }
    }

    /// Static inner class so SpotBugs doesn't flag it as SIC_INNER_SHOULD_BE_STATIC_ANON
    /// (and so we don't pin the AndroidCameraImpl instance for the duration of
    /// a slow shutter / write).
    private static final class ImageSavedHandler implements CameraXBackend.PhotoCallback {
        private final File outputFile;
        private final String filePath;
        private final AsyncResource<CapturedPhoto> result;

        ImageSavedHandler(File outputFile, String filePath, AsyncResource<CapturedPhoto> result) {
            this.outputFile = outputFile;
            this.filePath = filePath;
            this.result = result;
        }

        @Override public void onSaved() {
            Display.getInstance().callSerially(new Runnable() {
                @Override public void run() {
                    try {
                        byte[] bytes = readAll(outputFile);
                        int[] wh = readJpegSize(bytes);
                        result.complete(new CapturedPhoto(
                                bytes, filePath, wh[0], wh[1]));
                    } catch (Throwable t) {
                        result.error(t);
                    }
                }
            });
        }

        @Override public void onError(final Throwable t) {
            Display.getInstance().callSerially(new Runnable() {
                @Override public void run() { result.error(t); }
            });
        }
    }

    @Override
    public void startVideoRecording(final String filePath, final boolean audio) throws IOException {
        // CameraX records through VideoCapture<Recorder> (androidx.camera:
        // camera-video, which the build injects with the rest of CameraX).
        //
        // VideoCapture is bound only while a recording runs. Preview +
        // ImageCapture + ImageAnalysis + VideoCapture is a combination a
        // LIMITED-level device does not guarantee, and binding it up front
        // would make open() fail on such a device for every session, including
        // the ones that never record. If the device refuses the fourth use
        // case, ImageCapture is unbound for the length of the recording and
        // bound again afterwards; a takePhoto() meanwhile reports why.
        if (closed || camera == null) {
            throw new IOException("Camera not opened");
        }
        if (paused) {
            throw new IOException("Camera session is paused");
        }
        if (audio) {
            requireAudioPermission();
        }
        synchronized (recordingLock) {
            if (recording != null) {
                throw new IOException("A video recording is already in progress");
            }
            pendingStop = null;
            recordingFailure = null;
            recordingFinalized = false;
        }
        final File outputFile = new File(absolutePath(filePath));
        File parent = outputFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Could not create " + parent);
        }
        try {
            final CameraXBackend cx = backend;
            final Object vc = cx.createVideoCapture();
            final RecordEventHandler listener = new RecordEventHandler(this, filePath);

            runOnMainAndWait(new MainTask() {
                @Override public void run() throws Exception {
                    try {
                        bindUseCases(new Object[] { vc });
                    } catch (Throwable first) {
                        // Too many use cases for this device: make room.
                        unbindUseCases(new Object[] { imageCapture });
                        imageCaptureDroppedForVideo = true;
                        try {
                            bindUseCases(new Object[] { vc });
                        } catch (Exception second) {
                            restoreAfterVideo(null);
                            throw second;
                        }
                    }
                    videoCapture = vc;
                    Object rec = cx.startRecording(vc, activity.getApplicationContext(), outputFile,
                            audio, mainExecutor(), listener);
                    synchronized (recordingLock) {
                        recording = rec;
                        recordingPath = filePath;
                    }
                }
            });
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException("Could not start video recording: " + t, t);
        }
    }

    @Override
    public void stopVideoRecording(AsyncResource<String> result) {
        Object rec;
        boolean finalized;
        Throwable failure;
        String path;
        synchronized (recordingLock) {
            rec = recording;
            finalized = recordingFinalized;
            failure = recordingFailure;
            path = recordingPath;
            if (rec == null && !finalized) {
                if (result != null) {
                    result.error(new IllegalStateException("Video recording not active"));
                }
                return;
            }
            if (!finalized) {
                pendingStop = result;
            }
        }
        if (finalized) {
            // The recording already ended on its own (an error, or the storage
            // filled up): report that outcome.
            synchronized (recordingLock) {
                recordingFinalized = false;
                recordingPath = null;
            }
            deliverStop(result, path, failure);
            return;
        }
        try {
            backend.stopRecording(rec);
        } catch (Throwable t) {
            synchronized (recordingLock) {
                pendingStop = null;
            }
            deliverStop(result, null, t);
        }
    }

    /// Called on the Android main thread with every VideoRecordEvent; only the
    /// Finalize event matters -- it is the one that says the file is complete.
    private static final class RecordEventHandler implements CameraXBackend.RecordingCallback {
        private final AndroidCameraImpl owner;
        private final String path;

        RecordEventHandler(AndroidCameraImpl owner, String path) {
            this.owner = owner;
            this.path = path;
        }

        @Override public void onFinalized(int code, Throwable cause) {
            Throwable failure = null;
            // ERROR_SOURCE_INACTIVE (4) still writes a usable file when the
            // camera was released mid-recording; every other code means the
            // file is missing or truncated.
            if (code != 0 && code != 4) {
                failure = new IOException("Video recording failed (CameraX error " + code + ")"
                        + (cause != null ? ": " + cause.getMessage() : ""));
            }
            owner.onRecordingFinalized(path, failure);
        }
    }

    private void onRecordingFinalized(String path, Throwable failure) {
        AsyncResource<String> stop;
        synchronized (recordingLock) {
            recording = null;
            stop = pendingStop;
            pendingStop = null;
            if (stop == null) {
                // Nobody has asked to stop yet: keep the outcome for them.
                recordingFinalized = true;
                recordingFailure = failure;
            } else {
                recordingPath = null;
            }
        }
        try {
            restoreAfterVideo(videoCapture);
        } catch (Throwable t) {
            Log.w(TAG, "Could not restore the camera after recording: " + t);
        }
        if (stop != null) {
            deliverStop(stop, path, failure);
        }
    }

    // Main thread only.
    private void restoreAfterVideo(Object vc) throws Exception {
        if (vc != null) {
            unbindUseCases(new Object[] { vc });
        }
        videoCapture = null;
        if (imageCaptureDroppedForVideo) {
            imageCaptureDroppedForVideo = false;
            if (!closed && !paused) {
                bindUseCases(new Object[] { imageCapture });
            }
        }
    }

    private static void deliverStop(final AsyncResource<String> result, final String path, final Throwable failure) {
        if (result == null) {
            return;
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override public void run() {
                if (failure != null) {
                    result.error(failure);
                } else {
                    result.complete(path);
                }
            }
        });
    }

    private interface MainTask {
        void run() throws Exception;
    }

    private static final class MainTaskRunner implements Runnable {
        private final MainTask task;
        private final Exception[] err;
        private final CountDownLatch done;

        MainTaskRunner(MainTask task, Exception[] err, CountDownLatch done) {
            this.task = task;
            this.err = err;
            this.done = done;
        }

        // Whether the task started, or was abandoned before it could. A task
        // the caller gave up on must not run later: it would bind use cases
        // and start a recording the caller was told had failed.
        private boolean started;
        private boolean cancelled;

        synchronized boolean cancel() {
            if (started) {
                return false;
            }
            cancelled = true;
            return true;
        }

        private synchronized boolean begin() {
            if (cancelled) {
                return false;
            }
            started = true;
            return true;
        }

        @Override public void run() {
            if (!begin()) {
                done.countDown();
                return;
            }
            try {
                task.run();
            } catch (Exception e) {
                err[0] = e;
            } finally {
                done.countDown();
            }
        }
    }

    /// Runs `task` on the Android main thread -- where CameraX wants binding
    /// and PreviewView calls -- and waits for it, up to five seconds.
    private void runOnMainAndWait(final MainTask task) throws IOException {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                task.run();
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException(String.valueOf(e), e);
            }
            return;
        }
        final Exception[] err = new Exception[1];
        final CountDownLatch done = new CountDownLatch(1);
        MainTaskRunner runner = new MainTaskRunner(task, err, done);
        activity.runOnUiThread(runner);
        boolean interrupted = false;
        try {
            for (;;) {
                try {
                    if (!done.await(5, TimeUnit.SECONDS)) {
                        if (runner.cancel()) {
                            throw new IOException("Timed out waiting for the Android main thread");
                        }
                        // Already running: its outcome is the answer, so wait for it.
                        continue;
                    }
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (err[0] != null) {
            Throwable cause = err[0];
            if (cause instanceof IOException) {
                throw (IOException) cause;
            }
            throw new IOException(String.valueOf(cause), cause);
        }
    }

    // Main thread only.
    private void bindUseCases(Object[] cases) throws Exception {
        if (cameraProvider == null) {
            throw new IOException("Camera not opened");
        }
        camera = backend.bind(cameraProvider, cameraSelector, cases);
    }

    // Main thread only.
    private void unbindUseCases(Object[] cases) throws Exception {
        if (cameraProvider == null) {
            return;
        }
        int n = 0;
        for (int i = 0; i < cases.length; i++) {
            if (cases[i] != null) {
                n++;
            }
        }
        Object[] useCases = new Object[n];
        int j = 0;
        for (int i = 0; i < cases.length; i++) {
            if (cases[i] != null) {
                useCases[j++] = cases[i];
            }
        }
        backend.unbind(cameraProvider, useCases);
    }

    @Override
    public void setFrameListener(FrameListener listener, FrameFormat format, int maxFps) {
        this.frameFormat = format == null ? FrameFormat.JPEG : format;
        this.frameIntervalNanos = maxFps > 0 ? 1000000000L / maxFps : 0;
        this.frameListener = listener;
    }

    private void installFrameAnalyzer() {
        if (imageAnalysis == null) return;
        try {
            backend.setAnalyzer(imageAnalysis, cameraExecutor, new CameraXBackend.FrameAnalyzer() {
                @Override public void analyze(Object frame) {
                    onImageProxy(frame);
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "Could not install frame analyzer: " + t.getMessage());
        }
    }

    private void onImageProxy(Object imageProxy) {
        FrameListener l = frameListener;
        if (l == null) {
            // Always close the proxy or CameraX will stop delivering.
            closeImageProxy(imageProxy);
            return;
        }
        if (!listenerBusy.compareAndSet(false, true)) {
            closeImageProxy(imageProxy);
            return;
        }
        try {
            long now = System.nanoTime();
            if (lastFrameNanos != 0 && now - lastFrameNanos < frameIntervalNanos) {
                return;
            }
            CameraFrame frame;
            try {
                Image img = backend.frameImage(imageProxy);
                int rotation = backend.frameRotation(imageProxy);
                frame = img == null ? null : createFrame(img, rotation, now, frameFormat, nv21Buffer);
                if (frame != null && frame.getRawBytes() != null) {
                    nv21Buffer = frame.getRawBytes();
                }
            } catch (Throwable t) {
                Log.w(TAG, "Frame conversion failed: " + t.getMessage());
                return;
            }
            if (frame != null) {
                lastFrameNanos = now;
                l.onFrame(frame);
            }
        } finally {
            listenerBusy.set(false);
            closeImageProxy(imageProxy);
        }
    }

    /**
     * The resolution frames are analysed at when the session names none.
     *
     * A session that asks for NV21 frames -- every Vision scanner -- used to
     * get 640x480, which is too few pixels per module for a dense code such
     * as a PDF417: it read on a phone with a sharp lens and failed on others.
     * It now gets 1440x1080. That is 4:3 on purpose: the Preview use case is
     * 4:3 by default, so what is analysed stays exactly what is shown and a
     * rectangle a detector reports still maps onto the preview. 1080p would
     * crop the analysed field to 16:9 for no more pixels across a code that
     * fills the short side. This is a request, not a guarantee: CameraX picks
     * the nearest size the device supports for the three use cases bound
     * together, so a limited camera answers with less.
     *
     * Every other session keeps 640x480: JPEG, and RGBA8888, which this port
     * answers with JPEG. Each of their frames is compressed on the analysis
     * thread whether or not anyone reads it closely.
     *
     * CameraX reads the size in the display's current rotation, not the
     * sensor's, so the default is turned to match. The display is asked, not
     * the window: in split screen a window can be wider than tall on a
     * display that is portrait. A size the application asked for is passed
     * through as it always was.
     */
    private android.util.Size analysisTargetSize(CameraSessionOptions options) {
        boolean portrait = false;
        try {
            android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
            activity.getWindowManager().getDefaultDisplay().getRealMetrics(metrics);
            portrait = metrics.heightPixels > metrics.widthPixels;
        } catch (Throwable t) {
            Log.w(TAG, "Could not read the display orientation: " + t);
        }
        int[] size = AndroidCameraFrameConverter.analysisSize(
                options.getPreviewWidth(), options.getPreviewHeight(),
                options.getFrameFormat() == FrameFormat.NV21,
                portrait);
        return new android.util.Size(size[0], size[1]);
    }

    private static void closeImageProxy(Object imageProxy) {
        CameraXBackend b = backend;
        if (b != null) {
            b.closeFrame(imageProxy);
        }
    }

    private static CameraFrame createFrame(Image image, int rotation, long timestamp,
                                           FrameFormat requested, byte[] reuse) {
        final int w = image.getWidth();
        final int h = image.getHeight();
        if (image.getFormat() == ImageFormat.JPEG) {
            ByteBuffer buf = image.getPlanes()[0].getBuffer().duplicate();
            byte[] jpeg = new byte[buf.remaining()];
            buf.get(jpeg);
            return new CameraFrame(jpeg, null, w, h, rotation, timestamp, requested);
        }
        if (image.getFormat() != ImageFormat.YUV_420_888) {
            throw new IllegalArgumentException("Unsupported camera image format");
        }
        Image.Plane[] planes = image.getPlanes();
        final byte[] nv21 = AndroidCameraFrameConverter.toNV21(w, h,
                planes[0].getBuffer(), planes[0].getRowStride(), planes[0].getPixelStride(),
                planes[1].getBuffer(), planes[1].getRowStride(), planes[1].getPixelStride(),
                planes[2].getBuffer(), planes[2].getRowStride(), planes[2].getPixelStride(),
                reuse);
        CameraFrame.JpegEncoder encoder = new CameraFrame.JpegEncoder() {
            public byte[] encode() {
                YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21, w, h, null);
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                if (!yuv.compressToJpeg(new Rect(0, 0, w, h), 80, baos)) {
                    throw new IllegalStateException("Could not encode camera frame");
                }
                return baos.toByteArray();
            }
        };
        if (requested == FrameFormat.NV21) {
            return new CameraFrame(null, nv21, w, h, rotation, timestamp, requested, encoder);
        }
        // JPEG remains the fallback for raw formats this port cannot expose.
        return new CameraFrame(encoder.encode(), null, w, h, rotation, timestamp, requested);
    }

    @Override
    public void setFlashMode(FlashMode mode) {
        // TORCH is not an ImageCapture flash mode: ImageCapture only decides
        // whether the flash fires for a still, so mapping TORCH onto it lit
        // nothing and the scanner's torch button did nothing on Android. The
        // continuous light is CameraControl#enableTorch, which needs no
        // permission beyond CAMERA.
        boolean torch = mode == FlashMode.TORCH;
        if (imageCapture != null) {
            try {
                // ImageCapture.FLASH_MODE_AUTO = 0, _ON = 1, _OFF = 2. With the
                // torch lit the still needs no flash of its own.
                int code = mode == FlashMode.ON ? 1
                        : mode == FlashMode.AUTO ? 0
                        : 2;
                backend.setFlashMode(imageCapture, code);
            } catch (Throwable t) {
                Log.w(TAG, "Could not set flash mode: " + t);
            }
        }
        try {
            Object cam = camera;
            if (cam != null) {
                backend.enableTorch(cam, torch);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not switch torch: " + t);
        }
    }

    @Override
    public void setZoom(float ratio) {
        try {
            Object cam = camera;
            if (cam != null) {
                backend.setZoomRatio(cam, ratio);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not set zoom: " + t);
        }
    }


    @Override
    public void focus(float xNorm, float yNorm) {
        if (!closed && !paused && camera == null) {
            pendingFocusY = yNorm;
            pendingFocusX = xNorm;
            return;
        }
        if (closed || paused || camera == null || (info != null && !info.hasAutoFocus())) {
            return;
        }
        final float x = Math.max(0f, Math.min(1f, xNorm));
        final float y = Math.max(0f, Math.min(1f, yNorm));
        // PreviewView's factory maps a point on the view through its scale type
        // and rotation onto the sensor, so (x, y) means the same spot the user
        // sees. It has to be asked on the main thread, and only works once the
        // view is laid out; before that the point is taken relative to the
        // analysed frame, which covers the same field of view.
        activity.runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    if (closed || paused || camera == null) {
                        return;
                    }
                    View laidOut = null;
                    float px = x;
                    float py = y;
                    if (previewView != null && previewView.getWidth() > 0 && previewView.getHeight() > 0) {
                        laidOut = previewView;
                        px = x * previewView.getWidth();
                        py = y * previewView.getHeight();
                    }
                    backend.focus(camera, laidOut, px, py);
                } catch (Throwable t) {
                    Log.w(TAG, "Could not focus: " + t);
                }
            }
        });
    }

    @Override
    public void pause() {
        // CameraSession's contract: pause releases the hardware (so a modal
        // Capture, or another app, can open the camera) while the session
        // object survives. CameraX releases the device when its last use case
        // is unbound. A recording in progress ends here, the same way it ends
        // when CameraX loses the camera: its file is finalized and stop()
        // reports it.
        if (closed || paused) {
            return;
        }
        paused = true;
        Object rec;
        synchronized (recordingLock) {
            rec = recording;
        }
        if (rec != null) {
            try {
                backend.stopRecording(rec);
            } catch (Throwable t) {
                Log.w(TAG, "Could not stop the recording on pause: " + t);
            }
        }
        try {
            runOnMainAndWait(new MainTask() {
                @Override public void run() throws Exception {
                    unbindUseCases(new Object[] { preview, imageCapture, imageAnalysis, videoCapture });
                }
            });
        } catch (IOException e) {
            Log.e(TAG, "Could not release the camera on pause", e);
        }
    }

    @Override
    public void resume() {
        if (closed || !paused) {
            return;
        }
        try {
            runOnMainAndWait(new MainTask() {
                @Override public void run() throws Exception {
                    paused = false;
                    bindUseCases(imageCaptureDroppedForVideo
                            ? new Object[] { preview, imageAnalysis }
                            : new Object[] { preview, imageCapture, imageAnalysis });
                }
            });
        } catch (IOException e) {
            paused = false;
            Log.e(TAG, "Could not re-acquire the camera on resume", e);
        }
    }

    @Override
    public void close() {
        final ExecutorService executor;
        synchronized (this) {
            if (closed) return;
            closed = true;
            executor = cameraExecutor;
            cameraExecutor = null;
        }
        frameListener = null;
        Object rec;
        synchronized (recordingLock) {
            rec = recording;
        }
        if (rec != null) {
            // Finalizes the file; a pending stopVideoRecording still gets it.
            try {
                backend.stopRecording(rec);
            } catch (Throwable t) {
                Log.w(TAG, "Could not stop the recording on close: " + t);
            }
        }
        // Native state belongs to the main-thread callback until it completes.
        // A stalled main thread must not turn open's timeout into an EDT hang.
        final CountDownLatch unbound = new CountDownLatch(1);
        boolean dispatched = false;
        boolean interrupted = false;
        try {
            activity.runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        // Deferred cleanup must not unbind a newer session,
                        // so only this session's use cases are named.
                        unbindUseCases(new Object[] { preview, imageCapture, imageAnalysis, videoCapture });
                    } catch (Throwable t) {
                        Log.e(TAG, "Could not unbind camera", t);
                    } finally {
                        clearCameraReferences();
                        unbound.countDown();
                    }
                }
            });
            dispatched = true;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
            for (;;) {
                try {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0 || !unbound.await(remaining, TimeUnit.NANOSECONDS)) {
                        Log.w(TAG, "Camera teardown deferred until Android main thread resumes");
                    }
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "Could not dispatch camera teardown", t);
        } finally {
            // If dispatched, only that callback may clear the references: it
            // can still need them after this bounded wait has returned.
            if (!dispatched) {
                clearCameraReferences();
            }
            if (executor != null) {
                executor.shutdown();
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void clearCameraReferences() {
        previewView = null;
        camera = null;
        preview = null;
        imageCapture = null;
        imageAnalysis = null;
        videoCapture = null;
        cameraProvider = null;
    }

    // --------------------------------------------------------------------
    // Helpers
    // --------------------------------------------------------------------

    private void requireCameraPermission() throws IOException {
        if (!AndroidNativeUtil.checkForPermission(Manifest.permission.CAMERA,
                "Required to access the camera.")) {
            throw new IOException("Camera permission denied");
        }
    }

    private void requireAudioPermission() throws IOException {
        if (!AndroidNativeUtil.checkForPermission(Manifest.permission.RECORD_AUDIO,
                "Required to capture audio for video recording.")) {
            throw new IOException("Microphone permission denied");
        }
    }

    private static Executor mainExecutor() {
        final Handler h = new Handler(Looper.getMainLooper());
        return new Executor() {
            @Override public void execute(Runnable r) { h.post(r); }
        };
    }

    private static String tempPhotoPath() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String dir = fs.getAppHomePath();
        if (!dir.endsWith("/")) dir += "/";
        return dir + "cn1_photo_" + System.currentTimeMillis() + ".jpg";
    }

    private static String absolutePath(String fsStoragePath) {
        // Map FileSystemStorage path (file://...) to a plain filesystem path.
        if (fsStoragePath.startsWith("file:")) {
            return fsStoragePath.substring(fsStoragePath.indexOf(':') + 1);
        }
        return fsStoragePath;
    }

    private static byte[] readAll(File f) throws IOException {
        java.io.InputStream in = new java.io.FileInputStream(f);
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) baos.write(buf, 0, n);
            return baos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static int[] readJpegSize(byte[] bytes) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
        return new int[] { o.outWidth, o.outHeight };
    }
}
