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

#import "CN1Camera.h"
#import "xmlvm.h"

#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#import "java_lang_String.h"
extern void cn1RunSyncOnMainQueue(void (^block)(void));
#import "com_codename1_impl_ios_IOSCameraImpl.h"
#import <QuartzCore/QuartzCore.h>

// Defined in IOSNative.m; converts an NSData into a Java byte[]. It pulls the
// thread state via getThreadLocalData() internally, so it takes no thread arg.
extern JAVA_OBJECT nsDataToByteArr(NSData *data);

// The Java peer resizes its native view after creation and on every layout.
// CALayer sublayers do not automatically follow that view's bounds on iOS.
@interface CN1CameraPreviewView : CN1View
@end

@implementation CN1CameraPreviewView
- (void)layoutCameraLayer {
    [CATransaction begin];
    [CATransaction setDisableActions:YES];
    for (CALayer *layer in self.layer.sublayers) {
        if ([layer isKindOfClass:[AVCaptureVideoPreviewLayer class]]) {
            layer.frame = self.bounds;
        }
    }
    [CATransaction commit];
}

#if TARGET_OS_OSX
- (void)layout {
    [super layout];
    [self layoutCameraLayer];
}
#else
- (void)layoutSubviews {
    [super layoutSubviews];
    [self layoutCameraLayer];
}
#endif
@end

@interface CN1Camera ()
@property (nonatomic, copy) NSString *pendingPhotoFilePath;
@property (nonatomic, assign) int pendingPhotoCallbackId;
@property (nonatomic, assign) int pendingPhotoQuality;
// videoZoomFactor that the application's zoom ratio 1.0 maps to. 1.0 for a
// physical camera; the wide lens' switch-over factor for a virtual one.
@property (nonatomic, assign) CGFloat zoomBase;
// What configureForCloseRangeAnalysis: changed, so turning it off puts back
// the application's own zoom and focus mode -- the zoom only when nothing has
// zoomed since, so a setZoom made during analysis is kept.
@property (nonatomic, assign) CGFloat analysisZoom;
@property (nonatomic, assign) CGFloat zoomBeforeAnalysis;
@property (nonatomic, assign) NSInteger focusModeBeforeAnalysis;
// One RGBA buffer per session, reused across raw frames. A 1080p frame is
// 8MB; allocating one per frame on top of the Java array it is copied into
// was a large-object churn the GC had to absorb at the frame rate.
@property (nonatomic, strong) NSMutableData *rawFrameBuffer;
@end

@implementation CN1Camera

#pragma mark - Lifecycle

- (instancetype)init {
    self = [super init];
    if (self) {
        _frameMaxFps = 15;
        _videoQueue = dispatch_queue_create("com.codename1.camera.video",
                                            DISPATCH_QUEUE_SERIAL);
    }
    return self;
}

#pragma mark - Enumeration

+ (NSString *)enumerateCameras {
    NSMutableArray *parts = [NSMutableArray array];
    NSArray<AVCaptureDevice *> *devs;
#if TARGET_OS_OSX
    // Plenty of Macs have no built-in wide-angle camera at all: the only
    // device is an external USB camera or an iPhone acting as a Continuity
    // Camera. hasCameraSupport answers from defaultDeviceWithMediaType, which
    // DOES see those, so enumerating the built-in type alone reports support
    // while Camera.getCameras() comes back empty and Camera.getDefault()
    // returns null.
    NSMutableArray<AVCaptureDeviceType> *macTypes =
        [NSMutableArray arrayWithObject:AVCaptureDeviceTypeBuiltInWideAngleCamera];
    if (@available(macOS 14.0, *)) {
        [macTypes addObject:AVCaptureDeviceTypeExternal];
        [macTypes addObject:AVCaptureDeviceTypeContinuityCamera];
    } else {
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
        // Superseded by AVCaptureDeviceTypeExternal above; still the only
        // spelling that exists before macOS 14.
        [macTypes addObject:AVCaptureDeviceTypeExternalUnknown];
#pragma clang diagnostic pop
    }
    AVCaptureDeviceDiscoverySession *macSess =
        [AVCaptureDeviceDiscoverySession discoverySessionWithDeviceTypes:macTypes
                                                             mediaType:AVMediaTypeVideo
                                                              position:AVCaptureDevicePositionUnspecified];
    devs = macSess.devices;
#else
    if (@available(iOS 10.0, *)) {
        AVCaptureDeviceDiscoverySession *sess =
            [AVCaptureDeviceDiscoverySession discoverySessionWithDeviceTypes:
                @[ AVCaptureDeviceTypeBuiltInWideAngleCamera ]
                                                                 mediaType:AVMediaTypeVideo
                                                                  position:AVCaptureDevicePositionUnspecified];
        devs = sess.devices;
    } else {
        devs = [AVCaptureDevice devicesWithMediaType:AVMediaTypeVideo];
    }
#endif
    for (AVCaptureDevice *d in devs) {
        NSString *facing = (d.position == AVCaptureDevicePositionFront) ? @"front"
                         : (d.position == AVCaptureDevicePositionBack)  ? @"back"
                         : @"external";
        NSString *flash = d.hasFlash ? @"1" : @"0";
        NSString *focus = d.isFocusPointOfInterestSupported ? @"1" : @"0";
        [parts addObject:[NSString stringWithFormat:@"%@|%@|%@|%@",
                          d.uniqueID, facing, flash, focus]];
    }
    return [parts componentsJoinedByString:@";"];
}

