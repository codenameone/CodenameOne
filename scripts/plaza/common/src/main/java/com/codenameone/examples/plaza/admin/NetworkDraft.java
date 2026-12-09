/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza.admin;

import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.PostTypeDto;
import java.util.ArrayList;
import java.util.List;

/// A working copy of the network's settings, which the designer edits.
///
/// [NetworkDto] is a record and cannot change; this has one field for each of
/// its components, copied in by [#from] and out by [#toDto]. Nothing here is
/// looked up by name.
final class NetworkDraft {
    /// One post type being edited.
    static final class TypeDraft {
        String id = "";
        String name = "";
        String icon = "edit";
        boolean title;
        boolean text = true;
        int textMax = 500;
        int images;
        boolean video;
        boolean link;
        boolean tags;
        boolean requireMedia;
        boolean staffOnly;

        static TypeDraft from(PostTypeDto type) {
            TypeDraft out = new TypeDraft();
            out.id = type.id();
            out.name = type.name();
            out.icon = type.icon();
            out.title = type.title();
            out.text = type.text();
            out.textMax = type.textMax();
            out.images = type.images();
            out.video = type.video();
            out.link = type.link();
            out.tags = type.tags();
            out.requireMedia = type.requireMedia();
            out.staffOnly = type.staffOnly();
            return out;
        }

        PostTypeDto toDto() {
            return new PostTypeDto(id.trim(), name.trim(), icon.trim(), title, text, textMax,
                    images, video, link, tags, requireMedia, staffOnly);
        }
    }

    long version;
    String name = "";
    String tagline = "";
    String preset = "";
    String relationship = "FOLLOW";
    boolean groups;
    String groupNoun = "group";
    List<TypeDraft> postTypes = new ArrayList<TypeDraft>();
    String reactionStyle = "SINGLE";
    String reactions = "like";
    String comments = "FLAT";
    int commentDepth = 1;
    boolean reposts;
    boolean saves;
    String layout = "LIST";
    String ordering = "LATEST";
    int topWindowHours = 24;
    int hotHalfLifeHours = 12;
    String defaultVisibility = "PUBLIC";
    boolean visibilityChoice;
    int celebrityThreshold = 1000;
    String reportReasons = "";
    int autoHideReports = 3;
    String bannedWords = "";
    boolean approveNewAccounts;
    int postsPerHour = 30;
    String primaryColor = "#1d6fe0";
    String accentColor = "#e0461d";
    int cornerRadius = 12;

    static NetworkDraft from(NetworkDto network) {
        NetworkDraft out = new NetworkDraft();
        out.version = network.version();
        out.name = network.name();
        out.tagline = network.tagline();
        out.preset = network.preset();
        out.relationship = network.relationship();
        out.groups = network.groups();
        out.groupNoun = network.groupNoun();
        for (int iter = 0; network.postTypes() != null && iter < network.postTypes().size(); iter++) {
            out.postTypes.add(TypeDraft.from(network.postTypes().get(iter)));
        }
        out.reactionStyle = network.reactionStyle();
        out.reactions = join(network.reactions());
        out.comments = network.comments();
        out.commentDepth = network.commentDepth();
        out.reposts = network.reposts();
        out.saves = network.saves();
        out.layout = network.layout();
        out.ordering = network.ordering();
        out.topWindowHours = network.topWindowHours();
        out.hotHalfLifeHours = network.hotHalfLifeHours();
        out.defaultVisibility = network.defaultVisibility();
        out.visibilityChoice = network.visibilityChoice();
        out.celebrityThreshold = network.celebrityThreshold();
        out.reportReasons = join(network.reportReasons());
        out.autoHideReports = network.autoHideReports();
        out.bannedWords = join(network.bannedWords());
        out.approveNewAccounts = network.approveNewAccounts();
        out.postsPerHour = network.postsPerHour();
        out.primaryColor = network.primaryColor();
        out.accentColor = network.accentColor();
        out.cornerRadius = network.cornerRadius();
        return out;
    }

    NetworkDto toDto() {
        List<PostTypeDto> types = new ArrayList<PostTypeDto>();
        for (int iter = 0; iter < postTypes.size(); iter++) {
            types.add(postTypes.get(iter).toDto());
        }
        List<String> kinds = words(reactions);
        if ("VOTE".equals(reactionStyle)) {
            kinds = words("up,down");
        } else if ("SINGLE".equals(reactionStyle)) {
            kinds = words("like");
        }
        return new NetworkDto(version, name.trim(), tagline.trim(), preset, relationship, groups,
                groupNoun.trim(), types, reactionStyle, kinds, comments, commentDepth, reposts,
                saves, layout, ordering, topWindowHours, hotHalfLifeHours, defaultVisibility,
                visibilityChoice, celebrityThreshold, words(reportReasons), autoHideReports,
                words(bannedWords), approveNewAccounts, postsPerHour, primaryColor.trim(),
                accentColor.trim(), cornerRadius);
    }

    /// The words of a comma separated line, trimmed, with the empty ones left out.
    static List<String> words(String line) {
        List<String> out = new ArrayList<String>();
        String text = line == null ? "" : line;
        int start = 0;
        while (start <= text.length()) {
            int end = text.indexOf(',', start);
            if (end < 0) {
                end = text.length();
            }
            String word = text.substring(start, end).trim();
            if (word.length() > 0) {
                out.add(word);
            }
            start = end + 1;
        }
        return out;
    }

    static String join(List<String> words) {
        StringBuilder out = new StringBuilder();
        for (int iter = 0; words != null && iter < words.size(); iter++) {
            if (iter > 0) {
                out.append(", ");
            }
            out.append(words.get(iter));
        }
        return out.toString();
    }
}
