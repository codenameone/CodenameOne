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
package com.codename1.payment;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.io.JSONParser;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Apple Pay and Google Pay: shows the platform payment sheet and hands back
/// the encrypted payment token for the app's payment service provider (PSP).
///
/// This class never charges anyone. It returns the token the wallet produced,
/// and the app sends that token to its server, which passes it to Stripe,
/// Adyen, Braintree or another PSP. In-app purchases of digital goods go
/// through `Purchase` instead; the stores do not allow wallet payments for
/// those.
///
/// Referencing this class makes the build add PassKit on iOS and
/// `play-services-wallet` on Android. On iOS the merchant ids go in the
/// `ios.applePayMerchantIds` build hint, which writes the
/// `com.apple.developer.in-app-payments` entitlement; the Android build
/// installs the Google Pay provider.
///
/// ```java
/// PlatformPay.Request req = new PlatformPay.Request("Coffee", "4.50", "USD", "US");
/// req.setMerchantId("merchant.com.example.shop");
/// req.setGateway("stripe", "pk_test_123");
/// PlatformPay.requestPayment(req, new SuccessCallback<PlatformPay.Result>() {
///     public void onSucess(PlatformPay.Result r) {
///         if (r.getStatus() == PlatformPay.Result.SUCCESS) {
///             Log.p("Send to the PSP: " + r.getToken());
///             // Once the server answers, close the sheet with the outcome:
///             r.complete(true);
///         }
///     }
/// });
/// ```
///
/// On iOS the Apple Pay sheet stays up, showing progress, until the app calls
/// `Result#complete(boolean)` with the outcome of the charge. If the app does
/// not call it within 30 seconds the sheet reports a failure. Google Pay closes
/// its sheet as soon as it hands over the token, so there `complete` does
/// nothing.
public final class PlatformPay {
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

    private static final ProviderHolder PROVIDER = new ProviderHolder();

    private PlatformPay() {
    }

    /// The wallet integration of a port that needs a dependency the port jar
    /// cannot carry. The Android build installs the Google Pay provider; apps
    /// and tests may install their own.
    public interface Provider {
        /// Answers whether the user can pay with the wallet.
        ///
        /// #### Parameters
        ///
        /// - `googlePayJson`: the Google Pay `IsReadyToPayRequest` JSON
        ///
        /// - `test`: true for the wallet's test environment
        ///
        /// - `callback`: receives the answer
        void isReadyToPay(String googlePayJson, boolean test, SuccessCallback<Boolean> callback);

        /// Shows the payment sheet.
        ///
        /// #### Parameters
        ///
        /// - `googlePayJson`: the Google Pay `PaymentDataRequest` JSON
        ///
        /// - `test`: true for the wallet's test environment
        ///
        /// - `callback`: receives the encoded result, see `Result#decode(String)`
        void requestPayment(String googlePayJson, boolean test, SuccessCallback<String> callback);
    }

    /// Installs the wallet provider, or removes it with null. Internal: for ports
    /// and generated code, which inject the platform implementation here;
    /// applications do not call it.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the provider
    public static void setProvider(Provider provider) {
        PROVIDER.provider = provider;
    }

    /// Answers whether this platform has a wallet integration at all.
    ///
    /// #### Returns
    ///
    /// true on iOS with PassKit and on Android with the Google Pay provider
    public static boolean isSupported() {
        if (PROVIDER.provider != null) {
            return true;
        }
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getPay().isPlatformPaySupported();
    }

    /// Answers whether the user can pay for this request, for example to
    /// decide whether to show an Apple Pay or Google Pay button.
    ///
    /// #### Parameters
    ///
    /// - `request`: the payment the button would start
    ///
    /// - `callback`: receives the answer on the EDT
    public static void isReadyToPay(Request request, SuccessCallback<Boolean> callback) {
        if (request == null || callback == null) {
            throw new IllegalArgumentException("request and callback are required");
        }
        SuccessCallback<Boolean> edt = new EdtCallback<Boolean>(callback);
        Provider p = PROVIDER.provider;
        if (p != null) {
            p.isReadyToPay(request.toGoogleReadyJson(), request.test, edt);
            return;
        }
        CodenameOneImplementation impl = implInstance;
        if (impl == null || !impl.getFeaturePlatforms().getPay().isPlatformPaySupported()) {
            edt.onSucess(Boolean.FALSE);
            return;
        }
        impl.getFeaturePlatforms().getPay().isPlatformPayReady(request.merchantId, request.joinNetworks(), edt);
    }

