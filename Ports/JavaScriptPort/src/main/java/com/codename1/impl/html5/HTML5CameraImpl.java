/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl.html5;

import com.codename1.camera.CameraFacing;
import com.codename1.camera.CameraFrame;
import com.codename1.camera.CameraInfo;
import com.codename1.camera.CameraSessionOptions;
import com.codename1.camera.CapturedPhoto;
import com.codename1.camera.FlashMode;
import com.codename1.camera.FrameFormat;
import com.codename1.camera.FrameListener;
import com.codename1.camera.PhotoCaptureOptions;
import com.codename1.html5.js.JSBody;
import com.codename1.html5.js.browser.TimerHandler;
import com.codename1.html5.js.browser.Window;
import com.codename1.html5.js.dom.HTMLVideoElement;
import com.codename1.impl.CameraImpl;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.io.Log;
import com.codename1.ui.PeerComponent;
import com.codename1.ui.geom.Dimension;
import com.codename1.util.AsyncResource;
import com.codename1.util.Base64;

import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/// JavaScript / browser implementation of `CameraImpl` backed by the
/// MediaDevices `getUserMedia` API.
///
/// On the worker ParparVM port `navigator.mediaDevices`, the `<video>` element
/// and the capture `<canvas>` all live on the MAIN thread -- they cannot be
/// touched from the worker and a MediaStream cannot be structured-cloned across
/// the worker boundary. So the whole media session runs on the main thread
/// behind host natives (`nativeCameraOpen/Size/Grab/Close`): the worker only
/// holds the opaque `<video>` host-ref, which it hands to `PeerComponent` for
/// the live preview and back to the host to grab still frames as JPEG.
///
/// **Browser caveats**: getUserMedia requires a secure context (HTTPS or
/// localhost) and a user gesture -- `Camera.open(...)` must originate from a tap.
///
/// Torch, zoom and focus go through `MediaStreamTrack` constraints, applied
/// only when the track lists them in its capabilities (Chrome on Android exposes
/// them for most rear cameras; desktop webcams and Safari mostly do not, and
/// then each call is the documented no-op). Video is recorded with
/// `MediaRecorder` over the preview's stream -- MP4 where the browser can write
/// it, WebM otherwise -- and written to the requested path when it stops.
/// `pause()` stops the tracks, releasing the camera, and `resume()` asks for
/// the same device again.
///
/// @hidden
public class HTML5CameraImpl extends CameraImpl {

    private static final int DEFAULT_W = 640;
    private static final int DEFAULT_H = 480;

    private HTMLVideoElement video;
    private CameraSessionOptions options;
    private CameraInfo info;
    private final AtomicBoolean listenerBusy = new AtomicBoolean();
    private volatile FrameListener frameListener;
    private volatile FrameFormat frameFormat = FrameFormat.JPEG;
    private int frameMaxFps = 5;
    private int frameTimerHandle;
    private boolean closed;
    private boolean isFrontFacing;
    private boolean paused;
    // Resume opens a fresh stream at default constraints, so the torch and
    // zoom asked for (before or during the pause) are re-applied from here.
    private boolean torch;
    private float zoom = 1f;
    private String recordingPath;

    @Override
    public CameraInfo[] enumerateCameras() {
        return new CameraInfo[] {
            new CameraInfo("user", CameraFacing.FRONT,
                    new Dimension[0], new Dimension[0], false, true),
            new CameraInfo("environment", CameraFacing.BACK,
                    new Dimension[0], new Dimension[0], false, true)
        };
    }

    @Override
    public void open(String cameraId, CameraSessionOptions opts) throws IOException {
        this.options = opts == null ? new CameraSessionOptions() : opts;
        this.frameMaxFps = Math.max(1, Math.min(15, options.getFrameMaxFps() > 0 ? options.getFrameMaxFps() : 5));
        this.isFrontFacing = "user".equals(cameraId) || "front".equals(cameraId);
        this.info = new CameraInfo(cameraId == null ? "environment" : cameraId,
                isFrontFacing ? CameraFacing.FRONT : CameraFacing.BACK,
                new Dimension[0], new Dimension[0], false, true);

        if ("__permission_probe__".equals(cameraId)) {
            return;
        }
        if (!nativeCameraSupported()) {
            throw new IOException("navigator.mediaDevices.getUserMedia is not available");
        }
        // Blocking host call: getUserMedia + build the <video>, on the main
        // thread. Returns the opaque video host-ref (or null on deny/timeout).
        HTMLVideoElement v = nativeCameraOpen(isFrontFacing ? "user" : "environment",
                options.isCaptureAudio());
        if (v == null) {
            throw new IOException("getUserMedia failed: " + nativeCameraLastError());
        }
        this.video = v;
    }

    @Override
    public PeerComponent createPreviewPeer() {
        if (video == null) {
            return null;
        }
        return PeerComponent.create(video);
    }

