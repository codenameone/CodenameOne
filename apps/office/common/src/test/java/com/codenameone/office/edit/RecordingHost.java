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
package com.codenameone.office.edit;

import com.codenameone.office.commands.HostCommands;
import com.codenameone.office.model.PartKind;

import java.util.List;

/// A host that records what it was asked to do instead of doing it.
final class RecordingHost implements HostCommands.Host {
    private final List<String> log;

    RecordingHost(List<String> log) {
        this.log = log;
    }

    @Override
    public void newFile(PartKind kind) {
        log.add("new " + kind.name());
    }

    @Override
    public String protect(String password) {
        log.add("protect " + password);
        return null;
    }

    @Override
    public void open() {
        log.add("open");
    }

    @Override
    public void save() {
        log.add("save");
    }

    @Override
    public void export(String ext) {
        log.add("export " + ext);
    }

    @Override
    public void print() {
        log.add("print");
    }

    @Override
    public void saveCopy(String title) {
        log.add("saveCopy " + title);
    }

    @Override
    public void share() {
        log.add("share");
    }

    @Override
    public void close() {
        log.add("close");
    }

    @Override
    public void scripts() {
        log.add("scripts");
    }

    @Override
    public boolean privacyMode() {
        return false;
    }

    @Override
    public String privacyMode(boolean on) {
        return null;
    }
}
