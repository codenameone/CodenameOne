#!/usr/bin/env bash
set -euo pipefail
if [[ -n "${CI:-}" ]]; then echo 'Native tests are local only.' >&2; exit 1; fi
if [[ "$(uname -s)" != Linux ]]; then echo 'Run on Linux with GTK 3 and Xvfb.' >&2; exit 1; fi
cd "${BASH_SOURCE[0]%/*}"
cn1_edit_test_dir=$(mktemp -d "${TMPDIR:-/tmp}/cn1-linux-edit.XXXXXXXX")
trap 'rm -rf "$cn1_edit_test_dir"' EXIT
"${CC:-cc}" -std=c11 -O1 -g -Wall -Wextra -Werror -Wno-unused-parameter -Wno-deprecated-declarations \
  -fsanitize=address,undefined -fno-omit-frame-pointer \
  $(pkg-config --cflags gtk+-3.0) LinuxEditTest.c \
  $(pkg-config --libs gtk+-3.0) -o "$cn1_edit_test_dir/edit-tests"
GTK_IM_MODULE=simple ASAN_OPTIONS=detect_leaks=0 xvfb-run -a "$cn1_edit_test_dir/edit-tests"
