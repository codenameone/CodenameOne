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
// Injected into an HTML prototype by HtmlPrototypeReader. Records script failures from the
// first moment, waits for the page to render, then walks the DOM and writes what it found
// into a JSON script element that Chrome's --dump-dom prints.
(function () {
  var failed = [];
  var errors = [];
  window.addEventListener('error', function (e) {
    var t = e.target;
    if (t && t !== window && t.src) {
      failed.push(t.src);
    } else if (e.message) {
      errors.push(String(e.message));
    }
  }, true);
  window.addEventListener('unhandledrejection', function (e) {
    errors.push(String(e.reason));
  });

  var cv = null;
  var cache = {};
  // Computed colors can be oklch(), color() or named; painting one pixel normalizes them all.
  function argb(c) {
    if (!c || c === 'transparent' || c === 'rgba(0, 0, 0, 0)') {
      return 0;
    }
    if (cache.hasOwnProperty(c)) {
      return cache[c];
    }
    if (!cv) {
      cv = document.createElement('canvas').getContext('2d', {willReadFrequently: true});
      cv.canvas.width = 1;
      cv.canvas.height = 1;
    }
    cv.clearRect(0, 0, 1, 1);
    cv.fillStyle = 'rgba(0,0,0,0)';
    cv.fillStyle = c;
    cv.fillRect(0, 0, 1, 1);
    var p = cv.getImageData(0, 0, 1, 1).data;
    var v = ((p[3] << 24) | (p[0] << 16) | (p[1] << 8) | p[2]) >>> 0;
    cache[c] = v;
    return v;
  }

  var COLOR = /(rgba?\([^)]*\)|hsla?\([^)]*\)|oklch\([^)]*\)|oklab\([^)]*\)|color\([^)]*\)|#[0-9a-fA-F]{3,8}\b)/g;
  function gradient(bg) {
    if (!bg || bg.indexOf('linear-gradient') < 0) {
      return null;
    }
    var m = bg.match(COLOR);
    if (!m || m.length < 2) {
      return null;
    }
    var angle = 180;
    var a = /linear-gradient\(\s*(-?[\d.]+)deg/.exec(bg);
    if (a) {
      angle = parseFloat(a[1]);
    } else if (/to right/.test(bg)) {
      angle = 90;
    } else if (/to left/.test(bg)) {
      angle = 270;
    } else if (/to top/.test(bg)) {
      angle = 0;
    }
    var stops = [];
    for (var i = 0; i < m.length; i++) {
      stops.push(argb(m[i]));
    }
    return {angle: angle, stops: stops};
  }

  function px(v) {
    var f = parseFloat(v);
    return isNaN(f) ? 0 : f;
  }

  var SKIP = {SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, TEMPLATE: 1, LINK: 1, META: 1, HEAD: 1, TITLE: 1, BR: 1};
  var INLINE = {SPAN: 1, B: 1, STRONG: 1, I: 1, EM: 1, A: 1, SMALL: 1, CODE: 1, U: 1, S: 1, SUP: 1, SUB: 1, MARK: 1, LABEL: 1, ABBR: 1, TIME: 1};

  function hasBox(s) {
    return argb(s.backgroundColor) >>> 24 > 0 || s.backgroundImage.indexOf('gradient') >= 0
        || s.boxShadow !== 'none'
        || (px(s.borderTopWidth) > 0 && argb(s.borderTopColor) >>> 24 > 0)
        || (px(s.borderBottomWidth) > 0 && argb(s.borderBottomColor) >>> 24 > 0)
        || (px(s.borderLeftWidth) > 0 && argb(s.borderLeftColor) >>> 24 > 0);
  }

  function font(s) {
    return {
      ff: s.fontFamily, fs: px(s.fontSize), fw: parseInt(s.fontWeight, 10) || 400,
      fi: s.fontStyle === 'italic' || s.fontStyle === 'oblique', c: argb(s.color),
      u: s.textDecorationLine.indexOf('underline') >= 0, ls: px(s.letterSpacing)
    };
  }

  // A paragraph of styled spans is one text with runs, not a group per span.
  function inlineOnly(el) {
    for (var c = el.firstElementChild; c; c = c.nextElementSibling) {
      var s = getComputedStyle(c);
      if (s.display === 'none') {
        continue;
      }
      if (!INLINE[c.tagName] || s.display !== 'inline' || hasBox(s) || !inlineOnly(c)) {
        return false;
      }
    }
    return true;
  }

  function runs(el, out) {
    for (var n = el.firstChild; n; n = n.nextSibling) {
      if (n.nodeType === 3) {
        var t = n.nodeValue.replace(/\s+/g, ' ');
        if (t.length > 0) {
          var r = font(getComputedStyle(n.parentNode));
          r.text = t;
          out.push(r);
        }
      } else if (n.nodeType === 1 && getComputedStyle(n).display !== 'none') {
        runs(n, out);
      }
    }
  }

  function textBox(el, deep) {
    var range = document.createRange();
    var x1 = 1e9, y1 = 1e9, x2 = -1e9, y2 = -1e9, lines = 0;
    var any = false;
    for (var n = el.firstChild; n; n = n.nextSibling) {
      if (!deep && n.nodeType !== 3) {
        continue;
      }
      if (n.nodeType === 3 && !/\S/.test(n.nodeValue)) {
        continue;
      }
      range.selectNodeContents(n);
      var rs = range.getClientRects();
      for (var i = 0; i < rs.length; i++) {
        var r = rs[i];
        if (r.width <= 0) {
          continue;
        }
        any = true;
        lines++;
        x1 = Math.min(x1, r.left);
        y1 = Math.min(y1, r.top);
        x2 = Math.max(x2, r.right);
        y2 = Math.max(y2, r.bottom);
      }
    }
    if (!any) {
      return null;
    }
    return {x: x1 + window.scrollX, y: y1 + window.scrollY, w: x2 - x1, h: y2 - y1, lines: lines};
  }

  // The page of the same prototype a tap on the element opens, "back", or null.
  function target(el) {
    var click = el.getAttribute('onclick') || '';
    var h = el.tagName === 'A' ? el.getAttribute('href') || '' : '';
    if (/history\.(back\(|go\(\s*-1)/.test(h + ' ' + click)) {
      return 'back';
    }
    var m = /location(?:\.href)?\s*=\s*['"]([^'"]+)['"]/.exec(click)
        || /location\.(?:assign|replace)\(\s*['"]([^'"]+)['"]/.exec(click);
    if (m) {
      h = m[1];
    }
    return /^[^:?#]+\.html?([?#]|$)/i.test(h) ? h.replace(/[?#].*$/, '') : null;
  }

  // Anchors inside a text that open another page. A line that is more than its one anchor
  // ("Have an account? Sign in", or a menu of anchors) is kept as separate pieces, so that
  // each can be tapped; a paragraph that wraps stays one text, and takes its first anchor.
  function innerLinks(el) {
    var out = [];
    var as = el.getElementsByTagName('a');
    for (var i = 0; i < as.length; i++) {
      if (target(as[i])) {
        out.push(as[i]);
      }
    }
    return out;
  }

  function splits(el, links) {
    if (links.length === 0 || links[0].textContent.trim() === el.textContent.trim()) {
      return false;
    }
    var pieces = 0;
    for (var n = el.firstChild; n; n = n.nextSibling) {
      if (n.nodeType === 3 && /\S/.test(n.nodeValue)) {
        pieces++;
      }
    }
    var b = textBox(el, true);
    return pieces <= 1 && b !== null && b.h < px(getComputedStyle(el).fontSize) * 2.2;
  }

  // Chrome 159 answers flow-end where every one before it, and the style sheet, has flex-end.
  function aligned(v) {
    return v.replace(/^(un)?safe /, '').replace(/^flow-/, 'flex-');
  }

  // The computed style has the pixels an automatic margin came to; only this has the word.
  function autoTop(el) {
    try {
      return String(el.computedStyleMap().get('margin-top')) === 'auto';
    } catch (e) {
      return false;
    }
  }

  function walk(el) {
    if (SKIP[el.tagName] || el.id === 'cn1-dump') {
      return null;
    }
    var s = getComputedStyle(el);
    if (s.display === 'none') {
      return null;
    }
    var r = el.getBoundingClientRect();
    var tag = el.tagName.toLowerCase();
    var o = {
      t: tag, id: el.id || null, cls: typeof el.className === 'string' ? el.className : null,
      role: el.getAttribute('role'), aria: el.getAttribute('aria-label'),
      x: r.left + window.scrollX, y: r.top + window.scrollY, w: r.width, h: r.height,
      hidden: s.visibility === 'hidden',
      s: {
        bg: argb(s.backgroundColor), grad: gradient(s.backgroundImage),
        bt: px(s.borderTopWidth), br: px(s.borderRightWidth), bb: px(s.borderBottomWidth), bl: px(s.borderLeftWidth),
        bc: argb(s.borderTopColor), bbc: argb(s.borderBottomColor),
        rad: [px(s.borderTopLeftRadius), px(s.borderTopRightRadius), px(s.borderBottomRightRadius), px(s.borderBottomLeftRadius)],
        shadow: s.boxShadow === 'none' ? null : s.boxShadow, op: parseFloat(s.opacity),
        display: s.display, fd: s.flexDirection, fw: s.flexWrap, rg: px(s.rowGap), cg: px(s.columnGap),
        pt: px(s.paddingTop), pr: px(s.paddingRight), pb: px(s.paddingBottom), pl: px(s.paddingLeft),
        jc: aligned(s.justifyContent), ai: aligned(s.alignItems), gtc: s.gridTemplateColumns, pos: s.position,
        ox: s.overflowX, oy: s.overflowY, ta: s.textAlign, lh: s.lineHeight, ws: s.whiteSpace,
        fg: s.flexGrow, mta: autoTop(el)
      }
    };
    o.f = font(s);
    o.href = target(el);
    if (tag === 'svg') {
      o.svg = el.outerHTML;
      return o;
    }
    if (tag === 'img') {
      o.src = el.currentSrc || el.src;
      o.alt = el.alt;
      return o;
    }
    if (tag === 'canvas') {
      try {
        o.src = el.toDataURL('image/png');
      } catch (e) {
        // A tainted canvas cannot be read; it imports as an empty box.
      }
      return o;
    }
    if (tag === 'input' || tag === 'textarea' || tag === 'select') {
      o.itype = tag === 'input' ? (el.type || 'text') : tag;
      o.ph = el.placeholder || null;
      o.phc = argb(getComputedStyle(el, '::placeholder').color);
      o.val = tag === 'select' ? (el.selectedIndex >= 0 && el.options[el.selectedIndex] ? el.options[el.selectedIndex].text : '') : el.value;
      o.checked = !!el.checked;
      return o;
    }
    var links = innerLinks(el);
    if (inlineOnly(el) && !splits(el, links)) {
      if (!o.href && links.length > 0) {
        o.href = target(links[0]);
      }
      var rs = [];
      runs(el, rs);
      var joined = '';
      for (var i = 0; i < rs.length; i++) {
        joined += rs[i].text;
      }
      if (/\S/.test(joined)) {
        o.runs = rs;
        o.tb = textBox(el, true);
      }
      return o;
    }
    var own = [];
    for (var n = el.firstChild; n; n = n.nextSibling) {
      if (n.nodeType === 3 && /\S/.test(n.nodeValue)) {
        var f = font(s);
        f.text = n.nodeValue.replace(/\s+/g, ' ');
        own.push(f);
      }
    }
    if (own.length > 0) {
      o.runs = own;
      o.tb = textBox(el, false);
    }
    var ch = [];
    for (var c = el.firstElementChild; c; c = c.nextElementSibling) {
      var w = walk(c);
      if (w) {
        ch.push(w);
      }
    }
    if (ch.length > 0) {
      o.ch = ch;
    }
    return o;
  }

  function dump() {
    var d = {
      w: window.innerWidth,
      h: Math.max(document.documentElement.scrollHeight, document.body ? document.body.scrollHeight : 0, window.innerHeight),
      failed: failed, errors: errors, scripts: [],
      textLength: document.body ? (document.body.innerText || '').replace(/\s+/g, '').length : 0,
      bg: argb(getComputedStyle(document.body || document.documentElement).backgroundColor)
          || argb(getComputedStyle(document.documentElement).backgroundColor),
      title: document.title
    };
    var ss = document.scripts;
    for (var i = 0; i < ss.length; i++) {
      if (ss[i].src && /^https?:/.test(ss[i].src)) {
        d.scripts.push(ss[i].src);
      }
    }
    try {
      d.root = document.body ? walk(document.body) : null;
    } catch (e) {
      d.errors.push('walk: ' + e);
    }
    var json = JSON.stringify(d).replace(/</g, '\\u003c');
    if (window.parent !== window) {
      // Rendered inside the viewport-sized frame of the wrapper page, which writes it out.
      window.parent.postMessage({cn1dump: json}, '*');
      return;
    }
    var out = document.createElement('script');
    out.type = 'application/json';
    out.id = 'cn1-dump';
    out.textContent = json;
    (document.body || document.documentElement).appendChild(out);
  }

  window.addEventListener('load', function () {
    // React and Babel render after load in a later task; timers advance under virtual time.
    setTimeout(function () {
      setTimeout(dump, 300);
    }, 300);
  });
})();
