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

// Tap to Pay on iPhone over StripeTerminal: the natives behind
// com.codename1.impl.ios.IOSTapToPay.
//
// Compiled for real only when IPhoneBuilder uncommented
// CN1_INCLUDE_TAP_TO_PAY (the app references
// com.codename1.payment.terminal.tap) and the StripeTerminal framework the
// catalog adds is on the header path. Otherwise every native is a stub and
// isTapToPayCompiled answers false, so IOSImplementation never hands out the
// bridge -- the stubs are never asked a request, and in such a build the
// TapToPayCallbacks class was not translated, so its header does not exist.
//
// Memory: the port builds without ARC. Every piece of state lives in a
// static, is touched only on the main queue, and is retained explicitly;
// completion blocks capture ints, never store into __block variables.

#import "CodenameOne_GLViewController.h"

#if defined(CN1_INCLUDE_TAP_TO_PAY) && !TARGET_OS_TV && !TARGET_OS_WATCH && !TARGET_OS_OSX && __has_include(<StripeTerminal/StripeTerminal.h>)
#define CN1_TAP_TO_PAY_HAS_SDK 1
#endif

#ifdef CN1_TAP_TO_PAY_HAS_SDK

// The SDK's headers declare object properties with no ownership attribute,
// which clang warns about in a non-ARC file such as this one.
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wobjc-property-no-attribute"
#import <StripeTerminal/StripeTerminal.h>
#pragma clang diagnostic pop
#include "com_codename1_payment_terminal_tap_TapToPayCallbacks.h"
#import "java_lang_String.h"

extern JAVA_OBJECT fromNSString(CODENAME_ONE_THREAD_STATE, NSString *str);
extern NSString *toNSString(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT str);

// Mirrors TapToPayCallbacks.STATUS_*.
#define CN1T_APPROVED 0
#define CN1T_DECLINED 1
#define CN1T_CANCELED 2
#define CN1T_FAILED 3
#define CN1T_ERROR 4
#define CN1T_UNKNOWN 5

static JAVA_OBJECT cn1tJString(NSString *s) {
    return s == nil ? JAVA_NULL : fromNSString(getThreadLocalData(), s);
}

static NSString *cn1tNSString(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT s) {
    return s == JAVA_NULL ? nil : toNSString(threadStateData, s);
}

static void cn1tOnMain(dispatch_block_t block) {
    if ([NSThread isMainThread]) {
        block();
    } else {
        dispatch_async(dispatch_get_main_queue(), block);
    }
}

static void cn1tDeliver(int requestId, int status, NSString *transactionId, NSString *message) {
    com_codename1_payment_terminal_tap_TapToPayCallbacks_deliverResult___int_int_java_lang_String_java_lang_String(
            getThreadLocalData(), requestId, status, cn1tJString(transactionId), cn1tJString(message));
}

// ---- State, owned by the main queue ----

static int cn1tActiveRequest = -1;
static BOOL cn1tCancelRequested = NO;
static BOOL cn1tConnecting = NO;
static SCPCancelable *cn1tCollecting = nil;
static SCPCancelable *cn1tDiscovery = nil;
static NSMutableDictionary *cn1tTokenCompletions = nil;
static int cn1tNextTokenId = 1;

static void cn1tSetCollecting(SCPCancelable *c) {
    [c retain];
    [cn1tCollecting release];
    cn1tCollecting = c;
}

static void cn1tSetDiscovery(SCPCancelable *c) {
    [c retain];
    [cn1tDiscovery release];
    cn1tDiscovery = c;
}

static void cn1tFinish(int requestId, int status, NSString *transactionId, NSString *message) {
    if (cn1tActiveRequest != requestId) {
        return;
    }
    cn1tActiveRequest = -1;
    cn1tSetCollecting(nil);
    cn1tDeliver(requestId, status, transactionId, message);
}

static int cn1tStatusForError(NSError *error, BOOL afterCollect) {
    if ([error.domain isEqualToString:SCPErrorDomain]) {
        if (error.code == SCPErrorCanceled) {
            return CN1T_CANCELED;
        }
        if (error.code == SCPErrorDeclinedByStripeAPI || error.code == SCPErrorDeclinedByReader) {
            return CN1T_DECLINED;
        }
    }
    return afterCollect ? CN1T_FAILED : CN1T_ERROR;
}

// ---- The SDK's delegates: one object, alive for the process ----

