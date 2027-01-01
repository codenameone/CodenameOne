// Host-side dispatch regression: cancellation must occur before the worker hop.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const source = fs.readFileSync(new URL('../vm/ByteCodeTranslator/src/javascript/browser_bridge.js', import.meta.url), 'utf8');
function extract(name) {
  const start = source.indexOf('  function ' + name + '(');
  assert.ok(start >= 0);
  const end = source.indexOf('\n  function ', start + 1);
  return source.slice(start, end < 0 ? source.length : end);
}
const messages = [];
const context = {
  workerCallbackProxies: {},
  fieldSwitch: null,
  global: { __parparWorker: { postMessage: message => messages.push(message) } },
  serializeEventForWorker: event => ({ type: event.type, defaultPrevented: event.defaultPrevented }),
  diag() {}
};
vm.createContext(context);
vm.runInContext(extract('nativeSelectionElement') + '\n' + extract('nativeTextOwnsKey') + '\n' + extract('makeWorkerCallback'), context);
const callback = context.makeWorkerCallback(1);
function node(attributes, parentNode = null) {
  return { parentNode, getAttribute: name => attributes[name] || null, id: attributes.id };
}
function event(type, target, currentTarget = {}) {
  return { type, target, currentTarget, defaultPrevented: false,
    preventDefault() { this.defaultPrevented = true; }, stopPropagation() {} };
}
const canvas = node({ id: 'codenameone-canvas', 'data-cn1-text-selection': 'true' });
callback(event('contextmenu', canvas));
assert.equal(messages.pop().args[0].defaultPrevented, true, 'cancel canvas menu before posting to worker');
const plainCanvas = node({ id: 'codenameone-canvas' });
callback(event('contextmenu', plainCanvas));
assert.equal(messages.pop().args[0].defaultPrevented, false, 'no selection: preserve the browser menu');
const text = node({ 'data-cn1-native-selection': 'true' });
text.tagName = 'TEXTAREA';
for (const type of ['mousemove', 'pointermove']) {
  callback(Object.assign(event(type, text), {buttons: 0}));
  assert.equal(messages.pop().args[0].type, type, type + ' reaches framework hover without a pressed button');
  for (const state of [{buttons: 1}, {buttons: 0, __cn1NativeTextGesture: true}]) {
    callback(Object.assign(event(type, text), state));
    assert.equal(messages.length, 0, type + ' stays browser-owned during a selection gesture');
  }
}
for (const type of ['pointerdown', 'mousedown', 'touchstart', 'keydown', 'keyup', 'keypress', 'contextmenu', 'copy', 'cut', 'paste']) {
  const e = event(type, text);
  callback(e);
  assert.equal(e.defaultPrevented, false, type + ' remains browser-native');
  assert.equal(messages.length, 0, type + ' does not also start a CN1 action');
}
for (const type of ['input', 'focus', 'blur', 'keydown']) {
  callback(event(type, text, text));
  assert.equal(messages.pop().args[0].type, type, 'editor lifecycle still reaches the worker');
}
context.global.getSelection = () => ({ isCollapsed: false, anchorNode: { parentNode: text } });
callback(event('copy', {}));
assert.equal(messages.length, 0, 'a DOM selection cannot be overwritten by stale CN1 clipboard text');
callback(event('pointerdown', canvas));
assert.equal(messages.pop().args[0].type, 'pointerdown', 'canvas controls retain their pointer path');
for (const key of ['Escape', 'F2']) {
  for (const type of ['keydown', 'keyup']) {
    callback(Object.assign(event(type, text), { key }));
    assert.equal(messages.pop().args[0].type, type, key + ' reaches form key handlers');
  }
}
for (const [key, modifiers, owns] of [['s', { ctrlKey: true }, false], ['c', { metaKey: true }, true],
    ['k', {ctrlKey: true, altKey: true, getModifierState: () => false}, false],
    ['c', {ctrlKey: true, altKey: true, getModifierState: () => false}, false],
    ['@', {ctrlKey: true, altKey: true, getModifierState: key => key === 'AltGraph'}, true],
    ['k', {ctrlKey: true, altKey: true}, false],
    ['ArrowLeft', { ctrlKey: true }, true], ['a', {}, true], ['Dead', { isComposing: true }, true], ['Dead', {keyCode: 222}, true]]) {
  callback(Object.assign(event('keydown', text), { key }, modifiers));
  assert.equal(messages.length, owns ? 0 : 1, key + ' keeps the appropriate keyboard owner');
  messages.length = 0;
}
for (const state of ['readOnly', 'disabled']) {
  text[state] = true;
  for (const [key, modifiers, owns] of [['k', {}, false], ['Enter', {}, false], ['Backspace', {}, false],
      ['Dead', {keyCode: 222}, false], ['Delete', {}, false], ['ArrowLeft', {}, true], ['Tab', {}, true], ['c', {ctrlKey: true}, true],
      ['a', {metaKey: true}, true], ['v', {ctrlKey: true}, false], ['z', {metaKey: true}, false],
      ['@', {ctrlKey: true, altKey: true, getModifierState: () => true}, false]]) {
    for (const type of ['keydown', 'keyup', 'keypress']) {
      callback(Object.assign(event(type, text), {key}, modifiers));
      assert.equal(messages.length, owns ? 0 : 1, state + ' ' + key + ' retains the appropriate keyboard owner');
      messages.length = 0;
    }
  }
  text[state] = false;
}
for (const readOnly of [false, true]) {
  text.readOnly = readOnly;
  for (const [modifiers, owns] of [[{ctrlKey: true}, true], [{shiftKey: true}, !readOnly],
      [{}, false], [{ctrlKey: true, altKey: true}, false], [{shiftKey: true, altKey: true}, false],
      [{shiftKey: true, metaKey: true}, false]]) {
    for (const keyInfo of [{key: 'Insert'}, {keyCode: 45}]) {
      for (const type of ['keydown', 'keyup', 'keypress']) {
        const e = Object.assign(event(type, text), keyInfo, modifiers);
        callback(e);
        assert.equal(messages.length, owns ? 0 : 1, 'Insert clipboard shortcut has one keyboard owner');
        assert.equal(e.defaultPrevented, false, 'native clipboard default action is preserved');
        messages.length = 0;
      }
    }
  }
}
text.readOnly = false;
for (const type of ['keydown', 'keyup', 'keypress']) {
  const dead = Object.assign(event(type, text), {key: 'Dead', keyCode: 222, isComposing: false});
  callback(dead);
  assert.equal(messages.length, 0, 'non-composing dead keys remain native-owned');
  assert.equal(dead.defaultPrevented, false, 'dead-key composition keeps its browser default');
}
const listeners = {}, relayed = [];
const doc = { addEventListener(type, listener) { const before = listeners[type]; listeners[type] = before ? e => { before(e); listener(e); } : listener; },
  getElementById() { return canvas; }, activeElement: null };
