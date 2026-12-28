#!/usr/bin/env bash
#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# You should have received a copy of the GNU General Public License version
# 2 along with this work; if not, write to the Free Software Foundation,
# Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
#
# Put XcodeGen on the PATH of a GitHub job's later steps. Its own release is
# built for both kinds of Mac; Homebrew builds nothing new for Intel ones, where
# `brew install` may compile it instead.
set -euo pipefail
VERSION=2.49.1
SHA256=85a9fc411a8d0c1679093b9cd56f6cc4d6b360758eb8a0819cc730e10730f63b

DEST="${RUNNER_TEMP:?}/xcodegen-$VERSION"
mkdir -p "$DEST"
curl -fsSL --retry 5 --retry-all-errors -o "$DEST/xcodegen.zip" \
  "https://github.com/yonaskolb/XcodeGen/releases/download/$VERSION/xcodegen.zip"
echo "$SHA256  $DEST/xcodegen.zip" | shasum -a 256 -c -
unzip -q -o "$DEST/xcodegen.zip" -d "$DEST"
"$DEST/xcodegen/bin/xcodegen" --version
echo "$DEST/xcodegen/bin" >> "${GITHUB_PATH:?}"
