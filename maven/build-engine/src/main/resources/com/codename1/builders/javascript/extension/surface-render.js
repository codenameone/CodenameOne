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

// Renders a com.codename1.surfaces node tree (the JSON SurfaceSerializer writes) as DOM, for
// the extension popup. The same tree drives the Android RemoteViews renderer and the iOS
// SwiftUI one; this follows the Android renderer's reading of every member.
(function(global) {
  'use strict';

  var ROLES = {
    label: ['#000000', '#ffffff'],
    secondaryLabel: ['#6b6b70', '#a1a1a8'],
    background: ['#ffffff', '#1c1c1e'],
    accent: ['#2367f1', '#5b8fff']
  };

  function dark() {
    return !!(global.matchMedia && global.matchMedia('(prefers-color-scheme: dark)').matches);
  }

  function argb(v) {
    v = Number(v) >>> 0;
    var a = ((v >>> 24) & 255) / 255;
    return 'rgba(' + ((v >>> 16) & 255) + ',' + ((v >>> 8) & 255) + ',' + (v & 255) + ',' + a.toFixed(3) + ')';
  }

  function color(c, fallbackRole) {
    if (!c) {
      c = { role: fallbackRole || 'label' };
    }
    if (c.role) {
      var pair = ROLES[c.role] || ROLES.label;
      return pair[dark() ? 1 : 0];
    }
    return argb(dark() && c.d != null ? c.d : c.l);
  }

  function interpolate(text, state) {
    return String(text == null ? '' : text).replace(/\$\{([^}]+)\}/g, function(m, key) {
      var v = state ? state[key] : undefined;
      return v == null ? '' : String(v);
    });
  }

  function two(n) {
    return n < 10 ? '0' + n : String(n);
  }

  function timer(ms) {
    var s = Math.max(0, Math.floor(ms / 1000));
    var h = Math.floor(s / 3600);
    var m = Math.floor((s % 3600) / 60);
    return (h > 0 ? h + ':' + two(m) : String(m)) + ':' + two(s % 60);
  }

  function relative(ms) {
    var future = ms > 0;
    var mins = Math.round(Math.abs(ms) / 60000);
    var text;
    if (mins < 1) {
      return 'now';
    } else if (mins < 60) {
      text = mins + ' min';
    } else if (mins < 60 * 48) {
      text = Math.round(mins / 60) + ' h';
    } else {
      text = Math.round(mins / 1440) + ' d';
    }
    return future ? 'in ' + text : text + ' ago';
  }

  function dynamicText(node, state, now) {
    var when = node.dateKey != null && state ? Number(state[node.dateKey]) : Number(node.date);
    if (!isFinite(when)) {
      return '';
    }
    switch (node.style) {
      case 'timerUp':
        return timer(now - when);
      case 'time':
        return new Date(when).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
      case 'date':
        return new Date(when).toLocaleDateString();
      case 'relative':
        return relative(when - now);
      default:
        return timer(when - now);
    }
  }

  function textStyle(el, node, fallbackRole) {
    el.style.fontSize = (node.size || 14) + 'px';
    var fw = node.fw;
    el.style.fontWeight = fw === 'bold' ? '700' : fw === 'semibold' ? '600' : fw === 'medium' ? '500' : '400';
    el.style.color = color(node.color, fallbackRole);
  }

  function placeInBox(el, align) {
    align = align || 'center';
    var v = /^top/.test(align) ? 'start' : /^bottom/.test(align) ? 'end' : 'center';
    var h = /Leading$|^leading$/.test(align) ? 'start' : /Trailing$|^trailing$/.test(align) ? 'end' : 'center';
    el.style.alignSelf = v;
    el.style.justifySelf = h;
  }

  function progressValue(node, state, now) {
    if (node.valueKey != null) {
      return Number(state ? state[node.valueKey] : 0) || 0;
    }
    if (node.start != null && node.end != null) {
      var span = Number(node.end) - Number(node.start);
      return span <= 0 ? 1 : (now - Number(node.start)) / span;
    }
    return node.value == null ? 0 : Number(node.value);
  }

  function vectorOps(g, ops, state) {
    for (var i = 0; i < (ops || []).length; i++) {
      var op = ops[i];
      if (op.o === 'rot') {
        var deg = op.degKey != null && state ? Number(state[op.degKey]) || 0 : Number(op.deg) || 0;
        g.save();
        g.translate(op.px || 0, op.py || 0);
        g.rotate(deg * Math.PI / 180);
        g.translate(-(op.px || 0), -(op.py || 0));
        vectorOps(g, op.ops, state);
        g.restore();
        continue;
      }
      var c = color(op.c);
      g.fillStyle = c;
      g.strokeStyle = c;
      g.lineWidth = op.sw || 1;
      g.beginPath();
      switch (op.o) {
        case 'fillRect':
          g.fillRect(op.x, op.y, op.w, op.h);
          break;
        case 'fillRoundRect':
          if (g.roundRect) {
            g.roundRect(op.x, op.y, op.w, op.h, op.corner || 0);
          } else {
            g.rect(op.x, op.y, op.w, op.h);
          }
          g.fill();
          break;
        case 'fillEllipse':
        case 'strokeEllipse':
          g.ellipse(op.cx, op.cy, op.rx, op.ry, 0, 0, Math.PI * 2);
          if (op.o === 'fillEllipse') {
            g.fill();
          } else {
            g.stroke();
          }
          break;
        case 'fillArc':
        case 'strokeArc':
          // 0 degrees is twelve o'clock and the sweep runs clockwise, as on the devices.
          var a0 = ((op.start || 0) - 90) * Math.PI / 180;
          var a1 = a0 + (op.sweep || 0) * Math.PI / 180;
          if (op.o === 'fillArc') {
            g.moveTo(op.cx, op.cy);
          }
          g.ellipse(op.cx, op.cy, op.rx, op.ry, 0, a0, a1, (op.sweep || 0) < 0);
          if (op.o === 'fillArc') {
            g.closePath();
            g.fill();
          } else {
            g.stroke();
          }
          break;
        case 'line':
          g.moveTo(op.x1, op.y1);
          g.lineTo(op.x2, op.y2);
          g.stroke();
          break;
        case 'fillPath':
        case 'strokePath':
          var p = op.pts || [];
          g.moveTo(p[0], p[1]);
          for (var k = 2; k + 1 < p.length; k += 2) {
            g.lineTo(p[k], p[k + 1]);
          }
          if (op.close) {
            g.closePath();
          }
          if (op.o === 'fillPath') {
            g.fill();
          } else {
            g.stroke();
          }
          break;
        case 'text':
          var w = op.fw === 'bold' ? '700' : op.fw === 'semibold' ? '600' : op.fw === 'medium' ? '500' : '400';
          g.font = w + ' ' + (op.size || 14) + 'px system-ui, sans-serif';
          g.fillText(interpolate(op.text, state), op.x, op.y);
          break;
        default:
          break;
      }
    }
  }

  // ctx: { state, images: {name: base64}, now, onAction(actionId, params), tickers: [] }
  function render(node, ctx, parentType) {
    var el;
    var t = node.t;
    if (t === 'col' || t === 'row') {
      el = document.createElement('div');
      el.style.display = 'flex';
      el.style.flexDirection = t === 'col' ? 'column' : 'row';
      el.style.gap = (node.spacing || 0) + 'px';
      el.style.minWidth = '0';
      if (t === 'row') {
        el.style.alignItems = 'center';
      }
      (node.ch || []).forEach(function(child) {
        el.appendChild(render(child, ctx, t));
      });
    } else if (t === 'box') {
      el = document.createElement('div');
      el.style.display = 'grid';
      (node.ch || []).forEach(function(child) {
        var c = render(child, ctx, t);
        c.style.gridArea = '1 / 1';
        placeInBox(c, child.align);
        el.appendChild(c);
      });
    } else if (t === 'text' || t === 'dyn') {
      el = document.createElement('div');
      textStyle(el, node, 'label');
      el.style.minWidth = '0';
      if (t === 'text') {
        el.textContent = interpolate(node.text, ctx.state);
        if (node.maxLines > 0) {
          el.style.display = '-webkit-box';
          el.style.webkitBoxOrient = 'vertical';
          el.style.webkitLineClamp = String(node.maxLines);
          el.style.overflow = 'hidden';
        }
      } else {
        el.style.fontVariantNumeric = 'tabular-nums';
        var update = function(now) {
          el.textContent = dynamicText(node, ctx.state, now);
        };
        update(ctx.now);
        ctx.tickers.push(update);
      }
    } else if (t === 'img') {
      el = document.createElement('div');
      var data = ctx.images && ctx.images[node.name];
      // Base64 only: anything else could close the url() and name another resource.
      if (typeof data !== 'string' || !/^[A-Za-z0-9+\/=]+$/.test(data)) {
        data = null;
      }
      var url = data ? 'url("data:image/png;base64,' + data + '")' : null;
      var fit = node.scale === 'fill' ? 'cover' : node.scale === 'center' ? 'auto' : 'contain';
      if (url && node.tint) {
        el.style.backgroundColor = color(node.tint);
        el.style.webkitMaskImage = url;
        el.style.maskImage = url;
        el.style.webkitMaskSize = fit;
        el.style.maskSize = fit;
        el.style.webkitMaskRepeat = 'no-repeat';
        el.style.maskRepeat = 'no-repeat';
        el.style.webkitMaskPosition = 'center';
        el.style.maskPosition = 'center';
      } else if (url) {
        el.style.backgroundImage = url;
        el.style.backgroundSize = fit;
        el.style.backgroundRepeat = 'no-repeat';
        el.style.backgroundPosition = 'center';
      }
      if (!node.w) {
        el.style.width = '24px';
      }
      if (!node.h) {
        el.style.height = '24px';
      }
    } else if (t === 'prog') {
      el = document.createElement('div');
      var c2 = color(node.color, 'accent');
      if (node.style === 'circular') {
        var size = node.w || node.h || 28;
        el.style.width = size + 'px';
        el.style.height = size + 'px';
        el.style.borderRadius = '50%';
        var paintCircle = function(now) {
          var v = Math.max(0, Math.min(1, progressValue(node, ctx.state, now)));
          el.style.background = 'conic-gradient(' + c2 + ' ' + (v * 360) + 'deg, rgba(127,127,127,0.25) 0)';
          el.style.webkitMask = 'radial-gradient(circle, transparent 55%, #000 56%)';
          el.style.mask = 'radial-gradient(circle, transparent 55%, #000 56%)';
        };
        paintCircle(ctx.now);
        ctx.tickers.push(paintCircle);
      } else {
        el.style.height = (node.h || 4) + 'px';
        el.style.alignSelf = 'stretch';
        el.style.borderRadius = '999px';
        el.style.background = 'rgba(127,127,127,0.25)';
        el.style.overflow = 'hidden';
        var bar = document.createElement('div');
        bar.style.height = '100%';
        bar.style.background = c2;
        el.appendChild(bar);
        var paintBar = function(now) {
          var v = Math.max(0, Math.min(1, progressValue(node, ctx.state, now)));
          bar.style.width = (v * 100).toFixed(2) + '%';
        };
        paintBar(ctx.now);
        ctx.tickers.push(paintBar);
      }
    } else if (t === 'vec') {
      el = document.createElement('canvas');
      var cw = node.w || node.vw || 48;
      var chh = node.h || node.vh || 48;
      var ratio = global.devicePixelRatio || 1;
      el.width = Math.round(cw * ratio);
      el.height = Math.round(chh * ratio);
      el.style.width = cw + 'px';
      el.style.height = chh + 'px';
      var g = el.getContext('2d');
      if (g) {
        g.scale(el.width / (node.vw || cw), el.height / (node.vh || chh));
        vectorOps(g, node.ops, ctx.state);
      }
    } else if (t === 'spacer') {
      el = document.createElement('div');
      if (node.min != null) {
        el.style.flex = '1 0 ' + node.min + 'px';
      } else {
        el.style.flex = '1 1 0';
      }
    } else {
      el = document.createElement('div');
    }
    if (node.w && t !== 'vec' && !(t === 'prog' && node.style === 'circular')) {
      el.style.width = node.w + 'px';
      el.style.flexShrink = '0';
    }
    if (node.h && t !== 'vec' && t !== 'prog') {
      el.style.height = node.h + 'px';
    }
    if (node.pad && node.pad.length === 4) {
      el.style.padding = node.pad[0] + 'px ' + node.pad[1] + 'px ' + node.pad[2] + 'px ' + node.pad[3] + 'px';
    }
    if (node.bg) {
      el.style.backgroundColor = color(node.bg, 'background');
    }
    if (node.corner) {
      el.style.borderRadius = node.corner + 'px';
      el.style.overflow = 'hidden';
    }
    if (node.weight >= 1 && (parentType === 'row' || parentType === 'col')) {
      el.style.flex = node.weight + ' 1 0';
    }
    if (node.action && node.action.id) {
      el.setAttribute('role', 'button');
      el.tabIndex = 0;
      el.style.cursor = 'pointer';
      el.dataset.action = node.action.id;
      var fire = function(e) {
        e.stopPropagation();
        ctx.onAction(node.action.id, node.action.p || {});
      };
      el.addEventListener('click', fire);
      el.addEventListener('keydown', function(e) {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault();
          fire(e);
        }
      });
    }
    return el;
  }

  // The timeline entry in effect now: the latest one that has started, else the first.
  function currentEntry(timeline, now) {
    var entries = (timeline && timeline.entries) || [];
    var pick = entries[0] || { state: {} };
    for (var i = 0; i < entries.length; i++) {
      if (Number(entries[i].date) <= now) {
        pick = entries[i];
      }
    }
    return pick;
  }

  // The popup is about as wide as a medium widget, so that layout is preferred.
  function layoutFor(timeline) {
    var layouts = (timeline && timeline.layouts) || {};
    var order = ['medium', 'default', 'large', 'small'];
    for (var i = 0; i < order.length; i++) {
      if (layouts[order[i]]) {
        return layouts[order[i]];
      }
    }
    for (var k in layouts) {
      if (Object.prototype.hasOwnProperty.call(layouts, k)) {
        return layouts[k];
      }
    }
    return null;
  }

  global.cn1SurfaceRender = {
    render: render,
    currentEntry: currentEntry,
    layoutFor: layoutFor,
    interpolate: interpolate,
    color: color
  };
})(typeof window !== 'undefined' ? window : this);
