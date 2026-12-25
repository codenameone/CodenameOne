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
package com.codename1.maven.annotations;

/// A processor that also wants the module's classes that implement an interface,
/// whether or not they carry one of its annotations.
///
/// Classes reach a processor by their annotations, so one that is known by the
/// interface it implements was never offered to anybody: the build went through,
/// and what should have been generated for it was missing without a word.
public interface ProcessesInterfaces {

    /// The internal names of these interfaces, such as
    /// `com/codename1/migration/MigrationCallback`. A class of the module is
    /// offered through `processClass` when it, or a class of the module it
    /// extends, implements one of them.
    java.util.Set<String> getInterfaceInternalNames();
}
