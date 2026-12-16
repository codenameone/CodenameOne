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
package com.codename1.impl.android.camerax;

import android.content.Context;
import android.media.Image;
import android.util.Size;
import android.view.View;

import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.MeteringPointFactory;
import androidx.camera.core.Preview;
import androidx.camera.core.SurfaceOrientedMeteringPointFactory;
import androidx.camera.core.UseCase;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.PendingRecording;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.view.PreviewView;
import androidx.core.util.Consumer;
import androidx.lifecycle.ProcessLifecycleOwner;

import com.codename1.impl.android.CameraXBackend;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.util.concurrent.Executor;

/// [CameraXBackend] over CameraX, called directly. Compiled into the generated app
/// only when the build bundles CameraX (the port's own build excludes this package)
/// and registered by the generated stub.
public class CameraXDirectBackend implements CameraXBackend {

    @Override
    public Object createSelector(boolean front) {
        return new CameraSelector.Builder()
                .requireLensFacing(front ? CameraSelector.LENS_FACING_FRONT : CameraSelector.LENS_FACING_BACK)
                .build();
    }

    @Override
    public Object createPreview() {
        return new Preview.Builder().build();
    }

    @Override
    public Object createImageCapture() {
        return new ImageCapture.Builder().build();
    }

    @Override
    @SuppressWarnings("deprecation")
    public Object createImageAnalysis(int width, int height) {
        return new ImageAnalysis.Builder()
                .setTargetResolution(new Size(width, height))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();
    }

    @Override
    public void setAnalyzer(Object imageAnalysis, Executor executor, final FrameAnalyzer analyzer) {
        ((ImageAnalysis) imageAnalysis).setAnalyzer(executor, new ImageAnalysis.Analyzer() {
            @Override
            public void analyze(ImageProxy image) {
                analyzer.analyze(image);
            }
        });
    }

    @Override
    @androidx.annotation.OptIn(markerClass = androidx.camera.core.ExperimentalGetImage.class)
    public Image frameImage(Object frame) {
        return ((ImageProxy) frame).getImage();
    }

    @Override
    public int frameRotation(Object frame) {
        return ((ImageProxy) frame).getImageInfo().getRotationDegrees();
    }

    @Override
    public void closeFrame(Object frame) {
        try {
            ((ImageProxy) frame).close();
        } catch (Throwable ignored) {
            // nothing to recover
        }
    }

    @Override
    public Object requestProvider(Context context, Runnable listener, Executor executor) {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(context);
        future.addListener(listener, executor);
        return future;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object getProvider(Object future) throws Exception {
        return ((ListenableFuture<ProcessCameraProvider>) future).get();
    }

    @Override
    public View createPreviewView(Context context, Object preview) {
        PreviewView view = new PreviewView(context);
        ((Preview) preview).setSurfaceProvider(view.getSurfaceProvider());
        return view;
    }

    @Override
    public Object bind(Object provider, Object selector, Object[] useCases) {
        return ((ProcessCameraProvider) provider).bindToLifecycle(ProcessLifecycleOwner.get(),
                (CameraSelector) selector, toUseCases(useCases));
    }

    @Override
    public void unbind(Object provider, Object[] useCases) {
        ((ProcessCameraProvider) provider).unbind(toUseCases(useCases));
    }

    private static UseCase[] toUseCases(Object[] useCases) {
        UseCase[] out = new UseCase[useCases.length];
        for (int i = 0; i < useCases.length; i++) {
            out[i] = (UseCase) useCases[i];
        }
        return out;
    }

    @Override
    public void takePicture(Object imageCapture, File file, Executor executor, final PhotoCallback callback) {
        ImageCapture.OutputFileOptions options = new ImageCapture.OutputFileOptions.Builder(file).build();
        ((ImageCapture) imageCapture).takePicture(options, executor, new ImageCapture.OnImageSavedCallback() {
            @Override
            public void onImageSaved(ImageCapture.OutputFileResults results) {
                callback.onSaved();
            }

            @Override
            public void onError(ImageCaptureException error) {
                callback.onError(error);
            }
        });
    }

    @Override
    public Object createVideoCapture() {
        return VideoCapture.withOutput(new Recorder.Builder().build());
    }

    @Override
    @SuppressWarnings({"unchecked", "MissingPermission"})
    public Object startRecording(Object videoCapture, Context context, File file, boolean audio,
            Executor executor, final RecordingCallback callback) {
        Recorder recorder = ((VideoCapture<Recorder>) videoCapture).getOutput();
        FileOutputOptions options = new FileOutputOptions.Builder(file).build();
        PendingRecording pending = recorder.prepareRecording(context, options);
        if (audio) {
            // RECORD_AUDIO was checked by the caller.
            pending = pending.withAudioEnabled();
        }
        return pending.start(executor, new Consumer<VideoRecordEvent>() {
            @Override
            public void accept(VideoRecordEvent event) {
                if (event instanceof VideoRecordEvent.Finalize) {
                    VideoRecordEvent.Finalize f = (VideoRecordEvent.Finalize) event;
                    if (f.hasError()) {
                        callback.onFinalized(f.getError(), f.getCause());
                    } else {
                        callback.onFinalized(0, null);
                    }
                }
            }
        });
    }

    @Override
    public void stopRecording(Object recording) {
        ((Recording) recording).stop();
    }

    @Override
    public void setFlashMode(Object imageCapture, int mode) {
        ((ImageCapture) imageCapture).setFlashMode(mode);
    }

    @Override
    public void enableTorch(Object camera, boolean on) {
        ((Camera) camera).getCameraControl().enableTorch(on);
    }

    @Override
    public void setZoomRatio(Object camera, float ratio) {
        ((Camera) camera).getCameraControl().setZoomRatio(ratio);
    }

    @Override
    public void focus(Object camera, View previewView, float x, float y) {
        MeteringPointFactory factory = null;
        if (previewView instanceof PreviewView) {
            factory = ((PreviewView) previewView).getMeteringPointFactory();
        }
        if (factory == null) {
            factory = new SurfaceOrientedMeteringPointFactory(1f, 1f);
        }
        MeteringPoint point = factory.createPoint(x, y);
        // The one-argument builder meters AF, AE and AWB at the point and lets
        // CameraX return to continuous focus after 5 s.
        FocusMeteringAction action = new FocusMeteringAction.Builder(point).build();
        ((Camera) camera).getCameraControl().startFocusAndMetering(action);
    }
}
