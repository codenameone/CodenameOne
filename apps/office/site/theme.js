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

// Light/dark toggle. With no saved choice the page follows prefers-color-scheme;
// a click saves the opposite of what is showing. Storage may be blocked, so every
// access is guarded and the page still works without it.
(function () {
  var root = document.documentElement;
  var media = window.matchMedia ? window.matchMedia("(prefers-color-scheme: dark)") : null;

  function current() {
    var set = root.getAttribute("data-theme");
    if (set === "dark" || set === "light") {
      return set;
    }
    return media && media.matches ? "dark" : "light";
  }

  // Screenshots are <picture>s whose dark <source> carries data-dark. Its media
  // query follows the system; point it at the theme actually showing so the
  // toggle picks the matching image too. Without this script the query applies.
  function pictures() {
    var dark = current() === "dark";
    var sources = document.querySelectorAll("source[data-dark]");
    for (var i = 0; i < sources.length; i++) {
      sources[i].setAttribute("media", dark ? "all" : "not all");
    }
  }

  function label(button) {
    var next = current() === "dark" ? "light" : "dark";
    button.setAttribute("aria-label", "Switch to " + next + " theme");
    button.setAttribute("aria-pressed", current() === "dark" ? "true" : "false");
  }

  function init() {
    // The inline head script normally does this; repeat it in case a content
    // security policy blocked that script.
    root.classList.add("js");
    pictures();
    var button = document.querySelector(".theme-toggle");
    if (!button) {
      return;
    }
    // Keep the icon in step with the theme actually showing.
    root.setAttribute("data-theme", current());
    pictures();
    label(button);
    button.addEventListener("click", function () {
      var next = current() === "dark" ? "light" : "dark";
      root.setAttribute("data-theme", next);
      try {
        localStorage.setItem("qo-theme", next);
      } catch (e) {
        // Storage blocked: the choice lasts for this page only.
      }
      pictures();
      label(button);
    });
    if (media && media.addEventListener) {
      media.addEventListener("change", function () {
        var saved = null;
        try {
          saved = localStorage.getItem("qo-theme");
        } catch (e) {
          saved = null;
        }
        if (!saved) {
          root.setAttribute("data-theme", media.matches ? "dark" : "light");
          pictures();
          label(button);
        }
      });
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();
