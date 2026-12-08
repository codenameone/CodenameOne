/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.tells.trainer;

import com.codename1.ai.vision.Face;
import com.codename1.ai.vision.FaceDetector;
import com.codename1.ai.vision.FaceLandmarks;
import com.codename1.ai.vision.VisionCameraView;
import com.codename1.ai.vision.VisionImage;
import com.codename1.ai.vision.VisionPipelineListener;
import com.codename1.ai.vision.VisionPoint;
import com.codename1.ai.vision.VisionRect;
import com.codename1.camera.CameraFacing;
import com.codename1.io.Log;
import com.codename1.ui.Component;

/// The front camera through the on-device face detector. No frame is kept
/// or sent anywhere: each one is reduced to a [FaceSample] and dropped.
public final class CameraFaceFeed implements FaceFeed {
    private VisionCameraView<Face[]> view;
    private boolean failed;

    @Override
    public boolean isAvailable() {
        if (failed) {
            return false;
        }
        try {
            return view().isSupported();
        } catch (Throwable unsupported) {
            failed = true;
            return false;
        }
    }

    private VisionCameraView<Face[]> view() {
        if (view == null) {
            view = new VisionCameraView<Face[]>(new FaceDetector());
            view.setFacing(CameraFacing.FRONT);
            view.setMaxFps(10);
            view.setUIID("FacePreview");
        }
        return view;
    }

    @Override
    public Component preview() {
        return view();
    }

    @Override
    public void start(final Listener listener) {
        VisionCameraView<Face[]> v = view();
        v.setListener(new VisionPipelineListener<Face[]>() {
            @Override
            public void result(Face[] faces, VisionImage source) {
                listener.sample(faces == null || faces.length == 0 ? FaceSample.ABSENT : reduce(faces[0]));
            }

            @Override
            public void error(Throwable error) {
                Log.p("Face detection: " + error.getMessage());
            }
        });
        try {
            v.start();
        } catch (Throwable unavailable) {
            failed = true;
        }
    }

    @Override
    public void stop() {
        if (view != null) {
            view.stop();
        }
    }

    /// A detected face as the few numbers the analyzer reads.
    static FaceSample reduce(Face f) {
        VisionRect box = f.getBounds();
        float h = Math.max(0.0001f, box.getHeight());
        float w = Math.max(0.0001f, box.getWidth());
        VisionPoint le = f.getLandmark(FaceLandmarks.LEFT_EYE);
        VisionPoint re = f.getLandmark(FaceLandmarks.RIGHT_EYE);
        VisionPoint ml = f.getLandmark(FaceLandmarks.MOUTH_LEFT);
        VisionPoint mr = f.getLandmark(FaceLandmarks.MOUTH_RIGHT);
        float eyes = 0;
        if (le != null && re != null) {
            float eyeY = (le.getY() + re.getY()) / 2;
            eyes = (box.getY() + h - eyeY) / h;
        }
        float smile = f.getSmilingProbability();
        if (smile < 0) {
            smile = ml != null && mr != null ? Math.abs(mr.getX() - ml.getX()) / w : 0;
        }
        return new FaceSample(smile, eyes, f.getYaw(), f.getPitch(), f.getRoll(), true);
    }
}