context.global.document = doc;
context.global.Touch = function(data) { Object.assign(this, data); };
context.global.WheelEvent = function(type, data) { Object.assign(this, data, { type, target: canvas }); };
context.global.TouchEvent = function(type, data) { Object.assign(this, data, { type, target: canvas }); };
canvas.dispatchEvent = e => { relayed.push(e.type); listeners[e.type](e); };
vm.runInContext('function installTextSelection() {}\n' + extract('installNativeTextInteractions'), context);
context.installNativeTextInteractions();
text.tagName = 'TEXTAREA';
text.addEventListener = canvas.addEventListener = () => {};
const tab = Object.assign(event('keydown', text), { key: 'Tab' });
listeners.keydown(tab);
const leaving = Object.assign(event('keydown', tab.target), {key: 'Tab', __cn1BrowserTab: true});
listeners.keydown(leaving);
assert.equal(leaving.defaultPrevented, false, 'a Tab that leaves the app stays with the browser');
assert.equal(tab.defaultPrevented, true, 'cancel native Tab synchronously so CN1 chooses the next field');
const singleLine = node({'data-cn1-native-selection': 'true', 'data-cn1-single-line': 'true'});
singleLine.tagName = 'INPUT';
let enterBlurCount = 0;
singleLine.blur = () => enterBlurCount++;
for (const readOnly of [true, false]) {
  singleLine.readOnly = readOnly;
  const enter = Object.assign(event('keydown', singleLine), {key: 'Enter'});
  listeners.keydown(enter);
  assert.equal(enter.defaultPrevented, !readOnly, 'only an editable single-line input consumes Enter');
  assert.equal(enterBlurCount, readOnly ? 0 : 1, 'readonly Enter keeps browser focus for the app handler');
}

