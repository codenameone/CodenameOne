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

// Native implementation of IOSNative.webauthnSupported(),
// .webauthnCreate(String) and .webauthnGet(String). Implements the
// com.codename1.io.webauthn.WebAuthnClient primitive via
// ASAuthorizationPlatformPublicKeyCredentialProvider (iOS 16+).
//
// Inputs are W3C PublicKeyCredentialCreationOptionsJSON /
// PublicKeyCredentialRequestOptionsJSON documents; the JSON is parsed with
// NSJSONSerialization and the relevant fields fed to the OS authenticator.
// Outputs are RegistrationResponseJSON / AuthenticationResponseJSON; binary
// fields (challenge, credential id, attestation object, signature, etc.) are
// emitted base64url-encoded so they round-trip cleanly against every WebAuthn
// server library on the market.

#include "xmlvm.h"
#ifndef NEW_CODENAME_ONE_VM
#include "xmlvm-util.h"
#endif
#import "CodenameOne_GLViewController.h"

// Platform passkey credentials are unavailable on watchOS.
#if defined(CN1_INCLUDE_WEBAUTHN) && !TARGET_OS_WATCH

#import "CN1AppleUI.h"
#import <AuthenticationServices/AuthenticationServices.h>

#ifdef NEW_CODENAME_ONE_VM
extern JAVA_OBJECT fromNSString(CODENAME_ONE_THREAD_STATE, NSString* str);
extern NSString*   toNSString(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT str);
#else
extern JAVA_OBJECT fromNSString(NSString* str);
extern NSString*   toNSString(JAVA_OBJECT str);
#endif

// --------------------------------------------------------------------------
// base64url helpers. The W3C JSON wire format uses base64url *without*
// padding; iOS's NSData base64 methods produce standard base64 *with* padding,
// so we translate in both directions.

static NSData *cn1WebAuthnB64UrlDecode(NSString *s) {
    if (s == nil) return nil;
    NSMutableString *m = [NSMutableString stringWithString:s];
    [m replaceOccurrencesOfString:@"-" withString:@"+"
                          options:0 range:NSMakeRange(0, m.length)];
    [m replaceOccurrencesOfString:@"_" withString:@"/"
                          options:0 range:NSMakeRange(0, m.length)];
    while (m.length % 4 != 0) {
        [m appendString:@"="];
    }
    return [[NSData alloc] initWithBase64EncodedString:m options:0];
}

static NSString *cn1WebAuthnB64UrlEncode(NSData *data) {
    if (data == nil) return @"";
    NSString *std = [data base64EncodedStringWithOptions:0];
    NSMutableString *m = [NSMutableString stringWithString:std];
    [m replaceOccurrencesOfString:@"+" withString:@"-"
                          options:0 range:NSMakeRange(0, m.length)];
    [m replaceOccurrencesOfString:@"/" withString:@"_"
                          options:0 range:NSMakeRange(0, m.length)];
    [m replaceOccurrencesOfString:@"=" withString:@""
                          options:0 range:NSMakeRange(0, m.length)];
    return m;
}

// --------------------------------------------------------------------------
// Delegate that captures the outcome of an ASAuthorizationController run and
// signals a semaphore so the worker thread can return to Java.

API_AVAILABLE(ios(16.0), macos(12.0), tvos(16.0))
@interface CN1WebAuthnDelegate : NSObject <ASAuthorizationControllerDelegate, ASAuthorizationControllerPresentationContextProviding>
@property (nonatomic, strong) NSString *resultJson;
@property (nonatomic, strong) NSString *errorCode;
@property (nonatomic, strong) NSString *errorMessage;
@property (nonatomic, copy)   void(^completion)(void);
// YES when the request ended in ASAuthorizationErrorCanceled; a conditional
// request answers null for it instead of NotAllowedError.
@property (nonatomic, assign) BOOL cancelled;
@end

@implementation CN1WebAuthnDelegate