+ (BOOL)hasCameraSupport {
#if TARGET_OS_OSX
    // UIImagePickerController is the UIKit MODAL capture UI, and asking it
    // whether a camera exists is an iOS idiom rather than the question itself.
    // The question is whether AVFoundation can see a capture device, which is
    // what the rest of this class uses on both platforms.
    return [AVCaptureDevice defaultDeviceWithMediaType:AVMediaTypeVideo] != nil;
#else
    return [UIImagePickerController isSourceTypeAvailable:UIImagePickerControllerSourceTypeCamera];
#endif
}

#pragma mark - Open / close

- (BOOL)openWithCameraId:(NSString *)cameraId
                previewW:(int)previewW
                previewH:(int)previewH
            captureAudio:(BOOL)captureAudio {
    AVCaptureDevice *dev = nil;
    if (cameraId.length > 0) {
        dev = [AVCaptureDevice deviceWithUniqueID:cameraId];
    }
    if (!dev) {
        dev = [AVCaptureDevice defaultDeviceWithMediaType:AVMediaTypeVideo];
    }
    if (!dev) return NO;
    AVCaptureDevice *requested = dev;
#if !TARGET_OS_OSX && !TARGET_OS_TV
    dev = [CN1Camera closeFocusingDeviceFor:dev];
#endif
    self.device = dev;
    self.zoomBase = 1.0;

    NSError *err = nil;
    AVCaptureDeviceInput *vin = [AVCaptureDeviceInput deviceInputWithDevice:dev error:&err];
    if (!vin) return NO;
    self.input = vin;

    self.session = [[AVCaptureSession alloc] init];
    [self.session beginConfiguration];

    // Preset selection. No requested size (0, "let the platform pick") gets
    // 1080p -- for every session, not only analysis, which also lifts default
    // still photos off 640x480, the ceiling the preset puts on them: it used to fall through to 640x480, and that is too coarse for a
    // dense PDF417 to decode -- every Vision scanner ran on it, since
    // VisionCameraView requests no size. An explicit request keeps the old
    // mapping: 1280x720 for a width of 1280 or more, 640x480 otherwise.
    if (previewW <= 0 && [self.session canSetSessionPreset:AVCaptureSessionPreset1920x1080]) {
        self.session.sessionPreset = AVCaptureSessionPreset1920x1080;
    } else if (previewW <= 0 && [self.session canSetSessionPreset:AVCaptureSessionPreset1280x720]) {
        self.session.sessionPreset = AVCaptureSessionPreset1280x720;
    } else if (previewW >= 1280 && [self.session canSetSessionPreset:AVCaptureSessionPreset1280x720]) {
        self.session.sessionPreset = AVCaptureSessionPreset1280x720;
    } else if ([self.session canSetSessionPreset:AVCaptureSessionPreset640x480]) {
        self.session.sessionPreset = AVCaptureSessionPreset640x480;
    } else {
        self.session.sessionPreset = AVCaptureSessionPresetMedium;
    }

    if (![self.session canAddInput:vin] && dev != requested) {
        // A virtual device offers fewer formats than its physical lenses; if
        // it cannot run this preset, open the lens that was asked for, as
        // before the substitution.
        dev = requested;
        self.device = dev;
        vin = [AVCaptureDeviceInput deviceInputWithDevice:dev error:&err];
        if (!vin) {
            [self.session commitConfiguration];
            return NO;
        }
        self.input = vin;
    }
    if ([self.session canAddInput:vin]) {
        [self.session addInput:vin];
    } else {
        [self.session commitConfiguration];
        return NO;
    }

    if (captureAudio) {
        AVCaptureDevice *mic = [AVCaptureDevice defaultDeviceWithMediaType:AVMediaTypeAudio];
        if (mic) {
            AVCaptureDeviceInput *ain = [AVCaptureDeviceInput deviceInputWithDevice:mic error:nil];
            if (ain && [self.session canAddInput:ain]) {
                [self.session addInput:ain];
            }
        }
    }

    self.videoDataOutput = [[AVCaptureVideoDataOutput alloc] init];
    self.videoDataOutput.alwaysDiscardsLateVideoFrames = YES;
    self.videoDataOutput.videoSettings = @{
        (id)kCVPixelBufferPixelFormatTypeKey :
            @(kCVPixelFormatType_32BGRA)
    };
    [self.videoDataOutput setSampleBufferDelegate:self queue:self.videoQueue];
    if ([self.session canAddOutput:self.videoDataOutput]) {
        [self.session addOutput:self.videoDataOutput];
    }

    self.photoOutput = [[AVCapturePhotoOutput alloc] init];
    if ([self.session canAddOutput:self.photoOutput]) {
        [self.session addOutput:self.photoOutput];
    }

    self.movieOutput = [[AVCaptureMovieFileOutput alloc] init];
    if ([self.session canAddOutput:self.movieOutput]) {
        [self.session addOutput:self.movieOutput];
    }

    [self.session commitConfiguration];
    // Parked: startRunning blocks until the capture hardware is up. Nothing in
    // it calls back into Java on this thread (CN1Camera observes no session
    // notification), so only the send itself is inside.
    CN1_PARKED([self.session startRunning]);
#if !TARGET_OS_OSX && !TARGET_OS_TV
    // After startRunning: the session may settle activeFormat as it starts,
    // and a format change resets videoZoomFactor to 1.0 (the ultra-wide lens).
    [self applyVirtualDeviceDefaults];
#endif
    return YES;
}