function touch(type, y, touches = true, x = 20) {
  const point = { identifier: 1, clientX: x, clientY: y };
  const e = Object.assign(event(type, text), { touches: touches ? [point] : [], changedTouches: [point] });
  listeners[type](e);
  return e;
}
const mobileLine = node({'data-cn1-native-selection': 'true', 'data-cn1-single-line': 'true', 'data-cn1-enter-next': 'true'});
mobileLine.tagName = 'INPUT';
const nextEvents = [];
context.global.Event = function(type) { this.type = type; };
mobileLine.dispatchEvent = e => nextEvents.push(e.type);
mobileLine.blur = () => assert.fail('mobile completion must wait for worker traversal');
listeners.keydown(Object.assign(event('keydown', mobileLine), {key: 'Enter'}));
assert.deepEqual(nextEvents, ['cn1-next']);
listeners.keydown(Object.assign(event('keydown', mobileLine), {key: 'Enter', isComposing: true}));
assert.deepEqual(nextEvents, ['cn1-next'], 'IME confirmation cannot advance focus');

const otherRun = node({'data-cn1-native-selection': 'true'});
text.tagName = 'SPAN';
for (const focusEnd of [false, true]) {
  context.global.getSelection = () => ({isCollapsed: false,
    anchorNode: {parentNode: focusEnd ? otherRun : text}, focusNode: {parentNode: focusEnd ? text : otherRun}});
  touch('touchstart', 100);
  assert.equal(touch('touchmove', 70).defaultPrevented, true);
  touch('touchend', 70, false);
  assert.deepEqual(relayed, ['touchstart', 'touchmove', 'touchend'], 'a swipe over selected text that is only read scrolls the page');
  relayed.length = 0;
}
context.global.getSelection = () => null;
text.tagName = 'TEXTAREA';
touch('touchstart', 100);
assert.equal(touch('touchmove', 80).defaultPrevented, true);
touch('touchend', 80, false);
assert.deepEqual(relayed, ['touchstart', 'touchmove', 'touchend'], 'a swipe relays one complete canvas gesture');
relayed.length = 0;
touch('touchstart', 100);
assert.equal(touch('touchmove', 100, true, 70).defaultPrevented, true);
touch('touchend', 100, false, 70);
assert.deepEqual(relayed, ['touchstart', 'touchmove', 'touchend'], 'horizontal swipes also reach the canvas');
relayed.length = 0;
for (const modifier of ['ctrlKey', 'metaKey']) {
  const zoom = Object.assign(event('wheel', text), { [modifier]: true });
  listeners.wheel(zoom);
  assert.equal(zoom.defaultPrevented, false, 'modified wheel keeps browser zoom');
  assert.deepEqual(relayed, []);
}
listeners.wheel(Object.assign(event('wheel', text), { deltaY: 100 }));
assert.deepEqual(relayed, ['wheel'], 'ordinary scrolling still reaches CN1');
relayed.length = 0;
doc.activeElement = text;
text.selectionStart = 0;
text.selectionEnd = 4;
touch('touchstart', 100);
touch('touchmove', 80);
touch('touchend', 80, false);
assert.deepEqual(relayed, [], 'selection handles stay native');
console.log('PASS native text event ownership and synchronous context-menu cancellation');

