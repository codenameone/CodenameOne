/*
 * Copyright (c) 2012-2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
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

// Native implementation of IOSNative.oidcSystemBrowserSupported() and
// IOSNative.oidcStartAuthorization(String, String). Implements the
// com.codename1.io.oidc.SystemBrowser primitive (drives sign-in through the
// hardened OS sign-in sheet via ASWebAuthenticationSession, iOS 12+).

#include "xmlvm.h"
#ifndef NEW_CODENAME_ONE_VM
#include "xmlvm-util.h"
#endif
#import "CodenameOne_GLViewController.h"

#ifdef CN1_INCLUDE_OIDC

#import "CN1AppleUI.h"
#import <AuthenticationServices/AuthenticationServices.h>

#ifdef NEW_CODENAME_ONE_VM
extern JAVA_OBJECT fromNSString(CODENAME_ONE_THREAD_STATE, NSString* str);
extern NSString*   toNSString(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT str);
#else
extern JAVA_OBJECT fromNSString(NSString* str);
extern NSString*   toNSString(JAVA_OBJECT str);
#endif

// Presentation-context provider that hands the OS sheet a window. iOS 13+
// requires a non-nil provider before -[ASWebAuthenticationSession start]
// succeeds.
#if !TARGET_OS_WATCH
API_AVAILABLE(ios(13.0))
@interface CN1OidcAuthContext : NSObject <ASWebAuthenticationPresentationContextProviding>
@end

@implementation CN1OidcAuthContext

- (ASPresentationAnchor)presentationAnchorForWebAuthenticationSession:(ASWebAuthenticationSession *)session
        API_AVAILABLE(ios(13.0)) {
    UIWindow *anchor = nil;
    if (@available(iOS 13.0, *)) {
        for (UIScene *scene in [UIApplication sharedApplication].connectedScenes) {
            if (scene.activationState == UISceneActivationStateForegroundActive &&
                [scene isKindOfClass:[UIWindowScene class]]) {
                UIWindowScene *ws = (UIWindowScene *)scene;
                for (UIWindow *w in ws.windows) {
                    if (w.isKeyWindow) { anchor = w; break; }
                }
                if (anchor) break;
                if (ws.windows.count > 0) {
                    anchor = ws.windows.firstObject;
                    break;
                }
            }
        }
    }
    if (!anchor) {
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
        anchor = [UIApplication sharedApplication].keyWindow;
        if (!anchor) {
            for (UIWindow *w in [UIApplication sharedApplication].windows) {
                if (w) { anchor = w; break; }
            }
        }
#pragma clang diagnostic pop
    }
    return anchor;
}

@end

#endif // !TARGET_OS_WATCH

// Single static slot to keep the session strongly referenced for the
// duration of a flow. The port compiles without ARC (CLANG_ENABLE_OBJC_ARC =
// NO), so there these hold the +1 reference from -alloc, and
// cn1OidcClearSession() gives it up. The objc_arc branches below keep the
// file correct if it is ever compiled with ARC.
static id g_cn1OidcCurrentSession = nil;
static id g_cn1OidcCurrentContext = nil;

// Drops the flow's session and context. Without ARC they are autoreleased
// rather than released: this runs inside the session's own completion
// handler, and the session must outlive the handler's return.
static void cn1OidcClearSession(void) {
#if !__has_feature(objc_arc)
    [g_cn1OidcCurrentSession autorelease];
    [g_cn1OidcCurrentContext autorelease];
#endif
    g_cn1OidcCurrentSession = nil;
    g_cn1OidcCurrentContext = nil;
}

JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_oidcSystemBrowserSupported___R_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me) {
    if (@available(iOS 12.0, watchOS 6.2, *)) {
        return JAVA_TRUE;
    }
    return JAVA_FALSE;
}

JAVA_OBJECT com_codename1_impl_ios_IOSNative_oidcStartAuthorization___java_lang_String_java_lang_String_R_java_lang_String(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_OBJECT authUrlObj, JAVA_OBJECT redirectSchemeObj) {
    if (@available(iOS 12.0, watchOS 6.2, *)) {
        // fall through
    } else {
        return JAVA_NULL;
    }
    NSString *authUrl = toNSString(CN1_THREAD_STATE_PASS_ARG authUrlObj);
    NSString *redirectScheme = toNSString(CN1_THREAD_STATE_PASS_ARG redirectSchemeObj);
    if (authUrl == nil || redirectScheme == nil) {
        return JAVA_NULL;
    }
    NSURL *url = [NSURL URLWithString:authUrl];
    if (url == nil) {
        return JAVA_NULL;
    }

    __block NSString *result = nil;
    __block NSError  *failure = nil;
    dispatch_semaphore_t sem = dispatch_semaphore_create(0);

    dispatch_async(dispatch_get_main_queue(), ^{
        // A flow abandoned by the timeout below still owns the globals; give
        // them up here. Its handler may yet fire, which is why every handler
        // clears only while the globals are still its own session's.
        if (g_cn1OidcCurrentSession != nil) {
            [(ASWebAuthenticationSession *)g_cn1OidcCurrentSession cancel];
            cn1OidcClearSession();
        }
        __block ASWebAuthenticationSession *session = nil;
        session =
            [[ASWebAuthenticationSession alloc] initWithURL:url
                                          callbackURLScheme:redirectScheme
                                          completionHandler:^(NSURL * _Nullable callbackURL, NSError * _Nullable error) {
                // Retained: absoluteString is autoreleased into the main
                // thread's pool, which drains before the waiting thread reads
                // it. Without the copy that read was a use-after-free, which
                // ParparVM's signal handler surfaced as a NullPointerException
                // (OidcException transport_error, "null").
                if (callbackURL) {
                    result = [[callbackURL absoluteString] copy];
                } else if (error) {
#if __has_feature(objc_arc)
                    failure = error;
#else
                    failure = [error retain];
#endif
                }
                if (g_cn1OidcCurrentSession == session) {
                    cn1OidcClearSession();
                }
                dispatch_semaphore_signal(sem);
            }];

        // watchOS presents the session itself and has no window provider.
#if !TARGET_OS_WATCH
        if (@available(iOS 13.0, *)) {
            CN1OidcAuthContext *ctx = [[CN1OidcAuthContext alloc] init];
            g_cn1OidcCurrentContext = ctx;
            session.presentationContextProvider = ctx;
            session.prefersEphemeralWebBrowserSession = NO;
        }
#endif
        g_cn1OidcCurrentSession = session;
        if (![session start]) {
            failure = [NSError errorWithDomain:@"com.codename1.io.oidc"
                                          code:-1
                                      userInfo:@{NSLocalizedDescriptionKey: @"ASWebAuthenticationSession refused to start"}];
#if !__has_feature(objc_arc)
            [failure retain];
#endif
            cn1OidcClearSession();
            dispatch_semaphore_signal(sem);
        }
    });

    // 1-hour upper bound; users finish in seconds, the cap unwinds if the
    // sheet is ever held open indefinitely.
    CN1_YIELD_THREAD;
    dispatch_semaphore_wait(sem, dispatch_time(DISPATCH_TIME_NOW, (int64_t)(3600 * NSEC_PER_SEC)));
    CN1_RESUME_THREAD;

    // Without ARC both were retained on the main thread (above); release them
    // here, once the flow is over. dispatch_semaphore_signal/wait order the
    // writes before this.
    JAVA_OBJECT answer = JAVA_NULL;
    if (failure == nil && result != nil) {
        answer = fromNSString(CN1_THREAD_GET_STATE_PASS_ARG result);
    }
#if !__has_feature(objc_arc)
    [result release];
    [failure release];
#endif
    return answer;
}

#else

// Stubs when CN1_INCLUDE_OIDC is not defined: app didn't reference any
// com.codename1.io.oidc.* class, so the Java side won't load
// OidcBrowserNativeImpl and these natives are unreachable. We still need
// to satisfy the ParparVM linker for the native-method declarations on
// IOSNative.java.

JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_oidcSystemBrowserSupported___R_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me) {
    return JAVA_FALSE;
}

JAVA_OBJECT com_codename1_impl_ios_IOSNative_oidcStartAuthorization___java_lang_String_java_lang_String_R_java_lang_String(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_OBJECT authUrlObj, JAVA_OBJECT redirectSchemeObj) {
    return JAVA_NULL;
}

#endif // CN1_INCLUDE_OIDC