    /// Shows the platform payment sheet.
    ///
    /// #### Parameters
    ///
    /// - `request`: what to charge
    ///
    /// - `callback`: receives the result on the EDT
    public static void requestPayment(Request request, SuccessCallback<Result> callback) {
        if (request == null || callback == null) {
            throw new IllegalArgumentException("request and callback are required");
        }
        Provider p = PROVIDER.provider;
        if (p != null) {
            p.requestPayment(request.toGooglePayJson(), request.test,
                    new DecodeCallback(new EdtCallback<Result>(callback), false));
            return;
        }
        SuccessCallback<String> decode = new DecodeCallback(new EdtCallback<Result>(callback), true);
        CodenameOneImplementation impl = implInstance;
        if (impl == null || !impl.getFeaturePlatforms().getPay().isPlatformPaySupported()) {
            decode.onSucess("error:Platform payments are not supported here");
            return;
        }
        impl.getFeaturePlatforms().getPay().requestPlatformPayment(request.merchantId, request.countryCode, request.currencyCode,
                request.label, request.amount, request.joinNetworks(), decode);
    }

    /// A single payment: one total, in one currency.
    public static final class Request {
        private final String label;
        private final String amount;
        private final String currencyCode;
        private final String countryCode;
        private String merchantId;
        private String merchantName;
        private String gateway;
        private String gatewayMerchantId;
        private String[] networks = {"VISA", "MASTERCARD", "AMEX", "DISCOVER"};
        private boolean test;

        /// Creates a request.
        ///
        /// #### Parameters
        ///
        /// - `label`: the line the sheet shows next to the total
        ///
        /// - `amount`: the total as a decimal string, such as `"4.50"`
        ///
        /// - `currencyCode`: the ISO 4217 currency, such as `"USD"`
        ///
        /// - `countryCode`: the ISO 3166 country of the merchant, such as `"US"`
        public Request(String label, String amount, String currencyCode, String countryCode) {
            this.label = label;
            this.amount = amount;
            this.currencyCode = currencyCode;
            this.countryCode = countryCode;
        }

        /// Sets the Apple Pay merchant id. It must be granted by the app.s
        /// `com.apple.developer.in-app-payments` entitlement.
        ///
        /// #### Parameters
        ///
        /// - `merchantId`: the merchant id, such as `merchant.com.example`
        public void setMerchantId(String merchantId) {
            this.merchantId = merchantId;
        }

        /// Sets the merchant name Google Pay shows.
        ///
        /// #### Parameters
        ///
        /// - `merchantName`: the name
        public void setMerchantName(String merchantName) {
            this.merchantName = merchantName;
        }

        /// Sets the PSP that will decrypt the Google Pay token.
        ///
        /// #### Parameters
        ///
        /// - `gateway`: the Google Pay gateway id, such as `stripe`
        ///
        /// - `gatewayMerchantId`: the account id at that gateway
        public void setGateway(String gateway, String gatewayMerchantId) {
            this.gateway = gateway;
            this.gatewayMerchantId = gatewayMerchantId;
        }

        /// Sets the card networks to accept: `VISA`, `MASTERCARD`, `AMEX`,
        /// `DISCOVER`, `JCB` or `INTERAC`.
        ///
        /// #### Parameters
        ///
        /// - `networks`: the networks
        public void setNetworks(String... networks) {
            this.networks = networks;
        }

        /// Uses the wallet's test environment (Google Pay only; Apple Pay
        /// uses a sandbox account instead).
        ///
        /// #### Parameters
        ///
        /// - `test`: true for test payments
        public void setTest(boolean test) {
            this.test = test;
        }

