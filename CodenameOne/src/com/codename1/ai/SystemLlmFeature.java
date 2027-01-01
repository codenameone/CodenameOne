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
package com.codename1.ai;

/// The capabilities of an operating system language model, each of which a
/// device may or may not have. See [SystemLlmClient#getStatus(SystemLlmFeature)].
public enum SystemLlmFeature {
    /// Free-form chat through [SystemLlmClient#chat(ChatRequest)].
    CHAT,
    /// [SystemLlmClient#summarize(String, int)].
    SUMMARIZE,
    /// [SystemLlmClient#proofread(String)].
    PROOFREAD,
    /// [SystemLlmClient#rewrite(String, RewriteStyle)].
    REWRITE,
    /// [SystemLlmClient#describeImage(byte[])].
    DESCRIBE_IMAGE,
    /// [ImagePart] inside chat messages.
    IMAGE_INPUT,
    /// Chat answers held to [ChatRequest#getResponseJsonSchema()].
    RESPONSE_SCHEMA
}