// A second finger transfers the entire gesture to the canvas, including when
// it lands outside the native text. Canvas relays must not recurse or duplicate
// the original event's worker delivery.
for (const tag of ['SPAN', 'TEXTAREA']) {
  for (const secondTarget of [text, canvas]) {
    text.tagName = tag;
    relayed.length = 0;
    const first = {identifier: 1, target: text, clientX: 20, clientY: 100};
    const second = {identifier: 2, target: secondTarget, clientX: 60, clientY: 100};
    function send(type, target, points, changed) {
      const e = Object.assign(event(type, target), {touches: points, changedTouches: changed});
      listeners[type](e);
      if (points.length > 1 || type !== 'touchstart') {
        assert.equal(e.defaultPrevented, true, 'forwarded pinch suppresses native default');
        callback(e);
        assert.equal(messages.length, 0, 'original pinch event is not also sent to worker');
      }
    }
    send('touchstart', text, [first], [first]);
    send('touchstart', secondTarget, [first, second], [second]);
    send('touchmove', secondTarget, [first, second], [second]);
    send('touchend', secondTarget, [first], [second]);
    send('touchmove', text, [first], [first]);
    send('touchcancel', text, [], [first]);
    assert.deepEqual(relayed, ['touchstart', 'touchmove', 'touchend', 'touchmove', 'touchcancel']);
  }
}
relayed.length = 0;
touch('touchstart', 100);
touch('touchend', 100, false);
assert.deepEqual(relayed, [], 'a later single touch returns to native selection');
console.log('PASS native text multi-touch relays once across mixed targets and releases ownership');

// Exercise the real JSO bridge, including focus suppression before the worker's
// semantic snapshot can overwrite a newly focused native editor.
let bridge;
Object.assign(context, {
  hostBridge: { register(name, handler) { bridge = handler; } },
  resolveHostRef: ref => ref,
  mapHostArgs: args => args,
  hostResult: value => value,
  noteDrawTarget() {},
  isCanvasLike: () => false
});
const bridgeStart = source.indexOf("  hostBridge.register('__cn1_jso_bridge__',");
const bridgeEnd = source.indexOf('\n  });', bridgeStart) + '\n  });'.length;
vm.runInContext(source.slice(bridgeStart, bridgeEnd), context);
let focusCalls = 0;
const semanticTarget = { tagName: 'DIV', closest: selector => selector === '#cn1-accessibility-tree', focus() { focusCalls++; } };
for (const [tagName, readOnly, disabled, shouldFocus] of [
  ['INPUT', false, false, false], ['TEXTAREA', false, false, false],
  ['INPUT', true, false, true], ['TEXTAREA', true, false, true],
  ['TEXTAREA', false, true, true], ['SPAN', false, false, true]
]) {
  Object.assign(text, { tagName, readOnly, disabled });
  doc.activeElement = text;
  focusCalls = 0;
  bridge({ kind: 'method', member: 'focus', receiver: semanticTarget });
  assert.equal(focusCalls, shouldFocus ? 1 : 0, `${tagName} readonly=${readOnly} disabled=${disabled} focus handoff`);
}
console.log('PASS semantic focus protection only applies to editable native controls');

// The worker moved the focus, so it must not hear of that as if the user had: after a quick
// second Tab the late answer took the focus back.
{
  doc.activeElement = null;
  messages.length = 0;
  const button = { tagName: 'DIV', getAttribute: () => null, closest: selector => selector === '#cn1-accessibility-tree',
    focus() { callback(event('focus', button, button)); } };
  bridge({ kind: 'method', member: 'focus', receiver: button });
  assert.equal(messages.length, 0, 'focus given by the worker is not reported back to it');
  button.focus();
  assert.equal(messages.pop().args[0].type, 'focus', 'focus moved by the user or a screen reader is');
}
console.log('PASS focus given by the worker is not echoed');