#if !TARGET_OS_OSX && !TARGET_OS_TV
// The back wide-angle lens of the Pro iPhones cannot focus closer than about
// 20 cm, so a barcode held at a natural 10 cm stays blurred and scanning only
// works from 30 cm. The virtual multi-lens device that contains that lens
// switches to the ultra-wide (macro) lens on its own when the subject is too
// close, as the system Camera app does. Camera.getCameras() lists the
// physical wide lens, so a request for it is answered with the virtual device
// that contains it; applyVirtualDeviceDefaults keeps the framing at "1x".
+ (AVCaptureDevice *)closeFocusingDeviceFor:(AVCaptureDevice *)dev {
    if (@available(iOS 13.0, *)) {
        if (dev.position != AVCaptureDevicePositionBack
                || ![dev.deviceType isEqualToString:AVCaptureDeviceTypeBuiltInWideAngleCamera]) {
            return dev;
        }
        AVCaptureDeviceDiscoverySession *sess =
            [AVCaptureDeviceDiscoverySession discoverySessionWithDeviceTypes:
                @[ AVCaptureDeviceTypeBuiltInTripleCamera,
                   AVCaptureDeviceTypeBuiltInDualWideCamera ]
                                                                 mediaType:AVMediaTypeVideo
                                                                  position:AVCaptureDevicePositionBack];
        // The discovery session returns the requested types in order, so the
        // triple camera wins where both exist.
        for (AVCaptureDevice *v in sess.devices) {
            for (AVCaptureDevice *c in v.constituentDevices) {
                if ([c.uniqueID isEqualToString:dev.uniqueID]) {
                    return v;
                }
            }
        }
    }
    return dev;
}

- (void)applyVirtualDeviceDefaults {
    if (@available(iOS 13.0, *)) {
        AVCaptureDevice *d = self.device;
        if (!d.isVirtualDevice || d.virtualDeviceSwitchOverVideoZoomFactors.count == 0) {
            return;
        }
        // Zoom 1.0 on these devices is the ultra-wide lens; the first
        // switch-over factor is where the wide lens takes over, which is the
        // field of view the physical camera that was asked for has.
        CGFloat base = d.virtualDeviceSwitchOverVideoZoomFactors.firstObject.doubleValue;
        if (![d lockForConfiguration:nil]) return;
        base = MIN(base, d.activeFormat.videoMaxZoomFactor);
        d.videoZoomFactor = base;
        if ([d isFocusModeSupported:AVCaptureFocusModeContinuousAutoFocus]) {
            d.focusMode = AVCaptureFocusModeContinuousAutoFocus;
        }
        [d unlockForConfiguration];
        self.zoomBase = base;
    }
}
#endif

- (CN1View *)createPreviewView {
    if (self.previewView) return self.previewView;
    CN1View *v = [[CN1CameraPreviewView alloc] initWithFrame:CGRectMake(0, 0, 320, 480)];
#ifndef CN1_USE_ARC
    // Autoreleased so the previewView property below is the only owner. The
    // alloc's +1 was never balanced here either: this method does not begin
    // with alloc, new, copy or mutableCopy, so its caller is entitled to treat
    // the result as +0 -- and cn1CameraCreatePreviewView does, retaining it for
    // the Java peer. Found while fixing the camera handle above; same leak,
    // same file, one view per session.
    [v autorelease];
#endif
#if TARGET_OS_OSX
    // NSView has no backgroundColor; the colour belongs to its layer, and the
    // view has to be told to have one. Black because the preview layer below
    // fills it and anything showing through before the first frame should not
    // flash white.
    v.wantsLayer = YES;
    v.layer.backgroundColor = [[NSColor blackColor] CGColor];
#else
    v.backgroundColor = [UIColor blackColor];
#endif
    AVCaptureVideoPreviewLayer *layer =
        [[AVCaptureVideoPreviewLayer alloc] initWithSession:self.session];
    layer.videoGravity = AVLayerVideoGravityResizeAspectFill;
    layer.frame = v.bounds;
    v.layer.masksToBounds = YES;
    [v.layer addSublayer:layer];
    self.previewLayer = layer;
    self.previewView = v;
    return v;
}

- (void)pauseSession   { if (self.session.isRunning)  CN1_PARKED([self.session stopRunning]); }
- (void)resumeSession  { if (!self.session.isRunning) CN1_PARKED([self.session startRunning]); }

- (void)closeSession {
    if (self.session.isRunning) CN1_PARKED([self.session stopRunning]);
    if (self.input) [self.session removeInput:self.input];
    if (self.videoDataOutput) [self.session removeOutput:self.videoDataOutput];
    if (self.photoOutput) [self.session removeOutput:self.photoOutput];
    if (self.movieOutput) [self.session removeOutput:self.movieOutput];
    self.previewLayer = nil;
    self.previewView = nil;
    self.input = nil;
    self.device = nil;
    self.videoDataOutput = nil;
    self.photoOutput = nil;
    self.movieOutput = nil;
    self.session = nil;
    // On the delivery queue, because a frame may still be rendering into the
    // buffer there; the block keeps self alive until it has run.
    dispatch_async(self.videoQueue, ^{
        self.rawFrameBuffer = nil;
    });
}

#pragma mark - Photo

