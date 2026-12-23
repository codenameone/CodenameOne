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
package com.codename1.builders;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/// XML parsers for files that come from the project being built.
///
/// A project's XML is untrusted input: whoever can land a file in a project somebody
/// else builds (a pull request, a sample, a template, an upload to a shared builder)
/// would otherwise use an external entity to read any file the build user can read
/// into the generated sources, or send it out over HTTP. The JAXP default resolves
/// those entities, so every parser of project XML in the build engine goes through here.
public final class SecureXml {
    private SecureXml() {
    }

    /// A builder that rejects any `DOCTYPE`. Use it for every format that has no
    /// reason to declare one (Android resources, CodeRAD views).
    ///
    /// @return a namespace-unaware, non-validating builder
    /// @throws ParserConfigurationException if the JAXP implementation lacks the features
    public static DocumentBuilder newDocumentBuilder() throws ParserConfigurationException {
        DocumentBuilderFactory dbf = baseFactory();
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return dbf.newDocumentBuilder();
    }

    /// A builder that accepts a `DOCTYPE` but never loads anything it names. Use it for
    /// Apple plists, which carry a `DOCTYPE` pointing at apple.com.
    ///
    /// @return a non-validating builder that resolves no external entity or DTD
    /// @throws ParserConfigurationException if the JAXP implementation lacks the features
    public static DocumentBuilder newPlistDocumentBuilder() throws ParserConfigurationException {
        DocumentBuilderFactory dbf = baseFactory();
        // internal entities keep their text, as the default factory gave it; external
        // ones stay off, and secure processing caps expansion
        dbf.setExpandEntityReferences(true);
        return dbf.newDocumentBuilder();
    }

    private static DocumentBuilderFactory baseFactory() throws ParserConfigurationException {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setValidating(false);
        dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        dbf.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        dbf.setXIncludeAware(false);
        dbf.setExpandEntityReferences(false);
        return dbf;
    }
}