// A browser selection owns its entire gesture even after leaving the glyphs.
for (const prefix of ['mouse', 'pointer']) {
  for (const [suffix, target] of [['down', text], ['move', canvas], ['up', canvas]]) {
    const e = Object.assign(event(prefix + suffix, target), {pointerId: 7, pointerType: 'mouse'});
    listeners[e.type](e); callback(e);
    assert.equal(messages.length, 0, e.type + ' stays native across the canvas boundary');
  }
  const fresh = Object.assign(event(prefix + 'down', canvas), {pointerId: 7, pointerType: 'mouse'});
  listeners[fresh.type](fresh); callback(fresh);
  assert.equal(messages.pop().args[0].type, fresh.type, 'the next canvas gesture starts normally');
}
console.log('PASS native selection owns move and release beyond the text hit region');

// A Tab that leaves the app is not held back, whichever way it leaves.
{
  const tab = more => { const e = Object.assign(event('keydown', canvas), { key: 'Tab' }, more); listeners.keydown(e); return e.defaultPrevented; };
  canvas.tagName = 'CANVAS';
  assert.equal(tab({}), true, 'Tab on the canvas is for the app');
  assert.equal(tab({ __cn1BrowserTab: true }), false, 'unless it was at the end of it');
  listeners.keydown(Object.assign(event('keydown', canvas), { key: 'Escape' }));
  assert.equal(context.tabReleased, true);
  assert.equal(tab({}), false, 'or after Escape');
  assert.equal(tab({}), true, 'which counts once');
}
console.log('PASS Tab leaves the app');

const down = event('mousedown', text), up = event('mouseup', canvas);
listeners.mousedown(down); callback(down); listeners.mouseup(up); callback(up);
const nativeClick = Object.assign(event('click', canvas), {detail: 1});
listeners.click(nativeClick); callback(nativeClick);
assert.equal(messages.length, 0, 'the terminating mouse click stays native');
const semanticClick = Object.assign(event('click', canvas), {detail: 0});
listeners.click(semanticClick); callback(semanticClick);
assert.equal(messages.pop().args[0].type, 'click', 'keyboard and semantic activation are not mouse gesture continuations');

