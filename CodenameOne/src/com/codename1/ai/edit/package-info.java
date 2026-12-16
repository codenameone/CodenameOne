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
/// Agentic photo, design and video editing over `com.codename1.art` documents.
///
/// An `EditSession` wraps an `ArtDocument` with undo and a set of `EditOperation`s: crop,
/// adjust, filters, any `art.effects` effect, text, shapes, background removal, image
/// generation and video trimming. `EditAgent` lets any `LlmClient` apply them from plain
/// language -- cloud models through tools, operating system and downloaded models through an
/// `EditScript` -- and `VideoExporter` renders a document's clips to a video file. All of it
/// is pure Java over the framework, so it behaves the same on every platform.
package com.codename1.ai.edit;