        String joinNetworks() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < networks.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(networks[i]);
            }
            return sb.toString();
        }

        private Map<String, Object> cardMethod(boolean withToken) {
            List<Object> auth = new ArrayList<Object>();
            auth.add("PAN_ONLY");
            auth.add("CRYPTOGRAM_3DS");
            List<Object> nets = new ArrayList<Object>();
            for (int i = 0; i < networks.length; i++) {
                nets.add(networks[i]);
            }
            Map<String, Object> params = new LinkedHashMap<String, Object>();
            params.put("allowedAuthMethods", auth);
            params.put("allowedCardNetworks", nets);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("type", "CARD");
            m.put("parameters", params);
            if (withToken) {
                Map<String, Object> tp = new LinkedHashMap<String, Object>();
                tp.put("gateway", gateway == null ? "example" : gateway);
                tp.put("gatewayMerchantId", gatewayMerchantId == null ? "" : gatewayMerchantId);
                Map<String, Object> spec = new LinkedHashMap<String, Object>();
                spec.put("type", "PAYMENT_GATEWAY");
                spec.put("parameters", tp);
                m.put("tokenizationSpecification", spec);
            }
            return m;
        }

        private Map<String, Object> googleRequest(boolean withToken) {
            List<Object> methods = new ArrayList<Object>();
            methods.add(cardMethod(withToken));
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("apiVersion", Long.valueOf(2));
            m.put("apiVersionMinor", Long.valueOf(0));
            m.put("allowedPaymentMethods", methods);
            return m;
        }

        /// The Google Pay `IsReadyToPayRequest` this request maps to.
        ///
        /// #### Returns
        ///
        /// the JSON text
        public String toGoogleReadyJson() {
            return JSONParser.toJson(googleRequest(false));
        }

        /// The Google Pay `PaymentDataRequest` this request maps to.
        ///
        /// #### Returns
        ///
        /// the JSON text
        public String toGooglePayJson() {
            Map<String, Object> m = googleRequest(true);
            Map<String, Object> tx = new LinkedHashMap<String, Object>();
            tx.put("totalPriceStatus", "FINAL");
            tx.put("totalPriceLabel", label == null ? "" : label);
            tx.put("totalPrice", amount == null ? "" : amount);
            tx.put("currencyCode", currencyCode == null ? "" : currencyCode);
            tx.put("countryCode", countryCode == null ? "" : countryCode);
            m.put("transactionInfo", tx);
            if (merchantName != null) {
                Map<String, Object> mi = new LinkedHashMap<String, Object>();
                mi.put("merchantName", merchantName);
                m.put("merchantInfo", mi);
            }
            return JSONParser.toJson(m);
        }
    }


    /// The outcome of `#requestPayment(Request, SuccessCallback)`.
    public static final class Result {
        /// The user authorized the payment; `#getToken()` holds the token.
        public static final int SUCCESS = 0;

        /// The user dismissed the sheet.
        public static final int CANCELLED = 1;

        /// The wallet failed; `#getError()` says why.
        public static final int FAILED = 2;

        private final int status;
        private final String token;
        private final String error;
        private boolean throughPort;
        private boolean completed;

        Result(int status, String token, String error) {
            this.status = status;
            this.token = token;
            this.error = error;
        }

        /// Reports whether the app's server charged the token, which closes the
        /// Apple Pay sheet with a success or a failure mark. Call it once, after
        /// a `SUCCESS` result, when the payment service provider has answered.
        /// Later calls, and calls on any other result, do nothing. Without a
        /// call the iOS sheet reports a failure after 30 seconds. Google Pay
        /// needs no call; it does nothing there.
        ///
        /// #### Parameters
        ///
        /// - `success`: true when the charge went through
        public void complete(boolean success) {
            if (completed || status != SUCCESS) {
                return;
            }
            completed = true;
            if (throughPort) {
                CodenameOneImplementation impl = implInstance;
                if (impl != null) {
                    impl.getFeaturePlatforms().getPay().completePlatformPayment(success);
                }
            }
        }

        /// Decodes the string a port reports: `ok:` followed by the token,
        /// `cancel`, or `error:` followed by a message.
        ///
        /// #### Parameters
        ///
        /// - `s`: the encoded result
        ///
        /// #### Returns
        ///
        /// the result
        public static Result decode(String s) {
            if (s != null && s.startsWith("ok:")) {
                return new Result(SUCCESS, s.substring(3), null);
            }
            if (s != null && s.startsWith("cancel")) {
                return new Result(CANCELLED, null, null);
            }
            String msg = s != null && s.startsWith("error:") ? s.substring(6) : s;
            return new Result(FAILED, null, msg);
        }

        /// The status: `SUCCESS`, `CANCELLED` or `FAILED`.
        ///
        /// #### Returns
        ///
        /// the status
        public int getStatus() {
            return status;
        }

        /// The payment token to forward to the PSP: the Apple Pay
        /// `paymentData` JSON, or the Google Pay `PaymentData` JSON.
        ///
        /// #### Returns
        ///
        /// the token, or null unless the status is `SUCCESS`
        public String getToken() {
            return token;
        }

        /// The error message of a failed payment.
        ///
        /// #### Returns
        ///
        /// the message, or null
        public String getError() {
            return error;
        }
    }

    private static final class ProviderHolder {
        private Provider provider;
    }

    private static final class DecodeCallback implements SuccessCallback<String> {
        private final SuccessCallback<Result> target;
        private final boolean throughPort;

        DecodeCallback(SuccessCallback<Result> target, boolean throughPort) {
            this.target = target;
            this.throughPort = throughPort;
        }

        @Override
        public void onSucess(String value) {
            Result r = Result.decode(value);
            r.throughPort = throughPort;
            target.onSucess(r);
        }
    }

    private static final class EdtCallback<T> implements SuccessCallback<T> {
        private final SuccessCallback<T> target;

        EdtCallback(SuccessCallback<T> target) {
            this.target = target;
        }

        @Override
        public void onSucess(T value) {
            CN.callSerially(new Deliver<T>(target, value));
        }
    }

    private static final class Deliver<T> implements Runnable {
        private final SuccessCallback<T> target;
        private final T value;

        Deliver(SuccessCallback<T> target, T value) {
            this.target = target;
            this.value = value;
        }

        @Override
        public void run() {
            target.onSucess(value);
        }
    }
}