- (void)takePhotoWithWidth:(int)width height:(int)height
                   quality:(int)quality filePath:(NSString *)filePath
                callbackId:(int)callbackId {
    self.pendingPhotoFilePath = filePath.length > 0 ? filePath : nil;
    self.pendingPhotoCallbackId = callbackId;
    self.pendingPhotoQuality = quality;

    AVCapturePhotoSettings *settings = [AVCapturePhotoSettings photoSettings];
    if (self.device.hasFlash && self.photoOutput.supportedFlashModes.count > 0) {
        settings.flashMode = AVCaptureFlashModeAuto;
    }
    [self.photoOutput capturePhotoWithSettings:settings delegate:self];
}

- (void)captureOutput:(AVCapturePhotoOutput *)output
didFinishProcessingPhoto:(AVCapturePhoto *)photo
                error:(NSError *)error API_AVAILABLE(ios(11.0)) {
    int cbId = self.pendingPhotoCallbackId;
    self.pendingPhotoCallbackId = 0;
    if (error) {
        NSString *msg = error.localizedDescription;
        [self firePhotoFailed:cbId withMessage:msg];
        return;
    }
    NSData *jpeg = [photo fileDataRepresentation];
    if (!jpeg) {
        [self firePhotoFailed:cbId withMessage:@"No data from AVCapturePhoto"];
        return;
    }
    CN1Image *img = [CN1Image imageWithData:jpeg];
    int w = (int)img.size.width;
    int h = (int)img.size.height;
    NSString *path = self.pendingPhotoFilePath;
    if (!path) {
        NSString *dir = NSTemporaryDirectory();
        path = [dir stringByAppendingPathComponent:
                [NSString stringWithFormat:@"cn1_photo_%llu.jpg",
                                  (unsigned long long)([[NSDate date] timeIntervalSince1970] * 1000)]];
    }
    [jpeg writeToFile:path atomically:YES];
    self.pendingPhotoFilePath = nil;
    [self firePhotoCaptured:cbId bytes:jpeg path:path width:w height:h];
}

#pragma mark - Video

- (BOOL)startVideoToPath:(NSString *)path captureAudio:(BOOL)audio {
    if (self.movieOutput.isRecording) return NO;
    // Pre-empt any prior file at this path.
    NSFileManager *fm = [NSFileManager defaultManager];
    if ([fm fileExistsAtPath:path]) {
        [fm removeItemAtPath:path error:nil];
    }
    // AVCaptureMovieFileOutput writes .mov; honor whatever extension caller supplied.
    NSURL *url = [NSURL fileURLWithPath:path];
    self.pendingVideoPath = path;
    [self.movieOutput startRecordingToOutputFileURL:url recordingDelegate:self];
    return YES;
}

- (void)stopVideoWithCallback:(int)callbackId {
    self.pendingVideoCallback = callbackId;
    if (self.movieOutput.isRecording) {
        [self.movieOutput stopRecording];
    } else {
        // No active recording -- still notify the callback with the last
        // known path so Java's AsyncResource completes.
        [self fireVideoStopped:callbackId path:self.pendingVideoPath];
    }
}

- (void)captureOutput:(AVCaptureFileOutput *)output
didFinishRecordingToOutputFileAtURL:(NSURL *)outputFileURL
       fromConnections:(NSArray<AVCaptureConnection *> *)connections
                error:(NSError *)error {
    NSString *path = outputFileURL.path;
    int cbId = self.pendingVideoCallback;
    self.pendingVideoCallback = 0;
    self.pendingVideoPath = nil;
    [self fireVideoStopped:cbId path:path];
}

#pragma mark - Frame delivery

- (void)setFrameDeliveryEnabled:(BOOL)enabled maxFps:(int)maxFps raw:(BOOL)raw {
    BOOL wasEnabled = self.frameDeliveryEnabled;
    self.frameDeliveryEnabled = enabled;
    self.frameDeliveryRaw = raw;
    if (maxFps > 0) self.frameMaxFps = maxFps;
    if (enabled != wasEnabled) {
        [self configureForCloseRangeAnalysis:enabled];
    }
}