- (ASPresentationAnchor)presentationAnchorForAuthorizationController:(ASAuthorizationController *)controller {
#if TARGET_OS_OSX
    // The native macOS port: the sheet attaches to the key window.
    NSWindow *macAnchor = [NSApp keyWindow];
    if (macAnchor == nil) macAnchor = [NSApp mainWindow];
    if (macAnchor == nil) macAnchor = [[NSApp windows] firstObject];
    return macAnchor;
#else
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
#pragma clang diagnostic pop
    }
    return anchor;
#endif
}

- (void)setErrorFromASError:(NSError *)error {
    NSString *code = @"NotAllowedError";
    if ([error.domain isEqualToString:ASAuthorizationErrorDomain]) {
        switch (error.code) {
            case ASAuthorizationErrorCanceled:           code = @"NotAllowedError";   self.cancelled = YES; break;
            case ASAuthorizationErrorFailed:             code = @"SecurityError";     break;
            case ASAuthorizationErrorInvalidResponse:    code = @"invalid_response";  break;
            case ASAuthorizationErrorNotHandled:         code = @"NotSupportedError"; break;
            case ASAuthorizationErrorUnknown:            code = @"transport_error";   break;
            default:
                code = @"transport_error";
                break;
        }
    }
    self.errorCode = code;
    self.errorMessage = error.localizedDescription
            ?: [NSString stringWithFormat:@"AS error %ld", (long)error.code];
}

