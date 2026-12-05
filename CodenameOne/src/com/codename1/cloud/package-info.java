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
/// Cloud services: remote configuration, and the legacy property-binding hook.
///
/// [RemoteConfig] provides remote configuration and feature flags over a
/// [RemoteConfigProvider]: [FirebaseRemoteConfigProvider] for Firebase Remote
/// Config over REST, or [JsonUrlRemoteConfigProvider] for a self-hosted JSON
/// file. Cloud Firestore lives in [com.codename1.cloud.firebase].
///
/// `BindTarget` maps to an older iteration of the properties framework that
/// has since been superseded by [com.codename1.properties].
package com.codename1.cloud;
