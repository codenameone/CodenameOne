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
// Minimal localforage shim for the ParparVM JavaScript port.
//
// The Java-side ``com.codename1.teavm.ext.localforage.LocalForage`` class
// was originally written against TeaVM and assumes ``window.localforage``
// is loaded plus ``window.createConfigOptions`` exists (the latter is the
// inlined body of a TeaVM ``@JSBody`` annotation that the ParparVM JS
// pipeline doesn't process). Without these, the LocalForage constructor
// throws ``Missing JS member createConfigOptions for host receiver``
// during boot the first time anything calls ``Storage.getInstance()`` /
// ``FileSystemStorage.getInstance()``.
//
// This shim provides a localStorage-backed implementation that exposes
// the same async-callback API the LocalForage Java wrapper expects. It holds
// the entries of ``Storage``. The files of ``FileSystemStorage`` are in
// IndexedDB, see ``window.cn1FileStore`` at the end. The
// shim is loaded BEFORE ``browser_bridge.js`` so the JSO bridge resolves
// the missing members on the host window without going through the
// ``Missing JS member`` error path.
(function() {
  if (typeof window === "undefined") {
    return;
  }
  // ``ConfigOptions`` was a TeaVM @JSBody factory that returned a fresh
  // empty object — preserve that contract.
  if (typeof window.createConfigOptions !== "function") {
    window.createConfigOptions = function() { return {}; };
  }
  // ``WindowExt.createEmptyObject`` is the same kind of member: a TeaVM
  // @JSBody ("return new Object()") the Java side calls on the window, which
  // the JSO bridge looks up as a property of the host window and does not find.
  // It is how HTML5LocationManager builds the options it passes to the
  // Geolocation API, so without it the first location request -- the first
  // screen of any app with a map -- ended in "Missing JS member
  // createEmptyObject for host receiver" and the internal-error dialog. It
  // lives here because this is the file that supplies such members, and it is
  // loaded before the bridge.
  if (typeof window.createEmptyObject !== "function") {
    window.createEmptyObject = function() { return {}; };
  }
  // Geolocation, for HTML5LocationManager. The application runs in a worker
  // and the Geolocation API exists only here, on the page, so a position has
  // to cross to the worker as a message. The bridge sends every callback
  // argument as if it were a DOM event: it copies the event fields it knows
  // and nothing else. A GeolocationPosition has none of them -- ``coords`` is
  // an accessor on its prototype, not even an own property -- so what reached
  // the worker was an object with no position in it, the Java callback threw
  // on ``getCoords()`` before it woke the thread waiting for the answer, and
  // an application that asked for the position on its event thread stopped
  // for good the moment the user ALLOWED location. Refusing it worked, which
  // is what made it look like a problem with the place.
  //
  // So the answer is flattened here into the one field the bridge carries
  // verbatim, a string in ``data``:
  //   "P|latitude|longitude|accuracy|altitude|heading|speed|timestamp"
  //   "E|code|message"   (code as in GeolocationPositionError: 1 denied,
  //                       2 unavailable, 3 timed out)
  // A value the browser does not know (altitude on a desktop) is left empty.
  if (typeof window.cn1GeoRequest !== "function") {
    var cn1GeoNumber = function(v) {
      return (v == null || typeof v !== "number" || !isFinite(v)) ? "" : String(v);
    };
    // watch: keep reporting until cn1GeoClear(the id returned). timeoutMillis
    // and maximumAgeMillis: 0 or less leaves the browser's default. Answers -1
    // when no watch was started: 0 is a watch id a browser may hand out.
    window.cn1GeoRequest = function(callback, watch, timeoutMillis, maximumAgeMillis, highAccuracy) {
      var answer = function(text) {
        try { callback({ type: "cn1geolocation", data: text }); } catch (_e) { /* the worker is gone */ }
      };
      var geo = window.navigator && window.navigator.geolocation;
      if (!geo) {
        window.setTimeout(function() { answer("E|2|This browser has no location service"); }, 0);
        return -1;
      }
      var options = {};
      if (timeoutMillis > 0) { options.timeout = timeoutMillis; }
      if (maximumAgeMillis > 0) { options.maximumAge = maximumAgeMillis; }
      if (highAccuracy) { options.enableHighAccuracy = true; }
      var onPosition = function(position) {
        var c = (position && position.coords) || {};
        answer("P|" + cn1GeoNumber(c.latitude) + "|" + cn1GeoNumber(c.longitude) + "|"
            + cn1GeoNumber(c.accuracy) + "|" + cn1GeoNumber(c.altitude) + "|"
            + cn1GeoNumber(c.heading) + "|" + cn1GeoNumber(c.speed) + "|"
            + cn1GeoNumber(position && position.timestamp));
      };
      var onError = function(error) {
        answer("E|" + ((error && error.code) | 0) + "|" + ((error && error.message) || ""));
      };
      try {
        if (watch) {
          return geo.watchPosition(onPosition, onError, options) | 0;
        }
        geo.getCurrentPosition(onPosition, onError, options);
      } catch (err) {
        // A page that is not a secure context, or a policy that forbids it.
        window.setTimeout(function() { answer("E|2|" + (err && err.message ? err.message : err)); }, 0);
      }
      return -1;
    };
    window.cn1GeoClear = function(id) {
      var geo = window.navigator && window.navigator.geolocation;
      // Zero is a real watch id; only the -1 cn1GeoRequest answers is none.
      if (geo && typeof id === "number" && id >= 0) {
        try { geo.clearWatch(id); } catch (_e) { /* nothing to clear */ }
      }
    };
  }
  // This synchronous-callback shim MUST own ``window.localforage`` on the
  // ParparVM port. The CN1 worker can't pump the async microtask/Promise loop
  // a real localForage relies on, so its callbacks must fire inline (see the
  // setItem note below). The catch: ``fontmetrics.js`` bundles a real
  // localForage 1.7.3 and globally exposes it, and it loads BEFORE us -- left
  // in place, CN1 Storage hits its Promise-based callback path and the
  // worker-bridged callback blows up with "b is not a function". So install
  // unconditionally, overriding any real localForage on the window. The only
  // thing we skip is re-installing over OURSELVES (idempotent). fontmetrics
  // keeps its own bundled instance for internal font-metric caching; it
  // references that through its module closure, not ``window.localforage``.
  if (window.localforage && window.localforage.__cn1ShimInstalled) {
    return;
  }
  var STORE_PREFIX = "cn1lf:";
  function namespacedKey(key) { return STORE_PREFIX + String(key); }
  // The Java side blocks on ``done.wait()`` after queueing the setItem
  // request. In TeaVM-land the localforage library returns a Promise
  // and the callback fires asynchronously via setTimeout(0); the
  // ParparVM JS port doesn't have an event-loop pump between the
  // worker-side wait and the host bridge's response, so deferring the
  // callback through ``Promise.resolve().then(...)`` causes Thread A
  // to enter ``done.wait()`` BEFORE the callback's
  // ``done.notifyAll()`` fires (the microtask runs after the bridge
  // has already returned). Drive the callback synchronously: by the
  // time setItem returns, the worker callback proxy has already
  // posted the ``worker-callback`` message and the worker will pick
  // it up the moment Thread A yields on ``done.wait``.
  function callBack(callback, error, value) {
    if (typeof callback === "function") {
      try { callback(error || null, value); }
      catch (_e) { /* user callbacks own their errors */ }
    }
  }
  // Binary helpers. The Codename One Storage layer hands the shim a Uint8Array
  // of serialised bytes. JSON.stringify(Uint8Array) yields a numeric-keyed
  // object ({"0":1,"1":0,...}) which JSON.parse revives as a plain object, NOT a
  // Uint8Array -- so the read path (which checks `instanceof Uint8Array`) failed
  // with "Unknown object type" and all saved state was unreadable. Encode bytes
  // as base64 under a distinct "b:" prefix and revive them as a real Uint8Array.
  // The Storage layer only ever stores Strings or a byte array, but the
  // ParparVM<->JS boundary can deliver that byte array as a real Uint8Array OR
  // as a plain array-like object ({0:..,1:..}); normalise both to a Uint8Array.
  // Returns null when the value is genuinely not a byte array.
  function toBytes(v) {
    if (v == null || typeof v !== "object") { return null; }
    if (v instanceof Uint8Array) { return v; }
    if (typeof ArrayBuffer !== "undefined" && ArrayBuffer.isView && ArrayBuffer.isView(v) && !(v instanceof DataView)) {
      return new Uint8Array(v.buffer, v.byteOffset, v.byteLength);
    }
    if (typeof ArrayBuffer !== "undefined" && v instanceof ArrayBuffer) { return new Uint8Array(v); }
    var n;
    if (typeof v.length === "number") { n = v.length; }
    else {
      n = Object.keys(v).length;
      for (var i = 0; i < n; i++) { if (!(String(i) in v)) { return null; } }
    }
    if (n === 0 && !Array.isArray(v) && !(typeof v.length === "number")) { return null; }
    var u8 = new Uint8Array(n);
    for (var j = 0; j < n; j++) {
      var b = v[j];
      if (typeof b !== "number" || b < 0 || b > 255 || (b | 0) !== b) { return null; }
      u8[j] = b;
    }
    return u8;
  }
  function bytesToB64(u8) {
    if (!(u8 instanceof Uint8Array)) { u8 = new Uint8Array(u8.buffer || u8); }
    var CHUNK = 0x8000, parts = [];
    for (var i = 0; i < u8.length; i += CHUNK) {
      parts.push(String.fromCharCode.apply(null, u8.subarray(i, i + CHUNK)));
    }
    return btoa(parts.join(""));
  }
  function b64ToBytes(b64) {
    var bin = atob(b64), u8 = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) { u8[i] = bin.charCodeAt(i); }
    return u8;
  }
  // Recover a Uint8Array from a legacy "j:" numeric-keyed byte map (state saved
  // before the "b:" encoding existed). The Storage layer only ever stores
  // Strings or byte arrays, so a parsed object with sequential 0..n-1 byte-value
  // keys is unambiguously a mis-encoded Uint8Array.
  function reviveBytes(o) {
    if (o == null || typeof o !== "object" || Array.isArray(o)) { return o; }
    var keys = Object.keys(o), n = keys.length;
    if (n === 0) { return o; }
    for (var i = 0; i < n; i++) {
      if (!(String(i) in o)) { return o; }
      var v = o[i];
      if (typeof v !== "number" || v < 0 || v > 255 || (v | 0) !== v) { return o; }
    }
    var u8 = new Uint8Array(n);
    for (var j = 0; j < n; j++) { u8[j] = o[j]; }
    return u8;
  }
  function setItemImpl(key, value) {
    var serialised;
    var valType = (value == null) ? "null" : (typeof value);
    var valCtor = (value && value.constructor && value.constructor.name) ? value.constructor.name : valType;
    var asBytes;
    if (value == null) {
      serialised = null;
    } else if (typeof value === "string") {
      serialised = "s:" + value;
    } else if ((asBytes = toBytes(value)) != null) {
      serialised = "b:" + bytesToB64(asBytes);
    } else {
      try { serialised = "j:" + JSON.stringify(value); }
      catch (_e) { serialised = "j:" + JSON.stringify(String(value)); }
    }
    var nk = namespacedKey(key);
    try {
      if (serialised == null) {
        window.localStorage.removeItem(nk);
      } else {
        window.localStorage.setItem(nk, serialised);
      }
    } catch (e) {
      try {
        console.log("LF-SHIM:set-err key=" + nk + " valType=" + valCtor
                + " serLen=" + (serialised == null ? "null" : serialised.length)
                + " err=" + (e && e.message ? e.message : String(e)));
      } catch (_l) {}
      throw e;
    }
    // The key and the length, never the value: what is stored here includes
    // the app's sign-in tokens, and a prefix of the serialised form is a
    // prefix of the token for anyone reading the console or a captured log.
    try {
      console.log("LF-SHIM:set-ok key=" + nk + " valType=" + valCtor
              + " serLen=" + (serialised == null ? "null" : serialised.length));
    } catch (_l) {}
    return value;
  }
  function getItemImpl(key) {
    var nk = namespacedKey(key);
    var raw = window.localStorage.getItem(nk);
    try {
      console.log("LF-SHIM:get key=" + nk + " raw=" + (raw == null ? "null" : ("len=" + raw.length)));
    } catch (_l) {}
    return decode(raw);
  }
  function decode(raw) {
    if (raw == null) {
      return null;
    }
    if (raw.indexOf("s:") === 0) {
      return raw.substring(2);
    }
    if (raw.indexOf("b:") === 0) {
      try { return b64ToBytes(raw.substring(2)); } catch (_e) { return null; }
    }
    if (raw.indexOf("j:") === 0) {
      try { return reviveBytes(JSON.parse(raw.substring(2))); } catch (_e) { return null; }
    }
    return raw;
  }
  function eachKey(callback) {
    var prefix = STORE_PREFIX;
    for (var i = 0; i < window.localStorage.length; i++) {
      var k = window.localStorage.key(i);
      if (k && k.indexOf(prefix) === 0) {
        if (callback(k.substring(prefix.length)) === false) {
          return;
        }
      }
    }
  }
  // Each method synchronously performs the localStorage operation, fires
  // the callback inline, and returns the result. The previous shape
  // ``return (function () { ... });`` returned the function REFERENCE
  // without invoking it -- the storage operation never ran, the callback
  // never fired, and the Java-side polling helper saw the value
  // ``getItem`` returned (null) instead of the value the callback would
  // have delivered. (The Java-side ``setItem-ok`` log still printed
  // because the helper checks ``error[0]`` rather than whether the
  // callback fired. The empty-result case looked indistinguishable from
  // a non-existent key.)
  window.localforage = {
    // Marker so a second load of this shim (or a re-check) doesn't reinstall
    // over itself, while still letting us override a real localForage.
    __cn1ShimInstalled: true,
    INDEXEDDB: "indexeddb",
    WEBSQL: "websql",
    LOCALSTORAGE: "localstorage",
    config: function(_opts) { return true; },
    setItem: function(key, value, callback) {
      var stored = setItemImpl(key, value);
      callBack(callback, null, stored);
      return stored;
    },
    getItem: function(key, callback) {
      var value = getItemImpl(key);
      callBack(callback, null, value);
      return value;
    },
    removeItem: function(key, callback) {
      window.localStorage.removeItem(namespacedKey(key));
      callBack(callback, null);
    },
    clear: function(callback) {
      var doomed = [];
      eachKey(function(k) { doomed.push(k); });
      for (var i = 0; i < doomed.length; i++) {
        window.localStorage.removeItem(namespacedKey(doomed[i]));
      }
      callBack(callback, null);
    },
    length: function(callback) {
      var n = 0;
      eachKey(function() { n++; });
      callBack(callback, null, n);
      return n;
    },
    keys: function(callback) {
      var out = [];
      eachKey(function(k) { out.push(k); });
      callBack(callback, null, out);
      return out;
    },
    iterate: function(iteratorCallback, successCallback) {
      var stopped = false;
      var idx = 1;
      eachKey(function(k) {
        if (stopped) { return false; }
        var value = getItemImpl(k);
        var result;
        try { result = iteratorCallback(value, k, idx++); }
        catch (_e) { result = undefined; }
        if (result !== undefined) {
          stopped = true;
          callBack(successCallback, null, result);
          return false;
        }
      });
      if (!stopped) {
        callBack(successCallback, null);
      }
    },
    // Synchronous, value-returning variants. The ParparVM JS port runs the app
    // in a Web Worker; the legacy callback methods above hand their result back
    // to the worker as a ``worker-callback`` message, which the Java side waited
    // for with a ``while(!done){Thread.sleep(20);}`` poll. That tight timer loop
    // STARVES the worker's ``self.onmessage`` (it never gets a turn to deliver
    // the callback), so every storage op hit the 10s poll timeout and the EDT
    // was permanently blocked -> the whole app froze to input. These *Sync
    // methods are invoked from Java as ordinary BLOCKING JSO host calls that
    // RETURN the value directly (the worker parks on HOST_CALL and resumes on
    // HOST_CALLBACK -- a path that is NOT starved), so no poll/Thread.sleep and
    // no message starvation. localStorage is itself synchronous, so there is
    // nothing async to wait for here.
    getItemSync: function(key) { return getItemImpl(key); },
    setItemSync: function(key, value) { return setItemImpl(key, value); },
    removeItemSync: function(key) { window.localStorage.removeItem(namespacedKey(key)); return true; },
    clearSync: function() {
      var doomed = [];
      eachKey(function(k) { doomed.push(k); });
      for (var i = 0; i < doomed.length; i++) {
        window.localStorage.removeItem(namespacedKey(doomed[i]));
      }
      return true;
    },
    lengthSync: function() { var n = 0; eachKey(function() { n++; }); return n; },
    keysSync: function() { var out = []; eachKey(function(k) { out.push(k); }); return out; }
  };

  // ---- Files ----------------------------------------------------------------
  // ``FileSystemStorage``, for FileStore.java. localStorage holds about 5 MB of
  // text for the whole origin, and bytes only as Base64, so one photo of 4 MB
  // did not fit. IndexedDB takes bytes as they are and has the browser's large
  // quota. ``Storage`` entries stay in localStorage: they are small, and an
  // application saves its state in ``stop()`` while the page goes away, where a
  // synchronous write is kept and an IndexedDB transaction may not finish.
  //
  // Every member answers a promise marked ``cn1Await``. The JSO bridge waits for
  // such a promise before it answers the worker, so the Java caller blocks as
  // it does on any other host call.
  //
  // Files written by a build that knew only localStorage are moved over when the
  // store is first used. One that could not be moved stays where it is, and a
  // copy in localStorage always wins over IndexedDB: only an older build, or a
  // page that had no IndexedDB, writes one, so it is not the older of the two --
  // unless the page ended between the two steps of writeFileValue().
  var FILE_PREFIX = "cn1fs/";
  var INFO_SUFFIX = ".cn1fileinfo";
  var FILE_DB = "cn1files";
  var FILE_TABLE = "files";
  var filesDb = null;
  var filesDbWorked = false;

  function oldFile(key) {
    // Reading ``window.localStorage`` throws where the user blocked site data.
    try { return window.localStorage.getItem(namespacedKey(key)); }
    catch (_e) { return null; }
  }
  function dropOldFile(key) {
    try {
      window.localStorage.removeItem(namespacedKey(key));
      window.localStorage.removeItem(namespacedKey(key + INFO_SUFFIX));
    } catch (_e) { /* there is no localStorage to clean */ }
  }
  function oldFileKeys() {
    var out = [];
    try {
      eachKey(function(k) { if (k.indexOf(FILE_PREFIX) === 0) { out.push(k); } });
    } catch (_e) { /* there is no localStorage to read */ }
    return out;
  }

  // Settles when the transaction ends, not when a request does: a write that has
  // no room left fails at the commit. ``work`` may return a request; its result
  // is the answer.
  function transact(db, mode, work) {
    return new Promise(function(resolve, reject) {
      var tx = db.transaction(FILE_TABLE, mode);
      var request;
      tx.oncomplete = function() { resolve(request ? request.result : undefined); };
      tx.onabort = function() { reject(tx.error || new Error("The browser did not store the file")); };
      try {
        request = work(tx.objectStore(FILE_TABLE));
      } catch (err) {
        reject(err);
        tx.abort();
      }
    });
  }

  function openDb() {
    return new Promise(function(resolve, reject) {
      // A page that may not use IndexedDB throws here, which rejects as well.
      var request = window.indexedDB.open(FILE_DB, 1);
      request.onupgradeneeded = function() { request.result.createObjectStore(FILE_TABLE); };
      request.onerror = function() { reject(request.error); };
      request.onsuccess = function() {
        var db = request.result;
        // The browser closes the connection when the user clears the site's
        // data; the next access opens a new one.
        db.onclose = function() { filesDb = null; };
        db.onversionchange = function() { filesDb = null; db.close(); };
        resolve(db);
      };
    });
  }

  function moveOldFiles(db) {
    var moved = {};
    var keys = oldFileKeys();
    if (!keys.length) {
      return Promise.resolve();
    }
    return transact(db, "readwrite", function(files) {
      keys.forEach(function(key) {
        var raw = oldFile(key);
        var value = decode(raw);
        if (value != null) {
          files.put(value, key);
          moved[key] = raw;
        }
      });
    }).then(function() {
      // Only now, and only what is still the text that was copied: another tab
      // with the older build may have written the file again.
      Object.keys(moved).forEach(function(key) {
        if (oldFile(key) === moved[key]) {
          window.localStorage.removeItem(namespacedKey(key));
        }
      });
    }).then(null, function(err) {
      console.log("Codename One: files stay in localStorage for now: " + err);
    });
  }

  // The database, or null for a page that has none and keeps files in
  // localStorage. Once it opened it is never given up for localStorage: the
  // files in it would look deleted.
  function openFiles() {
    if (!filesDb) {
      filesDb = openDb().then(function(db) {
        filesDbWorked = true;
        return moveOldFiles(db).then(function() { return db; });
      }, function(err) {
        if (filesDbWorked) {
          filesDb = null;
          throw err;
        }
        console.log("Codename One: no IndexedDB, files are kept in localStorage: " + err);
        return null;
      });
    }
    return filesDb;
  }

  function withFiles(work) {
    var result = openFiles().then(function(db) {
      return Promise.resolve(db).then(work).then(null, function(err) {
        // The connection was closed under us, and nothing of the work was done.
        if (db && err && err.name === "InvalidStateError") {
          filesDb = null;
          return openFiles().then(work);
        }
        throw err;
      });
    });
    result.cn1Await = true;
    return result;
  }

  function readFileValue(db, key) {
    var raw = oldFile(key);
    if (raw != null || !db) {
      return Promise.resolve(decode(raw));
    }
    return transact(db, "readonly", function(files) { return files.get(key); })
        .then(function(value) { return value === undefined ? null : value; });
  }

  function writeFileValue(db, key, bytes, lastModified) {
    var info = { fileLength: bytes.length, lastModified: lastModified };
    if (!db) {
      setItemImpl(key, bytes);
      try { setItemImpl(key + INFO_SUFFIX, info); }
      catch (_e) { window.localStorage.removeItem(namespacedKey(key + INFO_SUFFIX)); }
      return true;
    }
    return transact(db, "readwrite", function(files) {
      files.put(bytes, key);
      files.put(info, key + INFO_SUFFIX);
    }).then(function() {
      dropOldFile(key);
      return true;
    });
  }

  function fileBytes(file) {
    if (typeof file.arrayBuffer === "function") {
      return file.arrayBuffer();
    }
    return new Promise(function(resolve, reject) {
      var reader = new FileReader();
      reader.onload = function() { resolve(reader.result); };
      reader.onerror = function() { reject(reader.error); };
      reader.readAsArrayBuffer(file);
    });
  }

  window.cn1FileStore = {
    hasFile: function(key) {
      return withFiles(function(db) {
        if (oldFile(key) != null) { return true; }
        return db ? transact(db, "readonly", function(files) { return files.count(key); })
            .then(function(n) { return n > 0; }) : false;
      });
    },
    readFile: function(key) {
      return withFiles(function(db) { return readFileValue(db, key); });
    },
    // The bytes and the length and time that describe them are one transaction.
    writeFile: function(key, bytes, lastModified) {
      return withFiles(function(db) { return writeFileValue(db, key, bytes, lastModified); });
    },
    // A picked file goes to the store without a detour through the worker.
    storePickedFile: function(key, file) {
      return withFiles(function(db) {
        return fileBytes(file).then(function(buffer) {
          return writeFileValue(db, key, new Uint8Array(buffer), Date.now());
        });
      });
    },
    // A directory is an entry with no content; HTML5Implementation names it.
    markDirectory: function(key) {
      return withFiles(function(db) {
        if (!db) { setItemImpl(key, ""); return true; }
        return transact(db, "readwrite", function(files) { files.put("", key); })
            .then(function() { return true; });
      });
    },
    removeFile: function(key) {
      return withFiles(function(db) {
        if (!db) { dropOldFile(key); return true; }
        return transact(db, "readwrite", function(files) {
          files["delete"](key);
          files["delete"](key + INFO_SUFFIX);
        }).then(function() { dropOldFile(key); return true; });
      });
    },
    renameFile: function(from, to) {
      var pairs = [[from, to], [from + INFO_SUFFIX, to + INFO_SUFFIX]];
      return withFiles(function(db) {
        if (!db) {
          pairs.forEach(function(pair) {
            var raw = oldFile(pair[0]);
            if (raw != null) { window.localStorage.setItem(namespacedKey(pair[1]), raw); }
          });
          dropOldFile(from);
          return true;
        }
        return transact(db, "readwrite", function(files) {
          pairs.forEach(function(pair) {
            var old = decode(oldFile(pair[0]));
            if (old != null) {
              files.put(old, pair[1]);
              files["delete"](pair[0]);
              return;
            }
            files.get(pair[0]).onsuccess = function(evt) {
              if (evt.target.result !== undefined) { files.put(evt.target.result, pair[1]); }
              else { files["delete"](pair[1]); }
              files["delete"](pair[0]);
            };
          });
        }).then(function() { dropOldFile(from); return true; });
      });
    },
    // One string, each key followed by a NUL: an array would cross to the worker
    // one element at a time.
    fileKeys: function() {
      return withFiles(function(db) {
        var stored = db ? transact(db, "readonly", function(files) { return files.getAllKeys(); })
            : Promise.resolve([]);
        return stored.then(function(keys) {
          var seen = {};
          return keys.concat(oldFileKeys()).filter(function(key) {
            if (seen["k" + key] || key.slice(-INFO_SUFFIX.length) === INFO_SUFFIX) { return false; }
            seen["k" + key] = true;
            return true;
          }).map(function(key) { return key + "\u0000"; }).join("");
        });
      });
    },
    // 0 for a file that is not there, as java.io.File answers.
    fileLength: function(key) {
      return withFiles(function(db) {
        return readFileValue(db, key + INFO_SUFFIX).then(function(info) {
          if (info && typeof info.fileLength === "number") { return info.fileLength; }
          // An older build could store a file and fail to store its length.
          return readFileValue(db, key).then(function(value) { return value ? value.length : 0; });
        });
      });
    },
    fileModified: function(key) {
      return withFiles(function(db) {
        return readFileValue(db, key + INFO_SUFFIX).then(function(info) {
          return info && typeof info.lastModified === "number" ? info.lastModified : 0;
        });
      });
    }
  };
})();
