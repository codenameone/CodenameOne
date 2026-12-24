#!/usr/bin/env node
//
// Regression gate for what port.js does to a style: its units, and its fonts' height.
//
// ensureJavaByteArray4 is what every Style.setMarginUnit / setPaddingUnit call goes through.
// Both methods take varargs: setMarginUnit(Style.UNIT_TYPE_DIPS) arrives as a
// byte[1], and Style gives that one unit to all four sides. The port padded the
// array with zeros instead, and zero is UNIT_TYPE_PIXELS, so the bottom, left
// and right margins of such a style were read as pixels: a gap of 2 millimetres
// came out 2 pixels wide, in the browser only.
//
// Usage: node scripts/test-javascript-style-units.mjs

import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const source = readFileSync(join(here, '..', 'Ports', 'JavaScriptPort', 'src', 'main', 'webapp', 'port.js'), 'utf8');
const start = source.indexOf('function ensureJavaByteArray4(');
const end = source.indexOf('\n}\n', start);
if (start < 0 || end < 0) {
  console.log('FAIL: port.js no longer has ensureJavaByteArray4; point this test at what replaced it');
  process.exit(1);
}

function javaArray(...values) {
  const a = values.slice();
  a.__array = true;
  return a;
}
const jvm = { newArray: (length) => javaArray(...new Array(length).fill(0)) };
const four = vm.runInNewContext('(' + source.slice(start, end + 2) + ')', { jvm });

let failures = 0;
function check(name, value, expected) {
  const got = Array.from(four(value)).join(',');
  const ok = got === expected;
  if (!ok) {
    failures++;
  }
  console.log((ok ? '  ok   ' : '  FAIL ') + name + ': ' + got + (ok ? '' : ', expected ' + expected));
}

check('one unit is every side\'s', javaArray(1), '1,1,1,1');
check('a short array gives its first unit to every side', javaArray(2, 1), '2,2,2,2');
check('four units stay as they are', javaArray(0, 1, 2, 3), '0,1,2,3');
check('no units are pixels', null, '0,0,0,0');
check('a bare number is every side\'s', 1, '1,1,1,1');
const own = javaArray(0, 1, 2, 3);
if (four(own) !== own) {
  failures++;
  console.log('  FAIL an array of four was copied');
}

// port.js loads before the application's classes, which define a function only where the name is
// free. A binding of determineFontHeight therefore replaces it, and one did: every font was as tall
// as its size, not 1.2 times that, and the bottom of a "g" was cut off.
const bound = source.split('\n').filter((line) => /["'][^"']*_determineFont(Height|Leading)_/.test(line));
if (bound.length > 0) {
  failures++;
  console.log('  FAIL port.js replaces how a font is measured: ' + bound[0].trim());
} else {
  console.log('  ok   a font\'s height is the one HTML5Implementation works out');
}

if (failures > 0) {
  console.log('FAIL: ' + failures + ' check(s)');
  process.exit(1);
}
console.log('PASS');
