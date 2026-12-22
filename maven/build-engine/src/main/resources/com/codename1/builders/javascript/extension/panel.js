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

// The guide panel: an extension page the guide's content script frames on the guided site.
// It shows the current step, takes typed values and files, and ends with a review where
// every collected value can be corrected before it is sent to the application.
(function() {
  'use strict';
  var ext = (typeof browser !== 'undefined' && browser.runtime) ? browser : chrome;
  var sessionId = new URLSearchParams(location.search).get('session');
  var MAX_FILE = 1024 * 1024;
  var state = null;
  var timers = {};
  // Pending typed edits, by field, so Next and Send never overtake the value they depend on.
  var pendingEdits = {};
  // The latest file selection per field; an older read finishing later must not overwrite it.
  var fileGeneration = {};
  // Files whose replacement failed to load. A failed choice is not "no choice": Send waits
  // until another file loads or the user keeps the previous one.
  var failedFiles = Object.create(null);
  var readsInFlight = 0;

  function $(id) {
    return document.getElementById(id);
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

  function act(action, extra) {
    var msg = { cn1: 'panel.action', session: sessionId, action: action };
    for (var k in extra || {}) {
      if (Object.prototype.hasOwnProperty.call(extra, k)) {
        msg[k] = extra[k];
      }
    }
    return ext.runtime.sendMessage(msg).then(function(snapshot) {
      if (snapshot && snapshot.error) {
        throw new Error(snapshot.error);
      }
      if (snapshot && snapshot.id) {
        render(snapshot);
      }
    });
  }

  // Value writes not yet acknowledged, and values the worker refused. Next and Send wait for the
  // first and refuse to go while any of the second remain, or Send could take an older value.
  var valueWrites = [];
  var unsaved = {};

  var writeGeneration = {};

  function saveValue(name, value) {
    // Keyed by write, not by value: A, B, A in flight must not let the first A's success clear
    // the last A's failure.
    var generation = (writeGeneration[name] || 0) + 1;
    writeGeneration[name] = generation;
    unsaved[name] = generation;
    var write = act('value', { name: name, value: value }).then(function() {
      if (unsaved[name] === generation) {
        delete unsaved[name];
      }
    }, function(err) {
      showError('The value of ' + name + ' was not saved (' + err.message + '). Change it to try again.');
    });
    valueWrites.push(write);
    write.then(function() {
      valueWrites.splice(valueWrites.indexOf(write), 1);
    });
    return write;
  }

  function showError(text) {
    var note = document.getElementById('cn1-error') || el('div', 'notice');
    note.id = 'cn1-error';
    note.textContent = text;
    document.body.appendChild(note);
  }

  function setValue(name, value, immediate) {
    clearTimeout(timers[name]);
    delete pendingEdits[name];
    if (immediate) {
      saveValue(name, value);
    } else {
      pendingEdits[name] = value;
      timers[name] = setTimeout(function() {
        delete pendingEdits[name];
        saveValue(name, value);
      }, 300);
    }
  }

  // Sends every typed edit still waiting for its timer; messages reach the worker in order.
  function flushEdits() {
    Object.keys(pendingEdits).forEach(function(name) {
      setValue(name, pendingEdits[name], true);
    });
  }

  function fieldLabel(f) {
    return f.label || f.name;
  }

  function textInput(f, value) {
    var input = el('input');
    input.type = 'text';
    input.name = f.name;
    input.value = value == null ? '' : value;
    input.setAttribute('aria-label', fieldLabel(f));
    input.addEventListener('input', function() {
      setValue(f.name, input.value, false);
    });
    input.addEventListener('change', function() {
      setValue(f.name, input.value, true);
    });
    return input;
  }

  function fileDrop(f, value) {
    var box = el('div', 'drop');
    box.tabIndex = 0;
    box.setAttribute('role', 'button');
    box.dataset.name = f.name;
    var picker = el('input');
    picker.type = 'file';
    picker.hidden = true;
    if (f.accept) {
      picker.accept = f.accept;
    }
    var size = value ? Math.floor(value.length * 3 / 4) : 0;
    box.appendChild(el('div', null, value != null ? '✓ File received (' + size + ' bytes). Drop another to replace it.'
        : (f.label || 'Drop the file here, or click to choose it.')));
    var status = el('div', 'small muted');
    box.appendChild(status);
    // A failed replacement is shown from failedFiles, so a render after it (another value saved)
    // keeps the message and the way out of it.
    var showFailure = function() {
      status.textContent = typeof failedFiles[f.name] === 'string' ? failedFiles[f.name]
          : 'The file could not be read. Choose it again.';
      if (value != null) {
        var keep = el('button', 'link', 'Keep the previous file');
        keep.type = 'button';
        keep.addEventListener('keydown', function(e) {
          // Enter and Space are the button's, not the drop box's file picker.
          e.stopPropagation();
        });
        keep.addEventListener('click', function(e) {
          e.stopPropagation();
          delete failedFiles[f.name];
          if (state) {
            render(state);
          }
        });
        status.appendChild(document.createTextNode(' '));
        status.appendChild(keep);
      }
    };
    if (failedFiles[f.name]) {
      showFailure();
    }
    var take = function(file) {
      if (!file) {
        return;
      }
      var generation = (fileGeneration[f.name] || 0) + 1;
      // A newer choice, even a refused one, supersedes a read still in flight.
      fileGeneration[f.name] = generation;
      if (file.size > MAX_FILE) {
        // Refused like a failed read: a Send waiting on a text write must not go out with the
        // previous file while the user is looking at this message.
        failedFiles[f.name] = 'That file is larger than 1 MB.';
        $('next').disabled = true;
        if (state) {
          render(state);
        }
        return;
      }
      var reader = new FileReader();
      readsInFlight++;
      $('next').disabled = true;
      var finish = function() {
        readsInFlight--;
      };
      reader.onload = function() {
        finish();
        if (fileGeneration[f.name] !== generation) {
          return;
        }
        var url = String(reader.result);
        delete failedFiles[f.name];
        setValue(f.name, url.substring(url.indexOf(',') + 1), true);
      };
      reader.onerror = function() {
        finish();
        if (fileGeneration[f.name] === generation) {
          failedFiles[f.name] = 'The file could not be read. Choose it again.';
          $('next').disabled = true;
          // Through a render, not this control: the panel may have been redrawn while the file
          // was read, and this one is no longer on screen.
          if (state) {
            render(state);
          }
        }
      };
      reader.readAsDataURL(file);
    };
    box.addEventListener('click', function() {
      picker.click();
    });
    box.addEventListener('keydown', function(e) {
      if (e.target !== box) {
        return;
      }
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        picker.click();
      }
    });
    picker.addEventListener('change', function() {
      take(picker.files[0]);
    });
    box.addEventListener('dragover', function(e) {
      e.preventDefault();
      box.classList.add('over');
    });
    box.addEventListener('dragleave', function() {
      box.classList.remove('over');
    });
    box.addEventListener('drop', function(e) {
      e.preventDefault();
      box.classList.remove('over');
      take(e.dataTransfer.files[0]);
    });
    box.appendChild(picker);
    return box;
  }

  function allFields(s) {
    var out = [];
    s.guide.steps.forEach(function(step) {
      (step.values || []).forEach(function(f) {
        out.push(f);
      });
    });
    return out;
  }

  var ended = false;

  function render(s) {
    // A reply already in flight when the guide ended must not bring it back.
    if (ended) {
      return;
    }
    var focused = document.activeElement && document.activeElement.name;
    var caret = focused ? document.activeElement.selectionStart : null;
    var typed = focused ? document.activeElement.value : null;
    state = s;
    var steps = s.guide.steps;
    $('guide-title').textContent = s.guide.title || 'Guide';
    $('step-count').textContent = s.review ? 'Review' : 'Step ' + (s.step + 1) + ' of ' + steps.length;
    $('progress-bar').style.width = (Math.min(s.step, steps.length) / steps.length * 100) + '%';
    var body = $('body');
    body.textContent = '';
    var next = $('next');
    $('back').disabled = s.step === 0;
    if (s.review) {
      body.appendChild(el('h2', null, 'Check before sending'));
      var fields = allFields(s);
      if (!fields.length) {
        body.appendChild(el('p', 'muted', 'All steps are done.'));
      } else {
        body.appendChild(el('p', 'muted', 'These values go to the application. Correct any that are wrong.'));
      }
      var ready = true;
      fields.forEach(function(f) {
        var row = el('div', 'field');
        row.appendChild(el('label', null, fieldLabel(f)));
        var v = s.values[f.name];
        if (f.kind === 'file') {
          row.appendChild(fileDrop(f, v));
        } else {
          row.appendChild(textInput(f, v));
        }
        // A chosen file is present even when empty; a text value must not be blank.
        if (f.kind === 'file' ? v == null || failedFiles[f.name] : (f.kind !== 'input' || f.required) && !(v && v.length)) {
          ready = false;
        }
        body.appendChild(row);
      });
      next.textContent = 'Send';
      next.disabled = !ready;
      next.dataset.action = 'send';
    } else {
      var step = steps[s.step];
      body.appendChild(el('h2', null, step.title));
      if (step.text) {
        body.appendChild(el('p', null, step.text));
      }
      if (!s.onPage && step.url) {
        body.appendChild(el('div', 'notice', 'This step happens on ' + step.url.replace(/\*+$/, '') + '. Go back to that page to continue.'));
      }
      (step.values || []).forEach(function(f) {
        var row = el('div', 'field');
        var v = s.values[f.name];
        if (f.kind === 'extract') {
          row.appendChild(el('label', null, fieldLabel(f)));
          var box = el('div', 'value');
          box.dataset.name = f.name;
          if (v) {
            box.appendChild(el('span', 'check', '✓'));
            box.appendChild(el('span', null, v));
          } else {
            box.appendChild(el('span', 'wait', 'Not found on the page yet'));
          }
          row.appendChild(box);
        } else if (f.kind === 'input') {
          row.appendChild(el('label', null, fieldLabel(f) + (f.required ? '' : ' (optional)')));
          row.appendChild(textInput(f, v));
        } else {
          row.appendChild(el('label', null, f.name));
          row.appendChild(fileDrop(f, v));
        }
        body.appendChild(row);
      });
      if (step.waitFor && !s.complete && s.onPage) {
        body.appendChild(el('div', 'small muted', 'This step finishes by itself once the page shows the result.'));
      }
      next.textContent = s.step === steps.length - 1 ? 'Review' : 'Next';
      next.disabled = !(s.manual || s.complete);
      next.dataset.action = 'next';
    }
    if (focused) {
      // Compared by property, not interpolated into a selector: a name may hold a quote.
      var again = null;
      var boxes = body.querySelectorAll('input');
      for (var b = 0; b < boxes.length; b++) {
        if (boxes[b].name === focused) {
          again = boxes[b];
          break;
        }
      }
      if (again) {
        // Keep what is in the box only when it is the user's draft, still waiting to be sent
        // or not yet saved; otherwise show the stored value, which is what Send would release.
        var draft = Object.prototype.hasOwnProperty.call(pendingEdits, focused)
            || Object.prototype.hasOwnProperty.call(unsaved, focused);
        if (draft) {
          again.value = typed;
        }
        again.focus();
        if (caret != null) {
          again.setSelectionRange(caret, caret);
        }
      }
    }
  }

  function finished(text) {
    ended = true;
    $('body').textContent = '';
    $('body').appendChild(el('p', 'muted', text));
    $('next').disabled = true;
    $('back').disabled = true;
    $('cancel').disabled = true;
  }

  // One navigation at a time, bound to the step the user is looking at: a double click must not
  // carry the guide past a step whose instructions were never shown.
  var navigating = false;

  function navigate(action) {
    if (navigating || readsInFlight > 0) {
      return;
    }
    navigating = true;
    var step = state ? state.step : -1;
    flushEdits();
    Promise.all(valueWrites.slice()).then(function() {
      // Input stays live while the writes settle, so look again at what is outstanding now.
      if (readsInFlight > 0 || Object.keys(pendingEdits).length || valueWrites.length) {
        showError('A value changed while this was being sent, so nothing was sent. Try again.');
        return null;
      }
      if (Object.keys(unsaved).length) {
        showError('A value was not saved yet, so nothing was sent. Change it to try again.');
        return null;
      }
      // A replacement that failed while this waited: the stored file is not what the user chose.
      if (Object.keys(failedFiles).length) {
        showError('A file could not be read, so nothing was sent. Choose it again or keep the previous one.');
        return null;
      }
      return act(action, { step: step, revision: state ? state.revision : 0 }).catch(function(err) {
        showError('That did not work: ' + err.message);
      });
    }).then(function() {
      navigating = false;
    });
  }

  $('next').addEventListener('click', function() {
    navigate($('next').dataset.action || 'next');
  });
  $('back').addEventListener('click', function() {
    navigate('back');
  });
  $('cancel').addEventListener('click', function() {
    act('cancel');
  });

  ext.runtime.onMessage.addListener(function(request) {
    if (request && request.cn1 === 'guide.state' && request.state && request.state.id === sessionId) {
      render(request.state);
    } else if (request && request.cn1 === 'guide.end' && request.session === sessionId) {
      finished('This guide has ended.');
    }
    return false;
  });

  // Only an answer that the session is gone ends the panel. An error reply or a failed send is
  // shown as recoverable: a broadcast that follows still renders the guide.
  function load() {
    ext.runtime.sendMessage({ cn1: 'panel.state', session: sessionId }).then(function(s) {
      if (s && s.id) {
        render(s);
      } else if (s && s.error) {
        loadError(s.error);
      } else {
        finished('This guide is no longer running.');
      }
    }, function(err) {
      loadError(err);
    });
  }
  load();

  // Nothing else may ask again (at Review the guide tab stops reporting), so the user can.
  function loadError(err) {
    if (ended || state) {
      return;
    }
    var body = $('body');
    body.textContent = 'The guide could not be loaded (' + (err && err.message || err) + '). ';
    var retry = el('button', 'link', 'Try again');
    retry.type = 'button';
    retry.addEventListener('click', function() {
      body.textContent = 'Loading...';
      load();
    });
    body.appendChild(retry);
  }
})();
