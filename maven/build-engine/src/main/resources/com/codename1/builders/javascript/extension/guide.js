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

// Runs on the sites guides may visit (the javascript.extension.guideHosts build hint). It
// does nothing on a tab that is not running a guide. On a guide's tab it outlines the
// element the current step points at, reports to the background what it can see -- the
// awaited element, the values the step reads -- and hosts the guide panel.
//
// The panel is an extension page in an iframe: the site can neither read it nor click in
// it, so it cannot see a file the user drops there or send values on the user's behalf.
// The outline sits in a closed shadow root and ignores the pointer.
(function() {
  'use strict';
  var ext = (typeof browser !== 'undefined' && browser.runtime) ? browser : chrome;
  var L = window.cn1Locator;
  var state = null;
  var host = null;
  var root = null;
  var outline = null;
  var frame = null;
  var lastReport = null;
  var ended = {};
  var timer = null;
  var observer = null;
  var scrolledTo = null;

  function currentStep() {
    if (!state || state.review) {
      return null;
    }
    return state.guide.steps[state.step] || null;
  }

  function mount() {
    if (host) {
      return;
    }
    host = document.createElement('cn1-guide');
    host.style.cssText = 'position:fixed;inset:0;pointer-events:none;z-index:2147483647;';
    root = host.attachShadow({ mode: 'closed' });
    outline = document.createElement('div');
    outline.style.cssText = 'position:fixed;display:none;pointer-events:none;border:3px solid #2367f1;'
        + 'border-radius:6px;box-shadow:0 0 0 4px rgba(35,103,241,.25),0 0 0 9999px rgba(0,0,0,.12);'
        + 'transition:all .15s ease;';
    frame = document.createElement('iframe');
    frame.src = ext.runtime.getURL('panel.html') + '?session=' + encodeURIComponent(state.id);
    frame.title = 'Guide';
    frame.style.cssText = 'position:fixed;right:16px;bottom:16px;width:360px;max-width:calc(100vw - 32px);height:460px;'
        + 'max-height:calc(100vh - 32px);border:0;border-radius:12px;pointer-events:auto;'
        + 'box-shadow:0 8px 32px rgba(0,0,0,.3);background:transparent;color-scheme:normal;';
    root.appendChild(outline);
    root.appendChild(frame);
    (document.body || document.documentElement).appendChild(host);
    observer = new MutationObserver(schedule);
    observer.observe(document.documentElement, { childList: true, subtree: true, characterData: true, attributes: true });
    window.addEventListener('scroll', place, true);
    window.addEventListener('resize', place);
    window.addEventListener('input', schedule, true);
    timer = setInterval(evaluate, 700);
  }

  function unmount() {
    if (!host) {
      return;
    }
    clearInterval(timer);
    if (observer) {
      observer.disconnect();
    }
    window.removeEventListener('scroll', place, true);
    window.removeEventListener('resize', place);
    window.removeEventListener('input', schedule, true);
    host.remove();
    host = root = outline = frame = observer = null;
    state = null;
  }

  var pending = false;
  function schedule() {
    if (!pending) {
      pending = true;
      setTimeout(function() {
        pending = false;
        evaluate();
      }, 150);
    }
  }

  function place() {
    var step = currentStep();
    var el = step && step.highlight && L.urlMatches(step.url, location.href) ? L.find(step.highlight) : null;
    if (!el || !outline) {
      if (outline) {
        outline.style.display = 'none';
      }
      return;
    }
    // Bring the element into view once per step, not on every evaluation.
    var key = state.id + ':' + state.step;
    if (scrolledTo !== key) {
      scrolledTo = key;
      el.scrollIntoView({ block: 'center', behavior: 'smooth' });
    }
    var r = el.getBoundingClientRect();
    outline.style.display = 'block';
    outline.style.left = (r.left - 5) + 'px';
    outline.style.top = (r.top - 5) + 'px';
    outline.style.width = (r.width + 4) + 'px';
    outline.style.height = (r.height + 4) + 'px';
  }

  function evaluate() {
    if (!state) {
      return;
    }
    // A page that swaps its body without navigating takes the panel with it; the observer is on
    // the document element and the listeners on the window, so only the host needs putting back.
    if (host && !host.isConnected) {
      (document.body || document.documentElement).appendChild(host);
    }
    place();
    var step = currentStep();
    if (!step) {
      return;
    }
    var onPage = L.urlMatches(step.url, location.href);
    // The revision and address this report describes: the worker drops a report from before a
    // value changed, and judges the step's page by where the tab was when this was taken.
    var report = { cn1: 'guide.observe', session: state.id, step: state.step, revision: state.revision || 0,
        href: location.href, onPage: onPage, waitFor: false, values: {} };
    if (onPage) {
      report.waitFor = step.waitFor ? !!L.find(step.waitFor) : false;
      (step.values || []).forEach(function(f) {
        if (f.kind === 'extract') {
          var v = L.read(L.find(f.locator), f.attribute, f.pattern);
          if (v != null) {
            report.values[f.name] = v;
          }
        }
      });
    }
    var text = JSON.stringify(report);
    if (text !== lastReport) {
      lastReport = text;
      // A report the worker did not store must be sent again, or a satisfied step stays blocked.
      var retry = function() {
        if (lastReport === text) {
          lastReport = null;
        }
      };
      ext.runtime.sendMessage(report).then(function(answer) {
        if (answer && answer.error) {
          retry();
        }
      }, retry);
    }
  }

  function apply(next) {
    // Both the attach reply and a state message can arrive after the guide ended.
    if (next && ended[next.id]) {
      return;
    }
    if (!next) {
      unmount();
      return;
    }
    var changedStep = !state || state.step !== next.step || state.id !== next.id;
    // A changed value (a new revision) asks for a fresh report even when the page looks the
    // same: background.js waits for this tab's current address before a step bound to a page
    // may finish, and a report identical to the last one would never be sent.
    var changedValues = !state || state.revision !== next.revision;
    state = next;
    mount();
    if (changedStep || changedValues) {
      lastReport = null;
    }
    evaluate();
  }

  ext.runtime.onMessage.addListener(function(request) {
    if (!request) {
      return false;
    }
    if (request.cn1 === 'guide.state' && request.state) {
      // A state sent before the end can arrive after it; an ended guide stays ended.
      if (!ended[request.state.id] && (!state || state.id === request.state.id)) {
        apply(request.state);
      }
    } else if (request.cn1 === 'guide.end' && typeof request.session === 'string') {
      ended[request.session] = true;
      if (state && state.id === request.session) {
        unmount();
      }
    }
    return false;
  });

  ext.runtime.sendMessage({ cn1: 'guide.attach' }).then(function(snapshot) {
    if (snapshot && snapshot.id) {
      apply(snapshot);
    }
  }, function() {});
})();
