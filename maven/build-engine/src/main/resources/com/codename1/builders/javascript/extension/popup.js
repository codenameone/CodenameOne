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

// The toolbar popup: the application's published surfaces (com.codename1.surfaces) and any
// guide in progress. Renders from storage each time it opens; the application need not be
// running.
(function() {
  'use strict';
  var ext = (typeof browser !== 'undefined' && browser.runtime) ? browser : chrome;
  var R = window.cn1SurfaceRender;
  var root = document.getElementById('popup');
  var tickers = [];
  var appName = ext.runtime.getManifest().name;

  // The popup closes only once the worker has done what was asked; a failure stays on screen so
  // the user can try again.
  function closeIfDone(answer) {
    if (answer && answer.error) {
      failed(answer.error);
    } else {
      window.close();
    }
  }

  function failed(err) {
    var note = document.getElementById('cn1-error') || document.createElement('div');
    note.id = 'cn1-error';
    note.className = 'notice';
    note.textContent = 'That did not work: ' + err;
    document.body.appendChild(note);
  }

  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) {
      e.className = cls;
    }
    if (text != null) {
      e.textContent = text;
    }
    return e;
  }

  function card(node, state, images, source) {
    var c = el('div', 'card');
    c.dataset.source = source;
    var ctx = {
      state: state || {},
      images: images || {},
      now: Date.now(),
      tickers: tickers,
      onAction: function(actionId, params) {
        ext.runtime.sendMessage({ cn1: 'popup.action', source: source, action: actionId, params: params })
          .then(closeIfDone, failed);
      }
    };
    var surface = R.render(node, ctx, null);
    surface.classList.add('surface');
    c.appendChild(surface);
    return c;
  }

  function render(data) {
    root.textContent = '';
    var shown = 0;
    (data.guides || []).forEach(function(g) {
      var row = el('div', 'guide-row');
      var text = el('div', 'grow');
      text.appendChild(el('div', null, g.title));
      text.appendChild(el('div', 'small muted', g.step >= g.steps ? 'Ready to review'
          : 'Step ' + (g.step + 1) + ' of ' + g.steps));
      row.appendChild(text);
      var show = el('button', null, 'Show');
      show.type = 'button';
      show.addEventListener('click', function() {
        ext.runtime.sendMessage({ cn1: 'popup.guide', session: g.id }).then(closeIfDone, failed);
      });
      row.appendChild(show);
      root.appendChild(row);
      shown++;
    });
    var activities = data.activities || {};
    Object.keys(activities).sort(function(a, b) {
      return (activities[b].at || 0) - (activities[a].at || 0);
    }).forEach(function(id) {
      var a = activities[id];
      if (a.activity && a.activity.content) {
        root.appendChild(card(a.activity.content, a.state, a.images, a.activity.type || id));
        shown++;
      }
    });
    var timelines = data.timelines || {};
    Object.keys(timelines).sort().forEach(function(kind) {
      var t = timelines[kind];
      var layout = R.layoutFor(t.timeline);
      if (!layout) {
        return;
      }
      var entry = R.currentEntry(t.timeline, Date.now());
      root.appendChild(card(layout, entry.state, t.images, kind));
      shown++;
    });
    if (!shown) {
      root.appendChild(el('div', 'empty muted', 'Nothing to show yet.'));
    }
    var open = el('button', 'primary', 'Open ' + appName);
    open.type = 'button';
    open.addEventListener('click', function() {
      ext.runtime.sendMessage({ cn1: 'popup.open' }).then(closeIfDone, failed);
    });
    root.appendChild(open);
    document.body.dataset.renderMs = performance.now().toFixed(1);
  }

  setInterval(function() {
    var now = Date.now();
    tickers.forEach(function(t) {
      t(now);
    });
  }, 1000);

  ext.runtime.sendMessage({ cn1: 'popup.state' }).then(function(data) {
    render(data || {});
  }, function() {
    render({});
  });
})();
