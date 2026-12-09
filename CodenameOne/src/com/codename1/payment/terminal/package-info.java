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
/// In-person card payments: card terminals behind one interface.
///
/// A [PaymentTerminal] takes a [TerminalPaymentRequest] and answers with a
/// [TerminalResult]. Three kinds ship with Codename One:
///
/// - `com.codename1.payment.terminal.tap` -- the phone itself is the reader
///   (Tap to Pay on iPhone and Android), over the Stripe Terminal SDK.
/// - `com.codename1.payment.terminal.stripe` -- a Stripe smart reader on the
///   counter, driven over Stripe's API.
/// - `com.codename1.payment.terminal.adyen` -- an Adyen terminal, through
///   Adyen's cloud Terminal API.
///
/// The two network terminals are plain HTTPS, so they work on every
/// platform, desktop included, and add nothing to a build. Only the `tap`
/// package brings a native SDK, and only into apps that reference it.
///
/// In-app purchases and Apple Pay / Google Pay checkout are a different
/// thing, in `com.codename1.payment`.
package com.codename1.payment.terminal;