// A frame listener is analysis -- codes, documents, text -- and that is held
// close to the lens. The defaults are tuned for a scene at a distance, and a
// newer iPhone's main camera cannot focus closer than ~20cm at all: a PDF417
// held where it fills the screen stays blurred however long autofocus hunts.
// So while frames are delivered, focus continuously with a near-range bias,
// and zoom in just enough that a 20mm code filling 80% of the preview sits at
// the lens' minimum focus distance (Apple's AVCamBarcode formula). Focus mode,
// range and zoom are all put back when delivery stops, so a plain photo or
// video session is untouched.
- (void)configureForCloseRangeAnalysis:(BOOL)on {
#if !TARGET_OS_OSX
    AVCaptureDevice *d = self.device;
    if (!d || ![d lockForConfiguration:nil]) return;
    if (on) {
        self.focusModeBeforeAnalysis = d.focusMode;
        if ([d isFocusModeSupported:AVCaptureFocusModeContinuousAutoFocus]) {
            d.focusMode = AVCaptureFocusModeContinuousAutoFocus;
        }
    } else if ([d isFocusModeSupported:(AVCaptureFocusMode)self.focusModeBeforeAnalysis]) {
        d.focusMode = (AVCaptureFocusMode)self.focusModeBeforeAnalysis;
    }
    if (d.isAutoFocusRangeRestrictionSupported) {
        d.autoFocusRangeRestriction = on ? AVCaptureAutoFocusRangeRestrictionNear
                                         : AVCaptureAutoFocusRangeRestrictionNone;
    }
    if (@available(iOS 15.0, *)) {
        if (on) {
            CGFloat zoom = d.videoZoomFactor;
            self.zoomBeforeAnalysis = zoom;
            NSInteger minFocusMm = d.minimumFocusDistance;
            float fov = d.activeFormat.videoFieldOfView;
            // A virtual multi-lens device (closeFocusingDeviceFor:) reaches a
            // close code by switching to its macro lens, so it is not zoomed:
            // zooming in is what made users hold the phone 30cm away, and the
            // formula takes zoom 1.0 to be the active lens' field of view,
            // which on a virtual device is the ultra-wide's.
            if (minFocusMm > 0 && fov > 0 && !d.isVirtualDevice) {
                double halfFov = (fov / 2.0) * M_PI / 180.0;
                double minSubjectMm = (20.0 / 0.8) / tan(halfFov);
                if ((double)minFocusMm > minSubjectMm) {
                    // Never zoom OUT of what the application already chose.
                    zoom = MAX(zoom, (CGFloat)((double)minFocusMm / minSubjectMm));
                }
            }
            d.videoZoomFactor = MAX(1.0, MIN(zoom, d.activeFormat.videoMaxZoomFactor));
            self.analysisZoom = d.videoZoomFactor;
        } else {
            if (self.analysisZoom > 0 && d.videoZoomFactor == self.analysisZoom) {
                d.videoZoomFactor = MAX(1.0, MIN(self.zoomBeforeAnalysis,
                                                 d.activeFormat.videoMaxZoomFactor));
            }
            self.analysisZoom = 0;
        }
    }
    [d unlockForConfiguration];
#else
    (void)on;
#endif
}

- (void)captureOutput:(AVCaptureOutput *)output
didOutputSampleBuffer:(CMSampleBufferRef)sampleBuffer
       fromConnection:(AVCaptureConnection *)connection {
    if (!self.frameDeliveryEnabled) return;
    if (self.frameInFlight) return;
    NSTimeInterval now = CACurrentMediaTime();
    NSTimeInterval minDelta = 1.0 / MAX(1, self.frameMaxFps);
    if ((now - self.lastFrameTime) < minDelta) return;
    self.lastFrameTime = now;

    CVImageBufferRef pix = CMSampleBufferGetImageBuffer(sampleBuffer);
    if (!pix) return;
    CIImage *ci = [CIImage imageWithCVPixelBuffer:pix];
    CGRect rect = ci.extent;
    int w = (int)rect.size.width;
    int h = (int)rect.size.height;

    // Retained, because this cache outlives the pool. contextWithOptions:
    // returns an AUTORELEASED context and this port compiles without ARC, so
    // the static kept a pointer to an object the next pool drain freed; the
    // frame after that sent createCGImage:fromRect: to whatever had since been
    // allocated in those bytes and the app died on an unrecognized selector
    // (seen as -[__NSSingleObjectSetI createCGImage:fromRect:]). Intermittent
    // by nature -- it needs a second delivered frame -- which is why it read as
    // a flaky camera test rather than as the dangling pointer it is.
    static CIContext *ctx;
    if (!ctx) {
        ctx = [CIContext contextWithOptions:nil];
#ifndef CN1_USE_ARC
        [ctx retain];
#endif
    }
    int rotation = 0;
    if (connection.isVideoOrientationSupported) {
        switch (connection.videoOrientation) {
            case AVCaptureVideoOrientationPortrait:           rotation = 90;  break;
            case AVCaptureVideoOrientationPortraitUpsideDown: rotation = 270; break;
            case AVCaptureVideoOrientationLandscapeLeft:      rotation = 180; break;
            case AVCaptureVideoOrientationLandscapeRight:     rotation = 0;   break;
        }
    }
    int64_t ts = (int64_t)(now * 1e9);

    if (self.frameDeliveryRaw) {
        // A raw format was asked for, so hand over the pixels themselves as
        // RGBA8888. They used to go through a JPEG at quality 0.8 whatever was
        // requested, and the artifacts ate the thin bars of a PDF417 before
        // Vision saw them. The capture is BGRA; Core Image swizzles it.
        if (w <= 0 || h <= 0 || w > 16384 || h > 16384) return;
        NSUInteger need = (NSUInteger)w * (NSUInteger)h * 4;
        if (self.rawFrameBuffer.length != need) {
            self.rawFrameBuffer = [NSMutableData dataWithLength:need];
        }
        NSMutableData *rgba = self.rawFrameBuffer;
        if (!rgba) return;
        CGColorSpaceRef cs = CGColorSpaceCreateDeviceRGB();
        [ctx render:ci toBitmap:rgba.mutableBytes rowBytes:(ptrdiff_t)w * 4
             bounds:rect format:kCIFormatRGBA8 colorSpace:cs];
        CGColorSpaceRelease(cs);
        self.frameInFlight = YES;
        [self fireRawFrame:rgba width:w height:h rotation:rotation timestamp:ts];
        self.frameInFlight = NO;
        return;
    }

    CGImageRef cg = [ctx createCGImage:ci fromRect:rect];
    if (!cg) return;
    CN1Image *img = [CN1Image imageWithCGImage:cg];
    CGImageRelease(cg);
    NSData *jpeg = UIImageJPEGRepresentation(img, 0.8);
    if (!jpeg) return;

    self.frameInFlight = YES;
    [self fireFrame:jpeg width:w height:h rotation:rotation timestamp:ts];
    self.frameInFlight = NO;
}