@interface CN1TapToPayDelegate : NSObject <SCPConnectionTokenProvider, SCPDiscoveryDelegate, SCPTapToPayReaderDelegate>
@property (nonatomic, assign) int discoveryRequest;
@property (nonatomic, copy) NSString *clientSecret;
@property (nonatomic, copy) NSString *locationId;
@property (nonatomic, copy) NSString *merchantDisplayName;
@end

static CN1TapToPayDelegate *cn1tDelegate = nil;

static void cn1tRetrieve(int requestId, NSString *clientSecret);

static void cn1tEnsureInitialized(void) {
    if (cn1tDelegate == nil) {
        cn1tDelegate = [[CN1TapToPayDelegate alloc] init];
        cn1tTokenCompletions = [[NSMutableDictionary alloc] init];
    }
    if (![SCPTerminal isInitialized]) {
        [SCPTerminal initWithTokenProvider:cn1tDelegate];
    }
}

@implementation CN1TapToPayDelegate

- (void)fetchConnectionToken:(SCPConnectionTokenCompletionBlock)completion {
    SCPConnectionTokenCompletionBlock copied = [completion copy];
    cn1tOnMain(^{
        int tokenId = cn1tNextTokenId++;
        [cn1tTokenCompletions setObject:copied forKey:[NSNumber numberWithInt:tokenId]];
        [copied release];
        com_codename1_payment_terminal_tap_TapToPayCallbacks_fetchConnectionToken___int(
                getThreadLocalData(), tokenId);
    });
}

- (void)terminal:(SCPTerminal *)terminal didUpdateDiscoveredReaders:(NSArray<SCPReader *> *)readers {
    int requestId = self.discoveryRequest;
    SCPReader *reader = readers.count > 0 ? [readers objectAtIndex:0] : nil;
    if (reader == nil || cn1tConnecting || cn1tActiveRequest != requestId) {
        return;
    }
    cn1tConnecting = YES;
    NSError *configError = nil;
    SCPTapToPayConnectionConfigurationBuilder *builder =
            [[[SCPTapToPayConnectionConfigurationBuilder alloc] initWithDelegate:self
                                                                      locationId:self.locationId] autorelease];
    [builder setAutoReconnectOnUnexpectedDisconnect:YES];
    if (self.merchantDisplayName != nil) {
        [builder setMerchantDisplayName:self.merchantDisplayName];
    }
    SCPTapToPayConnectionConfiguration *config = [builder build:&configError];
    if (config == nil) {
        cn1tFinish(requestId, CN1T_ERROR, nil, configError.localizedDescription);
        return;
    }
    NSString *secret = self.clientSecret;
    [[SCPTerminal shared] connectReader:reader connectionConfig:config
                             completion:^(SCPReader *connected, NSError *error) {
        cn1tOnMain(^{
            if (error != nil) {
                cn1tFinish(requestId, CN1T_ERROR, nil, error.localizedDescription);
            } else {
                cn1tRetrieve(requestId, secret);
            }
        });
    }];
}

// SCPReaderInteractionDelegate's required methods. Stripe drives the payment
// sheet itself for Tap to Pay, so there is nothing to show from here.
- (void)reader:(SCPReader *)reader didStartInstallingUpdate:(SCPReaderSoftwareUpdate *)update
        cancelable:(SCPCancelable *)cancelable {
}

- (void)reader:(SCPReader *)reader didReportReaderSoftwareUpdateProgress:(float)progress {
}

- (void)reader:(SCPReader *)reader didFinishInstallingUpdate:(SCPReaderSoftwareUpdate *)update
        error:(NSError *)error {
}

- (void)reader:(SCPReader *)reader didRequestReaderInput:(SCPReaderInputOptions)inputOptions {
}

- (void)reader:(SCPReader *)reader didRequestReaderDisplayMessage:(SCPReaderDisplayMessage)displayMessage {
}

@end

// ---- The payment ----

