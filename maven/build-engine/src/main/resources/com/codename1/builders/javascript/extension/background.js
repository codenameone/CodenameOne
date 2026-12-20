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

// The background of a Codename One companion extension: a Manifest V3 service worker in
// Chrome and Edge, an event page in Firefox. This file is the companion runtime: no
// application code runs in it. An extension with an ExtensionApplication also loads that
// application's Java beside it (ext-api.js, ext-host.js); see sw.js. The web
// application drives the extension with messages (see BrowserExtension), and this script
// keeps what they set up -- the badge, published surfaces, running guides -- and delivers
// what the extension has for the application back to one of its tabs.
//
// The worker is stopped whenever it is idle, so nothing lives in variables between events:
// surfaces and undelivered messages are in storage.local, guide sessions in storage.session
// (memory only, and closed to content scripts, because they hold the values a guide read).
'use strict';

var ext = (typeof browser !== 'undefined' && browser.runtime) ? browser : chrome;
var VERSION = ext.runtime.getManifest().version;
var MAX_PENDING = 50;
// Guide results waiting for the application. They are never evicted to make room: when this
// many are waiting, a new one is refused and its guide stays open so Send can be retried.
var MAX_OUTCOMES = 200;
var sessionArea = ext.storage.session || ext.storage.local;

function contentScriptMatches(file) {
  var scripts = ext.runtime.getManifest().content_scripts || [];
  for (var i = 0; i < scripts.length; i++) {
    if ((scripts[i].js || []).indexOf(file) >= 0) {
      return scripts[i].matches || [];
    }
  }
  return [];
}

