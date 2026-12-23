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
 * You should have received a copy of the GNU General Public License
 * version 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

// The page end of com.codename1.extension.Page. The background injects it (with locator.js)
// into a tab the extension may run on, the first time Java drives that tab, and sends it one
// command at a time. It reads, outlines, watches and hosts a panel; it never clicks, types or
// submits for the user.
//
// The outline sits in a closed shadow root and ignores the pointer. The panel is an extension
// page in an iframe (page-panel.html): the site can neither read what the user types into it
// nor press its buttons.
(function() {
  'use strict';
  if (window.__cn1PageRuntime) {
    return;
  }
  window.__cn1PageRuntime = true;
  var ext = (typeof browser !== 'undefined' && browser.runtime) ? browser : chrome;
  var L = window.cn1Locator;
  var host = null;
  var root = null;
  var outline = null;
  var note = null;
  var frame = null;
  var highlighted = null;
  // Ids come from Java and may be any string, "__proto__" included.
  var watches = Object.create(null);
  var observer = null;
  var pending = false;

  function send(event) {
    ext.runtime.sendMessage({ cn1x: 'page-event', event: event }).catch(function() {
      // The extension was updated or removed under the page.
    });
  }

  function mount() {
    if (host) {
      if (!host.isConnected) {
        (document.body || document.documentElement).appendChild(host);
      }
      return;
    }
    host = document.createElement('cn1-page');
    host.style.cssText = 'position:fixed;inset:0;pointer-events:none;z-index:2147483647;';
    root = host.attachShadow({ mode: 'closed' });
    outline = document.createElement('div');
    outline.style.cssText = 'position:fixed;display:none;pointer-events:none;border:3px solid #2367f1;'
        + 'border-radius:6px;box-shadow:0 0 0 4px rgba(35,103,241,.25);transition:all .15s ease;';
    note = document.createElement('div');
    note.style.cssText = 'position:fixed;display:none;pointer-events:none;max-width:280px;padding:6px 10px;'
        + 'background:#2367f1;color:#fff;font:13px/1.35 system-ui,sans-serif;border-radius:6px;';
    root.appendChild(outline);
    root.appendChild(note);
    (document.body || document.documentElement).appendChild(host);
    window.addEventListener('scroll', place, true);
    window.addEventListener('resize', place);
  }

  function place() {
    if (!outline) {
      return;
    }
    var el = highlighted ? L.find(highlighted.locator) : null;
    if (!el) {
      outline.style.display = 'none';
      note.style.display = 'none';
      return;
    }
    var r = el.getBoundingClientRect();
    outline.style.display = 'block';
    outline.style.left = (r.left - 5) + 'px';
    outline.style.top = (r.top - 5) + 'px';
    outline.style.width = (r.width + 4) + 'px';
    outline.style.height = (r.height + 4) + 'px';
    if (highlighted.note) {
      note.textContent = highlighted.note;
      note.style.display = 'block';
      note.style.left = Math.max(8, r.left - 5) + 'px';
      var below = r.bottom + 10;
      note.style.top = (below + 40 < window.innerHeight ? below : Math.max(8, r.top - 44)) + 'px';
    } else {
      note.style.display = 'none';
    }
  }

  function observe() {
    if (observer) {
      return;
    }
    observer = new MutationObserver(schedule);
    observer.observe(document.documentElement, { childList: true, subtree: true, characterData: true, attributes: true });
    window.addEventListener('input', schedule, true);
    window.addEventListener('change', schedule, true);
  }

  function schedule() {
    if (!pending) {
      pending = true;
      setTimeout(function() {
        pending = false;
        evaluate();
      }, 150);
    }
  }

  function evaluate() {
    if (host && !host.isConnected) {
      (document.body || document.documentElement).appendChild(host);
    }
    place();
    Object.keys(watches).forEach(function(id) {
      var w = watches[id];
      var el = L.find(w.locator);
      var value = el ? L.read(el) : null;
      if (el && !w.present) {
        send({ kind: 'appear', id: id, value: value });
      } else if (el && w.present && value !== w.value) {
        send({ kind: 'change', id: id, value: value });
      }
      w.present = !!el;
      w.value = value;
    });
  }

  document.addEventListener('click', function(e) {
    Object.keys(watches).forEach(function(id) {
      // A watch may match several elements (a row of buttons); the one clicked is reported.
      if (!(e.target instanceof Node)) {
        return;
      }
      var loc = watches[id].locator;
      var all = loc && loc.index ? [L.find(loc)].filter(Boolean) : L.findAll(loc);
      for (var i = 0; i < all.length; i++) {
        if (all[i].contains(e.target)) {
          send({ kind: 'click', id: id, value: L.read(all[i]) });
          return;
        }
      }
    });
  }, true);

  function waitFor(loc, timeout) {
    if (L.find(loc)) {
      return Promise.resolve(true);
    }
    return new Promise(function(resolve) {
      var done = false;
      var mo, poll, timer;
      // A user's typing or clicking changes properties (value, checked) that no mutation
      // reports, so input and change events, and a short poll, check the locator as well.
      var check = function() {
        if (!done && L.find(loc)) {
          settle(true);
        }
      };
      var settle = function(result) {
        done = true;
        mo.disconnect();
        clearInterval(poll);
        clearTimeout(timer);
        document.removeEventListener('input', check, true);
        document.removeEventListener('change', check, true);
        resolve(result);
      };
      mo = new MutationObserver(check);
      mo.observe(document.documentElement, { childList: true, subtree: true, characterData: true, attributes: true });
      document.addEventListener('input', check, true);
      document.addEventListener('change', check, true);
      poll = setInterval(check, 250);
      timer = setTimeout(function() {
        if (!done) {
          settle(!!L.find(loc));
        }
      }, Math.max(0, Math.min(Number(timeout) || 0, 120000)));
    });
  }

  function showPanel(spec) {
    mount();
    if (frame) {
      frame.remove();
    }
    frame = document.createElement('iframe');
    // The spec travels in the fragment, which is never sent anywhere; the frame is in the
    // closed shadow root, so the site cannot read its address either.
    frame.src = ext.runtime.getURL('page-panel.html') + '#' + encodeURIComponent(JSON.stringify(spec));
    frame.title = String(spec.title || 'Panel');
    frame.style.cssText = 'position:fixed;right:16px;bottom:16px;width:340px;max-width:calc(100vw - 32px);height:360px;'
        + 'max-height:calc(100vh - 32px);border:0;border-radius:12px;pointer-events:auto;'
        + 'box-shadow:0 8px 32px rgba(0,0,0,.3);background:transparent;color-scheme:normal;';
    root.appendChild(frame);
  }

  var commands = {
    ping: function() {
      return { ok: true };
    },
    count: function(a) {
      return L.findAll(a.locator).length;
    },
    waitFor: function(a) {
      return waitFor(a.locator, a.timeout);
    },
    read: function(a) {
      return L.read(L.find(a.locator), a.attribute || null, null);
    },
    readAll: function(a) {
      return L.findAll(a.locator).map(function(el) {
        return L.read(el) || '';
      });
    },
    highlight: function(a) {
      var el = L.find(a.locator);
      highlighted = { locator: a.locator, note: a.note || null };
      mount();
      if (el) {
        el.scrollIntoView({ block: 'center', behavior: 'smooth' });
      }
      observe();
      place();
      return !!el;
    },
    clearHighlight: function() {
      highlighted = null;
      place();
      return null;
    },
    watch: function(a) {
      var el = L.find(a.locator);
      watches[String(a.id)] = { locator: a.locator, present: !!el, value: el ? L.read(el) : null };
      observe();
      if (el) {
        send({ kind: 'appear', id: String(a.id), value: watches[String(a.id)].value });
      }
      return null;
    },
    unwatch: function(a) {
      delete watches[String(a.id)];
      return null;
    },
    panel: function(a) {
      showPanel(a);
      return null;
    },
    hidePanel: function() {
      if (frame) {
        frame.remove();
        frame = null;
      }
      return null;
    }
  };

  ext.runtime.onMessage.addListener(function(request, sender, sendResponse) {
    if (!request || request.cn1x !== 'page' || sender.id !== ext.runtime.id) {
      return false;
    }
    var fn = commands[request.cmd];
    if (!fn) {
      sendResponse({ error: 'Unknown page command ' + request.cmd });
      return false;
    }
    if (request.cmd === 'ping') {
      sendResponse(fn());
      return false;
    }
    Promise.resolve().then(function() {
      return fn(request.args || {});
    }).then(function(value) {
      sendResponse({ value: value === undefined ? null : value });
    }, function(e) {
      sendResponse({ error: String(e && e.message ? e.message : e) });
    });
    return true;
  });
})();
