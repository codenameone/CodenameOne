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
package com.codename1.wordprocessing;

/// A bibliography source that citations name by its tag: a book, an article or a web page.
/// `CITATION tag` fields refer to it, and a bibliography lists the cited ones. Word keeps
/// sources in the document's `b:Sources` custom XML part; ODF keeps the same fields on each
/// `text:bibliography-mark`.
public final class Source {
    /// A book.
    public static final String BOOK = "Book";

    /// A journal article.
    public static final String ARTICLE = "JournalArticle";

    /// A web site.
    public static final String WEB = "InternetSite";

    /// A court case or statute, listed in a table of authorities.
    public static final String CASE = "Case";

    /// The tag citations name it by, unique within the document.
    public final String tag;

    /// The kind of source: `BOOK`, `ARTICLE`, `WEB`, `CASE` or another Word source type.
    public final String type;

    /// The author or authors, as written.
    public final String author;

    /// The title.
    public final String title;

    /// The year, as written.
    public final String year;

    /// The publisher, journal or site name.
    public final String publisher;

    /// The address of a web source.
    public final String url;

    // the b:Source element as the package wrote it, which holds what the fields above have no
    // place for (each author's parts, the GUID, the month, the city); null for a source made or
    // changed here, since a change makes a new Source and so drops it
    final String markup;

    /// Creates a source.
    ///
    /// #### Parameters
    ///
    /// - `tag`: the tag citations name it by; required
    ///
    /// - `type`: the kind of source, or null for a book
    ///
    /// - `author`: the authors, or null
    ///
    /// - `title`: the title, or null
    ///
    /// - `year`: the year, or null
    ///
    /// - `publisher`: the publisher, or null
    ///
    /// - `url`: the address, or null
    public Source(String tag, String type, String author, String title, String year,
            String publisher, String url) {
        if (tag == null || tag.length() == 0) {
            throw new IllegalArgumentException("A source needs a tag");
        }
        this.tag = tag;
        this.type = type == null || type.length() == 0 ? BOOK : type;
        this.author = author == null ? "" : author;
        this.title = title == null ? "" : title;
        this.year = year == null ? "" : year;
        this.publisher = publisher == null ? "" : publisher;
        this.url = url == null ? "" : url;
        this.markup = null;
    }

    private Source(Source s, String markup) {
        this.tag = s.tag;
        this.type = s.type;
        this.author = s.author;
        this.title = s.title;
        this.year = s.year;
        this.publisher = s.publisher;
        this.url = s.url;
        this.markup = markup;
    }

    /// A copy that writes `raw`, the source element it was read from.
    Source withMarkup(String raw) {
        return new Source(this, raw);
    }

    /// The short form a citation shows: `(Author, Year)`, or the title when there is no author.
    ///
    /// #### Returns
    ///
    /// the citation text
    public String citation() {
        String who = author.length() > 0 ? surname() : title;
        if (year.length() == 0) {
            return "(" + who + ")";
        }
        return "(" + who + ", " + year + ")";
    }

    /// The citation in a style: `APA` gives `(Author, Year)`, `MLA` gives `(Author)` and
    /// `IEEE` the source's 1-based position in brackets.
    ///
    /// #### Parameters
    ///
    /// - `style`: the style name
    ///
    /// - `number`: the source's 1-based position in the bibliography, used by `IEEE`
    ///
    /// #### Returns
    ///
    /// the citation text
    public String citation(String style, int number) {
        if ("IEEE".equals(style)) {
            return "[" + number + "]";
        }
        if ("MLA".equals(style)) {
            return "(" + (author.length() > 0 ? surname() : title) + ")";
        }
        return citation();
    }

    /// The bibliography entry in a style.
    ///
    /// #### Parameters
    ///
    /// - `style`: `APA`, `MLA` or `IEEE`
    ///
    /// - `number`: the 1-based position, used by `IEEE`
    ///
    /// #### Returns
    ///
    /// the entry text
    public String entry(String style, int number) {
        StringBuilder b = new StringBuilder();
        if ("IEEE".equals(style)) {
            b.append('[').append(number).append("] ");
        }
        if (author.length() > 0) {
            b.append(author);
            b.append("MLA".equals(style) || year.length() == 0 ? ". " : " ");
        }
        if (year.length() > 0 && !"MLA".equals(style)) {
            b.append('(').append(year).append("). ");
        }
        if (title.length() > 0) {
            b.append(title).append(". ");
        }
        if (publisher.length() > 0) {
            b.append(publisher);
            b.append("MLA".equals(style) && year.length() > 0 ? ", " + year + ". " : ". ");
        }
        if (url.length() > 0) {
            b.append(url);
        }
        return b.toString().trim();
    }

    private String surname() {
        String a = author;
        int cut = a.indexOf(',');
        if (cut < 0) {
            cut = a.indexOf(';');
        }
        if (cut > 0) {
            a = a.substring(0, cut);
        }
        a = a.trim();
        int space = a.lastIndexOf(' ');
        return space > 0 && author.indexOf(',') < 0 ? a.substring(space + 1) : a;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Source)) {
            return false;
        }
        Source s = (Source) o;
        return tag.equals(s.tag) && type.equals(s.type) && author.equals(s.author)
                && title.equals(s.title) && year.equals(s.year) && publisher.equals(s.publisher)
                && url.equals(s.url);
    }

    @Override
    public int hashCode() {
        return tag.hashCode() * 31 + title.hashCode();
    }
}