// Match patterns (scheme://host/path) as the browser reads them, ports ignored.
function patternToRegExp(pattern) {
  if (pattern === '<all_urls>') {
    return /^(https?|wss?|file|ftp):\/\//;
  }
  var m = /^(\*|https?|wss?|file|ftp):\/\/(\*|\*\.[^/*]+|[^/*]*)(\/.*)$/.exec(pattern);
  if (!m) {
    return null;
  }
  var esc = function(s) {
    return s.replace(/[.+?^${}()|[\]\\]/g, '\\$&');
  };
  var scheme = m[1] === '*' ? 'https?' : esc(m[1]);
  var host;
  if (m[2] === '*') {
    host = '[^/]+';
  } else if (m[2].indexOf('*.') === 0) {
    host = '(?:[^/]+\\.)?' + esc(m[2].substring(2)) + '(?::\\d+)?';
  } else {
    host = esc(m[2]) + '(?::\\d+)?';
  }
  var path = esc(m[3]).replace(/\*/g, '.*');
  return new RegExp('^' + scheme + ':\\/\\/' + host + path + '$');
}

function matchesAny(url, patterns) {
  for (var i = 0; i < patterns.length; i++) {
    var re = patternToRegExp(patterns[i]);
    if (re && re.test(url)) {
      return true;
    }
  }
  return false;
}

function get(area, key, fallback) {
  return area.get(key).then(function(items) {
    return items[key] === undefined ? fallback : items[key];
  });
}

function put(area, key, value) {
  var o = {};
  o[key] = value;
  return area.set(o);
}

// Serializes the read-modify-write cycles: two messages arriving together must not both
// read the same state and have the second write lose the first one's change.
var chain = Promise.resolve();
function serialized(work) {
  var next = chain.then(work, work);
  chain = next.then(function() {}, function() {});
  return next;
}

// ---- delivery to the application ----------------------------------------------------

function sendToTab(tabId, msg) {
  return ext.tabs.sendMessage(tabId, { cn1: 'to-page', msg: msg }).then(function() {
    return true;
  }, function() {
    return false;
  });
}

function appTabs() {
  return ext.tabs.query({ url: contentScriptMatches('bridge.js') }).then(function(tabs) {
    return tabs || [];
  }, function() {
    return [];
  });
}

// Delivers to the preferred tab, else to any open tab of the application, else keeps the
// message until a tab of the application says hello. Resolves true only when a tab received it.
// A message queued while an app tab is starting waits for that tab's hello. A tab can say hello
// between the failed send and the enqueue and find the queue empty, so once queued the app tabs
// are tried once more; a message that still finds no taker stays queued (``queuedOnly``).
//
// Two queues. Progress (steps, messages, surface actions) is bounded and may be coalesced or
// dropped: a later step supersedes an earlier one. A guide's outcome is kept apart, durably,
// until a tab acknowledges it, one outcome at a time, so neither progress nor a failed
// delivery of another outcome can lose it.
function toApp(msg, preferredTabId, queuedOnly) {
  // A guide the extension's own Java started (Extension.startGuide, session ids beginning with
  // ``x``) reports to that Java, never to a web application tab.
  if (isExtensionSession(msg && msg.session)) {
    var api = self.cn1ExtApi;
    return Promise.resolve(api && typeof api.guideEvent === 'function' ? api.guideEvent(msg) : null);
  }
  if (isOutcome(msg)) {
    // Not tied to a session write (a guide that never started, an unstaged cancel): it is
    // committed as it is stored.
    return serialized(function() {
      return storeOutcome(msg, true);
    }).then(function() {
      return deliverOutcomes(preferredTabId);
    });
  }
  var tryTabs = function(ids) {
    if (!ids.length) {
      return serialized(function() {
        return get(ext.storage.local, 'cn1.pending', []).then(function(pending) {
          if (msg.type === 'guide.step') {
            pending = pending.filter(function(m) {
              return !(m && m.type === 'guide.step' && m.session === msg.session);
            });
          }
          pending.push(msg);
          return put(ext.storage.local, 'cn1.pending', pending.slice(-MAX_PENDING));
        });
      }).then(function() {
        if (queuedOnly) {
          return false;
        }
        return appTabs().then(function(tabs) {
          return tabs.length ? flushPending(tabs[0].id, true).then(function() {
            return false;
          }) : false;
        });
      });
    }
    return sendToTab(ids[0], msg).then(function(ok) {
      return ok ? true : tryTabs(ids.slice(1));
    });
  };
  return candidateTabs(preferredTabId).then(tryTabs);
}

function candidateTabs(preferredTabId) {
  return appTabs().then(function(tabs) {
    var ids = [];
    if (preferredTabId != null) {
      ids.push(preferredTabId);
    }
    tabs.forEach(function(t) {
      if (ids.indexOf(t.id) < 0) {
        ids.push(t.id);
      }
    });
    return ids;
  });
}

function isExtensionSession(id) {
  return typeof id === 'string' && id.charAt(0) === 'x';
}

function isOutcome(msg) {
  return !!msg && (msg.type === 'guide.complete' || msg.type === 'guide.cancelled');
}

// The outbox. Every guide outcome for the application is one entry with its own id (``oid``),
// kept in local storage until a tab of the application receives it. An outcome that ends a
// session is staged, already marked committed, BEFORE the session is deleted, and is
// deliverable only once its session no longer exists: deleting the session is the commit. A
// Send whose session write fails removes its entry in the same queued operation, and the
// application's own cancel removes every entry of its session, so neither can release a
// completion that never committed. The mark is in local storage and so survives a browser
// restart, which clears session storage and with it every session; nothing written after the
// deletion is needed for delivery. (The deletion also records ``cn1.committed[session]``, which
// covers an entry stored before this rule.)
// Entries are removed by oid, so a delivery in flight for an earlier version can never remove
// its replacement. Completions count against MAX_OUTCOMES and are refused past it, which keeps
// their guide open; cancellations are tiny, one per session, and always kept.
// Not serialized itself: callers already hold the queue.
var outcomeCounter = 0;
// An uncommitted entry whose session is gone and that no commit record names was demoted after
// a refused Send whose removal failed; nothing can ever deliver it, so it is dropped here rather
// than holding one of the MAX_OUTCOMES slots for good. A live session's staged entry is kept.
function storeOutcome(msg, committed) {
  // Should the session area refuse the reads, nothing is judged abandoned and every entry stays.
  var known = Promise.all([committedRecords(), sessions()]).catch(function() {
    return null;
  });
  return Promise.all([get(ext.storage.local, 'cn1.outcomes', []), known]).then(function(r) {
    var records = r[1] ? r[1][0] : null;
    var live = r[1] ? r[1][1] : null;
    var kept = r[0].filter(function(m) {
      if (m.session === msg.session) {
        return false;
      }
      return !records || !!m.committed || records[m.session] === m.oid ||
          Object.prototype.hasOwnProperty.call(live, m.session);
    });
    var completions = kept.filter(function(m) {
      return m.type === 'guide.complete';
    }).length;
    if (msg.type === 'guide.complete' && completions >= MAX_OUTCOMES) {
      throw new Error('Too many guide results are waiting for the application. Open it to receive them, then try again.');
    }
    var entry = {};
    Object.keys(msg).forEach(function(k) {
      entry[k] = msg[k];
    });
    entry.oid = Date.now().toString(36) + '-' + (++outcomeCounter) + '-' + Math.random().toString(36).substring(2, 8);
    entry.committed = !!committed;
    kept.push(entry);
    return put(ext.storage.local, 'cn1.outcomes', kept).then(function() {
      return entry.oid;
    });
  });
}

// Commit records this worker holds when storage refused to write them (a cancel whose session
// write failed still ends). Session to oid.
var committedNow = {};

function committedRecords() {
  return get(sessionArea, 'cn1.committed', {}).then(function(map) {
    Object.keys(committedNow).forEach(function(k) {
      map[k] = committedNow[k];
    });
    return map;
  });
}

// Deletes the session and records its outcome as committed, in one write.
function commitSessions(all, id, oid) {
  return get(sessionArea, 'cn1.committed', {}).then(function(map) {
    if (oid) {
      map[id] = oid;
    }
    return sessionArea.set({ 'cn1.guides': all, 'cn1.committed': map });
  });
}

// Removes every entry of a session the application cancelled itself: what a refused Send left
// behind, should removing it then have failed too. The session still existed, so none of them
// was ever delivered or deliverable. Should storage refuse this too, this worker keeps the
// session in ``voided`` and delivers none of its entries, and they are written back uncommitted
// (demote) so a restart, which forgets ``voided``, cannot release them either.
var voided = {};
function dropSessionOutcomes(id) {
  voided[id] = true;
  return get(ext.storage.local, 'cn1.outcomes', []).then(function(list) {
    var kept = list.filter(function(m) {
      return m.session !== id;
    });
    return kept.length === list.length ? null : put(ext.storage.local, 'cn1.outcomes', kept);
  }).catch(function() {
    return demote(function(m) {
      return m.session === id;
    });
  });
}

// The fallback when removing a refused completion fails: the same entries written back with
// committed=false. No commit record names them, so they are never deliverable, after a restart
// too. Should this write fail as well, the entry stays and a restart could deliver it; storage
// that refuses three writes in a row is not something the outbox can outlast.
function demote(match) {
  return get(ext.storage.local, 'cn1.outcomes', []).then(function(list) {
    var changed = false;
    list.forEach(function(m) {
      if (match(m) && m.committed) {
        m.committed = false;
        changed = true;
      }
    });
    return changed ? put(ext.storage.local, 'cn1.outcomes', list) : null;
  }).catch(function() {});
}

function dropOutcome(oid) {
  return get(ext.storage.local, 'cn1.outcomes', []).then(function(now) {
    return put(ext.storage.local, 'cn1.outcomes', now.filter(function(m) {
      return m.oid !== oid;
    }));
  });
}

// live: the sessions that still exist. An entry of one of them is staged for a Send whose
// commit has not happened (or failed), never deliverable.
function isDeliverable(msg, records, live) {
  if (Object.prototype.hasOwnProperty.call(live, msg.session) || voided[msg.session]) {
    return false;
  }
  return !!msg.committed || records[msg.session] === msg.oid;
}

// Tries the preferred tab, then every app tab, until one has taken everything deliverable.
// Resolves true when nothing deliverable is left waiting.
function deliverOutcomes(preferredTabId) {
  return candidateTabs(preferredTabId).then(function(ids) {
    var p = Promise.resolve(false);
    ids.forEach(function(id) {
      p = p.then(function(done) {
        return done || flushOutcomes(id);
      });
    });
    return p;
  });
}

// Outcomes being sent right now, by oid: two tabs saying hello together must not both
// receive one. Taken under the queue, after checking the entry is still stored, so a drain
// working from an older read cannot send an outcome another tab already received. Released
// when the send fails, so another tab can take it.
var claimedOutcomes = {};

function claimOutcome(oid) {
  return serialized(function() {
    return get(ext.storage.local, 'cn1.outcomes', []).then(function(now) {
      var stored = now.some(function(m) {
        return m.oid === oid;
      });
      if (!stored || claimedOutcomes[oid]) {
        return false;
      }
      claimedOutcomes[oid] = true;
      return true;
    });
  });
}

// Outcomes that could neither be sent nor stored (local storage refusing writes). Kept in this
// worker and offered to the next tab that says hello. Claimed like stored ones (``claimed``),
// so two tabs saying hello together send each once, and removed by identity.
var unsentOutcomes = [];

// Sends the deliverable outcomes to one tab in order, removing each only once that tab received
// it. Stops at the first failure and leaves it, and everything after it, stored. Resolves true
// when nothing deliverable is left waiting.
// An outcome records the tab that started its guide (``tab``). While that tab is open it is the
// only recipient: another document of the application saying hello, or the drain after another
// guide's outcome, must not take a result its own document is still there to receive. Once the
// tab is gone any tab of the application may take it, which is how a result survives a closed
// or crashed app tab. A skipped outcome leaves the drain unfinished, so deliverOutcomes goes on
// to the next candidate tab, the owner among them.
function routedElsewhere(msg, tabId, openIds) {
  return msg.tab != null && msg.tab !== tabId && openIds.indexOf(msg.tab) >= 0;
}

function openAppTabIds() {
  return appTabs().then(function(tabs) {
    return tabs.map(function(t) {
      return t.id;
    });
  });
}

function flushOutcomes(tabId) {
  var left = false;
  var openIds = [];
  var p = openAppTabIds().then(function(ids) {
    openIds = ids;
    return true;
  });
  unsentOutcomes.slice().forEach(function(msg) {
    p = p.then(function(ok) {
      if (!ok) {
        return false;
      }
      if (unsentOutcomes.indexOf(msg) < 0 || msg.claimed) {
        return true;
      }
      if (routedElsewhere(msg, tabId, openIds)) {
        left = true;
        return true;
      }
      msg.claimed = true;
      return sendToTab(tabId, msg).then(function(sent) {
        delete msg.claimed;
        var at = unsentOutcomes.indexOf(msg);
        if (sent && at >= 0) {
          unsentOutcomes.splice(at, 1);
        }
        return sent;
      });
    });
  });
  return p.then(function(ok) {
    if (!ok) {
      return false;
    }
    return Promise.all([get(ext.storage.local, 'cn1.outcomes', []), committedRecords(), sessions()]);
  }).then(function(r) {
    if (!r) {
      return false;
    }
    var records = r[1];
    var live = r[2];
    var q = Promise.resolve(true);
    r[0].forEach(function(msg) {
      q = q.then(function(ok) {
        if (!ok) {
          return false;
        }
        if (!isDeliverable(msg, records, live)) {
          // Staged for a guide still open, or for a Send that never committed.
          return true;
        }
        if (routedElsewhere(msg, tabId, openIds)) {
          left = true;
          return true;
        }
        return claimOutcome(msg.oid).then(function(mine) {
          if (!mine) {
            // Another tab is taking it, or already took it.
            return true;
          }
          return sendToTab(tabId, msg).then(function(sent) {
            if (!sent) {
              delete claimedOutcomes[msg.oid];
              return false;
            }
            return serialized(function() {
              return dropOutcome(msg.oid);
            }).then(function() {
              delete claimedOutcomes[msg.oid];
              return true;
            }, function() {
              // Received but not removed: kept claimed, so this worker does not send it again;
              // the app dedupes by session should a later worker do so.
              return true;
            });
          });
        });
      });
    });
    return q.then(function(ok) {
      return ok && !left;
    });
  });
}

// An outcome that could not be staged (local storage refused it). Its guide has already ended,
// so it goes straight to a tab; failing that it is stored, committed; failing that too it is
// kept in this worker for the next hello.
function sendUnstaged(msg, preferredTabId) {
  return Promise.all([candidateTabs(preferredTabId), openAppTabIds()]).then(function(r) {
    // The tab that started the guide, while open, is the only recipient (routedElsewhere).
    var ids = r[0].filter(function(id) {
      return !routedElsewhere(msg, id, r[1]);
    });
    var p = Promise.resolve(false);
    ids.forEach(function(id) {
      p = p.then(function(done) {
        return done || sendToTab(id, msg);
      });
    });
    return p;
  }).then(function(sent) {
    if (sent) {
      return true;
    }
    return serialized(function() {
      return storeOutcome(msg, true);
    }).then(null, function() {
      unsentOutcomes.push(msg);
    }).then(function() {
      // A tab that said hello while this was being kept found nothing; offer it again.
      return deliverOutcomes(preferredTabId).catch(function() {
        return false;
      });
    });
  });
}

function flushPending(tabId, queuedOnly) {
  return serialized(function() {
    return get(ext.storage.local, 'cn1.pending', []).then(function(pending) {
      return put(ext.storage.local, 'cn1.pending', []).then(function() {
        return pending;
      });
    });
  }).then(null, function() {
    // The queue could not be taken (storage refusing writes): it stays stored for the next
    // hello, and the outcomes below, some held only in memory, still go out.
    return [];
  }).then(function(pending) {
    var p = Promise.resolve();
    pending.forEach(function(msg) {
      p = p.then(function() {
        return sendToTab(tabId, msg).then(function(ok) {
          if (!ok) {
            return toApp(msg, null, queuedOnly);
          }
        });
      });
    });
    return p;
  }).then(function() {
    return flushOutcomes(tabId);
  });
}

function focusTab(tabId) {
  return ext.tabs.update(tabId, { active: true }).then(function(tab) {
    if (tab && tab.windowId != null && ext.windows) {
      return ext.windows.update(tab.windowId, { focused: true });
    }
  }).catch(function() {});
}

// Brings an application tab forward, opening one when none is open. Used by the popup.
function showApp() {
  return appTabs().then(function(tabs) {
    if (tabs.length) {
      return focusTab(tabs[0].id).then(function() {
        return tabs[0].id;
      });
    }
    var start = ext.runtime.getManifest().homepage_url;
    if (!start) {
      return null;
    }
    return ext.tabs.create({ url: start }).then(function(tab) {
      return tab.id;
    });
  });
}

// ---- surfaces -------------------------------------------------------------------------

// Every page that may send these is the one application this extension was built for (its
// appUrls), so surfaces are the application's, not a signed-in user's or a tab's: any of its
// pages may update or end any activity, a widget kind holds one timeline, and a card's action
// goes to whichever of its tabs is open. Separating accounts that share a browser profile
// would need an owner the application states, which the surface API does not carry.

function surfaceMessage(msg) {
  return serialized(function() {
    if (msg.type === 'surface.kind' && msg.kind && msg.kind.id) {
      return get(ext.storage.local, 'cn1.kinds', {}).then(function(kinds) {
        kinds[msg.kind.id] = msg.kind;
        return put(ext.storage.local, 'cn1.kinds', kinds);
      });
    }
    if (msg.type === 'surface.timeline' && msg.kind) {
      return get(ext.storage.local, 'cn1.timelines', {}).then(function(all) {
        all[msg.kind] = { timeline: msg.timeline, images: msg.images || {}, at: Date.now() };
        return put(ext.storage.local, 'cn1.timelines', all);
      });
    }
    if (msg.type.indexOf('surface.activity.') === 0 && msg.id) {
      return get(ext.storage.local, 'cn1.activities', {}).then(function(all) {
        var now = Date.now();
        if (msg.type === 'surface.activity.start') {
          all[msg.id] = {
            activity: msg.activity,
            state: (msg.activity && msg.activity.state) || {},
            images: msg.images || {},
            at: now
          };
        } else if (all[msg.id] && all[msg.id].ended && msg.type !== 'surface.activity.end') {
          // An ended card shows its final state; a late update must not change it.
        } else if (all[msg.id]) {
          if (msg.state) {
            all[msg.id].state = msg.state;
          }
          all[msg.id].at = now;
          if (msg.type === 'surface.activity.end') {
            if (msg.dismiss) {
              delete all[msg.id];
            } else {
              all[msg.id].ended = now;
            }
          }
        }
        // An ended activity stays on show for four hours, as on iOS.
        Object.keys(all).forEach(function(id) {
          if (all[id].ended && now - all[id].ended > 4 * 3600 * 1000) {
            delete all[id];
          }
        });
        return put(ext.storage.local, 'cn1.activities', all);
      });
    }
  });
}

// ---- guides ---------------------------------------------------------------------------

function validateGuide(guide) {
  if (!guide || !guide.id || !Array.isArray(guide.steps) || !guide.steps.length) {
    return 'The guide has no steps';
  }
  if (typeof guide.start !== 'string' || !/^https?:\/\//.test(guide.start)) {
    return 'The guide has no http(s) start address';
  }
  var sites = contentScriptMatches('guide.js');
  if (!matchesAny(guide.start, sites)) {
    return 'The guide start address ' + guide.start + ' is not one of the sites this extension '
        + 'was built to guide on (@WebExtension guideHosts)';
  }
  // Patterns run on every page change in the guided tab, so a pathological one would hang it.
  var bad = null;
  guide.steps.forEach(function(step) {
    (step.values || []).forEach(function(f) {
      if (bad) {
        return;
      }
      // Values live in plain objects: a name like __proto__ would read as filled and never store.
      if (typeof f.name !== 'string' || !f.name || f.name in Object.prototype) {
        bad = 'A value has no usable name: ' + f.name;
        return;
      }
      if (f.pattern == null) {
        return;
      }
      if (typeof f.pattern !== 'string' || f.pattern.length > 200) {
        bad = 'The pattern of ' + f.name + ' is longer than 200 characters';
        return;
      }
      try {
        new RegExp(f.pattern);
      } catch (e) {
        bad = 'The pattern of ' + f.name + ' is not a valid regular expression';
      }
    });
  });
  return bad;
}

// The same wildcard match locator.js applies to a step's url.
function stepUrlMatches(pattern, url) {
  if (!pattern) {
    return true;
  }
  var re = '^' + String(pattern).replace(/[.+?^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '.*') + '$';
  return new RegExp(re).test(url);
}

// A guide session is bound to its tab, but the tab can be navigated anywhere. Only the top
// frame of a page on the guide hosts speaks for the session, and only a page on the current
// step's url may see or supply the values.
function guideSender(sender) {
  return !!(sender.tab && sender.frameId === 0 && sender.url
      && matchesAny(sender.url, contentScriptMatches('guide.js')));
}

function onStepPage(s, url) {
  var step = s.guide.steps[s.step];
  return !step || stepUrlMatches(step.url, url);
}

// Whether a step that completes by itself may finish: one tied to a page (``url``) finishes
// only once the guide tab was last seen on that page, whether it advances on its own or by
// Next. A manual step is exempt when the user presses Next: its instruction is often the very
// navigation that leaves its page ("click Keys"). onStepPage limits what is collected; this
// limits what may advance.
function mayFinishStep(s) {
  var step = s.guide.steps[s.step];
  if (!step || !step.url) {
    return true;
  }
  return !!(s.seen && s.seen.step === s.step && s.seen.onPage);
}

// Sessions that ended while storage refused to drop them. Every read leaves them out, so a
// reloaded guide tab cannot reattach and the next successful write removes them for good.
var terminated = {};

// The same, written to local storage as well, so the stop outlives this worker: a replacement
// worker would otherwise find the draft still in the session area and let a reload reattach a
// guide the application already let go of. A tombstone is pruned once its session is gone from
// the session area, which a browser restart also does. Best effort: should this write fail too,
// only ``terminated`` holds the stop.
function retire(id) {
  terminated[id] = true;
  return get(ext.storage.local, 'cn1.retired', {}).then(function(map) {
    map[id] = Date.now();
    return put(ext.storage.local, 'cn1.retired', map);
  }).catch(function() {});
}

function sessions() {
  var retired = get(ext.storage.local, 'cn1.retired', {}).catch(function() {
    return {};
  });
  return Promise.all([get(sessionArea, 'cn1.guides', {}), retired]).then(function(r) {
    var all = r[0];
    var tombs = r[1] || {};
    var stale = false;
    Object.keys(tombs).forEach(function(id) {
      if (Object.prototype.hasOwnProperty.call(all, id)) {
        delete all[id];
      } else {
        delete tombs[id];
        stale = true;
      }
    });
    if (stale) {
      put(ext.storage.local, 'cn1.retired', tombs).catch(function() {});
    }
    Object.keys(terminated).forEach(function(id) {
      delete all[id];
    });
    return all;
  });
}

function saveSessions(all) {
  return put(sessionArea, 'cn1.guides', all);
}

function valueComplete(field, values) {
  var v = values[field.name];
  var has = v != null && String(v).length > 0;
  if (field.kind === 'file') {
    // An empty file is a file: its Base64 payload is empty, but the user did choose it.
    return v != null;
  }
  if (field.kind === 'extract') {
    return has;
  }
  return !field.required || has;
}

// A step with nothing to collect and nothing to wait for is finished by the user's Next.
function stepIsManual(step) {
  if (step.waitFor) {
    return false;
  }
  return !(step.values || []).some(function(f) {
    return f.kind === 'extract' || f.kind === 'file' || f.required;
  });
}

function stepComplete(session) {
  var step = session.guide.steps[session.step];
  if (!step) {
    return true;
  }
  if (step.waitFor && !(session.seen && session.seen.step === session.step && session.seen.waitFor)) {
    return false;
  }
  return (step.values || []).every(function(f) {
    return valueComplete(f, session.values);
  });
}

function snapshot(session) {
  var step = session.guide.steps[session.step];
  return {
    id: session.id,
    guide: session.guide,
    step: session.step,
    values: session.values,
    edited: session.edited,
    onPage: session.seen ? session.seen.onPage !== false : true,
    complete: stepComplete(session),
    manual: step ? stepIsManual(step) : false,
    review: session.step >= session.guide.steps.length,
    revision: session.revision || 0
  };
}

function broadcast(session) {
  var state = snapshot(session);
  var msg = { cn1: 'guide.state', state: state };
  if (session.guideTab != null) {
    // The tab may have been navigated anywhere; a page only sees the values on the step's page.
    ext.tabs.get(session.guideTab).then(function(tab) {
      var url = tab && tab.url || '';
      if (!matchesAny(url, contentScriptMatches('guide.js'))) {
        return null;
      }
      var forTab = { cn1: 'guide.state', state: snapshot(session) };
      if (!onStepPage(session, url)) {
        forTab.state.values = {};
      }
      return ext.tabs.sendMessage(session.guideTab, forTab);
    }).catch(function() {});
  }
  // Panels are extension pages: they hear runtime messages, not tab messages.
  ext.runtime.sendMessage(msg).catch(function() {});
}

function moveTo(session, step) {
  var bounded = Math.max(0, Math.min(step, session.guide.steps.length));
  if (bounded !== session.step) {
    session.step = bounded;
    session.seen = null;
    if (bounded < session.guide.steps.length) {
      toApp({ type: 'guide.step', session: session.id, step: bounded }, session.appTab);
    }
  }
}

// Steps that finish by themselves move on as soon as they do.
function autoAdvance(session) {
  while (session.step < session.guide.steps.length) {
    var step = session.guide.steps[session.step];
    if (stepIsManual(step) || !stepComplete(session) || !mayFinishStep(session)) {
      return;
    }
    moveTo(session, session.step + 1);
  }
}

// ``staged``: the outbox already holds this outcome (updateSession), so it is delivered from
// there rather than queued again.
function endGuide(session, outcome, reason, staged) {
  var msg = outcome === 'complete'
      ? { type: 'guide.complete', session: session.id, values: session.values, tab: session.appTab }
      : { type: 'guide.cancelled', session: session.id, reason: reason, tab: session.appTab };
  var done = [];
  if (session.guideTab != null) {
    done.push(ext.tabs.sendMessage(session.guideTab, { cn1: 'guide.end', session: session.id }).catch(function() {}));
  }
  ext.runtime.sendMessage({ cn1: 'guide.end', session: session.id }).catch(function() {});
  if (outcome !== 'app' && staged) {
    // Committed already: a failed delivery here leaves it stored for the next hello, and is not
    // the Send's failure.
    done.push(deliverOutcomes(session.appTab).catch(function() {}));
  } else if (outcome !== 'app' && !isExtensionSession(session.id)) {
    done.push(sendUnstaged(msg, session.appTab).catch(function() {}));
  } else if (outcome !== 'app') {
    done.push(toApp(msg, session.appTab));
  } else if (isExtensionSession(session.id)) {
    // Extension.cancelGuide promises onGuideCancelled(session, "app"); a web application's
    // BrowserExtension.cancelGuide reports its own cancel, so only Java's sessions hear it.
    done.push(toApp({ type: 'guide.cancelled', session: session.id, reason: 'app' }, null));
  }
  if (session.guide.returnToApp !== false && outcome !== 'app' && outcome !== 'closed' && session.appTab != null) {
    done.push(focusTab(session.appTab));
  }
  return Promise.all(done);
}

// Sessions the application cancelled while their tab was still opening. The cancel finds no
// session to end, so the start must notice it instead of activating the guide afterwards.
// Keyed by session, the tab that asked (null for the extension's own pages): only the tab that
// starts the guide may cancel it, as for a running session (``guide.cancel``).
var cancelledWhileOpening = {};

function startGuide(msg, appTab) {
  var problem = validateGuide(msg.guide);
  if (problem) {
    return toApp({ type: 'guide.cancelled', session: msg.session, reason: problem }, appTab);
  }
  return ext.tabs.create({ url: msg.guide.start, openerTabId: appTab == null ? undefined : appTab })
    .then(function(tab) {
      // The serialized part only decides and stores; what the application hears is sent after
      // it, so a slow or absent app tab never holds the queue every other change waits on.
      return serialized(function() {
        return sessions().then(function(all) {
          var asker = Object.prototype.hasOwnProperty.call(cancelledWhileOpening, msg.session)
              ? cancelledWhileOpening[msg.session] : undefined;
          if (asker !== undefined && (asker === null || asker === appTab)) {
            delete cancelledWhileOpening[msg.session];
            ext.tabs.remove(tab.id).catch(function() {});
            return { silent: true };
          }
          if (all[msg.session]) {
            // Never replace a live session: its tab would be orphaned and its values lost.
            ext.tabs.remove(tab.id).catch(function() {});
            return { failed: 'A guide with this session is already running' };
          }
          all[msg.session] = {
            id: msg.session,
            guide: msg.guide,
            step: 0,
            values: {},
            edited: {},
            appTab: appTab,
            guideTab: tab.id,
            seen: null
          };
          return saveSessions(all).then(function() {
            if (closedTabs[tab.id]) {
              // Closed before the session existed, so onRemoved found nothing to end.
              delete all[msg.session];
              var closed = { failed: 'closed', reason: 'closed' };
              return saveSessions(all).then(function() {
                return closed;
              }, function() {
                return retire(msg.session).then(function() {
                  return closed;
                });
              });
            }
            // The page may have loaded and asked before the session existed.
            broadcast(all[msg.session]);
            return {};
          }, function(err) {
            // Not registered, so nothing would ever close the tab or tell the application.
            ext.tabs.remove(tab.id).catch(function() {});
            return { failed: 'The guide could not be saved: ' + err };
          });
        });
      }).catch(function(err) {
        // The sessions could not even be read: the same clean-up and report as a failed save,
        // or the tab stays open with no guide and the application never hears why.
        ext.tabs.remove(tab.id).catch(function() {});
        return { failed: 'The guide could not be registered: ' + err };
      }).then(function(result) {
        if (result.silent) {
          // Cancelled while its tab was opening. Java's own sessions still hear about it.
          return isExtensionSession(msg.session)
              ? toApp({ type: 'guide.cancelled', session: msg.session, reason: 'app' }, null) : null;
        }
        if (result.failed) {
          return toApp({ type: 'guide.cancelled', session: msg.session,
              reason: result.reason || result.failed }, appTab);
        }
        return toApp({ type: 'guide.step', session: msg.session, step: 0 }, appTab);
      });
    }, function(err) {
      return toApp({ type: 'guide.cancelled', session: msg.session,
          reason: 'The guide tab could not be opened: ' + err }, appTab);
    });
}

// Applies ``change`` to one session and then broadcasts it, or ends it when ``change``
// answers an outcome.
// Step notifications go out with the change rather than after the write: a failed session write
// is a full storage area, which also ends delivery of everything else, and a step the app heard
// about once more than the worker kept is harmless next to holding every step back.
function updateSession(id, change) {
  var ended = null;
  var current = null;
  return serialized(function() {
    return sessions().then(function(all) {
      var s = all[id];
      if (!s) {
        return null;
      }
      var outcome = change(s);
      // A web application's outcome goes into the outbox before the session, the values' only
      // other copy, is deleted; deleting it is what makes the entry deliverable (storeOutcome).
      // The application's own cancel needs no record: it already knows.
      var staged = null;
      var record = outcome && outcome.outcome !== 'app' && !isExtensionSession(id);
      var stage = !record ? Promise.resolve() : storeOutcome(outcome.outcome === 'complete'
          ? { type: 'guide.complete', session: id, values: s.values, tab: s.appTab }
          : { type: 'guide.cancelled', session: id, reason: outcome.reason, tab: s.appTab }, true).then(function(oid) {
            staged = oid;
          }, function(err) {
            // A completion that cannot be recorded is refused: the guide stays open and Send can
            // be pressed again. A cancel still ends; endGuide tries to send it directly.
            if (outcome.outcome === 'complete') {
              throw err;
            }
          });
      return stage.then(function() {
        if (outcome) {
          delete all[id];
          ended = { session: s, outcome: outcome.outcome, reason: outcome.reason, staged: staged };
        } else {
          current = s;
        }
        var write = outcome ? commitSessions(all, id, staged) : saveSessions(all);
        return write.then(function() {
          if (outcome && outcome.outcome === 'app') {
            // A completion a refused Send left staged must never follow the app's own cancel.
            return dropSessionOutcomes(id);
          }
          return null;
        }, function(err) {
          if (!ended || ended.outcome === 'complete') {
            // Not committed: the staged completion stays undeliverable, and is removed here,
            // within this same queued operation, before the error reaches the panel.
            ended = null;
            return (staged ? dropOutcome(staged).catch(function() {
              return demote(function(m) {
                return m.oid === staged;
              });
            }) : Promise.resolve()).then(function() {
              throw err;
            });
          }
          // A cancel or close still ends (Java retires an app cancel at once): the session is
          // kept out of every later read and this worker holds its commit record.
          if (staged) {
            committedNow[id] = staged;
          }
          return retire(id);
        });
      });
    });
  }).then(function() {
    if (ended) {
      return endGuide(ended.session, ended.outcome, ended.reason, ended.staged).then(function() {
        return null;
      });
    }
    if (current) {
      broadcast(current);
      return snapshot(current);
    }
    return null;
  });
}

function sessionForTab(tabId) {
  return sessions().then(function(all) {
    for (var id in all) {
      if (Object.prototype.hasOwnProperty.call(all, id) && all[id].guideTab === tabId) {
        return all[id];
      }
    }
    return null;
  });
}

// What the guide's content script saw on the page: whether the step's page is open, whether
// the awaited element is there, and the values the extract fields read.
function observe(tabId, msg, url) {
  return sessionForTab(tabId).then(function(found) {
    if (!found || found.id !== msg.session) {
      return null;
    }
    return updateSession(found.id, function(s) {
      if (msg.step !== s.step) {
        return null;
      }
      // Taken before a value changed: the tab reports again for the current revision
      // (guide.js), and this one must not finish the step on what it saw then.
      if (typeof msg.revision === 'number' && msg.revision !== (s.revision || 0)) {
        return null;
      }
      // The page both when the report was taken and when it arrived.
      var here = onStepPage(s, url) && (typeof msg.href !== 'string' || onStepPage(s, msg.href));
      s.seen = { step: s.step, onPage: here && msg.onPage !== false, waitFor: here && !!msg.waitFor };
      var values = here ? msg.values || {} : {};
      Object.keys(values).forEach(function(name) {
        if (!s.edited[name] && values[name] != null && String(values[name]).length) {
          if (s.values[name] !== String(values[name])) {
            s.revision = (s.revision || 0) + 1;
          }
          s.values[name] = String(values[name]);
        }
      });
      autoAdvance(s);
      return null;
    });
  });
}

function panelAction(msg) {
  var stale = false;
  return updateSession(msg.session, function(s) {
    var steps = s.guide.steps;
    // Navigation names the step the panel showed; one sent from an older render is dropped.
    if ((msg.action === 'next' || msg.action === 'back' || msg.action === 'send')
        && typeof msg.step === 'number' && msg.step !== s.step) {
      stale = true;
      return null;
    }
    switch (msg.action) {
      case 'next':
        if (s.step < steps.length && (stepIsManual(steps[s.step]) || stepComplete(s) && mayFinishStep(s))) {
          moveTo(s, s.step + 1);
          autoAdvance(s);
        }
        return null;
      case 'back':
        moveTo(s, s.step - 1);
        return null;
      case 'value':
        if (typeof msg.name === 'string') {
          s.values[msg.name] = msg.value == null ? '' : String(msg.value);
          s.edited[msg.name] = true;
          s.revision = (s.revision || 0) + 1;
          // A step bound to a page is left to the guide tab: the broadcast of this change makes
          // it observe again and report its current address, which advances the step only if
          // it is still there. s.seen may describe a page the tab has since left.
          if (s.step < steps.length && !steps[s.step].url) {
            autoAdvance(s);
          }
        }
        return null;
      case 'send':
        // Send releases the values the panel showed: a write from another panel (an earlier
        // document of a reloaded tab) since then means the user has not reviewed these.
        if (typeof msg.revision === 'number' && msg.revision !== (s.revision || 0)) {
          stale = true;
          return null;
        }
        // The panel disables Send while a value is missing, but a clear can still be in flight
        // when Send is pressed; the stored values decide.
        if (s.step >= steps.length && steps.every(function(step) {
          return (step.values || []).every(function(f) {
            return valueComplete(f, s.values);
          });
        })) {
          return { outcome: 'complete' };
        }
        return null;
      case 'cancel':
        return { outcome: 'cancelled', reason: 'user' };
      default:
        return null;
    }
  }).then(function(result) {
    // The panel was showing something older; updateSession has already sent it the current
    // state, so it only needs to say why nothing happened.
    return stale ? { error: 'The guide changed while you were looking at it. Check it and try again.' }
        : result;
  });
}

// Tabs closed while no session owned them yet; startGuide looks here after it registers one,
// so a guide tab closed before or during its first save ends the guide.
var closedTabs = {};

ext.tabs.onRemoved.addListener(function(tabId) {
  closedTabs[tabId] = true;
  setTimeout(function() {
    delete closedTabs[tabId];
  }, 60000);
  sessionForTab(tabId).then(function(s) {
    if (s) {
      updateSession(s.id, function(session) {
        session.guideTab = null;
        return { outcome: 'closed', reason: 'closed' };
      });
    }
  });
});

// ---- messages -------------------------------------------------------------------------

function fromApp(msg, sender) {
  var tabId = sender.tab ? sender.tab.id : null;
  switch (msg.type) {
    case 'hello':
      // The tab is ready whatever delivery managed; what did not go out waits for later.
      return flushPending(tabId).catch(function() {}).then(function() {
        return { type: 'ready', version: VERSION };
      });
    case 'badge':
      var text = String(msg.text == null ? '' : msg.text).substring(0, 8);
      var badge = ext.action.setBadgeText({ text: text });
      if (/^#[0-9a-fA-F]{6}$/.test(msg.color || '')) {
        badge = badge.then(function() {
          return ext.action.setBadgeBackgroundColor({ color: msg.color });
        });
      }
      return badge.then(function() {
        return null;
      });
    case 'guide.start':
      if (isExtensionSession(msg.session)) {
        // Those ids belong to the extension's own Java; a page may not start one.
        return Promise.resolve(null);
      }
      return startGuide(msg, tabId).then(function() {
        return null;
      });
    case 'guide.cancel':
      if (isExtensionSession(msg.session) && sender.tab) {
        return Promise.resolve(null);
      }
      // Receiving the application's messages is no authority over another document's guide:
      // a tab may cancel only a session it started. The extension's own pages (no tab) may
      // cancel any.
      var asker = sender.tab ? tabId : null;
      if (typeof msg.session === 'string') {
        cancelledWhileOpening[msg.session] = asker;
        setTimeout(function() {
          delete cancelledWhileOpening[msg.session];
        }, 60000);
      }
      return updateSession(msg.session, function(s) {
        if (asker !== null && s.appTab !== asker) {
          return null;
        }
        return { outcome: 'app', reason: 'app' };
      });
    case 'app.message':
      // For the extension's own Java (ExtensionApplication.onMessage); ext-api.js is loaded
      // only when the extension has some.
      if (self.cn1ExtApi) {
        self.cn1ExtApi.appMessage(msg, sender.tab);
      }
      return Promise.resolve(null);
    default:
      if (typeof msg.type === 'string' && msg.type.indexOf('surface.') === 0) {
        return surfaceMessage(msg).then(function() {
          return null;
        });
      }
      return Promise.resolve(null);
  }
}

function handle(request, sender) {
  var fromExtensionPage = sender.url && sender.url.indexOf(ext.runtime.getURL('')) === 0;
  var tabId = sender.tab ? sender.tab.id : null;
  if (request.cn1 === 'from-page') {
    // Only the bridge content script sends these, and only from the application's pages.
    if (!sender.tab || !matchesAny(sender.url || sender.tab.url || '', contentScriptMatches('bridge.js'))) {
      return Promise.resolve(null);
    }
    return fromApp(request.msg || {}, sender);
  }
  if (request.cn1 === 'guide.attach') {
    if (!guideSender(sender)) {
      return Promise.resolve(null);
    }
    return sessionForTab(tabId).then(function(s) {
      if (!s) {
        return null;
      }
      var snap = snapshot(s);
      if (!onStepPage(s, sender.url)) {
        snap.values = {};
      }
      return snap;
    });
  }
  if (request.cn1 === 'guide.observe') {
    return guideSender(sender) ? observe(tabId, request, sender.url) : Promise.resolve(null);
  }
  if (!fromExtensionPage) {
    return Promise.resolve(null);
  }
  // From the extension's own pages: the guide panel and the popup.
  switch (request.cn1) {
    case 'panel.state':
      return sessions().then(function(all) {
        return all[request.session] ? snapshot(all[request.session]) : null;
      });
    case 'panel.action':
      return panelAction(request);
    case 'popup.state':
      return Promise.all([
        get(ext.storage.local, 'cn1.timelines', {}),
        get(ext.storage.local, 'cn1.activities', {}),
        get(ext.storage.local, 'cn1.kinds', {}),
        sessions()
      ]).then(function(r) {
        var guides = [];
        Object.keys(r[3]).forEach(function(id) {
          var s = r[3][id];
          guides.push({ id: id, title: s.guide.title, step: s.step, steps: s.guide.steps.length, tab: s.guideTab });
        });
        // An ended activity is shown for four hours even if nothing prunes the store meanwhile.
        var now = Date.now();
        var activities = {};
        Object.keys(r[1]).forEach(function(id) {
          var a = r[1][id];
          if (!(a && a.ended && now - a.ended > 4 * 3600 * 1000)) {
            activities[id] = a;
          }
        });
        return { timelines: r[0], activities: activities, kinds: r[2], guides: guides };
      });
    case 'popup.open':
      return showApp().then(function() {
        return null;
      });
    case 'popup.guide':
      return sessions().then(function(all) {
        var s = all[request.session];
        return s && s.guideTab != null ? focusTab(s.guideTab) : null;
      }).then(function() {
        return null;
      });
    case 'popup.action':
      return showApp().then(function(tabId2) {
        return toApp({ type: 'surface.action', source: request.source, action: request.action,
            params: request.params || {} }, tabId2);
      }).then(function() {
        return null;
      });
    default:
      return Promise.resolve(null);
  }
}

ext.runtime.onMessage.addListener(function(request, sender, sendResponse) {
  if (!request || typeof request.cn1 !== 'string') {
    return false;
  }
  handle(request, sender).then(function(answer) {
    sendResponse(answer == null ? null : answer);
  }, function(err) {
    sendResponse({ error: String(err && err.message ? err.message : err) });
  });
  return true;
});