#pragma mark - Flash / zoom / focus

- (void)setFlashMode:(int)mode {
    if (!self.device.hasTorch) return;
    if (![self.device lockForConfiguration:nil]) return;
    switch (mode) {
        case 0: self.device.torchMode = AVCaptureTorchModeOff;  break;
        case 1: self.device.torchMode = AVCaptureTorchModeOn;   break;
        case 2: self.device.torchMode = AVCaptureTorchModeAuto; break;
        case 3:
            if ([self.device isTorchModeSupported:AVCaptureTorchModeOn]) {
                [self.device setTorchModeOnWithLevel:1.0 error:nil];
            }
            break;
    }
    [self.device unlockForConfiguration];
}

- (void)setZoomRatio:(float)ratio {
#if TARGET_OS_OSX
    // videoZoomFactor and videoMaxZoomFactor are iOS-only: AVFoundation on macOS
    // exposes no zoom on a capture device. Ignored rather than faked, and
    // CameraSession reports the range so an application can tell.
    (void)ratio;
#else
    if (!self.device) return;
    if (![self.device lockForConfiguration:nil]) return;
    CGFloat base = self.zoomBase > 0 ? self.zoomBase : 1.0;
    CGFloat r = MAX(base, MIN(base * (CGFloat)ratio, self.device.activeFormat.videoMaxZoomFactor));
    self.device.videoZoomFactor = r;
    [self.device unlockForConfiguration];
#endif
}

- (void)focusAtX:(float)xNorm y:(float)yNorm {
    if (!self.device.isFocusPointOfInterestSupported) return;
    if (![self.device lockForConfiguration:nil]) return;
    CGPoint point = CGPointMake(xNorm, yNorm);
    self.device.focusPointOfInterest = point;
    if ([self.device isFocusModeSupported:AVCaptureFocusModeAutoFocus]) {
        self.device.focusMode = AVCaptureFocusModeAutoFocus;
    }
    if (self.device.isExposurePointOfInterestSupported) {
        self.device.exposurePointOfInterest = point;
        if ([self.device isExposureModeSupported:AVCaptureExposureModeAutoExpose]) {
            self.device.exposureMode = AVCaptureExposureModeAutoExpose;
        }
    }
    [self.device unlockForConfiguration];
}

#pragma mark - Java callback bridging

- (void)fireFrame:(NSData *)jpeg width:(int)w height:(int)h
         rotation:(int)rotation timestamp:(int64_t)ts {
    JAVA_OBJECT bytes = nsDataToByteArr(jpeg);
    com_codename1_impl_ios_IOSCameraImpl_onFrameDelivered___byte_1ARRAY_int_int_int_long(
        CN1_THREAD_GET_STATE_PASS_ARG bytes, w, h, rotation, (JAVA_LONG)ts);
}

- (void)fireRawFrame:(NSData *)rgba width:(int)w height:(int)h
            rotation:(int)rotation timestamp:(int64_t)ts {
    JAVA_OBJECT bytes = nsDataToByteArr(rgba);
    com_codename1_impl_ios_IOSCameraImpl_onRawFrameDelivered___byte_1ARRAY_int_int_int_long(
        CN1_THREAD_GET_STATE_PASS_ARG bytes, w, h, rotation, (JAVA_LONG)ts);
}

- (void)firePhotoCaptured:(int)cbId bytes:(NSData *)jpeg path:(NSString *)path
                    width:(int)w height:(int)h {
    JAVA_OBJECT b = nsDataToByteArr(jpeg);
    JAVA_OBJECT p = fromNSString(CN1_THREAD_GET_STATE_PASS_ARG path);
    com_codename1_impl_ios_IOSCameraImpl_onPhotoCaptured___int_byte_1ARRAY_java_lang_String_int_int(
        CN1_THREAD_GET_STATE_PASS_ARG cbId, b, p, w, h);
}

- (void)firePhotoFailed:(int)cbId withMessage:(NSString *)msg {
    JAVA_OBJECT m = fromNSString(CN1_THREAD_GET_STATE_PASS_ARG msg);
    com_codename1_impl_ios_IOSCameraImpl_onPhotoFailed___int_java_lang_String(
        CN1_THREAD_GET_STATE_PASS_ARG cbId, m);
}

- (void)fireVideoStopped:(int)cbId path:(NSString *)path {
    if (cbId == 0) return;
    JAVA_OBJECT p = fromNSString(CN1_THREAD_GET_STATE_PASS_ARG path);
    com_codename1_impl_ios_IOSCameraImpl_onVideoStopped___int_java_lang_String(
        CN1_THREAD_GET_STATE_PASS_ARG cbId, p);
}

@end

#endif // INCLUDE_CN1_CAMERA

#pragma mark - IOSNative bridge functions
// Each `native void cn1Camera*` declared on IOSNative.java has a matching
// C function below. Naming follows the standard ParparVM mangling:
//   com_codename1_impl_ios_IOSNative_<methodName>___<argType>_<argType>
// Sessions are referenced by their CN1Camera Objective-C pointer cast to
// JAVA_LONG; we retain in open* and release in close. When camera support
// is compiled out (INCLUDE_CN1_CAMERA undefined) the bridge symbols
// still exist so ParparVM links cleanly -- they just return null/0 and
// the Java side reports the platform as unsupported.

