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
#import <XCTest/XCTest.h>
#import <StoreKit/StoreKit.h>

// StoreKitTest (Xcode 12+/iOS 14+) lets us drive a *simulated* App Store
// purchase locally on the simulator -- no sandbox account, no network. The
// purchase flows through the real SKPaymentQueue, so Codename One's actual
// StoreKit observer (paymentQueue:updatedTransactions: in
// CodenameOne_GLViewController.m) fires, calls the generated
// Purchase.postReceipt(...), and the receipt-sync engine submits it to the
// ReceiptStore the sample app installed at startup (RecordingReceiptStore).
// That store forwards the transactionId to the PurchaseTestSink native
// interface, whose iOS implementation persists it in NSUserDefaults -- which
// this hosted XCTest reads back in-process to assert the end-to-end path.
//
// This is the iOS-level guard for issue #5186: the observer submits through a
// freshly-constructed Purchase instance, so a recorded submission proves the
// store installed on a different instance at startup was visible to it.
#if __has_include(<StoreKitTest/StoreKitTest.h>)
#import <StoreKitTest/StoreKitTest.h>
#define CN1_HAS_STOREKIT_TEST 1

// SKTestSession's synchronous buy selector is buyProductWithIdentifier:error:
// (verified against the simulator runtime). StoreKitTest ships no umbrella
// header in the SDK, so declare it to dispatch correctly without a warning.
@interface SKTestSession (CN1PurchaseTest)
- (BOOL)buyProductWithIdentifier:(NSString *)productIdentifier error:(NSError **)error;
@end
#endif

static NSString * const kProductId = @"com.codenameone.hello.pro";
static NSString * const kSinkKey = @"CN1IAPTestSubmittedReceipts";
static NSString * const kCommerceKey = @"CN1IAPTestCommerceResult";
static NSString * const kEventsKey = @"CN1IAPTestEvents";

@interface PurchaseStoreKitTests : XCTestCase
@end

@implementation PurchaseStoreKitTests {
#ifdef CN1_HAS_STOREKIT_TEST
    SKTestSession *_session;
#endif
}

- (void)setUp {
    [super setUp];
    self.continueAfterFailure = NO;
    [[NSUserDefaults standardUserDefaults] removeObjectForKey:kSinkKey];
    [[NSUserDefaults standardUserDefaults] removeObjectForKey:kCommerceKey];
    [[NSUserDefaults standardUserDefaults] removeObjectForKey:kEventsKey];
    [[NSUserDefaults standardUserDefaults] synchronize];
}

- (void)tearDown {
#ifdef CN1_HAS_STOREKIT_TEST
    if (@available(iOS 14.0, *)) {
        [_session clearTransactions];
    }
    _session = nil;
#endif
    [super tearDown];
}

- (NSString *)recordedSubmissions {
    NSArray *recorded = [[NSUserDefaults standardUserDefaults] arrayForKey:kSinkKey];
    return recorded ? [recorded componentsJoinedByString:@","] : @"";
}

// Spin the run loop until `predicate` is true or the timeout elapses. The CN1
// VM boots and registers the StoreKit observer asynchronously, so we poll
// rather than assume immediate delivery.
- (BOOL)waitUntil:(BOOL (^)(void))predicate timeout:(NSTimeInterval)timeout {
    NSDate *deadline = [NSDate dateWithTimeIntervalSinceNow:timeout];
    while ([deadline timeIntervalSinceNow] > 0) {
        if (predicate()) {
            return YES;
        }
        [[NSRunLoop currentRunLoop] runMode:NSDefaultRunLoopMode
                                 beforeDate:[NSDate dateWithTimeIntervalSinceNow:0.25]];
    }
    return predicate();
}