static void cn1tConfirm(int requestId, SCPPaymentIntent *intent) {
    [[SCPTerminal shared] confirmPaymentIntent:intent
                                    completion:^(SCPPaymentIntent *confirmed, SCPConfirmPaymentIntentError *error) {
        NSString *transactionId = confirmed != nil ? confirmed.stripeId
                : (error.paymentIntent != nil ? error.paymentIntent.stripeId : nil);
        if (error != nil) {
            int status = cn1tStatusForError(error, YES);
            NSString *message = error.declineCode != nil ? error.declineCode : error.localizedDescription;
            if (status == CN1T_FAILED) {
                // Stripe: a confirm that fails for any other reason than a
                // decline (network, timeout) may still have charged the card,
                // so it is not reported as FAILED, which invites a retry.
                status = CN1T_UNKNOWN;
                message = [NSString stringWithFormat:@"The payment's outcome is unknown; check PaymentIntent %@ before charging again (%@)",
                        transactionId, error.localizedDescription];
            }
            cn1tOnMain(^{ cn1tFinish(requestId, status, transactionId, message); });
            return;
        }
        BOOL ok = confirmed.status == SCPPaymentIntentStatusSucceeded
                || confirmed.status == SCPPaymentIntentStatusRequiresCapture;
        cn1tOnMain(^{
            cn1tFinish(requestId, ok ? CN1T_APPROVED : CN1T_FAILED, transactionId,
                    ok ? nil : @"PaymentIntent did not succeed");
        });
    }];
}

static void cn1tCollect(int requestId, SCPPaymentIntent *intent) {
    if (cn1tCancelRequested) {
        cn1tFinish(requestId, CN1T_CANCELED, intent.stripeId, nil);
        return;
    }
    SCPCancelable *c = [[SCPTerminal shared] collectPaymentMethod:intent
                                                       completion:^(SCPPaymentIntent *collected, NSError *error) {
        cn1tOnMain(^{
            if (cn1tActiveRequest != requestId) {
                return;
            }
            cn1tSetCollecting(nil);
            if (error != nil) {
                cn1tFinish(requestId, cn1tStatusForError(error, YES), intent.stripeId,
                        error.localizedDescription);
            } else {
                cn1tConfirm(requestId, collected);
            }
        });
    }];
    cn1tSetCollecting(c);
}

static void cn1tRetrieve(int requestId, NSString *clientSecret) {
    if (cn1tCancelRequested) {
        cn1tFinish(requestId, CN1T_CANCELED, nil, nil);
        return;
    }
    [[SCPTerminal shared] retrievePaymentIntent:clientSecret
                                     completion:^(SCPPaymentIntent *intent, NSError *error) {
        cn1tOnMain(^{
            if (cn1tActiveRequest != requestId) {
                return;
            }
            if (error != nil) {
                cn1tFinish(requestId, cn1tStatusForError(error, NO), nil, error.localizedDescription);
            } else {
                cn1tCollect(requestId, intent);
            }
        });
    }];
}

// ---- Natives ----

JAVA_BOOLEAN com_codename1_impl_ios_IOSTapToPay_isTapToPayCompiled___R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject) {
    return JAVA_TRUE;
}

JAVA_BOOLEAN com_codename1_impl_ios_IOSTapToPay_isTapToPayDeviceSupported___R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject) {
    // supportsReadersOfType is an instance method, so the SDK is initialized
    // first; that needs only the token provider, and fetches nothing.
    __block BOOL supported = NO;
    dispatch_block_t check = ^{
        cn1tEnsureInitialized();
        NSError *error = nil;
        supported = [[SCPTerminal shared] supportsReadersOfType:SCPDeviceTypeTapToPay
                                                discoveryMethod:SCPDiscoveryMethodTapToPay
                                                      simulated:NO
                                                          error:&error];
    };
    // A BOOL in a __block variable is a value, not an object: nothing to retain.
    if ([NSThread isMainThread]) {
        check();
    } else {
        CN1_YIELD_THREAD;
        dispatch_sync(dispatch_get_main_queue(), check);
        CN1_RESUME_THREAD;
    }
    return supported ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_VOID com_codename1_impl_ios_IOSTapToPay_tapToPayCollect___int_java_lang_String_long_java_lang_String_java_lang_String_java_lang_String_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_INT requestId, JAVA_OBJECT clientSecret,
        JAVA_LONG amount, JAVA_OBJECT currency, JAVA_OBJECT locationId, JAVA_OBJECT merchantDisplayName,
        JAVA_BOOLEAN simulated) {
    // Converted on the calling thread, where the Java strings are alive; the
    // block retains the NSStrings it captures.
    NSString *secret = cn1tNSString(threadStateData, clientSecret);
    NSString *location = cn1tNSString(threadStateData, locationId);
    NSString *merchant = cn1tNSString(threadStateData, merchantDisplayName);
    int rid = requestId;
    BOOL sim = simulated ? YES : NO;
    cn1tOnMain(^{
        if (cn1tActiveRequest >= 0) {
            cn1tDeliver(rid, CN1T_ERROR, nil, @"A Tap to Pay payment is already in progress");
            return;
        }
        cn1tActiveRequest = rid;
        cn1tCancelRequested = NO;
        cn1tEnsureInitialized();
        if ([SCPTerminal shared].connectedReader != nil) {
            cn1tRetrieve(rid, secret);
            return;
        }
        NSError *configError = nil;
        SCPTapToPayDiscoveryConfigurationBuilder *builder =
                [[[SCPTapToPayDiscoveryConfigurationBuilder alloc] init] autorelease];
        [builder setSimulated:sim];
        SCPTapToPayDiscoveryConfiguration *config = [builder build:&configError];
        if (config == nil) {
            cn1tFinish(rid, CN1T_ERROR, nil, configError.localizedDescription);
            return;
        }
        cn1tConnecting = NO;
        cn1tDelegate.discoveryRequest = rid;
        cn1tDelegate.clientSecret = secret;
        cn1tDelegate.locationId = location;
        cn1tDelegate.merchantDisplayName = merchant;
        SCPCancelable *d = [[SCPTerminal shared] discoverReaders:config delegate:cn1tDelegate
                                                      completion:^(NSError *error) {
            cn1tOnMain(^{
                cn1tSetDiscovery(nil);
                if (error != nil && !cn1tConnecting && cn1tActiveRequest == rid) {
                    cn1tFinish(rid, cn1tStatusForError(error, NO), nil, error.localizedDescription);
                }
            });
        }];
        cn1tSetDiscovery(d);
    });
}