/// Reports an authorization answer back to Java, on the main queue.
///
/// Declared here rather than by including the generated header: this file
/// includes none of them, and one extern is a smaller dependency than the whole
/// class header.
extern JAVA_VOID com_codename1_impl_ios_IOSImplementation_cn1CameraAccessResult___int_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_INT callbackId, JAVA_BOOLEAN granted);

static void cn1CameraReportAccess(int callbackId, BOOL granted) {
    struct ThreadLocalData *threadStateData = getThreadLocalData();
    com_codename1_impl_ios_IOSImplementation_cn1CameraAccessResult___int_boolean(
            threadStateData, (JAVA_INT)callbackId, granted ? JAVA_TRUE : JAVA_FALSE);
}

/// The authorization AVFoundation already holds, without prompting for it.
///
/// AVAuthorizationStatus is documented as notDetermined 0, restricted 1, denied 2,
/// authorized 3, and the Java side reads those numbers directly rather than
/// through a second enum that could drift from Apple's.
JAVA_INT com_codename1_impl_ios_IOSNative_cameraAuthorizationStatus___boolean_R_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_BOOLEAN audio) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
    POOL_BEGIN();
    AVMediaType type = audio ? AVMediaTypeAudio : AVMediaTypeVideo;
    JAVA_INT status = (JAVA_INT)[AVCaptureDevice authorizationStatusForMediaType:type];
    POOL_END();
    return status;
#else
    // Guarded like cn1CameraRequestAccess beside it, and answering "not
    // determined" rather than "denied": with no camera backend compiled in there
    // is nothing to be authorized for, and reporting a denial would make the
    // caller say the user refused something never asked.
    return 0;
#endif
}

void com_codename1_impl_ios_IOSNative_cn1CameraRequestAccess___boolean_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_BOOLEAN audio, JAVA_INT callbackId) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
    int cb = (int)callbackId;
    BOOL wantsAudio = audio != 0;
    // Asked rather than inspected. The status can be undetermined, and there is
    // no answer to report until the user has actually been shown the prompt --
    // requestAccessForMediaType is what shows it, and calls back with the real
    // result whether or not it had to.
    [AVCaptureDevice requestAccessForMediaType:AVMediaTypeVideo
                             completionHandler:^(BOOL videoGranted) {
        if (!videoGranted || !wantsAudio) {
            // Audio is not asked for when video was refused: the capture cannot
            // happen either way, and a second prompt for a session that will not
            // run is a prompt the user has to dismiss for nothing.
            cn1CameraReportAccess(cb, videoGranted);
            return;
        }
        [AVCaptureDevice requestAccessForMediaType:AVMediaTypeAudio
                                 completionHandler:^(BOOL audioGranted) {
            // Both, for a video recording. A denied microphone produced a
            // silent movie reported as a success, which is worse than declining:
            // the file looks right until it is played.
            cn1CameraReportAccess(cb, audioGranted);
        }];
    }];
#else
    cn1CameraReportAccess((int)callbackId, NO);
#endif
}

JAVA_OBJECT com_codename1_impl_ios_IOSNative_cn1CameraEnumerate___R_java_lang_String(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
    NSString *s = [CN1Camera enumerateCameras];
    return fromNSString(CN1_THREAD_GET_STATE_PASS_ARG s);
#else
    return JAVA_NULL;
#endif
}

JAVA_LONG com_codename1_impl_ios_IOSNative_cn1CameraOpen___java_lang_String_int_int_boolean_R_long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject,
        JAVA_OBJECT cameraId, JAVA_INT previewW, JAVA_INT previewH,
        JAVA_BOOLEAN captureAudio) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
    NSString *idStr = toNSString(CN1_THREAD_GET_STATE_PASS_ARG cameraId);
    CN1Camera *cam = [[CN1Camera alloc] init];
    BOOL ok = [cam openWithCameraId:idStr previewW:previewW previewH:previewH
                       captureAudio:captureAudio];
    if (!ok) {
        // The allocation was leaked outright on this path: nothing else ever
        // sees this camera, so nothing else can release it.
#ifndef CN1_USE_ARC
        [cam release];
#endif
        return 0;
    }
#ifndef CN1_USE_ARC
    // The alloc's +1 IS the reference handed to Java, transferred rather than
    // added to. Retaining again made it +2 against the single release
    // cn1CameraClose does, so every camera session opened kept its
    // AVCaptureSession and its inputs alive for the life of the process --
    // a capture at a time, never given back.
    return (JAVA_LONG)cam;
#else
    return (JAVA_LONG)(__bridge_retained void *)cam;
#endif
#else
    return 0;
#endif
}

JAVA_LONG com_codename1_impl_ios_IOSNative_cn1CameraCreatePreviewView___long_R_long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG sessionPeer) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
#else
    CN1Camera *cam = (__bridge CN1Camera *)(void *)sessionPeer;
#endif
    // The preview is a UIView, and UIKit is main-thread-only: this runs on a
    // Java thread, so the view is made on the main queue. cn1RunSyncOnMainQueue
    // parks this thread for the wait, so the collector is never stranded
    // (check-ios-native-blocking-ir.py rules A and D).
    __block CN1View *v = nil;
    cn1RunSyncOnMainQueue(^{
#ifndef CN1_USE_ARC
        v = [[cam createPreviewView] retain]; // mrr: owned; the +1 is the Java peer's, returned below
#else
        v = [cam createPreviewView];
#endif
    });
