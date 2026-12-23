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

// A panel com.codename1.extension.Page.showPanel put over a web page. page.js passes the
// spec in the fragment; a button press goes straight to the background with the fields'
// values, never through the page.
(function() {
  'use strict';
  var ext = (typeof browser !== 'undefined' && browser.runtime) ? browser : chrome;
  var spec = {};
  try {
    spec = JSON.parse(decodeURIComponent(location.hash.substring(1))) || {};
  } catch (e) {
    spec = {};
  }
  document.getElementById('title').textContent = String(spec.title || '');
  var body = document.getElementById('body');
  if (spec.text) {
    var p = document.createElement('p');
    p.style.whiteSpace = 'pre-wrap';
    p.textContent = String(spec.text);
    body.appendChild(p);
  }
  // Field names come from Java and may be any string, "__proto__" included.
  var inputs = Object.create(null);
  (spec.fields || []).forEach(function(f) {
    var label = document.createElement('label');
    label.className = 'field';
    var span = document.createElement('span');
    span.style.cssText = 'display:block;font-size:12px;color:var(--muted);margin-bottom:4px;';
    span.textContent = String(f.label || f.name);
    var input = document.createElement('input');
    input.type = 'text';
    input.value = String(f.value || '');
    label.appendChild(span);
    label.appendChild(input);
    body.appendChild(label);
    inputs[String(f.name)] = input;
  });
  var footer = document.getElementById('buttons');
  (spec.buttons || []).forEach(function(b, i, all) {
    var button = document.createElement('button');
    button.type = 'button';
    button.textContent = String(b.label || b.id);
    if (i === all.length - 1 && all.length > 1) {
      footer.insertBefore(button, footer.firstChild);
    } else {
      button.className = i === 0 ? 'primary' : '';
      footer.appendChild(button);
    }
    button.addEventListener('click', function() {
      var values = Object.create(null);
      Object.keys(inputs).forEach(function(k) {
        values[k] = inputs[k].value;
      });
      ext.runtime.sendMessage({ cn1x: 'page-event', event: { kind: 'panel', id: String(b.id), values: values } })
          .catch(function() {});
    });
  });
})();