- (void)testStoreKitPurchaseReachesReceiptStore {
#ifndef CN1_HAS_STOREKIT_TEST
    XCTSkip("StoreKitTest framework unavailable in this SDK");
#else
    if (@available(iOS 14.0, *)) {
        NSError *error = nil;
        _session = [[SKTestSession alloc] initWithConfigurationFileNamed:@"Products" error:&error];
        XCTAssertNotNil(_session, @"Failed to load Products.storekit configuration: %@", error);
        _session.disableDialogs = YES;
        _session.askToBuyEnabled = NO;
        [_session clearTransactions];

        // Give the CN1 VM a moment to boot and register the SKPaymentQueue
        // observer. Even if the buy lands first, StoreKit re-delivers the
        // queued transaction once the observer attaches, so this is just to
        // reduce flake.
        [self waitUntil:^BOOL{ return NO; } timeout:5.0];

        NSError *buyError = nil;
        BOOL bought = [_session buyProductWithIdentifier:kProductId error:&buyError];
        XCTAssertTrue(bought, @"buyProductWithIdentifier failed: %@", buyError);

        BOOL submitted = [self waitUntil:^BOOL{
            return [[NSUserDefaults standardUserDefaults] arrayForKey:kSinkKey].count > 0;
        } timeout:60.0];

        XCTAssertTrue(submitted,
            @"No receipt was submitted to the ReceiptStore within the timeout. "
            @"Recorded submissions: '%@'. This means the StoreKit purchase did not "
            @"flow through the CN1 observer into the receipt-sync engine and the "
            @"installed ReceiptStore.", [self recordedSubmissions]);

        // Which StoreKit delivered it. CI builds the app twice: with StoreKit
        // 1 (the default) and with ios.storeKit2=true, and says which through
        // CN1_IAP_STOREKIT (TEST_RUNNER_CN1_IAP_STOREKIT on the xcodebuild
        // command line). The receipt's order data tells them apart: a signed
        // transaction (three dot-separated parts) under StoreKit 2, the app
        // receipt under StoreKit 1. Without this a build that silently fell
        // back to StoreKit 1 would pass the StoreKit 2 leg.
        NSString *mode = [[[NSProcessInfo processInfo] environment] objectForKey:@"CN1_IAP_STOREKIT"];
        if (mode.length > 0) {
            BOOL bridged = NSClassFromString(@"CN1StoreKit2") != nil;
            XCTAssertEqual(bridged, [mode isEqualToString:@"2"],
                @"CN1_IAP_STOREKIT=%@ but the StoreKit 2 bridge is %@ the app", mode,
                bridged ? @"in" : @"missing from");
            // The app records the submission and then, in a second call from
            // the Codename One thread, the receipt event: seeing the first
            // does not mean the second is written yet, so wait for it too.
            __block NSString *receiptEvent = nil;
            [self waitUntil:^BOOL{
                for (NSString *e in [[NSUserDefaults standardUserDefaults] arrayForKey:kEventsKey]) {
                    if ([e hasPrefix:@"receipt "]) {
                        receiptEvent = e;
                        return YES;
                    }
                }
                return NO;
            } timeout:10.0];
            XCTAssertNotNil(receiptEvent, @"the receipt store recorded no receipt event");
            NSString *expected = [mode isEqualToString:@"2"]
                ? [NSString stringWithFormat:@" jws:%@:", kProductId] : @" other";
            XCTAssertTrue([receiptEvent rangeOfString:expected].location != NSNotFound,
                @"StoreKit %@ receipt has the wrong order data: %@", mode, receiptEvent);
        }

        // Once the purchase synchronized, the app refreshes CommerceManager,
        // asks it for the entitlement (store-direct: a local build has no
        // cloud commerce) and builds the bundled paywall and customer center.
        // See CommerceCheck in scripts/purchase-test-app.
        BOOL checked = [self waitUntil:^BOOL{
            return [[NSUserDefaults standardUserDefaults] stringForKey:kCommerceKey] != nil;
        } timeout:60.0];
        NSString *commerce = [[NSUserDefaults standardUserDefaults] stringForKey:kCommerceKey];
        XCTAssertTrue(checked, @"The app never reported its commerce check after the purchase.");
        XCTAssertEqualObjects(commerce, @"OK", @"Commerce check after the purchase failed: %@", commerce);
    } else {
        XCTSkip("StoreKitTest requires iOS 14+");
    }
#endif
}

@end