JAVA_VOID com_codename1_impl_ios_IOSTapToPay_tapToPayCancel___int(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_INT requestId) {
    int rid = requestId;
    cn1tOnMain(^{
        if (cn1tActiveRequest != rid) {
            return;
        }
        cn1tCancelRequested = YES;
        if (cn1tCollecting != nil && !cn1tCollecting.completed) {
            // collectPaymentMethod then answers SCPErrorCanceled.
            [cn1tCollecting cancel:^(NSError *error) {
            }];
        } else if (cn1tDiscovery != nil && !cn1tConnecting && !cn1tDiscovery.completed) {
            [cn1tDiscovery cancel:^(NSError *error) {
            }];
            cn1tFinish(rid, CN1T_CANCELED, nil, nil);
        }
    });
}

JAVA_VOID com_codename1_impl_ios_IOSTapToPay_tapToPayTokenReady___int_java_lang_String_java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_INT tokenRequestId, JAVA_OBJECT token,
        JAVA_OBJECT error) {
    NSString *t = cn1tNSString(threadStateData, token);
    NSString *e = cn1tNSString(threadStateData, error);
    int tid = tokenRequestId;
    cn1tOnMain(^{
        NSNumber *key = [NSNumber numberWithInt:tid];
        SCPConnectionTokenCompletionBlock completion = [cn1tTokenCompletions objectForKey:key];
        if (completion == nil) {
            return;
        }
        // Retained across the removal: the dictionary held the only reference.
        [completion retain];
        [cn1tTokenCompletions removeObjectForKey:key];
        if (t != nil) {
            completion(t, nil);
        } else {
            NSDictionary *info = [NSDictionary dictionaryWithObject:(e != nil ? e : @"No connection token")
                                                             forKey:NSLocalizedDescriptionKey];
            completion(nil, [NSError errorWithDomain:@"CN1TapToPay" code:1 userInfo:info]);
        }
        [completion release];
    });
}

#else // no SDK: the stubs

JAVA_BOOLEAN com_codename1_impl_ios_IOSTapToPay_isTapToPayCompiled___R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject) {
    return JAVA_FALSE;
}

JAVA_BOOLEAN com_codename1_impl_ios_IOSTapToPay_isTapToPayDeviceSupported___R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject) {
    return JAVA_FALSE;
}

JAVA_VOID com_codename1_impl_ios_IOSTapToPay_tapToPayCollect___int_java_lang_String_long_java_lang_String_java_lang_String_java_lang_String_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_INT requestId, JAVA_OBJECT clientSecret,
        JAVA_LONG amount, JAVA_OBJECT currency, JAVA_OBJECT locationId, JAVA_OBJECT merchantDisplayName,
        JAVA_BOOLEAN simulated) {
}

JAVA_VOID com_codename1_impl_ios_IOSTapToPay_tapToPayCancel___int(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_INT requestId) {
}

JAVA_VOID com_codename1_impl_ios_IOSTapToPay_tapToPayTokenReady___int_java_lang_String_java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_INT tokenRequestId, JAVA_OBJECT token,
        JAVA_OBJECT error) {
}

#endif