// Keys typed between leaving one text field and the opening of the next one.
{
  const windowListeners = {}, typed = [], timers = [];
  function element(id, className) {
    const el = { id, tagName: className ? 'INPUT' : 'CANVAS', value: '', selectionStart: 0, selectionEnd: 0,
      classList: { contains: name => (className || '').split(' ').includes(name) }, getAttribute: () => null,
      focus() { page.activeElement = el; }, blur() { page.activeElement = null; },
      dispatchEvent(e) { e.target = el; if (windowListeners[e.type]) windowListeners[e.type](e); typed.push((id || 'editor') + ' ' + e.type + ' ' + (e.key || ''));
        return !e.defaultPrevented; } };
    return el;
  }
  const semantic = { on: null, within: element('button'), getAttribute: () => semantic.on,
    contains: el => el === semantic.within || semantic.actions.includes(el), actions: [], querySelectorAll: () => semantic.actions,
    querySelector: () => semantic.only, parentNode: { insertBefore(el, before) { semantic.exitBefore = before; } } };
  const page = { activeElement: null, body: { id: 'body' }, getElementById: id => id === 'cn1-accessibility-tree' ? semantic : id === 'cn1-tab-exit' ? null : screen,
    createElement: () => Object.assign(element('exit'), { style: {}, setAttribute() {} }),
    execCommand(command, ui, value) { typed.push(command + ' ' + (value || '')); } };
  const screen = element('codenameone-canvas'), editor = element('', 'cn1-edit-string');
  class InputEvent {
    constructor(type, init) {
      Object.assign(this, { key: undefined, code: undefined, button: 0, pointerType: 'mouse', altKey: false, ctrlKey: false,
        metaKey: false, shiftKey: false }, init, { type, defaultPrevented: false, stopped: false, __cn1Replayed: false });
    }
    preventDefault() { this.defaultPrevented = true; }
    stopImmediatePropagation() { this.stopped = true; }
  }
  const answers = {};
  const fields = { fieldSwitch: null, beforeActions: null, tabReleased: false, nativeSelectionElement: () => null, resolveHostRef: value => value,
    hostBridge: { register(name, fn) { answers[name] = fn; } },
    global: { document: page, KeyboardEvent: InputEvent, Event: InputEvent, navigator: { platform: 'MacIntel' }, clearTimeout() {},
      setTimeout(fn) { timers.push(fn); return timers.length; }, addEventListener(type, fn) { windowListeners[type] = fn; } } };
  vm.createContext(fields);
  vm.runInContext(['numberText', 'isFieldEditor', 'beginFieldSwitch', 'isCommandKey', 'belongsToNextField', 'holdForNextField', 'takeKeeperText', 'holdText',
    'frameworkOwnsTab', 'browserTakesTab', 'installFieldSwitch', 'typeInto', 'replayForNextField', 'endFieldSwitch'].map(extract).join('\n'), fields);
  fields.installFieldSwitch();
  const send = (type, target, data) => {
    const e = new InputEvent(type, Object.assign({ target }, data));
    windowListeners[type](e);
    return e;
  };
  const switched = value => { typed.length = 0; answers.__cn1_field_switched__(value); return typed.join(); };

  // Where the framework moves the focus, the browser must not move it as well.
  for (const on of [null, 'inside']) {
    semantic.on = on;
    for (const target of [screen, page.body, semantic.within]) {
      const tab = send('keydown', target, { key: 'Tab', code: 'Tab' });
      assert.equal(tab.defaultPrevented, on === 'inside', 'one step for each Tab');
      assert.equal(tab.stopped, false, 'the worker hears of it');
    }
    assert.equal(send('keydown', { id: 'outside' }, { key: 'Tab', code: 'Tab' }).defaultPrevented, false, 'a page around the app keeps its Tab');
    assert.equal(send('keydown', screen, { key: 'Tab', code: 'Tab', ctrlKey: true }).defaultPrevented, false, 'and the browser its shortcuts');
  }
  // At the ends the browser goes on from the edge of the app, or a keyboard could never leave it.
  const tabFrom = (order, target, shiftKey) => {
    semantic.on = order;
    page.activeElement = target;
    semantic.exitBefore = null;
    const e = send('keydown', target, { key: 'Tab', code: 'Tab', shiftKey });
    return [e.__cn1BrowserTab ? 'browser' : 'framework', page.activeElement.id, e.defaultPrevented].join();
  };
  assert.equal(tabFrom('last', semantic.within, false), 'browser,cn1-tab-exit,false');
  assert.equal(semantic.exitBefore, screen, 'after the app');
  assert.equal(tabFrom('last', semantic.within, true), 'framework,button,true');
  assert.equal(tabFrom('first', semantic.within, true), 'browser,cn1-tab-exit,false');
  assert.equal(semantic.exitBefore, semantic, 'before the app');
  assert.equal(tabFrom('first', semantic.within, false), 'framework,button,true');
  assert.equal(tabFrom('last', editor, false), 'browser,cn1-tab-exit,false', 'from a text field as well');
  assert.equal(typed.pop(), 'editor cn1-leave ', 'whose text is finished');
  assert.equal(editor.tabIndex, -1, 'to which this Tab does not come back');
  timers.pop()();
  assert.equal(editor.tabIndex, 0, 'and the next one may');
  semantic.only = element('only');
  assert.equal(tabFrom('only', page.body, false), 'browser,only,true', 'the only component is reached');
  assert.equal(tabFrom('only', semantic.within, false), 'browser,cn1-tab-exit,false', 'and left');
  // The buttons for further actions come after the components.
  semantic.actions = [element('delete'), element('archive')];
  assert.equal(tabFrom('last', semantic.within, false), 'browser,delete,true');
  assert.equal(tabFrom('last', semantic.actions[0], false), 'browser,delete,false');
  assert.equal(tabFrom('last', semantic.actions[1], true), 'browser,archive,false');
  assert.equal(tabFrom('last', semantic.actions[0], true), 'browser,button,true', 'back to where they were entered from');
  assert.equal(tabFrom('last', semantic.actions[1], false), 'browser,cn1-tab-exit,false');
  assert.equal(tabFrom('last', semantic.actions[0], true), 'browser,delete,false', 'the browser knows when they were entered from outside');
  semantic.actions = [];
  // Escape and then Tab leaves from anywhere, also where a component takes every Tab.
  fields.tabReleased = true;
  assert.equal(tabFrom('inside', semantic.within, false), 'browser,cn1-tab-exit,false');
  assert.equal(tabFrom('inside', screen, true), 'browser,cn1-tab-exit,false');
  fields.tabReleased = false;
  assert.equal(tabFrom('inside', semantic.within, false), 'framework,button,true');
  page.activeElement = null;
  semantic.on = null;

  editor.focus();
  assert.equal(send('pointerdown', screen).stopped, false, 'the click itself goes through');
  assert.equal(page.activeElement, null, 'the field that was left has no keyboard');
  assert.equal(send('pointerup', screen).stopped, false, 'and so does its release');
  assert.equal(send('keydown', screen, { key: 'a', code: 'KeyA' }).stopped, true, 'a key waits for the next field');
  assert.equal(send('keydown', screen, { key: 'c', code: 'KeyC', metaKey: true }).stopped, false, 'a shortcut does not');
  assert.equal(switched(editor), 'editor keydown a,insertText a', 'the waiting key is typed into the next field');
  assert.equal(page.activeElement, editor);
  assert.equal(switched(editor), '', 'a late answer changes nothing');

  assert.equal(send('keydown', editor, { key: 'Tab', code: 'Tab' }).defaultPrevented, true, 'the browser does not move the focus');
  for (const key of ['b', 'Tab', 'c']) send('keydown', screen, { key, code: key });
  assert.equal(switched(editor), 'editor keydown b,insertText b,editor keydown Tab', 'a second Tab leaves the field again');
  assert.equal(switched(null), 'codenameone-canvas keydown c,codenameone-canvas keypress c', 'without a field the form gets the key');

  editor.focus();
  send('pointerdown', screen, { button: 2 });
  assert.equal(page.activeElement, editor, 'a right click holds nothing');
  for (const [type, target] of [['pointerup', page], ['pointercancel', screen]]) {
    editor.focus();
    send('pointerdown', screen);
    send(type, target);
    assert.equal(send('keydown', screen, { key: 'd', code: 'KeyD' }).stopped, false, type + ' the worker does not hear of ends the wait');
  }
  editor.focus();
  send('pointerdown', screen);
  timers.at(-1)();
  assert.equal(send('pointerdown', screen).stopped, false, 'a missing answer does not block the page for good');
  console.log('PASS keys typed while a text field is left reach the next one');
}

// Which component a posted message belongs to.
vm.runInContext(extract('belongsToPage'), context);
const appWindow = { opener: null };
appWindow.parent = appWindow;
const pageWindow = { parent: appWindow }, otherPage = { parent: appWindow };
const nested = { parent: { parent: pageWindow } };
const popup = opener => { const win = { opener }; win.parent = win; return win; };
for (const [source, expected, what] of [
  [pageWindow, true, 'the page'],
  [nested, true, 'a frame in a frame of the page'],
  [popup(pageWindow), true, 'a window the page opened'],
  [popup(nested), true, 'a window a frame of the page opened'],
  [otherPage, false, 'the page of another component'],
  [appWindow, false, 'the application'],
  [popup(appWindow), false, 'a window the application opened'],
  [{ parent: null, opener: null }, false, 'a closed window']
]) {
  assert.equal(context.belongsToPage(source, pageWindow), expected, what);
}
const circle = popup(null);
circle.opener = popup(circle);
assert.equal(context.belongsToPage(circle, pageWindow), false, 'windows that opened each other');
