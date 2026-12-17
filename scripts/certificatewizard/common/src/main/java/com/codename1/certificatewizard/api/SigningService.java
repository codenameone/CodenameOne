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
package com.codename1.certificatewizard.api;

import com.codename1.util.OnComplete;

import java.util.List;

public interface SigningService {
    void refresh(OnComplete<Result<SigningState>> callback);
    void saveCredential(String keyId, String issuerId, String privateKeyP8, OnComplete<Result<Void>> callback);
    void deleteCredential(OnComplete<Result<Void>> callback);
    void createCertificate(String certificateType, String displayName, OnComplete<Result<Void>> callback);
    void reconcile(OnComplete<Result<Void>> callback);
    void revokeCertificate(Long id, OnComplete<Result<Void>> callback);
    default void createBundleId(String identifier, String name, boolean push, OnComplete<Result<Void>> callback) {
        createBundleId(identifier, name, "IOS", push, callback);
    }
    void createBundleId(String identifier, String name, String platform, boolean push, OnComplete<Result<Void>> callback);
    void createAppGroup(String identifier, String name, OnComplete<Result<SigningState.AppGroup>> callback);
    void enableAppGroupCapability(String bundleIdAppleId, List<String> appGroupIds, OnComplete<Result<Void>> callback);
    /// Turns push notifications on for an App ID that already exists.
    ///
    /// createBundleId enables it at registration, which only covers an App ID this
    /// wizard created. A project that adds push later reuses the App ID it already has,
    /// and the capability has to be asserted on it separately or the build stamps an
    /// aps-environment entitlement the profile does not grant.
    void enablePushCapability(String bundleIdAppleId, OnComplete<Result<Void>> callback);
    /// Registers a device on `platform`, which is Apple's BundleIdPlatform -- IOS or
    /// MAC_OS. A Mac has to be registrable or the Mac profile types are unreachable:
    /// a Mac profile may name only MAC_OS devices, so hardcoding IOS here left a
    /// profile type selectable and never creatable (issue #5773).
    void registerDevice(String name, String udid, String platform, OnComplete<Result<Void>> callback);
    void createProfile(String name, String profileType, String bundleIdAppleId, List<String> certificateAppleIds,
                       List<String> deviceAppleIds, OnComplete<Result<Void>> callback);
    void deleteProfile(Long id, OnComplete<Result<Void>> callback);
    void saveApnsKey(String keyId, String teamId, String privateKeyP8, String displayName,
                     OnComplete<Result<Void>> callback);
    void deleteApnsKey(String keyId, OnComplete<Result<Void>> callback);
    void clearSigningData(OnComplete<Result<Void>> callback);
    void downloadP12(Long certificateId, String password, String suggestedName, OnComplete<Result<String>> callback);

    /// Whether App Store Connect has an app record for `bundleId`. An upload to TestFlight or
    /// the App Store has nowhere to go without one, and Apple offers no API to create it. The
    /// value is null when Apple could not be asked.
    default void appRecord(String bundleId, OnComplete<Result<Boolean>> callback) {
        callback.completed(Result.<Boolean>ok(null));
    }

    /// Downloads an application certificate and `installerId`'s installer certificate as ONE
    /// PKCS#12, which is what a Mac build that produces a `.pkg` is signed from. A null
    /// `installerId` is the plain download.
    default void downloadP12(Long certificateId, Long installerId, String password, String suggestedName,
                             OnComplete<Result<String>> callback) {
        downloadP12(certificateId, password, suggestedName, callback);
    }
    void downloadProfile(Long profileId, String suggestedName, OnComplete<Result<String>> callback);

    final class Result<T> {
        public final boolean ok;
        public final T value;
        public final String message;
        /** What kind of failure this was, so the UI can offer the right next step. Null when ok. */
        public final SigningError error;

        private Result(boolean ok, T value, String message, SigningError error) {
            this.ok = ok;
            this.value = value;
            this.message = message;
            this.error = error;
        }

        public static <T> Result<T> ok(T value) {
            return new Result<T>(true, value, null, null);
        }

        public static <T> Result<T> fail(String message) {
            return new Result<T>(false, null, message == null ? "Operation failed" : message, null);
        }

        public static <T> Result<T> fail(SigningError error) {
            if (error == null) {
                return fail((String) null);
            }
            return new Result<T>(false, null, error.message(), error);
        }

        /** The failure kind, or {@link SigningError.Kind#OTHER} when there is nothing more specific. */
        public SigningError.Kind errorKind() {
            return error == null ? SigningError.Kind.OTHER : error.kind();
        }
    }
}
