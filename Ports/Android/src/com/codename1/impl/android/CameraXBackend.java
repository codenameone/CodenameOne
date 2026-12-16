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
package com.codename1.impl.android;

import android.content.Context;
import android.media.Image;
import android.view.View;

import java.io.File;
import java.util.concurrent.Executor;

/// The CameraX calls [AndroidCameraImpl] makes, implemented by
/// `com.codename1.impl.android.camerax.CameraXDirectBackend`. The builder keeps that
/// package only when it bundles CameraX and registers it from the generated stub
/// ([AndroidCameraImpl#setBackend(CameraXBackend)]); the port itself never names an
/// androidx.camera type. Every `Object` here is a CameraX object this backend
/// created, handed back to it unchanged.
public interface CameraXBackend {

    /// Receives each analysed frame. The frame must be passed to
    /// [CameraXBackend#closeFrame(Object)] once, or CameraX stops delivering.
    interface FrameAnalyzer {
        /// Called on the analysis executor.
        ///
        /// #### Parameters
        ///
        /// - `frame`: the CameraX image proxy
        void analyze(Object frame);
    }

    /// The outcome of a still capture.
    interface PhotoCallback {
        /// The JPEG is written.
        void onSaved();

        /// The capture failed.
        ///
        /// #### Parameters
        ///
        /// - `error`: why
        void onError(Throwable error);
    }

    /// The end of a recording.
    interface RecordingCallback {
        /// Called once, on the recording's executor, when the file is finalized.
        ///
        /// #### Parameters
        ///
        /// - `error`: the CameraX `VideoRecordEvent.Finalize` error code, 0 for none
        /// - `cause`: the error's cause, or null
        void onFinalized(int error, Throwable cause);
    }

    /// A camera selector for the front or back lens.
    ///
    /// #### Parameters
    ///
    /// - `front`: true for the front lens
    ///
    /// #### Returns
    ///
    /// the selector
    Object createSelector(boolean front);

    /// A default `Preview` use case.
    ///
    /// #### Returns
    ///
    /// the use case
    Object createPreview();

    /// A default `ImageCapture` use case.
    ///
    /// #### Returns
    ///
    /// the use case
    Object createImageCapture();

    /// An `ImageAnalysis` use case that keeps only the latest frame.
    ///
    /// #### Parameters
    ///
    /// - `width`: the target width
    /// - `height`: the target height
    ///
    /// #### Returns
    ///
    /// the use case
    Object createImageAnalysis(int width, int height);

    /// Installs `analyzer` on an `ImageAnalysis`.
    ///
    /// #### Parameters
    ///
    /// - `imageAnalysis`: the use case
    /// - `executor`: where frames are analysed
    /// - `analyzer`: the receiver
    void setAnalyzer(Object imageAnalysis, Executor executor, FrameAnalyzer analyzer);

    /// The image of an analysed frame.
    ///
    /// #### Parameters
    ///
    /// - `frame`: the image proxy
    ///
    /// #### Returns
    ///
    /// the image, or null
    Image frameImage(Object frame);

    /// The rotation of an analysed frame.
    ///
    /// #### Parameters
    ///
    /// - `frame`: the image proxy
    ///
    /// #### Returns
    ///
    /// the rotation in degrees
    int frameRotation(Object frame);

    /// Closes an analysed frame, ignoring failure.
    ///
    /// #### Parameters
    ///
    /// - `frame`: the image proxy
    void closeFrame(Object frame);

    /// Asks for the process camera provider and runs `listener` on `executor` once
    /// it is ready, or has failed.
    ///
    /// #### Parameters
    ///
    /// - `context`: the application context
    /// - `listener`: run when the future completes
    /// - `executor`: where it runs
    ///
    /// #### Returns
    ///
    /// the future, for [#getProvider(Object)]
    Object requestProvider(Context context, Runnable listener, Executor executor);

    /// The provider of a completed [#requestProvider(Context, Runnable, Executor)].
    ///
    /// #### Parameters
    ///
    /// - `future`: the future
    ///
    /// #### Returns
    ///
    /// the provider
    ///
    /// #### Throws
    ///
    /// - `Exception`: when the provider could not be obtained
    Object getProvider(Object future) throws Exception;

    /// Creates a `PreviewView` and attaches its surface provider to `preview`. Main
    /// thread only.
    ///
    /// #### Parameters
    ///
    /// - `context`: the view's context
    /// - `preview`: the Preview use case
    ///
    /// #### Returns
    ///
    /// the view
    View createPreviewView(Context context, Object preview);

    /// Binds use cases to the process lifecycle. Main thread only.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the camera provider
    /// - `selector`: the camera selector
    /// - `useCases`: the use cases, none null
    ///
    /// #### Returns
    ///
    /// the bound camera
    Object bind(Object provider, Object selector, Object[] useCases);

    /// Unbinds use cases. Main thread only.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the camera provider
    /// - `useCases`: the use cases, none null
    void unbind(Object provider, Object[] useCases);

    /// Takes a still into `file`.
    ///
    /// #### Parameters
    ///
    /// - `imageCapture`: the ImageCapture use case
    /// - `file`: the JPEG to write
    /// - `executor`: where the callback runs
    /// - `callback`: the outcome
    void takePicture(Object imageCapture, File file, Executor executor, PhotoCallback callback);

    /// A `VideoCapture` over a new default `Recorder`.
    ///
    /// #### Returns
    ///
    /// the use case
    Object createVideoCapture();

    /// Starts recording into `file` from a bound `VideoCapture`.
    ///
    /// #### Parameters
    ///
    /// - `videoCapture`: from [#createVideoCapture()]
    /// - `context`: the application context
    /// - `file`: the output
    /// - `audio`: true to record audio
    /// - `executor`: where events are delivered
    /// - `callback`: told of the Finalize event
    ///
    /// #### Returns
    ///
    /// the recording, for [#stopRecording(Object)]
    Object startRecording(Object videoCapture, Context context, File file, boolean audio,
            Executor executor, RecordingCallback callback);

    /// Stops a recording.
    ///
    /// #### Parameters
    ///
    /// - `recording`: the recording
    void stopRecording(Object recording);

    /// Sets the still flash mode (`ImageCapture.FLASH_MODE_*`).
    ///
    /// #### Parameters
    ///
    /// - `imageCapture`: the use case
    /// - `mode`: the CameraX flash mode
    void setFlashMode(Object imageCapture, int mode);

    /// Switches the torch.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the bound camera
    /// - `on`: true to light it
    void enableTorch(Object camera, boolean on);

    /// Sets the zoom ratio.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the bound camera
    /// - `ratio`: the ratio
    void setZoomRatio(Object camera, float ratio);

    /// Focuses and meters at a point. With a laid-out `previewView` the point is in
    /// its pixels and mapped through its metering point factory; otherwise it is
    /// normalized to the analysed frame. Main thread only.
    ///
    /// #### Parameters
    ///
    /// - `camera`: the bound camera
    /// - `previewView`: the laid-out PreviewView, or null
    /// - `x`: the point's x
    /// - `y`: the point's y
    void focus(Object camera, View previewView, float x, float y);
}