#ifndef CN1_USE_ARC
    return (JAVA_LONG)v;
#else
    return (JAVA_LONG)(__bridge_retained void *)v;
#endif
#else
    return 0;
#endif
}

void com_codename1_impl_ios_IOSNative_cn1CameraTakePhoto___long_int_int_int_java_lang_String_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG sessionPeer,
        JAVA_INT width, JAVA_INT height, JAVA_INT quality,
        JAVA_OBJECT filePath, JAVA_INT callbackId) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
#else
    CN1Camera *cam = (__bridge CN1Camera *)(void *)sessionPeer;
#endif
    NSString *path = toNSString(CN1_THREAD_GET_STATE_PASS_ARG filePath);
    dispatch_async(dispatch_get_main_queue(), ^{
        [cam takePhotoWithWidth:width height:height quality:quality
                       filePath:path callbackId:callbackId];
    });
#endif
}

JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_cn1CameraStartVideo___long_java_lang_String_boolean_R_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG sessionPeer,
        JAVA_OBJECT filePath, JAVA_BOOLEAN captureAudio) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
#else
    CN1Camera *cam = (__bridge CN1Camera *)(void *)sessionPeer;
#endif
    NSString *path = toNSString(CN1_THREAD_GET_STATE_PASS_ARG filePath);
    __block BOOL result = NO;
    CN1_YIELD_THREAD;
    dispatch_sync(dispatch_get_main_queue(), ^{
        result = [cam startVideoToPath:path captureAudio:captureAudio];
    });
    CN1_RESUME_THREAD;
    CN1_KEEP_ALIVE(filePath);
    return result;
#else
    return JAVA_FALSE;
#endif
}

void com_codename1_impl_ios_IOSNative_cn1CameraStopVideo___long_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject,
        JAVA_LONG sessionPeer, JAVA_INT callbackId) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
#else
    CN1Camera *cam = (__bridge CN1Camera *)(void *)sessionPeer;
#endif
    dispatch_async(dispatch_get_main_queue(), ^{
        [cam stopVideoWithCallback:callbackId];
    });
#endif
}

void com_codename1_impl_ios_IOSNative_cn1CameraSetFrameDelivery___long_boolean_int_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject,
        JAVA_LONG sessionPeer, JAVA_BOOLEAN enabled, JAVA_INT maxFps,
        JAVA_BOOLEAN raw) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
#else
    CN1Camera *cam = (__bridge CN1Camera *)(void *)sessionPeer;
#endif
    [cam setFrameDeliveryEnabled:enabled maxFps:maxFps raw:raw];
#endif
}

void com_codename1_impl_ios_IOSNative_cn1CameraSetFlash___long_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject,
        JAVA_LONG sessionPeer, JAVA_INT mode) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
#else
    CN1Camera *cam = (__bridge CN1Camera *)(void *)sessionPeer;
#endif
    dispatch_async(dispatch_get_main_queue(), ^{ [cam setFlashMode:mode]; });
#endif
}

void com_codename1_impl_ios_IOSNative_cn1CameraSetZoom___long_float(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject,
        JAVA_LONG sessionPeer, JAVA_FLOAT ratio) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
#else
    CN1Camera *cam = (__bridge CN1Camera *)(void *)sessionPeer;
#endif
    dispatch_async(dispatch_get_main_queue(), ^{ [cam setZoomRatio:ratio]; });
#endif
}

void com_codename1_impl_ios_IOSNative_cn1CameraFocus___long_float_float(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject,
        JAVA_LONG sessionPeer, JAVA_FLOAT xNorm, JAVA_FLOAT yNorm) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
#else
    CN1Camera *cam = (__bridge CN1Camera *)(void *)sessionPeer;
#endif
    dispatch_async(dispatch_get_main_queue(), ^{ [cam focusAtX:xNorm y:yNorm]; });
#endif
}

void com_codename1_impl_ios_IOSNative_cn1CameraPause___long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG sessionPeer) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
#else
    CN1Camera *cam = (__bridge CN1Camera *)(void *)sessionPeer;
#endif
    dispatch_async(dispatch_get_main_queue(), ^{ [cam pauseSession]; });
#endif
}

void com_codename1_impl_ios_IOSNative_cn1CameraResume___long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG sessionPeer) {
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
#else
    CN1Camera *cam = (__bridge CN1Camera *)(void *)sessionPeer;
#endif
    dispatch_async(dispatch_get_main_queue(), ^{ [cam resumeSession]; });
#endif
}

void com_codename1_impl_ios_IOSNative_cn1CameraClose___long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG sessionPeer) {
    if (sessionPeer == 0) return;
#if defined(INCLUDE_CN1_CAMERA) && !TARGET_OS_TV
#ifndef CN1_USE_ARC
    CN1Camera *cam = (CN1Camera *)sessionPeer;
    dispatch_async(dispatch_get_main_queue(), ^{
        [cam closeSession];
        [cam release];
    });
#else
    CN1Camera *cam = (__bridge_transfer CN1Camera *)(void *)sessionPeer;
    dispatch_async(dispatch_get_main_queue(), ^{
        [cam closeSession];
    });
#endif
#endif
}
