#!/usr/bin/env node
//
// Regression gate: the JavaScript port's Log.print binding sends each Log level
// to the browser console method of the same severity.
//
// Every level from DEBUG up went to console.error, so an application's routine
// Log.p("Showing file dialog") appeared in the browser console as an error,
// and anything watching the console for errors reported a healthy page as a
// failing one.
//
// Usage: node scripts/test-javascript-log-levels.mjs

import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const portSource = readFileSync(join(here, '..', 'Ports', 'JavaScriptPort', 'src', 'main', 'webapp', 'port.js'), 'utf8');

let failures = 0;
function check(ok, message) {
  if (ok) {
    console.log('  ok   ' + message);
  } else {
    failures++;
    console.log('  FAIL ' + message);
  }
}

function extractCall(fn, label) {
  const marker = portSource.indexOf(fn + '("' + label + '"');
  if (marker < 0) {
    return null;
  }
  let depth = 0;
  for (let i = marker; i < portSource.length; i++) {
    const c = portSource[i];
    if (c === '(') depth++;
    if (c === ')' && --depth === 0) {
      return portSource.slice(marker, i + 1);
    }
  }
  return null;
}

const binding = extractCall('bindCiFallback', 'Log.print');
check(binding != null, 'port.js binds Log.print');
if (binding != null) {
  let print = null;
  const calls = [];
  const consoleStub = {};
  for (const m of ['log', 'info', 'warn', 'error', 'debug']) {
    consoleStub[m] = (text) => calls.push(m + ':' + text);
  }
  vm.runInNewContext(binding, {
    bindCiFallback(label, names, f) { print = f; },
    jvm: { toNativeString(v) { return v; } },
    global: { console: consoleStub },
    __cn1PortDiagEnabled() { return false; },
  });
  const say = (text, level) => {
    calls.length = 0;
    const it = print(null, text, level);
    while (!it.next().done) { /* drain the generator */ }
    return calls.join(',');
  };
  // Codename One's levels: DEBUG=1, INFO=2, WARNING=3, ERROR=4; 0 is untagged
  const debug = say('Showing file dialog', 1);
  check(/^(log|debug|info):/.test(debug), 'DEBUG is not an error (got ' + debug + ')');
  const info = say('started', 2);
  check(/^(log|info):/.test(info), 'INFO is not an error (got ' + info + ')');
  const warning = say('slow', 3);
  check(warning === 'warn:slow', 'WARNING is a warning (got ' + warning + ')');
  const error = say('broken', 4);
  check(error === 'error:broken', 'ERROR is an error (got ' + error + ')');
  check(say('trace', 0) === '', 'untagged output stays quiet without the diagnostic switch');
}

if (failures) {
  console.log(failures + ' failure(s)');
  process.exit(1);
}
console.log('all passed');
