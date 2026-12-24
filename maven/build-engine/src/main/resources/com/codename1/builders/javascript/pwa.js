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
// Register independently of push subscription, but after the application has started.
// Installing the worker downloads the whole bundle again for the offline cache; started with
// the page, that download competed with the scripts the application was waiting for and made
// a first visit measurably slower (6.5 s to the first form instead of 3.7 s at 20 Mbit/s).
// The port marks the start on <html data-cn1-started>; a port or an application that never
// does still gets its offline cache, half a minute after the page loaded.
// A sandboxed frame has no origin to register one for, and there reading the property throws.
if (self.origin !== 'null' && 'serviceWorker' in navigator) {
    (function () {
        var registered = false;
        function register() {
            if (registered) return;
            registered = true;
            navigator.serviceWorker.register('sw.js', {scope: './', updateViaCache: 'none'})
                .catch(function(error) { console.warn('PWA offline setup failed', error); });
        }
        var root = document.documentElement;
        function started() {
            if (!root.hasAttribute('data-cn1-started')) return false;
            // A few seconds for what the first form fetches right after it shows.
            setTimeout(register, 3000);
            return true;
        }
        if (!started() && typeof MutationObserver === 'function') {
            var observer = new MutationObserver(function() {
                if (started()) observer.disconnect();
            });
            observer.observe(root, {attributes: true, attributeFilter: ['data-cn1-started']});
        }
        window.addEventListener('load', function() { setTimeout(register, 30000); });
    }());
}
