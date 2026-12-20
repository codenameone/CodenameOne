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

// Finds elements for com.codename1.extension.Locator, and reads values from them. Loaded as
// a content script ahead of guide.js. Locators describe what the user sees -- text, ARIA
// role and accessible name, the label beside a value -- so a guide survives a site restyling
// itself. Text is compared trimmed, white space collapsed, case ignored.
(function(global) {
  'use strict';

  var IMPLIED = {
    button: 'button, input[type=button], input[type=submit], input[type=reset], summary',
    link: 'a[href]',
    textbox: 'input:not([type]), input[type=text], input[type=email], input[type=search], '
        + 'input[type=url], input[type=tel], input[type=password], textarea',
    spinbutton: 'input[type=number]',
    checkbox: 'input[type=checkbox]',
    radio: 'input[type=radio]',
    combobox: 'select',
    heading: 'h1, h2, h3, h4, h5, h6',
    dialog: 'dialog',
    row: 'tr',
    cell: 'td',
    columnheader: 'th',
    list: 'ul, ol',
    listitem: 'li',
    img: 'img[alt]',
    table: 'table',
    navigation: 'nav',
    main: 'main',
    form: 'form',
    article: 'article'
  };

  function norm(s) {
    return String(s == null ? '' : s).replace(/\s+/g, ' ').trim().toLowerCase();
  }

  function same(actual, wanted, partial) {
    var a = norm(actual);
    var w = norm(wanted);
    return partial ? a.indexOf(w) >= 0 : a === w;
  }

  function visible(el) {
    if (!el || !el.getClientRects || !el.getClientRects().length) {
      return false;
    }
    var style = el.ownerDocument.defaultView.getComputedStyle(el);
    return style.visibility !== 'hidden' && style.display !== 'none';
  }

  // A name computed from content, in document order: text, an image's alt and a child's own
  // aria-label (<button><img alt="Save"> draft</button> is "Save draft"). Hidden descendants
  // add nothing.
  function contentName(el) {
    var out = [];
    var walk = function(node) {
      for (var c = node.firstChild; c; c = c.nextSibling) {
        if (c.nodeType === 3) {
          out.push(c.nodeValue);
        } else if (c.nodeType === 1) {
          // A line break separates words even though it has no box of its own, so visible() is not
          // asked about it -- but a hidden one separates nothing.
          if (c.tagName === 'BR') {
            var brStyle = c.ownerDocument.defaultView.getComputedStyle(c);
            if (!c.hidden && c.getAttribute('aria-hidden') !== 'true' && brStyle.display !== 'none'
                && brStyle.visibility !== 'hidden') {
              out.push(' ');
            }
            continue;
          }
          if (c.hidden || c.getAttribute('aria-hidden') === 'true' || !visible(c)
              && c.ownerDocument.defaultView.getComputedStyle(c).display !== 'contents') {
            continue;
          }
          var own = c.getAttribute('aria-label');
          if (norm(own)) {
            out.push(' ' + own + ' ');
          } else if (c.tagName === 'IMG') {
            out.push(' ' + (c.getAttribute('alt') || '') + ' ');
          } else if (!/^(SCRIPT|STYLE|TEMPLATE)$/.test(c.tagName)) {
            // A block child starts its own line, as innerText reads it; inline ones join words.
            var display = c.ownerDocument.defaultView.getComputedStyle(c).display;
            var block = display !== 'contents' && !/^inline/.test(display);
            if (block) {
              out.push(' ');
            }
            walk(c);
            if (block) {
              out.push(' ');
            }
          }
        }
      }
    };
    walk(el);
    return out.join('').replace(/\s+/g, ' ').trim();
  }

  function textOf(el) {
    return el.innerText != null ? el.innerText : el.textContent;
  }

  function byText(scope, loc) {
    var hits = [];
    // An exact match cannot hide in a long text, and textContent of the outer elements of a
    // large page is long: skip those without normalizing them.
    var limit = loc.partial ? Infinity : String(loc.value).length * 4 + 64;
    // Padding is not text: a long raw string may still normalize under the limit. Beyond 16
    // times the limit the normalizing is not worth it on a page's outer elements.
    var walker = scope.ownerDocument.createTreeWalker(scope, 1);
    var node = walker.currentNode;
    while (node) {
      var raw = node.textContent;
      if (node.nodeType === 1 && node.tagName !== 'SCRIPT' && node.tagName !== 'STYLE'
          && (raw.length <= limit || raw.length <= limit * 16 && norm(raw).length <= limit)
          && visible(node) && same(textOf(node), loc.value, loc.partial)) {
        hits.push(node);
      }
      node = walker.nextNode();
    }
    // The text compared is the rendered text (innerText), so a visible box whose matching text
    // sits in a hidden child -- a "Done" not yet shown -- is not a match.
    // Innermost only: an element whose child carries the same text is a wrapper. Hits are in
    // document order, so a hit inside el is always the very next hit: one pass, not n squared.
    // Hidden hits were left out above, so a hidden copy cannot make its visible wrapper vanish.
    return hits.filter(function(el, i) {
      return !(i + 1 < hits.length && el.contains(hits[i + 1]));
    });
  }

  function labelsFor(el) {
    var out = [];
    if (el.id) {
      var doc = el.ownerDocument;
      var found = doc.querySelectorAll('label[for="' + cssEscape(el.id) + '"]');
      for (var i = 0; i < found.length; i++) {
        out.push(textOf(found[i]));
      }
    }
    var p = el.closest ? el.closest('label') : null;
    if (p) {
      out.push(textOf(p));
    }
    return out;
  }

  function cssEscape(s) {
    return global.CSS && global.CSS.escape ? global.CSS.escape(s) : String(s).replace(/["\\]/g, '\\$&');
  }

  // The accessible name, in the order the accessible name computation gives the sources: the
  // first one that yields text wins, so a button showing "Save" with aria-label="Delete" is
  // named Delete, never Save as well.
  function accessibleName(el) {
    var by = el.getAttribute('aria-labelledby');
    if (by) {
      var parts = by.split(/\s+/).map(function(id) {
        var ref = el.ownerDocument.getElementById(id);
        return ref ? textOf(ref) : '';
      }).join(' ');
      if (norm(parts)) {
        return parts;
      }
    }
    var label = el.getAttribute('aria-label');
    if (norm(label)) {
      return label;
    }
    var labels = labelsFor(el).join(' ');
    if (norm(labels)) {
      return labels;
    }
    if (el.tagName === 'INPUT' && /^(button|submit|reset)$/i.test(el.type) && norm(el.value)) {
      return el.value;
    }
    if (el.tagName === 'IMG' && norm(el.getAttribute('alt'))) {
      return el.getAttribute('alt');
    }
    if (!/^(INPUT|TEXTAREA|SELECT|IMG)$/.test(el.tagName)) {
      var content = contentName(el);
      if (norm(content)) {
        return content;
      }
    }
    var sources = ['title', 'placeholder'];
    for (var i = 0; i < sources.length; i++) {
      if (norm(el.getAttribute(sources[i]))) {
        return el.getAttribute(sources[i]);
      }
    }
    return '';
  }

  function byRole(scope, loc) {
    var role = String(loc.value).toLowerCase();
    var selector = '[role~="' + cssEscape(role) + '"]' + (IMPLIED[role] ? ', ' + IMPLIED[role] : '');
    var all;
    try {
      all = scope.querySelectorAll(selector);
    } catch (e) {
      return [];
    }
    var out = [];
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      var explicit = el.getAttribute('role');
      if (explicit && explicit.split(/\s+/).indexOf(role) < 0) {
        continue;
      }
      if (role === 'dialog' && el.tagName === 'DIALOG' && !el.open) {
        continue;
      }
      if (loc.name == null) {
        out.push(el);
        continue;
      }
      if (same(accessibleName(el), loc.name, loc.partial)) {
        out.push(el);
      }
    }
    return out;
  }

  function nextWithContent(el) {
    var n = el.nextElementSibling;
    while (n) {
      if (norm(textOf(n)) || /^(INPUT|TEXTAREA|SELECT)$/.test(n.tagName) || n.querySelector('input,textarea,select')) {
        return n;
      }
      n = n.nextElementSibling;
    }
    return null;
  }

  // The element holding the value a label presents.
  // The first grid column a cell occupies, counting the colspans before it.
  // The table's cells by grid position, counting colspan and the rows a rowspan reaches into,
  // as the browser lays them out: grid[rowIndex][column] is the cell covering that slot. A span
  // stops at the end of its row group (thead, tbody, tfoot), and rowspan="0" runs to that end.
  // Only cells count, so a <template> or <script> in a row moves nothing.
  function tableGrid(table) {
    if (grids && grids.has(table)) {
      return grids.get(table);
    }
    var grid = [];
    var rows = table.rows;
    // Each row group's last row, found once per group rather than once per row.
    var groupEnd = -1;
    for (var r = 0; r < rows.length; r++) {
      grid[r] = grid[r] || [];
      if (r > groupEnd) {
        var group = rows[r].parentElement;
        groupEnd = r;
        while (groupEnd + 1 < rows.length && rows[groupEnd + 1].parentElement === group) {
          groupEnd++;
        }
      }
      var col = 0;
      var cells = rows[r].cells;
      for (var i = 0; i < cells.length; i++) {
        var c = cells[i];
        while (grid[r][col]) {
          col++;
        }
        var cs = Math.max(1, c.colSpan || 1);
        var rs = c.rowSpan === 0 ? groupEnd - r + 1 : Math.max(1, c.rowSpan || 1);
        for (var dr = 0; dr < rs && r + dr <= groupEnd; dr++) {
          grid[r + dr] = grid[r + dr] || [];
          for (var dc = 0; dc < cs; dc++) {
            grid[r + dr][col + dc] = c;
          }
        }
        col += cs;
      }
    }
    if (grids) {
      grids.set(table, grid);
    }
    return grid;
  }

  // Grids built during one lookup, so a long table is laid out once rather than per match;
  // dropped afterwards so the next lookup sees the page as it is then.
  var grids = null;

  function tableOf(row) {
    var t = row && row.closest ? row.closest('table') : null;
    return t && t.rows && row.rowIndex >= 0 ? t : null;
  }

  // The grid column ``cell`` starts in.
  function columnOf(cell) {
    var row = cell.parentElement;
    var table = tableOf(row);
    if (table) {
      var line = tableGrid(table)[row.rowIndex] || [];
      for (var i = 0; i < line.length; i++) {
        if (line[i] === cell) {
          return i;
        }
      }
    }
    var col = 0;
    for (var c = row.firstElementChild; c && c !== cell; c = c.nextElementSibling) {
      col += Math.max(1, c.colSpan || 1);
    }
    return col;
  }

  // The cell of ``row`` that occupies grid column ``col``; null when a cell from a row above
  // spans down into that slot, since it is not this row's value.
  function cellAtColumn(row, col) {
    var table = tableOf(row);
    if (table) {
      var hit = (tableGrid(table)[row.rowIndex] || [])[col];
      return hit && hit.parentElement === row ? hit : null;
    }
    var at = 0;
    for (var c = row.firstElementChild; c; c = c.nextElementSibling) {
      var span = Math.max(1, c.colSpan || 1);
      if (col < at + span) {
        return c;
      }
      at += span;
    }
    return null;
  }

  function valueOfLabel(lab) {
    var doc = lab.ownerDocument;
    // Text matched inside a label (a span in <label for=...>) is labelled through that label:
    // its explicit association wins over guessing from the elements beside it.
    var owner = lab.closest ? lab.closest('label') : null;
    if (owner && owner !== lab) {
      var viaOwner = owner.htmlFor ? doc.getElementById(owner.htmlFor) : owner.querySelector('input, textarea, select');
      if (viaOwner) {
        return viaOwner;
      }
    }
    if (lab.tagName === 'LABEL') {
      if (lab.htmlFor) {
        var target = doc.getElementById(lab.htmlFor);
        if (target) {
          return target;
        }
      }
      var inner = lab.querySelector('input, textarea, select');
      if (inner) {
        return inner;
      }
    }
    if (lab.id) {
      var labelled = doc.querySelector('[aria-labelledby~="' + cssEscape(lab.id) + '"]');
      if (labelled) {
        return labelled;
      }
    }
    var el = lab;
    for (var depth = 0; depth < 4 && el && el !== doc.body; depth++) {
      if (el.tagName === 'DT') {
        var dd = el.nextElementSibling;
        while (dd && dd.tagName !== 'DD') {
          dd = dd.nextElementSibling;
        }
        if (dd) {
          return dd;
        }
      }
      if (el.tagName === 'TH' || el.tagName === 'TD') {
        var row = el.parentElement;
        // In a header row (in a thead, or all th) the value is below the label, not beside it:
        // "Order | Status" above "42 | Ready" makes Order read 42, not Status.
        // An explicit row header labels the cell beside it, whatever the rest of the row is.
        var headerRow = String(el.getAttribute('scope') || '').toLowerCase() !== 'row' && row && (row.parentElement && row.parentElement.tagName === 'THEAD'
            || Array.prototype.every.call(row.children, function(c) {
              return c.tagName === 'TH';
            }));
        var cell = el.nextElementSibling;
        if (cell && !headerRow) {
          return cell;
        }
        var next = row && row.nextElementSibling;
        if (!next && row && row.parentElement && row.parentElement.tagName === 'THEAD') {
          var body = row.parentElement.nextElementSibling;
          next = body ? body.firstElementChild : null;
        }
        // By occupied column, not cell index: a colspan before the header shifts both rows.
        var below = next ? cellAtColumn(next, columnOf(el)) : null;
        if (below) {
          return below;
        }
        if (cell) {
          return cell;
        }
      }
      var sibling = nextWithContent(el);
      if (sibling) {
        return sibling;
      }
      el = el.parentElement;
    }
    return null;
  }

  // A value element may be display:contents (a dd in a styled list) and have no box of its
  // own; it is shown when something inside it is.
  function shown(el) {
    if (visible(el)) {
      return true;
    }
    var view = el.ownerDocument.defaultView;
    if (!view || view.getComputedStyle(el).display !== 'contents') {
      return false;
    }
    for (var c = el.firstElementChild; c; c = c.nextElementSibling) {
      if (shown(c)) {
        return true;
      }
    }
    var range = el.ownerDocument.createRange();
    range.selectNodeContents(el);
    return range.getClientRects().length > 0 && norm(el.textContent).length > 0;
  }

  function candidates(scope, loc) {
    switch (loc.by) {
      case 'text':
        return byText(scope, loc).filter(visible);
      case 'role':
        return byRole(scope, loc).filter(visible);
      case 'label':
        var out = [];
        grids = typeof Map === 'function' ? new Map() : null;
        try {
          byText(scope, loc).filter(visible).forEach(function(lab) {
            var v = valueOfLabel(lab);
            // The label being visible says nothing about the field it names, and a label inside
            // within(...) may point at a field outside it, which is not in scope.
            if (v && scope.contains(v) && shown(v) && out.indexOf(v) < 0) {
              out.push(v);
            }
          });
        } finally {
          grids = null;
        }
        return out;
      case 'testid':
        return Array.prototype.slice.call(scope.querySelectorAll('[data-testid="' + cssEscape(loc.value) + '"]'))
            .filter(visible);
      case 'css':
        try {
          return Array.prototype.slice.call(scope.querySelectorAll(loc.value)).filter(visible);
        } catch (e) {
          return [];
        }
      default:
        return [];
    }
  }

  function find(loc, doc) {
    doc = doc || global.document;
    if (!loc || !doc || !doc.body) {
      return null;
    }
    var scope = doc.body;
    if (loc.within) {
      scope = find(loc.within, doc);
      if (!scope) {
        return null;
      }
    }
    var found = candidates(scope, loc);
    return found[loc.index || 0] || null;
  }

  // Every match, ignoring ``index``: what Page.count and Page.readAll see.
  function findAll(loc, doc) {
    doc = doc || global.document;
    if (!loc || !doc || !doc.body) {
      return [];
    }
    var scope = doc.body;
    if (loc.within) {
      scope = find(loc.within, doc);
      if (!scope) {
        return [];
      }
    }
    return candidates(scope, loc);
  }

  // The value of a form field, else the element's text; an attribute when one is named.
  // A pattern with a group yields the group; a value the pattern rejects is no value.
  function read(el, attribute, pattern) {
    if (!el) {
      return null;
    }
    var v;
    if (attribute) {
      v = el.getAttribute(attribute);
    } else if (/^(INPUT|TEXTAREA|SELECT)$/.test(el.tagName)) {
      v = el.value;
    } else {
      var field = el.querySelector && el.querySelector('input, textarea, select');
      v = field && !norm(textOf(el)) ? field.value : textOf(el);
    }
    v = String(v == null ? '' : v).replace(/\s+/g, ' ').trim();
    if (pattern) {
      // Patterns see the first 2000 characters only (documented with extract patterns): they
      // come from the guide, and a backtracking pattern over a page-sized value would hang the tab.
      v = v.slice(0, 2000);
      var m;
      try {
        m = new RegExp(pattern).exec(v);
      } catch (e) {
        return null;
      }
      if (!m) {
        return null;
      }
      v = m.length > 1 && m[1] != null ? m[1] : m[0];
    }
    return v.length ? v : null;
  }

  // ``*`` matches any run of characters; everything else literally.
  function urlMatches(pattern, url) {
    if (!pattern) {
      return true;
    }
    var re = '^' + String(pattern).replace(/[.+?^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '.*') + '$';
    return new RegExp(re).test(url);
  }

  global.cn1Locator = { find: find, findAll: findAll, read: read, urlMatches: urlMatches, normalize: norm };
})(typeof window !== 'undefined' ? window : this);