    @Override
    public void takePhoto(PhotoCaptureOptions opts, AsyncResource<CapturedPhoto> result) {
        if (video == null) {
            result.error(new IllegalStateException("Camera not opened"));
            return;
        }
        final PhotoCaptureOptions o = opts == null ? new PhotoCaptureOptions() : opts;
        final AsyncResource<CapturedPhoto> out = result;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    out.complete(grab(o.getWidth(), o.getHeight(), o.getJpegQuality(),
                            o.getFilePath(), true));
                } catch (Throwable t) {
                    out.error(t);
                }
            }
        }, "cn1-html5-camera-photo").start();
    }

    /// Grab a single JPEG still from the live video on the main thread. Returns a
    /// CapturedPhoto (and optionally persists it to {@code filePath}).
    private CapturedPhoto grab(int reqW, int reqH, int quality, String filePath,
            boolean persist) throws IOException {
        String packed = nativeCameraGrab(video, reqW, reqH,
                (quality > 0 ? quality : 90) / 100.0);
        if (packed == null) {
            throw new IOException("Failed to capture camera frame");
        }
        int c1 = packed.indexOf(',');
        int c2 = packed.indexOf(',', c1 + 1);
        if (c1 < 0 || c2 < 0) {
            throw new IOException("Malformed camera frame response");
        }
        int w = parseInt(packed.substring(0, c1), DEFAULT_W);
        int h = parseInt(packed.substring(c1 + 1, c2), DEFAULT_H);
        byte[] jpeg = Base64.decode(packed.substring(c2 + 1).getBytes());
        String path = filePath;
        if (persist) {
            path = path != null ? path : tempPath();
            writeBytes(path, jpeg);
        }
        return new CapturedPhoto(jpeg, path, w, h);
    }

    @Override
    public void startVideoRecording(String filePath, boolean audio) throws IOException {
        if (closed || video == null) {
            throw new IOException("Camera not opened");
        }
        if (paused) {
            throw new IOException("Camera session is paused");
        }
        if (recordingPath != null) {
            throw new IOException("A video recording is already in progress");
        }
        String err = nativeCameraRecordStart(video, audio);
        if (err != null && err.length() > 0) {
            throw new IOException(err);
        }
        recordingPath = filePath;
    }

    @Override
    public void stopVideoRecording(AsyncResource<String> result) {
        String path = recordingPath;
        recordingPath = null;
        if (path == null || video == null) {
            if (result != null) {
                result.error(new IllegalStateException("Recording not active"));
            }
            return;
        }
        try {
            // "<mime>\n<base64>": the whole file, assembled on the main thread.
            String packed = nativeCameraRecordStop(video);
            int nl = packed == null ? -1 : packed.indexOf('\n');
            if (nl < 0) {
                throw new IOException("The browser recorded no video");
            }
            writeBytes(path, Base64.decode(packed.substring(nl + 1).getBytes("UTF-8")));
            if (result != null) {
                result.complete(path);
            }
        } catch (Throwable t) {
            if (result != null) {
                result.error(t);
            }
        }
    }

    @Override
    public void setFrameListener(FrameListener listener, FrameFormat format, int maxFps) {
        this.frameListener = listener;
        this.frameFormat = format == null ? FrameFormat.JPEG : format;
        if (maxFps > 0) {
            this.frameMaxFps = Math.max(1, Math.min(15, maxFps));
        }

        if (listener == null) {
            if (frameTimerHandle != 0) {
                Window.clearInterval(frameTimerHandle);
                frameTimerHandle = 0;
            }
            return;
        }
        if (frameTimerHandle != 0) {
            Window.clearInterval(frameTimerHandle);
        }
        int periodMs = Math.max(67, 1000 / frameMaxFps);
        frameTimerHandle = Window.setInterval(new TimerHandler() {
            @Override public void onTimer() { deliverFrame(); }
        }, periodMs);
    }

    private void deliverFrame() {
        if (closed || video == null) {
            return;
        }
        FrameListener l = frameListener;
        if (l == null) {
            return;
        }
        if (!listenerBusy.compareAndSet(false, true)) {
            return;
        }
        try {
            // Preview frames are transient. Persisting every interval frame
            // filled browser storage and made camera delivery progressively
            // slower; only takePhoto() writes a file.
            CapturedPhoto cp = grab(0, 0, 80, null, false);
            l.onFrame(new CameraFrame(cp.getJpegBytes(), null, cp.getWidth(), cp.getHeight(), 0,
                    System.nanoTime(), frameFormat));
        } catch (Throwable t) {
            Log.e(t);
        } finally {
            listenerBusy.set(false);
        }
    }

    // The web has a torch, not a flash fired with the shot: TORCH and ON both
    // light it (a still taken with it lit is lit), AUTO cannot be honoured and
    // leaves it off, as OFF does.
    @Override
    public void setFlashMode(FlashMode mode) {
        torch = mode == FlashMode.TORCH || mode == FlashMode.ON;
        if (video != null && !paused) {
            nativeCameraControl(video, "torch", torch ? 1 : 0, 0);
        }
    }

    @Override
    public void setZoom(float ratio) {
        zoom = ratio;
        if (video != null && !paused) {
            nativeCameraControl(video, "zoom", ratio, 0);
        }
    }

    @Override
    public void focus(float xNorm, float yNorm) {
        if (video != null && !paused) {
            nativeCameraControl(video, "focus",
                    Math.max(0, Math.min(1, xNorm)), Math.max(0, Math.min(1, yNorm)));
        }
    }

    /// Releases the camera: the tracks are stopped, so the browser's camera
    /// indicator goes off and another page can open it. A recording in
    /// progress is ended first and kept for the next stop request.
    @Override
    public void pause() {
        if (video == null || paused) {
            return;
        }
        paused = true;
        try { nativeCameraSuspend(video); } catch (Throwable t) { Log.e(t); }
    }

    @Override
    public void resume() {
        if (video == null || !paused) {
            return;
        }
        paused = false;
        try {
            if (!nativeCameraResume(video)) {
                Log.p("Camera resume failed: " + nativeCameraLastError(), Log.ERROR);
            } else {
                if (torch) {
                    nativeCameraControl(video, "torch", 1, 0);
                }
                if (zoom != 1f) {
                    nativeCameraControl(video, "zoom", zoom, 0);
                }
            }
        } catch (Throwable t) {
            Log.e(t);
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (frameTimerHandle != 0) {
            Window.clearInterval(frameTimerHandle);
            frameTimerHandle = 0;
        }
        if (video != null) {
            try { nativeCameraClose(video); } catch (Throwable ignored) { }
            video = null;
        }
        frameListener = null;
    }

    private static int parseInt(String s, int dflt) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return dflt;
        }
    }

    private static String tempPath() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String dir = fs.getAppHomePath();
        if (!dir.endsWith("/")) {
            dir += "/";
        }
        return dir + "cn1_photo_" + System.currentTimeMillis() + ".jpg";
    }

    private static void writeBytes(String path, byte[] data) throws IOException {
        OutputStream os = null;
        try {
            os = FileSystemStorage.getInstance().openOutputStream(path);
            os.write(data);
            // The file is stored here, so a failure has to reach the caller.
            os.close();
        } finally {
            Util.cleanup(os);
        }
    }

    // --------------------------------------------------------------------
    // JS bindings. Each is overridden in port.js on the worker port to route to
    // the main thread (the @JSBody body is the TeaVM main-thread fallback).
    // --------------------------------------------------------------------

    @JSBody(params = {},
            script = "return !!(navigator.mediaDevices && navigator.mediaDevices.getUserMedia);")
    private static native boolean nativeCameraSupported();

    // Opens getUserMedia + builds the <video> on the main thread and returns it
    // (or null on deny/timeout -- the error name is in nativeCameraLastError()).
    // The TeaVM @JSBody fallback can't await getUserMedia synchronously.
    @JSBody(params = {"facing", "audio"}, script = "return null;")
    private static native HTMLVideoElement nativeCameraOpen(String facing, boolean audio);

    @JSBody(params = {}, script = "return (self.__cn1_camera_error||'');")
    private static native String nativeCameraLastError();

    // Returns "w,h,<base64-jpeg>" for a single frame grabbed from the video.
    @JSBody(params = {"video", "w", "h", "quality"}, script = "return null;")
    private static native String nativeCameraGrab(HTMLVideoElement video, int w, int h, double quality);

    @JSBody(params = {"video", "op", "a", "b"}, script = "return false;")
    private static native boolean nativeCameraControl(HTMLVideoElement video, String op, double a, double b);

    @JSBody(params = {"video"}, script = "")
    private static native void nativeCameraSuspend(HTMLVideoElement video);

    @JSBody(params = {"video"}, script = "return false;")
    private static native boolean nativeCameraResume(HTMLVideoElement video);

    // "" when recording started, otherwise why not.
    @JSBody(params = {"video", "audio"}, script = "return 'Video recording needs the browser host';")
    private static native String nativeCameraRecordStart(HTMLVideoElement video, boolean audio);

    // "<mime>\n<base64>" of the recorded file, or null when nothing was recorded.
    @JSBody(params = {"video"}, script = "return null;")
    private static native String nativeCameraRecordStop(HTMLVideoElement video);

    @JSBody(params = {"video"},
            script = "try{var s=video&&video.srcObject; if(s){var t=s.getTracks();for(var i=0;i<t.length;i++)t[i].stop();} if(video){video.pause(); if(video.parentNode)video.parentNode.removeChild(video); video.srcObject=null;}}catch(e){}")
    private static native void nativeCameraClose(HTMLVideoElement video);
}