- (void)authorizationController:(ASAuthorizationController *)controller
   didCompleteWithAuthorization:(ASAuthorization *)authorization {
    if (@available(iOS 16.0, macOS 12.0, tvOS 16.0, *)) {
        if ([authorization.credential isKindOfClass:
             [ASAuthorizationPlatformPublicKeyCredentialRegistration class]]) {
            ASAuthorizationPlatformPublicKeyCredentialRegistration *reg =
                (ASAuthorizationPlatformPublicKeyCredentialRegistration *)authorization.credential;
            NSString *rawId = cn1WebAuthnB64UrlEncode(reg.credentialID);
            NSString *clientData = cn1WebAuthnB64UrlEncode(reg.rawClientDataJSON);
            NSString *attestation = cn1WebAuthnB64UrlEncode(reg.rawAttestationObject);
            NSDictionary *result = @{
                @"id":   rawId,
                @"rawId": rawId,
                @"type": @"public-key",
                @"authenticatorAttachment": @"platform",
                @"response": @{
                    @"clientDataJSON":    clientData,
                    @"attestationObject": attestation,
                    @"transports": @[@"internal"]
                },
                @"clientExtensionResults": @{}
            };
            NSError *jsonErr = nil;
            NSData *data = [NSJSONSerialization dataWithJSONObject:result options:0 error:&jsonErr];
            if (data) {
                self.resultJson = [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
            } else {
                self.errorCode = @"invalid_response";
                self.errorMessage = jsonErr.localizedDescription ?: @"Failed to encode registration response";
            }
            if (self.completion) self.completion();
            return;
        }
        if ([authorization.credential isKindOfClass:
             [ASAuthorizationPlatformPublicKeyCredentialAssertion class]]) {
            ASAuthorizationPlatformPublicKeyCredentialAssertion *as =
                (ASAuthorizationPlatformPublicKeyCredentialAssertion *)authorization.credential;
            NSString *rawId = cn1WebAuthnB64UrlEncode(as.credentialID);
            NSDictionary *result = @{
                @"id":   rawId,
                @"rawId": rawId,
                @"type": @"public-key",
                @"authenticatorAttachment": @"platform",
                @"response": @{
                    @"clientDataJSON":    cn1WebAuthnB64UrlEncode(as.rawClientDataJSON),
                    @"authenticatorData": cn1WebAuthnB64UrlEncode(as.rawAuthenticatorData),
                    @"signature":         cn1WebAuthnB64UrlEncode(as.signature),
                    @"userHandle":        cn1WebAuthnB64UrlEncode(as.userID)
                },
                @"clientExtensionResults": @{}
            };
            NSError *jsonErr = nil;
            NSData *data = [NSJSONSerialization dataWithJSONObject:result options:0 error:&jsonErr];
            if (data) {
                self.resultJson = [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
            } else {
                self.errorCode = @"invalid_response";
                self.errorMessage = jsonErr.localizedDescription ?: @"Failed to encode assertion response";
            }
            if (self.completion) self.completion();
            return;
        }
    }
    self.errorCode = @"NotSupportedError";
    self.errorMessage = @"Unexpected ASAuthorization credential type";
    if (self.completion) self.completion();
}

- (void)authorizationController:(ASAuthorizationController *)controller
           didCompleteWithError:(NSError *)error {
    [self setErrorFromASError:error];
    if (self.completion) self.completion();
}

@end

// --------------------------------------------------------------------------
// Strong refs to the delegate / controller for the duration of a flow. ARC
// would otherwise drop them as soon as performRequests returns.

static id g_cn1WebAuthnCurrentDelegate = nil;
static id g_cn1WebAuthnCurrentController = nil;

JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_webauthnSupported___R_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me) {
    if (@available(iOS 16.0, macOS 12.0, tvOS 16.0, *)) {
        return NSClassFromString(@"ASAuthorizationPlatformPublicKeyCredentialProvider") != nil
                ? JAVA_TRUE : JAVA_FALSE;
    }
    return JAVA_FALSE;
}

// Builds the ERR:code:message string the Java side parses with WebAuthnNativeImpl#unwrap.
static NSString *cn1WebAuthnErrorString(NSString *code, NSString *msg) {
    if (code == nil) code = @"transport_error";
    if (msg == nil)  msg = @"Native authenticator failed";
    return [NSString stringWithFormat:@"ERR:%@:%@", code, msg];
}

static NSDictionary *cn1WebAuthnParse(NSString *jsonStr) {
    if (jsonStr == nil) return nil;
    NSData *data = [jsonStr dataUsingEncoding:NSUTF8StringEncoding];
    if (data == nil) return nil;
    id obj = [NSJSONSerialization JSONObjectWithData:data options:0 error:nil];
    return [obj isKindOfClass:[NSDictionary class]] ? (NSDictionary *)obj : nil;
}

// The conditional request in flight, touched on the main queue only. Owned
// (+1): released by the completion that ends it. Starting a new conditional
// request, or cancelConditional, calls [cancel] on it; the controller then
// reports ASAuthorizationErrorCanceled through the delegate and the waiting
// thread answers null.
static id g_cn1WebAuthnConditionalController = nil;

// Main queue only. WebAuthnClient numbers its conditional requests in order
// and a cancellation names one. A cancel can run before its request is
// installed, and a delayed request after a newer one started; both requests
// must then answer null without installing, and a cancel must never end a
// newer request than the one it names.
static int g_cn1WebAuthnConditionalId = 0;
static int g_cn1WebAuthnCancelledThrough = 0;
static int g_cn1WebAuthnNewestStarted = 0;

// Main queue only. A modal request must not start while an autofill-assisted
// one is pending, so the modal paths cancel it first; its waiter answers null.
static void cn1WebAuthnCancelConditionalOnMain(void) {
#if TARGET_OS_IOS && !TARGET_OS_MACCATALYST
    if (@available(iOS 16.0, *)) {
        if (g_cn1WebAuthnConditionalController != nil) {
            [g_cn1WebAuthnConditionalController cancel];
        }
    }
#endif
}

JAVA_OBJECT com_codename1_impl_ios_IOSNative_webauthnCreate___java_lang_String_R_java_lang_String(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_OBJECT optionsJsonObj) {
    if (@available(iOS 16.0, macOS 12.0, tvOS 16.0, *)) {
        // fall through
    } else {
        return fromNSString(CN1_THREAD_GET_STATE_PASS_ARG
                cn1WebAuthnErrorString(@"not_supported", @"iOS 16+ required for passkeys"));
    }
    NSString *optionsJson = toNSString(CN1_THREAD_STATE_PASS_ARG optionsJsonObj);
    NSDictionary *opts = cn1WebAuthnParse(optionsJson);
    if (opts == nil) {
        return fromNSString(CN1_THREAD_GET_STATE_PASS_ARG
                cn1WebAuthnErrorString(@"invalid_options", @"Could not parse creation options JSON"));
    }
    NSDictionary *rp   = [opts objectForKey:@"rp"];
    NSDictionary *user = [opts objectForKey:@"user"];
    NSString *rpId           = [rp   isKindOfClass:[NSDictionary class]] ? [rp   objectForKey:@"id"]   : nil;
    NSString *userId         = [user isKindOfClass:[NSDictionary class]] ? [user objectForKey:@"id"]   : nil;
    NSString *userName       = [user isKindOfClass:[NSDictionary class]] ? [user objectForKey:@"name"] : nil;
    NSString *challengeB64Url = [opts objectForKey:@"challenge"];
    if (rpId == nil || userId == nil || challengeB64Url == nil) {
        return fromNSString(CN1_THREAD_GET_STATE_PASS_ARG
                cn1WebAuthnErrorString(@"invalid_options",
                        @"creation options missing rp.id / user.id / challenge"));
    }
    NSData *challengeData = cn1WebAuthnB64UrlDecode(challengeB64Url);
    NSData *userIdData    = cn1WebAuthnB64UrlDecode(userId);
    if (challengeData == nil || userIdData == nil) {
        return fromNSString(CN1_THREAD_GET_STATE_PASS_ARG
                cn1WebAuthnErrorString(@"invalid_options",
                        @"challenge / user.id must be base64url-encoded"));
    }

    __block NSString *finalResult = nil;
    __block NSString *finalErrCode = nil;
    __block NSString *finalErrMsg = nil;
    dispatch_semaphore_t sem = dispatch_semaphore_create(0);

    dispatch_async(dispatch_get_main_queue(), ^{
        // The early return above does not fence this block for clang's
        // availability analysis, so check again here; it never fails. The
        // guarded code must be INSIDE the check: clang does not treat an empty
        // then-branch with an early-return else as a fence, and the nightly
        // warning census failed on -Wunguarded-availability-new here.
        if (@available(iOS 16.0, macOS 12.0, tvOS 16.0, *)) {
            ASAuthorizationPlatformPublicKeyCredentialProvider *provider =
                [[ASAuthorizationPlatformPublicKeyCredentialProvider alloc]
                    initWithRelyingPartyIdentifier:rpId];
            ASAuthorizationPlatformPublicKeyCredentialRegistrationRequest *request =
                [provider createCredentialRegistrationRequestWithChallenge:challengeData
                                                                      name:(userName ?: @"")
                                                                    userID:userIdData];

            // Optional: honour userVerification when the server requested it.
            NSDictionary *authSel = [opts objectForKey:@"authenticatorSelection"];
            if ([authSel isKindOfClass:[NSDictionary class]]) {
                NSString *uv = [authSel objectForKey:@"userVerification"];
                if ([uv isEqualToString:@"required"]) {
                    request.userVerificationPreference = ASAuthorizationPublicKeyCredentialUserVerificationPreferenceRequired;
                } else if ([uv isEqualToString:@"discouraged"]) {
                    request.userVerificationPreference = ASAuthorizationPublicKeyCredentialUserVerificationPreferenceDiscouraged;
                } else if (uv != nil) {
                    request.userVerificationPreference = ASAuthorizationPublicKeyCredentialUserVerificationPreferencePreferred;
                }
            }

            CN1WebAuthnDelegate *del = [[CN1WebAuthnDelegate alloc] init];
            del.completion = ^{
                // Copied: the port builds without ARC, and these are read on the
                // waiting thread after this block returns. They are alive today
                // only because the delegate is never freed; copying does not
                // depend on that.
                finalResult = [del.resultJson copy];
                finalErrCode = [del.errorCode copy];
                finalErrMsg = [del.errorMessage copy];
                dispatch_semaphore_signal(sem);
            };

            ASAuthorizationController *controller =
                [[ASAuthorizationController alloc] initWithAuthorizationRequests:@[request]];
            controller.delegate = del;
            controller.presentationContextProvider = del;

            g_cn1WebAuthnCurrentDelegate = del;
            g_cn1WebAuthnCurrentController = controller;
            cn1WebAuthnCancelConditionalOnMain();
            [controller performRequests];
        } else {
            dispatch_semaphore_signal(sem);
        }
    });

    // Hour-cap is purely defensive; users finish in seconds.
    // Parked for the GC while the sheet is up: a Java thread blocked in native code
    // without yielding stalls every collection.
    CN1_YIELD_THREAD;
    dispatch_semaphore_wait(sem, dispatch_time(DISPATCH_TIME_NOW, (int64_t)(3600 * NSEC_PER_SEC)));
    CN1_RESUME_THREAD;
    g_cn1WebAuthnCurrentDelegate = nil;
    g_cn1WebAuthnCurrentController = nil;

    JAVA_OBJECT answer = JAVA_NULL;
    if (finalErrCode != nil) {
        answer = fromNSString(CN1_THREAD_GET_STATE_PASS_ARG
                cn1WebAuthnErrorString(finalErrCode, finalErrMsg));
    } else if (finalResult != nil) {
        answer = fromNSString(CN1_THREAD_GET_STATE_PASS_ARG finalResult);
    }
    [finalResult release];
    [finalErrCode release];
    [finalErrMsg release];
    return answer;
}

// Validates PublicKeyCredentialRequestOptionsJSON for both the modal and the
// conditional get. Answers the parsed options, or nil with *err set to the
// "ERR:" string the Java side unwraps.
static NSDictionary *cn1WebAuthnParseRequestOptions(NSString *optionsJson, NSString **err) {
    NSDictionary *opts = cn1WebAuthnParse(optionsJson);
    if (opts == nil) {
        *err = cn1WebAuthnErrorString(@"invalid_options", @"Could not parse request options JSON");
        return nil;
    }
    NSString *rpId = [opts objectForKey:@"rpId"];
    NSString *challengeB64Url = [opts objectForKey:@"challenge"];
    if (![rpId isKindOfClass:[NSString class]] || ![challengeB64Url isKindOfClass:[NSString class]]) {
        *err = cn1WebAuthnErrorString(@"invalid_options", @"request options missing rpId / challenge");
        return nil;
    }
    if (cn1WebAuthnB64UrlDecode(challengeB64Url) == nil) {
        *err = cn1WebAuthnErrorString(@"invalid_options", @"challenge must be base64url-encoded");
        return nil;
    }
    // The builder sends string messages to these; a JSON null (NSNull) or a
    // number would raise inside a main-queue block and end the app.
    id uv = [opts objectForKey:@"userVerification"];
    if (uv != nil && ![uv isKindOfClass:[NSString class]]) {
        *err = cn1WebAuthnErrorString(@"invalid_options", @"userVerification must be a string");
        return nil;
    }
    id allowList = [opts objectForKey:@"allowCredentials"];
    if (allowList != nil && [allowList isKindOfClass:[NSArray class]]) {
        for (id raw in (NSArray *)allowList) {
            if ([raw isKindOfClass:[NSDictionary class]]
                    && ![[(NSDictionary *)raw objectForKey:@"id"] isKindOfClass:[NSString class]]) {
                *err = cn1WebAuthnErrorString(@"invalid_options", @"allowCredentials id must be a string");
                return nil;
            }
        }
    }
    return opts;
}

// Builds the assertion request from options cn1WebAuthnParseRequestOptions
// accepted. Shared by the modal get and the conditional (autofill) get, so the
// two cannot drift in how they read allowCredentials or userVerification.
API_AVAILABLE(ios(16.0), macos(12.0), tvos(16.0))
static ASAuthorizationPlatformPublicKeyCredentialAssertionRequest *cn1WebAuthnAssertionRequest(NSDictionary *opts) {
    NSString *rpId = [opts objectForKey:@"rpId"];
    NSData *challengeData = cn1WebAuthnB64UrlDecode([opts objectForKey:@"challenge"]);
    ASAuthorizationPlatformPublicKeyCredentialProvider *provider =
        [[[ASAuthorizationPlatformPublicKeyCredentialProvider alloc]
            initWithRelyingPartyIdentifier:rpId] autorelease];
    ASAuthorizationPlatformPublicKeyCredentialAssertionRequest *request =
        [provider createCredentialAssertionRequestWithChallenge:challengeData];
    NSMutableArray<ASAuthorizationPlatformPublicKeyCredentialDescriptor *> *allowed = [NSMutableArray array];
    NSArray *allowList = [opts objectForKey:@"allowCredentials"];
    if ([allowList isKindOfClass:[NSArray class]]) {
        for (id raw in allowList) {
            if (![raw isKindOfClass:[NSDictionary class]]) continue;
            NSString *credIdB64Url = [(NSDictionary *)raw objectForKey:@"id"];
            NSData *credIdData = cn1WebAuthnB64UrlDecode(credIdB64Url);
            if (credIdData != nil) {
                [allowed addObject:
                    [[[ASAuthorizationPlatformPublicKeyCredentialDescriptor alloc]
                        initWithCredentialID:credIdData] autorelease]];
            }
        }
    }
    if (allowed.count > 0) {
        request.allowedCredentials = allowed;
    }
    NSString *uv = [opts objectForKey:@"userVerification"];
    if ([uv isEqualToString:@"required"]) {
        request.userVerificationPreference = ASAuthorizationPublicKeyCredentialUserVerificationPreferenceRequired;
    } else if ([uv isEqualToString:@"discouraged"]) {
        request.userVerificationPreference = ASAuthorizationPublicKeyCredentialUserVerificationPreferenceDiscouraged;
    } else if (uv != nil) {
        request.userVerificationPreference = ASAuthorizationPublicKeyCredentialUserVerificationPreferencePreferred;
    }
    return request;
}

// Runs one assertion and blocks the calling (non-EDT) thread until the
// delegate reports. conditional == YES uses performAutoFillAssistedRequests,
// which shows no sheet: the passkeys are offered in the QuickType bar of a
// focused field whose textContentType is username. A cancelled conditional
// request answers null rather than NotAllowedError.
API_AVAILABLE(ios(16.0), macos(12.0), tvos(16.0))
static JAVA_OBJECT cn1WebAuthnRunAssertion(CN1_THREAD_STATE_MULTI_ARG NSDictionary *opts, BOOL conditional, int reqId) {
    __block NSString *finalResult = nil;
    __block NSString *finalErrCode = nil;
    __block NSString *finalErrMsg = nil;
    __block BOOL finalCancelled = NO;
    dispatch_semaphore_t sem = dispatch_semaphore_create(0);

    dispatch_async(dispatch_get_main_queue(), ^{
        ASAuthorizationPlatformPublicKeyCredentialAssertionRequest *request = cn1WebAuthnAssertionRequest(opts);
        CN1WebAuthnDelegate *del = [[CN1WebAuthnDelegate alloc] init];
        ASAuthorizationController *controller =
            [[ASAuthorizationController alloc] initWithAuthorizationRequests:@[request]];
        // __block so the copied completion does not retain the controller
        // (MRC): the delegate is never freed, and a captured controller would
        // then never be freed either.
        __block ASAuthorizationController *ctl = controller;
        del.completion = ^{
            // Copied: the port builds without ARC, and these are read on the
            // waiting thread after this block returns.
            finalResult = [del.resultJson copy];    // mrr: released by the waiting thread below
            finalErrCode = [del.errorCode copy];    // mrr: released by the waiting thread below
            finalErrMsg = [del.errorMessage copy];  // mrr: released by the waiting thread below
            finalCancelled = del.cancelled;
            if (conditional && g_cn1WebAuthnConditionalController == ctl) {
                [g_cn1WebAuthnConditionalController autorelease];
                g_cn1WebAuthnConditionalController = nil;
            }
            dispatch_semaphore_signal(sem);
        };
        controller.delegate = del;
        controller.presentationContextProvider = del;

        if (conditional) {
#if TARGET_OS_IOS && !TARGET_OS_MACCATALYST
            // Takes over the +1 from alloc; the completion releases it while
            // it is still the current one. A superseded controller is released
            // here instead: the system keeps it alive until its delegate
            // reports the cancel, and its waiter answers null.
            if (reqId <= g_cn1WebAuthnCancelledThrough || reqId < g_cn1WebAuthnNewestStarted) {
                del.cancelled = YES;
                del.completion();
                [controller release];
                return;
            }
            g_cn1WebAuthnNewestStarted = reqId;
            g_cn1WebAuthnConditionalId = reqId;
            id previous = g_cn1WebAuthnConditionalController;
            g_cn1WebAuthnConditionalController = controller;
            if (previous != nil) {
                [previous cancel];
                [previous autorelease];
            }
            [controller performAutoFillAssistedRequests];
#else
            del.cancelled = YES;
            del.completion();
            [controller release];
#endif
        } else {
            g_cn1WebAuthnCurrentDelegate = del;
            g_cn1WebAuthnCurrentController = controller;
            cn1WebAuthnCancelConditionalOnMain();
            [controller performRequests];
        }
    });

    // A conditional request waits as long as the sign-in form is open; the thread is parked
    // for the GC meanwhile, and touches no Java object until it resumes.
    CN1_YIELD_THREAD;
    dispatch_semaphore_wait(sem, conditional ? DISPATCH_TIME_FOREVER
            : dispatch_time(DISPATCH_TIME_NOW, (int64_t)(3600 * NSEC_PER_SEC)));
    CN1_RESUME_THREAD;
    if (!conditional) {
        g_cn1WebAuthnCurrentDelegate = nil;
        g_cn1WebAuthnCurrentController = nil;
    }

    JAVA_OBJECT answer = JAVA_NULL;
    if (conditional && finalCancelled) {
        answer = JAVA_NULL;
    } else if (finalErrCode != nil) {
        answer = fromNSString(CN1_THREAD_GET_STATE_PASS_ARG
                cn1WebAuthnErrorString(finalErrCode, finalErrMsg));
    } else if (finalResult != nil) {
        answer = fromNSString(CN1_THREAD_GET_STATE_PASS_ARG finalResult);
    }
    [finalResult release];
    [finalErrCode release];
    [finalErrMsg release];
    return answer;
}

JAVA_OBJECT com_codename1_impl_ios_IOSNative_webauthnGet___java_lang_String_R_java_lang_String(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_OBJECT optionsJsonObj) {
    if (@available(iOS 16.0, macOS 12.0, tvOS 16.0, *)) {
        NSString *err = nil;
        NSDictionary *opts = cn1WebAuthnParseRequestOptions(
                toNSString(CN1_THREAD_STATE_PASS_ARG optionsJsonObj), &err);
        if (opts == nil) {
            return fromNSString(CN1_THREAD_GET_STATE_PASS_ARG err);
        }
        return cn1WebAuthnRunAssertion(CN1_THREAD_STATE_PASS_ARG opts, NO, 0);
    }
    return fromNSString(CN1_THREAD_GET_STATE_PASS_ARG
            cn1WebAuthnErrorString(@"not_supported", @"iOS 16+ / macOS 12+ required for passkeys"));
}

// Conditional mediation needs performAutoFillAssistedRequests, which exists on
// iOS 16+ only -- not macOS, Mac Catalyst or tvOS, where this answers false and
// WebAuthnClient never calls the conditional get.
JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_webauthnConditionalSupported___R_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me) {
#if TARGET_OS_IOS && !TARGET_OS_MACCATALYST
    if (@available(iOS 16.0, macOS 12.0, tvOS 16.0, *)) {
        return com_codename1_impl_ios_IOSNative_webauthnSupported___R_boolean(CN1_THREAD_STATE_PASS_ARG me);
    }
#endif
    return JAVA_FALSE;
}

