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
package com.codename1.impl;

/// Marks a `ConnectionRequest` that is told of a failure although it fails
/// silently, through `handleIOException` or `handleRuntimeException`, which call
/// `handleException` unless they are overridden.
///
/// `setFailSilently(true)` keeps a failure from the user, and with it from all of
/// these. A request of the framework that somebody waits for has to say that it
/// failed all the same.
///
/// It is told once, and not after an answer. That is on the network thread, or for
/// a timeout on the thread that watches for those, or on the one that queues an
/// urgent request that ends this one; the network thread may still be busy with it
/// then. It is not told of a request that the application killed.
public interface HandlesSilentFailure {
}
