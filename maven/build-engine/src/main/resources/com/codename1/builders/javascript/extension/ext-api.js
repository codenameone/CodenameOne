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

// The browser APIs behind com.codename1.extension.Extension, for the parts of the extension that
// run Java: the background, and the popup, options and side panel pages. Java reaches this
// through the ``__cn1_ext__`` host call (HTML5ExtensionBridge); ``cn1ExtApi.handle`` answers it.
//
//   context  where this runs: ``background``, ``popup``, ``options`` or ``sidepanel``
//   api      one browser call, ``{"method": ...}``; answers ``{"value": ...}`` or ``{"error": ...}``
//   next     waits for the next browser event, as JSON
//
// Browser events are queued from the moment this script loads. In the background the
// listeners have to be registered synchronously at the top level, or a service worker started
// for an event never hears it, so this file is loaded before the Java runtime.
(function(global) {
  'use strict';
  if (global.cn1ExtApi) {
    return;
  }
  var ext = (typeof browser !== 'undefined' && browser.runtime) ? browser : chrome;
  // How long Extension.send waits for the receiver's reply.
  var SEND_DEADLINE_MS = 10000;
  var context = global.__cn1ExtContext;
  if (!context) {
    var m = /[?&]cn1ext=([a-z]+)/.exec(global.location ? global.location.search : '');
    context = m ? m[1] : 'popup';
  }
  var USER = 'u:';
  var queue = [];
  var waiters = [];
  var replies = {};
  var replyCounter = 0;

  function push(event) {
    var text = JSON.stringify(event);
    if (waiters.length) {
      waiters.shift()(text);
    } else {
      queue.push(text);
    }
  }

  function tabInfo(t) {
    if (!t || t.id == null || t.id < 0) {
      return null;
    }
    return { id: t.id, windowId: t.windowId, url: t.url || null, title: t.title || null, active: !!t.active };
  }

  function errorText(e) {
    return String(e && e.message ? e.message : e);
  }

  // ---- events --------------------------------------------------------------------------

  if (context === 'background') {
    ext.runtime.onInstalled.addListener(function(d) {
      push({ event: 'installed', reason: d.reason });
    });
    if (ext.runtime.onStartup) {
      ext.runtime.onStartup.addListener(function() {
        push({ event: 'startup' });
      });
    }
    if (ext.alarms) {
      ext.alarms.onAlarm.addListener(function(a) {
        push({ event: 'alarm', name: a.name });
      });
    }
    if (ext.commands) {
      ext.commands.onCommand.addListener(function(name) {
        push({ event: 'command', name: name });
      });
    }
    var menus = ext.contextMenus || ext.menus;
    if (menus) {
      menus.onClicked.addListener(function(info, tab) {
        push({ event: 'menu', id: String(info.menuItemId), tab: tabInfo(tab),
            selection: info.selectionText || info.linkUrl || info.srcUrl || null });
      });
    }
    if (ext.notifications) {
      ext.notifications.onClicked.addListener(function(id) {
        push({ event: 'notificationClicked', id: id });
      });
    }
    if (ext.tabs && ext.tabs.onUpdated) {
      // Registered synchronously, so the load that woke a stopped background still reaches
      // it; the driven table is restored from storage before the tab is looked up.
      ext.tabs.onUpdated.addListener(function(tabId, change, tab) {
        if (change.status !== 'complete') {
          return;
        }
        restoreDriven().then(function() {
          if (driven[tabId]) {
            push({ event: 'page', tabId: tabId, kind: 'navigated', url: tab.url || null });
          }
        });
      });
      if (ext.tabs.onRemoved) {
        ext.tabs.onRemoved.addListener(function(tabId) {
          restoreDriven().then(function() {
            if (driven[tabId]) {
              delete driven[tabId];
              saveDriven();
            }
          });
        });
      }
    }
  }

  // Messages between the background and the pages carry ``cn1x``, never ``cn1``, which the
  // companion runtime in background.js answers. A message from a page is for the background
  // and one from the background is for the pages, so a page that does not handle a message
  // cannot answer null before the background answers it.
  ext.runtime.onMessage.addListener(function(request, sender, sendResponse) {
    if (!request || sender.id !== ext.runtime.id) {
      return false;
    }
    if (request.cn1x === 'page-event') {
      // From page.js in a web page; only the background handles page events.
      if (context !== 'background' || !sender.tab) {
        return false;
      }
      var ev = request.event || {};
      push({ event: 'page', tabId: sender.tab.id, kind: String(ev.kind || ''), id: ev.id == null ? null : String(ev.id),
          value: ev.value == null ? null : String(ev.value), values: ev.values || {}, url: sender.url || null });
      return false;
    }
    // Only the extension's own pages take part. An options page opened in a tab has a
    // ``sender.tab`` too, so the page is told apart from a content script by its address.
    var own = typeof sender.url === 'string' && sender.url.indexOf(ext.runtime.getURL('')) === 0;
    if (context === 'background' && own && request.cn1x === 'driven' && typeof request.tabId === 'number') {
      markDriven(request.tabId);
      return false;
    }
    if (context === 'background' && own && request.cn1x === 'bg-op'
        && Object.prototype.hasOwnProperty.call(backgroundOps, request.op)) {
      new Promise(function(resolve) {
        resolve(backgroundOps[request.op](request.args || {}));
      }).then(function(value) {
        sendResponse({ value: value === undefined ? null : value });
      }, function(e) {
        sendResponse({ error: errorText(e) });
      });
      return true;
    }
    if (request.cn1x !== 'message' || !own) {
      return false;
    }
    var forMe = context === 'background' ? request.source === 'page' : request.source === 'background';
    if (!forMe) {
      return false;
    }
    if (request.oneWay) {
      push({ event: 'message', type: request.type, data: request.data || {}, source: request.source, replyId: null });
      return false;
    }
    var id = 'r' + (++replyCounter);
    replies[id] = sendResponse;
    push({ event: 'message', type: request.type, data: request.data || {}, source: request.source, replyId: id });
    return true;
  });

  // ---- web pages -----------------------------------------------------------------------

  // Tabs a Page has driven, whose loads are reported as ``navigated``. Only the background
  // listens to tabs.onUpdated, so a page that drives a tab registers it there as well.
  // Kept in browser-session storage by the background: Chrome stops an idle background while
  // the tab stays open, and the worker it starts for the next load must still know the tab.
  var driven = {};
  var drivenArea = ext.storage && (ext.storage.session || ext.storage.local);
  var drivenRestored = null;

  function restoreDriven() {
    if (!drivenRestored) {
      drivenRestored = !drivenArea ? Promise.resolve() : drivenArea.get('cn1.driven').then(function(items) {
        var saved = items && items['cn1.driven'];
        if (saved && typeof saved === 'object') {
          Object.keys(saved).forEach(function(id) {
            driven[id] = true;
          });
        }
      }, function() {});
    }
    return drivenRestored;
  }

  function saveDriven() {
    if (drivenArea) {
      drivenArea.set({ 'cn1.driven': driven }).catch(function() {});
    }
  }

  function markDriven(tabId) {
    if (context !== 'background') {
      driven[tabId] = true;
      ext.runtime.sendMessage({ cn1x: 'driven', tabId: tabId }).catch(function() {});
      return;
    }
    restoreDriven().then(function() {
      if (!driven[tabId]) {
        driven[tabId] = true;
        saveDriven();
      }
    });
  }

  function pageScript(tabId) {
    return ext.tabs.sendMessage(tabId, { cn1x: 'page', cmd: 'ping' }).then(function(r) {
      if (r && r.ok) {
        return null;
      }
      throw new Error('no page script');
    }).catch(function() {
      if (!ext.scripting) {
        throw new Error('The extension cannot run on this page');
      }
      return ext.scripting.executeScript({ target: { tabId: tabId }, files: ['locator.js', 'page.js'] });
    });
  }

  function pageCommand(a) {
    var tabId = a.tabId;
    if (a.cmd === 'url') {
      return ext.tabs.get(tabId).then(function(t) {
        return t.url || null;
      });
    }
    if (a.cmd === 'navigate') {
      markDriven(tabId);
      return ext.tabs.update(tabId, { url: String(a.args.url) }).then(function() {
        return null;
      });
    }
    return pageScript(tabId).then(function() {
      markDriven(tabId);
      return ext.tabs.sendMessage(tabId, { cn1x: 'page', cmd: a.cmd, args: a.args || {} });
    }).then(function(r) {
      if (r && r.error) {
        throw new Error(r.error);
      }
      return r ? r.value : null;
    });
  }

  // ---- api -----------------------------------------------------------------------------

  function area(a) {
    return a.area === 'sync' && ext.storage.sync ? ext.storage.sync : ext.storage.local;
  }

  function need(name) {
    if (!ext[name]) {
      throw new Error('The extension does not have the ' + name + ' permission');
    }
    return ext[name];
  }

  // Operations background.js implements. The pages load ext-api.js without it, so there they
  // are sent to the background and run there; the background answers only its own pages.
  var backgroundOps = {
    'sendToApp': function(a) {
      if (typeof global.toApp !== 'function') {
        return false;
      }
      // True only when an application tab received it; one kept for a tab not open yet is not.
      return Promise.resolve(global.toApp({ type: 'ext.message', messageType: String(a.type), data: a.data || {} }))
          .then(function(delivered) {
            return delivered === true;
          });
    },
    'guide.start': function(a) {
      if (typeof global.startGuide !== 'function' || typeof a.session !== 'string' || a.session.charAt(0) !== 'x') {
        throw new Error('Guides are not available in this extension');
      }
      // Not awaited: the outcome arrives as guide events, and the call must not hold the
      // background's Java until the guide tab has opened.
      global.startGuide({ session: a.session, guide: a.guide }, null);
      return null;
    },
    'guide.cancel': function(a) {
      if (typeof global.fromApp !== 'function' || typeof a.session !== 'string' || a.session.charAt(0) !== 'x') {
        return null;
      }
      return Promise.resolve(global.fromApp({ type: 'guide.cancel', session: a.session }, {})).then(function() {
        return null;
      });
    }
  };

  function viaBackground(op, a) {
    if (context === 'background') {
      return backgroundOps[op](a);
    }
    return ext.runtime.sendMessage({ cn1x: 'bg-op', op: op, args: a }).then(function(r) {
      if (r && r.error) {
        throw new Error(r.error);
      }
      return r ? r.value : null;
    });
  }

  var methods = {
    'storage.get': function(a) {
      var k = USER + a.key;
      return area(a).get(k).then(function(r) {
        return r[k] == null ? null : String(r[k]);
      });
    },
    'storage.set': function(a) {
      var o = {};
      o[USER + a.key] = String(a.value);
      return area(a).set(o);
    },
    'storage.remove': function(a) {
      return area(a).remove(USER + a.key);
    },
    'storage.keys': function(a) {
      return area(a).get(null).then(function(all) {
        return Object.keys(all).filter(function(k) {
          return k.indexOf(USER) === 0;
        }).map(function(k) {
          return k.substring(USER.length);
        });
      });
    },
    'storage.clear': function(a) {
      return methods['storage.keys'](a).then(function(keys) {
        return area(a).remove(keys.map(function(k) {
          return USER + k;
        }));
      });
    },
    'alarm.set': function(a) {
      var info = { delayInMinutes: Math.max(Number(a.delay) || 0, 0.01) };
      if (Number(a.period) > 0) {
        info.periodInMinutes = Number(a.period);
      }
      return need('alarms').create(String(a.name), info);
    },
    'alarm.cancel': function(a) {
      return need('alarms').clear(String(a.name));
    },
    'badge': function(a) {
      var action = ext.action || ext.browserAction;
      return action.setBadgeText({ text: String(a.text || '').substring(0, 8) }).then(function() {
        if (/^#[0-9a-fA-F]{6}$/.test(a.color || '')) {
          return action.setBadgeBackgroundColor({ color: a.color });
        }
        return null;
      });
    },
    'notify': function(a) {
      return need('notifications').create(String(a.id), { type: 'basic', iconUrl: 'icons/icon-128.png',
          title: String(a.title || ''), message: String(a.message || '') });
    },
    'menu.add': function(a) {
      var menus = ext.contextMenus || ext.menus;
      if (!menus) {
        throw new Error('The extension does not have the contextMenus permission');
      }
      var contexts = String(a.contexts || 'page').split(',').map(function(s) {
        return s.trim();
      }).filter(Boolean);
      return new Promise(function(resolve, reject) {
        // Adding an id that exists fails; replace it, as the Java documentation promises.
        menus.remove(String(a.id), function() {
          void (ext.runtime.lastError);
          menus.create({ id: String(a.id), title: String(a.title || ''), contexts: contexts }, function() {
            var err = ext.runtime.lastError;
            if (err) {
              reject(new Error(err.message));
            } else {
              resolve(null);
            }
          });
        });
      });
    },
    'menu.remove': function(a) {
      var menus = ext.contextMenus || ext.menus;
      return menus ? Promise.resolve(menus.remove(String(a.id))).catch(function() {
        return null;
      }) : null;
    },
    'tabs.active': function() {
      return ext.tabs.query({ active: true, lastFocusedWindow: true }).then(function(t) {
        return t.length ? tabInfo(t[0]) : null;
      });
    },
    'tabs.all': function() {
      return ext.tabs.query({}).then(function(t) {
        return t.map(tabInfo).filter(Boolean);
      });
    },
    'tabs.open': function(a) {
      return ext.tabs.create({ url: String(a.url), active: a.active !== false }).then(tabInfo);
    },
    'tabs.focus': function(a) {
      return ext.tabs.update(a.tabId, { active: true }).then(function(t) {
        return ext.windows ? ext.windows.update(t.windowId, { focused: true }) : null;
      });
    },
    'tabs.close': function(a) {
      return ext.tabs.remove(a.tabId);
    },
    'permissions.has': function(a) {
      return ext.permissions.contains({ origins: [String(a.origin)] });
    },
    'permissions.request': function(a) {
      return ext.permissions.request({ origins: [String(a.origin)] });
    },
    'send': function(a) {
      var sent = ext.runtime.sendMessage({ cn1x: 'message', type: String(a.type), data: a.data || {},
          source: context === 'background' ? 'background' : 'page' }).then(function(r) {
        return r && 'value' in r ? r.value : null;
      }, function() {
        // Nobody is listening: no page open, or the background has no handler.
        return null;
      });
      // A receiver that never answers (its handler is itself waiting on a send to us) must not
      // hold this side's Java, and every callback queued behind it, forever.
      var deadline = new Promise(function(resolve) {
        setTimeout(function() {
          resolve(null);
        }, SEND_DEADLINE_MS);
      });
      return Promise.race([sent, deadline]);
    },
    'post': function(a) {
      // One way: answered at once, the receiver is told not to keep a reply channel open.
      ext.runtime.sendMessage({ cn1x: 'message', oneWay: true, type: String(a.type), data: a.data || {},
          source: context === 'background' ? 'background' : 'page' }).catch(function() {});
      return null;
    },
    'sendToApp': function(a) {
      return viaBackground('sendToApp', a);
    },
    'guide.start': function(a) {
      return viaBackground('guide.start', a);
    },
    'guide.cancel': function(a) {
      return viaBackground('guide.cancel', a);
    },
    'reply': function(a) {
      var r = replies[a.id];
      delete replies[a.id];
      if (r) {
        r({ value: a.value == null ? null : a.value });
      }
      return null;
    },
    'openOptions': function() {
      return ext.runtime.openOptionsPage();
    },
    'closePopup': function() {
      if (context === 'popup' && global.close) {
        global.close();
      }
      return null;
    },
    'page': pageCommand
  };

  function api(body) {
    var a;
    try {
      a = JSON.parse(body);
    } catch (e) {
      return Promise.resolve(JSON.stringify({ error: 'Malformed extension call' }));
    }
    var fn = methods[a && a.method];
    if (!fn) {
      return Promise.resolve(JSON.stringify({ error: 'Unknown extension call ' + (a && a.method) }));
    }
    return new Promise(function(resolve) {
      resolve(fn(a));
    }).then(function(value) {
      return JSON.stringify({ value: value === undefined ? null : value });
    }, function(e) {
      return JSON.stringify({ error: errorText(e) });
    });
  }

  global.cn1ExtApi = {
    context: context,
    handle: function(request) {
      var op = request && request.op;
      if (op === 'context') {
        return Promise.resolve(context);
      }
      if (op === 'api') {
        return api(request.body);
      }
      if (op === 'next') {
        if (queue.length) {
          return Promise.resolve(queue.shift());
        }
        return new Promise(function(resolve) {
          waiters.push(resolve);
        });
      }
      // ``probe``/``post`` belong to a web application tab; inside the extension they mean
      // nothing.
      return Promise.resolve(null);
    },
    // A message the paired web application sent through BrowserExtension.send; background.js
    // hands it over.
    appMessage: function(msg, tab) {
      push({ event: 'message', type: String(msg.messageType || ''), data: msg.data || {}, source: 'app',
          tab: tabInfo(tab), replyId: null });
    },
    // Progress of a guide the extension's Java started; background.js hands it over.
    guideEvent: function(msg) {
      push({ event: 'guide', type: String(msg.type || ''), session: msg.session, step: msg.step,
          values: msg.values || {}, reason: msg.reason == null ? null : String(msg.reason) });
      return true;
    }
  };
})(typeof self !== 'undefined' ? self : this);