JAVA_OBJECT com_codename1_impl_ios_IOSNative_webauthnGetConditional___int_java_lang_String_R_java_lang_String(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_INT requestId, JAVA_OBJECT optionsJsonObj) {
#if TARGET_OS_IOS && !TARGET_OS_MACCATALYST
    if (@available(iOS 16.0, macOS 12.0, tvOS 16.0, *)) {
        NSString *err = nil;
        NSDictionary *opts = cn1WebAuthnParseRequestOptions(
                toNSString(CN1_THREAD_STATE_PASS_ARG optionsJsonObj), &err);
        if (opts == nil) {
            return fromNSString(CN1_THREAD_GET_STATE_PASS_ARG err);
        }
        return cn1WebAuthnRunAssertion(CN1_THREAD_STATE_PASS_ARG opts, YES, requestId);
    }
#endif
    return fromNSString(CN1_THREAD_GET_STATE_PASS_ARG
            cn1WebAuthnErrorString(@"not_supported", @"conditional passkey requests need iOS 16+"));
}

// Callable from any thread. Both this and the get hop to the main queue, so
// they are ordered there: a cancel that runs first is remembered and the get
// answers null without installing; one that runs after ends the pending
// request when its id is this one or older, never a newer one.
void com_codename1_impl_ios_IOSNative_webauthnCancelConditional___int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_INT requestId) {
#if TARGET_OS_IOS && !TARGET_OS_MACCATALYST
    if (@available(iOS 16.0, macOS 12.0, tvOS 16.0, *)) {
        dispatch_async(dispatch_get_main_queue(), ^{
            if (requestId > g_cn1WebAuthnCancelledThrough) {
                g_cn1WebAuthnCancelledThrough = requestId;
            }
            if (g_cn1WebAuthnConditionalId <= requestId) {
                cn1WebAuthnCancelConditionalOnMain();
            }
        });
    }
#endif
}

#else

// Stubs for watchOS, where platform passkeys are unsupported, and for apps
// that do not reference com.codename1.io.webauthn.*. ParparVM still needs the
// symbols to satisfy the native-method declarations on IOSNative.java.

JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_webauthnSupported___R_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me) {
    return JAVA_FALSE;
}

JAVA_OBJECT com_codename1_impl_ios_IOSNative_webauthnCreate___java_lang_String_R_java_lang_String(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_OBJECT optionsJsonObj) {
    return JAVA_NULL;
}

JAVA_OBJECT com_codename1_impl_ios_IOSNative_webauthnGet___java_lang_String_R_java_lang_String(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_OBJECT optionsJsonObj) {
    return JAVA_NULL;
}

JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_webauthnConditionalSupported___R_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me) {
    return JAVA_FALSE;
}

JAVA_OBJECT com_codename1_impl_ios_IOSNative_webauthnGetConditional___int_java_lang_String_R_java_lang_String(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_INT requestId, JAVA_OBJECT optionsJsonObj) {
    return JAVA_NULL;
}

void com_codename1_impl_ios_IOSNative_webauthnCancelConditional___int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT me, JAVA_INT requestId) {
}

#endif // CN1_INCLUDE_WEBAUTHN
