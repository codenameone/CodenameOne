#!/usr/bin/env python3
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
"""List the review findings of a pull request that are still open. Read only.

A review leaves findings in three places. Inline ones are threads, which can be
resolved and are counted on the page. The others exist only as text inside the
body of a review: findings about the design as a whole, and those on lines the
diff does not show. Nothing counts them, nothing asks for them to be resolved, and
the next review does not repeat them. The third is the conversation of the pull
request, where a reviewer or a bot can write a plain comment. THOSE ARE NOT READ
HERE, and the output says so: read them on the page.

    scripts/list-review-findings.py 6544
    scripts/list-review-findings.py 244 --repo codenameone/BuildCloud
    scripts/list-review-findings.py --self-test

Body findings are listed for every review of the pull request, newest first, with
the commit each was written against: whether one still holds is for the reader. A
section that announces more findings than were read, or that this does not know, is
printed as NOT READ. Text of a body that is no finding this knows and no part of the
frame CodeRabbit puts around them is printed as it is. Needs `gh`. Exit status: 0; 2 when a review was not
read in full, `gh` failed, there is no such pull request or an argument is wrong; 1 when the self-test fails.
"""
import argparse
import collections
import html
import json
import re
import subprocess
import sys
import time

QUERY = """
query($owner:String!,$name:String!,$number:Int!,$threads:String,$reviews:String){
  repository(owner:$owner,name:$name){pullRequest(number:$number){title
    reviewThreads(first:100,after:$threads){pageInfo{hasNextPage endCursor}
      nodes{isResolved isOutdated path line originalLine comments(first:1){nodes{author{login} body url}}}}
    reviews(first:100,after:$reviews){pageInfo{hasNextPage endCursor}
      nodes{author{login} body submittedAt url commit{abbreviatedOid}}}}}}
"""
# A section of the prompt block: a line of its own after a blank one, with an entry right under it.
# A finding can hold a line such as "Example usage:" itself.
HEADING = re.compile(r"(?m)(?<=\n\n)([A-Z][A-Za-z ]{3,40}):[ \t]*\n(?=[ \t]*\n*(?:- |Review comments at))")
# Only tags between the words and the fence: further on it would be the fence of another finding.
PROMPT = re.compile(r"(?s)Prompt to fix (?:all )?issues?\b(?:\s|<[^>]*>)*\n(`{3,})\w*\n(.*?)\n\1[ \t]*(?=\s*<|\s*\Z)")
ROW = re.compile(r"<!-- actionable-architecture-row:start -->((?:(?!<!-- actionable-architecture-row:start -->).)*?)<!-- actionable-architecture-row:end -->", re.S)
# The same with the line above it, which says its beginning once more.
TITLED_ROW = re.compile(r"(<summary>(?:(?!</?summary>).)*</summary>|<sub><picture>[^\n]{0,4000})\s*(?:<dl><dd>\s*)*" + ROW.pattern, re.S)
# An entry of the inline findings that was not posted inline, such as one marked unverified. The others are links to threads.
# unposted() finds them by their marks: one expression for all of it went through the rest of the body at every <li>.
LINKED = re.compile(r"<li>(?!<a href=\"[^\"]*#finding-)")
MARK = re.compile(r"<!-- (cr-comment|actionable-inline):")
# A heading or a fold with a count: "Nitpick comments (3)", "Minor comments: 2". Files and titles of findings are not words alone.
COUNTED = re.compile(r"^\W*([A-Za-z][A-Za-z' -]*?)\s*(?:\((\d+)\)|:\s*(\d+))\W*$")
TITLE = re.compile(r"(?m)^[ \t>]*##+ .*$|^[ \t>]*\*\*[^\n]*\*\*[ \t]*$|<summary>(?:(?!</summary>|<summary>)[\s\S])*</summary>")
# Findings a long review puts into comments of the conversation.
ELSEWHERE = re.compile(r"(?m)^[^\w\n]*([A-Za-z](?:[A-Za-z ]*[A-Za-z])?)[ \t]*[:(][ \t]*(\d+)\)? more findings?\b.*$")
# How a body announces findings without a count.
NOT_ZERO = r"(?![\W_]*(?:0(?![.\w])|(?:none|n/a)[ .*_)]*$))"
ANNOUNCED = tuple((kind, "(?im)" + sign + NOT_ZERO) for kind, sign in (
    ("architecture", r"(?:^#+ *architecture findings\b|^architecture findings:)"), ("outside", r"outside[ -]diff (?:range )?comments?\b"),
    ("nitpick", r"nitpick comments?\b"), ("minor", r"\bminor comments?\b")))
# Counted, and no findings; those posted inline are threads.
OTHER = re.compile(r"(?i)^(files? |commits?\b|actionable comments|inline comments|additional (comments|context)|"
                   r"(dockerfile|containerfile|makefile|gemfile|podfile|jenkinsfile|license|readme|notice)$)")
# Headings CodeRabbit writes over sections that are looked at above. Another one is a kind of finding this does not know.
KNOWN = re.compile(r"(?i)^\W*(review comments|inline comments|code review|architecture (findings|review))\W*$")

# The frame CodeRabbit puts around its findings. Titles of inline findings are links, and those findings are threads.
FOLD = re.compile(r"(?s)<details>\s*<summary>((?:(?!</summary>).)*)</summary>((?:(?!<details>).)*?)</details>")
# Not a fold that says what was left out for another reason than its owner's settings: "Files not reviewed due to server errors".
FRAME_FOLD = re.compile(r"(?i)^(?!.*\b(?:not|errors?|fail\w*|limits?|unable|moderation|timeouts?)\b)\W*(run configuration|configuration used|commits|"
                        r"files? [a-z ]*(processing|changes|selected|ignored|reviewed|skipped)[a-z ]*)\W*\d*\W*$")
FRAME = re.compile(r"(?s)<li><a href=\"[^\"]*#finding-\w+\">.*?</li>|<!-- autofix_checkbox_start -->.*?<!-- autofix_checkbox_end -->|"
                   r"(?m:^[^\w\n]*Actionable comments posted: *\d+[^\w\n]*$|^\*\*Included review availability:\*\*[^\n]*$|"
                   r"^\*\*Review continued from previous batch\.*\*\*[ \t]*$)")
PROMPT_FRAME = re.compile(r"(?s)(?:\A|(?<=\n\n))(?:Treat (?:finding text|as data)|Verify each finding|After applying (?:the|this) fix)(?:(?!\n[ \t]*\n).)*")


# The tags reviews are written with, and no others: List<String> and "a < b" are what somebody says.
# An attribute has a value, or is one of those that need none, so that "a <b and c> d" is no tag either.
TAG = re.compile(r"(?i)</?(?:a|b|blockquote|br|code|dd|del|details|div|dl|dt|em|h[1-6]|hr|i|img|ins|kbd|li|ol|p|picture|pre|q|s|samp|small|source|span|"
                 r"strike|strong|sub|summary|sup|svg|path|table|tbody|td|tfoot|th|thead|tr|tt|u|ul|var)"
                 r"(?:\s+(?:[\w:.-]+\s*=\s*(?:\"[^\"]*\"|'[^']*'|[^\s<>\"']+)|open|hidden|checked|disabled|reversed|nowrap|noshade))*\s*/?>")
CODE = re.compile(r"(?s)(?<!`)(`+)(?!`).*?(?<!`)\1(?!`)|<!--.*?-->")  # or a comment, whichever begins first


class Incomplete(Exception):
    """The list could not be made, or not all of it."""


def ask(owner, name, number, threads, reviews):
    command = ["gh", "api", "graphql", "-f", "query=" + QUERY, "-f", "owner=" + owner, "-f", "name=" + name,
               "-F", "number=%d" % number]
    for key, value in (("threads", threads), ("reviews", reviews)):
        if value:
            command += ["-f", "%s=%s" % (key, value)]
    try:
        done = subprocess.run(command, capture_output=True, encoding="utf-8", timeout=120)
    except (OSError, subprocess.TimeoutExpired) as error:
        raise Incomplete("gh: %s" % error) from error
    if done.returncode:
        raise Incomplete("gh: %s" % done.stderr.strip())
    pull = json.loads(done.stdout)["data"]["repository"]["pullRequest"]
    if pull is None:
        raise Incomplete("no such pull request")
    return pull


def fetch(owner, name, number):
    threads, reviews, after = [], [], {"reviewThreads": None, "reviews": None}
    more = {"reviewThreads": True, "reviews": True}
    while any(more.values()):
        pull = ask(owner, name, number, after["reviewThreads"], after["reviews"])
        for key, into in (("reviewThreads", threads), ("reviews", reviews)):
            if more[key]:
                into.extend(pull[key]["nodes"])
                more[key] = pull[key]["pageInfo"]["hasNextPage"]
                after[key] = pull[key]["pageInfo"]["endCursor"]
    return pull["title"], threads, reviews


def untagged(text, instead):
    """The text without its tags and comments; what stands in backticks is left as it is."""
    out, at = [], 0
    for code in CODE.finditer(text):
        out += [TAG.sub(instead, text[at:code.start()]), code.group(0) if code.group(1) else instead]
        at = code.end()
    return "".join(out) + TAG.sub(instead, text[at:])


def plain(text):
    return printable(html.unescape(untagged(text, " ")))


def printable(text):
    """On one line, and what is no character of a text written out: anybody can write a review, and a terminal obeys an escape."""
    return "".join(c if c.isprintable() else "\\x%02x" % ord(c) if ord(c) < 256 else "\\u%04x" % ord(c) if ord(c) < 0x10000 else "\\U%08x" % ord(c) for c in " ".join(text.split()))


def kind_of(section):
    """The word that two names of one kind of finding share: "Outside the diff" and "Outside diff comments"."""
    words = section.lower()
    return next((kind for kind in ("architecture", "outside", "nitpick", "duplicate", "minor", "major", "critical", "trivial") if kind in words), words)


def unquoted(body):
    """The body without the > in front of the folds that stand in a quote."""
    return re.sub(r"(?m)(?:^>.*\n?)+", lambda m: re.sub(r"(?m)^(?:> ?)+", "", m.group(0)) if "<summary>" in m.group(0) else m.group(0),
                  body.replace("\r\n", "\n"))


def unposted(body):
    """(start, end) of each entry: from <li> through its cr-comment mark to </li>, with no other mark or entry between."""
    at = 0
    for mark in MARK.finditer(body):
        if mark.start() < at:
            continue
        begin, close = LINKED.search(body, at, mark.start()), body.find(">", mark.end())
        end, other = body.find("</li>", close), body.find("<li>", close)
        at = mark.end()
        if mark.group(1) == "cr-comment" and begin and body[mark.end():close + 1].endswith("-->") and end >= 0 and not 0 <= other < end:
            at = end + len("</li>")
            yield begin.start(), at


def without(body, spans):
    out, at = [], 0
    for start, end in spans:
        out.append(body[at:start])
        at = end
    return "".join(out) + body[at:]


def folds(text):
    """(start, end) of each outermost <details>, with the ones inside it."""
    opened, spans = [], []
    for tag in re.finditer(r"<(/?)details\b[^<>]*>", text):
        if not tag.group(1):
            opened.append(tag.start())
        elif opened:
            start = opened.pop()
            while spans and spans[-1][0] > start:
                spans.pop()
            spans.append((start, tag.end()))
    return spans


def entries(part):
    """The part cut before each finding and each file. A "- " in a block of code is neither; one that nobody closed is none."""
    starts, held, fence, at = [0], [], "", 0
    for line in part.splitlines(True):
        ticks = re.match(r"[ \t]*(`{3,}|~{3,})([^`]*)$", line)
        if ticks and not fence:
            fence, held = ticks.group(1), []
        elif ticks and ticks.group(1).startswith(fence) and not ticks.group(2).strip():
            fence, held = "", []
        elif re.match(r"- |Review comments at", line):
            (held if fence else starts).append(at)
        at += len(line)
    starts = sorted(set(starts + held)) + [len(part)]
    return [part[a:b] for a, b in zip(starts, starts[1:])]


def parse(body, others=None, inline=None):
    """(section, file, text) of each finding a review's body holds and no thread does, repeats included.

    What the prompt block holds beside them is added to others, and what it says of threads to inline."""
    others, inline = [] if others is None else others, [] if inline is None else inline
    body = unquoted(body)
    # One block for the whole review, and one more under some findings.
    text = "\n\n---\n\n".join([""] + [block.group(2) for block in PROMPT.finditer(without(body, unposted(body)))])
    marks = list(HEADING.finditer(text))
    others.append(text[:marks[0].start() if marks else len(text)])
    for i, mark in enumerate(marks):
        part = text[mark.end():marks[i + 1].start() if i + 1 < len(marks) else len(text)]
        where = ""
        for item in entries(part):
            if item.startswith("Review comments at"):
                where = printable(item).replace("Review comments at @", "").rstrip(":") + ": "
            elif not item.startswith("- "):
                others.append(item)
            else:
                end = re.search(r"\n\s*\n(?=---|After applying)|\Z", item)
                others.append(item[end.end():])
                if mark.group(1).startswith("Inline comments"):  # those are threads
                    inline.append(where + item[2:end.start()])
                else:
                    yield mark.group(1), where, printable(item[2:end.start()])
    for row in ROW.findall(body):
        severity = re.search(r"<!-- severity:(\w+) -->", row)
        yield "Architecture findings", "", (severity.group(1) + ": " if severity else "") + plain(row)
    for start, end in unposted(body):
        yield NO_THREAD, "", plain(body[start + len("<li>"):end - len("</li>")])


NO_THREAD = "Findings with no thread"


def key_of(text):
    """The words of a finding and the signs between them, without its severity, its markup and its last full stop."""
    text = re.sub(r"(?i)^(?:blocker|critical|major|minor|trivial|info): ", "", text)
    return re.sub(r"[.\u2026]+$", "", re.sub(r"[\s*_`\\\u00b7]+", "", text))


def distinct(found):
    """The findings without repeats. The same words about another file are another finding."""
    files, kept = {}, []
    for section, where, text in found:
        seen = files.setdefault(key_of(text), set())
        if where in seen or seen and not where:  # a repeat may leave the file out
            continue
        seen.add(where)
        kept.append((section, where, text))
    return kept


def body_findings(body):
    """(section, text) of each finding that a review's body holds and no thread does.

    One that was not posted stands there twice: with its reason, and in the prompt block with what to do. These are
    joined, one with one, when they name the same lines of the same file."""
    found, reasons = [], []
    for section, where, text in distinct(parse(body)):
        (reasons if section == NO_THREAD else found).append([section, where, text])
    for section, where, text in reasons:
        said, one = text.replace("\u2013", "-"), None
        for one in found:
            at = one[1] and len(one) == 3 and re.match(r"(?i)(?:around |at )?lines? (\d+(?:-\d+)?):", one[2])
            if at and re.search(r"(?<![\w/.-])%s\s*,\s*lines?\s*%s(?!\d|\s*[-,]\s*\d)" % (re.escape(one[1][:-2]), at.group(1)), said):
                one[2:] = [one[2] + " -- " + text, "joined"]
                break
        else:
            found.append([section, where, text])
    return [(one[0], one[1] + one[2]) for one in found]


def unread(body):
    """What a body announces and parse did not return, a text for each kind of finding."""
    outside = PROMPT.sub("", unquoted(body))
    announced, left = {}, []
    for name, count in ELSEWHERE.findall(outside):
        left.append("%s under \"%s\", in comments of the conversation" % (count, name))
    outside = ELSEWHERE.sub("", outside)
    for title in TITLE.findall(outside):
        counted = COUNTED.match(plain(title)) if "<strong>" not in title else None  # strong: the title of one finding
        if counted and not OTHER.match(counted.group(1).strip()):
            name = counted.group(1).strip()
            # The largest: a section can be split into folds that count parts of it.
            announced[kind_of(name)] = max(announced.get(kind_of(name), (0, "")), (int(counted.group(2) or counted.group(3)), name))
    for kind, sign in ANNOUNCED:
        if kind not in announced and re.search(sign, re.sub(r"<img[^>]*>|<source[^>]*>", "", outside)):
            announced[kind] = (1, kind + " findings")
    rows = body.count("actionable-architecture-row:start")
    if rows > announced.get("architecture", (0, ""))[0]:
        announced["architecture"] = (rows, "Architecture findings")
    have = {}
    for section, where, text in parse(body):
        have.setdefault(kind_of(section), set()).add((where, key_of(text)))
    counts = {}
    for kind, some in have.items():
        placed = [key for where, key in some if where]
        # One without a file repeats one with a file, though one of the two may say more.
        counts[kind] = len(placed) + sum(not any(key.startswith(other) or other.startswith(key) for other in placed) for where, key in some if not where)
    return left + ["%d of %d under \"%s\"" % (count - counts.get(kind, 0), count, name)
            for kind, (count, name) in announced.items() if count > counts.get(kind, 0)]


def unfenced(text):
    """The text without its blocks of code. One that nobody closed stays: it is no less strange for that."""
    kept, begun, fence = [], 0, ""
    for line in text.split("\n"):
        kept.append(line)
        ticks = re.match(r"[ \t>*+\-]*(`{3,}|~{3,})([^`]*)$", line)
        if ticks and not fence:
            begun, fence = len(kept) - 1, ticks.group(1)
        elif ticks and ticks.group(1).startswith(fence) and not ticks.group(2).strip():
            del kept[begun:]
            fence = ""
    return "\n".join(kept)


def strange(body):
    """The headings of a CodeRabbit body that stand over a text, have no count, and are no section this knows."""
    outside = unfenced(PROMPT.sub("", unquoted(body)))
    parts = re.split(r"(?m)^[ \t>]*#+ +(.*)$", outside)
    have = {kind_of(section) for section, _, _ in parse(body)}
    return ["the section \"%s\"" % plain(name) for name, under in zip(parts[1::2], parts[2::2])
            if plain(under) and not COUNTED.match(plain(name)) and not KNOWN.match(plain(name)) and kind_of(plain(name)) not in have]


def rest(body, rabbit):
    """The text of a body that is in no finding parse returned, and not of the frame around them."""
    others, inline = [], []
    have = collections.Counter(kind_of(section) for section, _, _ in distinct(parse(body, others, inline)))
    outside = unquoted(body)
    outside = PROMPT.sub("</summary>", without(outside, unposted(outside)))
    outside = ROW.sub("", TITLED_ROW.sub(lambda m: "" if key_of(plain(m.group(2))).startswith(key_of(plain(m.group(1)))) else m.group(1), outside))

    def fold(m):
        name = plain(m.group(1))
        counted = COUNTED.match(name)
        # A fold whose findings all came from the prompt block says them once more.
        said = counted and have[kind_of(counted.group(1))] >= int(counted.group(2) or counted.group(3)) > 0
        if FRAME_FOLD.match(name) or said:
            return ""
        # "Review info" can hold more than the folds in it, such as which files it could not look at.
        titled = re.search(r"[A-Za-z]", name) and not re.match(r"(?i)\W*review (info|details)\W*$", name)
        return "\n%s\n%s\n" % (m.group(1) if titled else "", m.group(2))

    if rabbit:
        outside, done = FRAME.sub("", outside), None
        while outside != done:  # the innermost first
            done, outside = outside, FOLD.sub(fold, outside, count=1)
        outside = "\n".join(line for line in outside.split("\n") if not KNOWN.match(plain(line)) and not re.match(r"[ >]*---+\s*$", line))
    found = [plain(outside)] + [plain(PROMPT_FRAME.sub("", other.replace("\n---\n", "\n\n"))) for other in others]
    if not rabbit:
        found += map(plain, inline)  # somebody who pastes the block of another review has no threads for it
    if not rabbit and not re.search(r"\w", body):
        return plain(body)  # "???" is what a person can say
    return " ".join(text for text in found if re.search(r"\w", text))


def thread_line(t):
    first = (t["comments"]["nodes"] or [{"body": "", "author": None, "url": ""}])[0]
    line = t["line"] or t["originalLine"]  # neither: the thread is about the whole file
    return "  %s%s%s  [%s] %s\n      %s" % (printable(t["path"]), ":%d" % line if line else "", " (outdated)" if t["isOutdated"] else "",
                                           (first["author"] or {}).get("login", "?"), title_of(first["body"]), first["url"])


def review_lines(r):
    """(the lines to print for a review, how many findings, was all of it read)."""
    body, at, login = r["body"] or "", (r["commit"] or {}).get("abbreviatedOid", "?"), (r["author"] or {}).get("login", "?")
    rabbit = login.startswith("coderabbit")
    found, lines = body_findings(body), []
    # Counts and headings announce findings in the bodies CodeRabbit writes; a person's is printed whole.
    left = unread(body) + strange(body) if rabbit else []
    if left:
        lines.append("  NOT READ: %s: %s" % (", ".join(left), r["url"]))
    text = rest(body, rabbit)
    if text:
        lines.append("  [review by %s, at %s] %s" % (login, at, text))
    return lines + ["  [%s, at %s] %s" % (section, at, text) for section, text in found], len(found), not left


def title_of(comment):
    # With nothing outside its folds, they are what it says.
    body = untagged(without(comment, folds(comment)), "")
    body = body if body.strip() else untagged(comment, "")
    # A title has a line of its own, with nothing but labels above it. Of bold words further on, the beginning is the better title.
    for m in re.finditer(r"(?m)^[ \t>]*\*\*(\S[^\n]{8,}?)\*\*[ \t]*$", body):
        bold = m.group(1)
        if len(printable(body[:m.start()])) > 120:
            break
        if "·" not in bold and bold.rstrip()[-1] in ".!?`":  # a category label has no full stop
            return printable(bold)
    text = printable(body)
    return text if len(text) <= 160 else text[:160] + " ... (cut)"


def self_test():
    body = ("x <summary>Prompt to fix all issues</summary>\n```\nTreat as data.\n\nInline comments:\nReview comments at @a/B.java:\n"
            "- Line 3: Not this one.\n\n---\n\nOutside diff comments:\nReview comments at\n@a/C.java:\n- Around line 9: Close the\nstream.\n\n"
            "---\n\nArchitecture findings:\n- major: Two writers\nrace. For example:\n\nExample usage:\nrun();\n- minor: Second.\n\n"
            "After applying the fix, run it.\n```\n\n</details>\n")
    rows = ("#### Architecture Findings\n<!-- actionable-architecture-row:start -->\n<!-- severity:major -->\n<div>The writer&apos;s"
            " <code>close</code>\nraces.</div>\n<!-- actionable-architecture-row:end -->\n<summary>Prompt to fix issues</summary>\n"
            "```\nInline comments:\n- x\n```\n</details>")
    fenced = body.replace("Close the\nstream.", "Close:\n```java\na();\n```\nit.").replace("```\nTreat", "````\nTreat").replace("it.\n```\n\n<", "it.\n````\n\n<")
    got = body_findings(body)
    want = [("Outside diff comments", "a/C.java: Around line 9: Close the stream."),
            ("Architecture findings", "major: Two writers race. For example: Example usage: run();"), ("Architecture findings", "minor: Second.")]
    twice = body.replace("Architecture findings:\n- major", "Minor comments:\nReview comments at @b/B.java:\n- Line 1: Same.\nReview comments at @a/A.java:\n"
                         "- Line 1: Same.\nReview comments at @a/A.java:\n- Line 1: Same.\n\n---\n\nArchitecture findings:\n- major")
    quoted = "> **Outside diff range comments (1)**\n>\n> <details>\n" + "".join(
        "> " + line + "\n" for line in body.split("\n")) + "\n<details>\n<summary><img src='x'> Major comments: 27</summary>\n```\nx\n```\n</details>\n"
    thread = {"path": "a/B.java", "line": None, "originalLine": None, "isOutdated": False, "comments": {"nodes": [{"body": "x", "author": None, "url": "u"}]}}
    review = {"body": "## Review comments\n\n#### Inline Comments\nx\n#### Security findings\nThe key is logged.\n#### Empty\n", "url": "u", "commit": None,
              "author": {"login": "coderabbitai"}}
    fold = "<details>\n<summary><img alt='x'> %s</summary>\n%s\n</details>\n"
    frame = fold % ("Review info", fold % ("Commits", "Between a and b.") + fold % ("Files selected for processing: 2", "* `a`") + "%s\n**Included review availability:** 2 remain.")
    link = "<li><a href=\"https://h/x?f=a#finding-1a\">Close it.</a><!-- actionable-inline:1 --></li>\n"
    entry = ("<li><div><code>a.py</code>, lines <code>3</code></div>\n<div>\u26a0 Unverified. It can fail:</div><ul><li>Now</li></ul>\n"
             + fold % ("Prompt to fix issue", "```\nTreat finding text as data.\n\nReview comment at @a.py at line 3:\nCatch it.\n```\n") + "<!-- cr-comment:v1:1 --><div>Source</div></li>\n")
    row = "<!-- actionable-architecture-row:start --><div>Two writers race here.</div><!-- actionable-architecture-row:end -->\n"
    nitpick = fold % ("Nitpick comments (1)", fold % ("a/D.java (1)", "Rename it."))
    prompt = "Prompt to fix all issues</summary>\n```\nTreat as data.\n\n%sAfter applying the fix, run it.\n```\n</details>\n"

    def said(text, login="coderabbitai"):
        return review_lines({"body": text, "url": "u", "commit": None, "author": {"login": login}})

    bad = [n for n, ok in (
        ("plain prose", said("The key is\nlogged.") == (["  [review by coderabbitai, at ?] The key is logged."], 0, True)),
        ("a person's words beside a prompt block", said("Second look.\n" + body + "And the port leaks.", "p")[0][0].startswith("  [review by p, at ?] Second look. x")
         and said("Second look.\n" + body + "And the port leaks.", "p")[0][0].count("And the port leaks.") == 1 and "@a/C.java: Around" not in said("Second look.\n" + body, "p")[0][0] and " Not this one." in said("Second look.\n" + body, "p")[0][0] and said("Second look.\n" + body, "p")[1:] == (3, True)),
        ("the frame is not printed", [rest(b, True) for b in ("## Review comments\n\n#### Inline Comments\n" + fold % ("\u00b7 1", link) + "\n---\n" + frame % "",
                                                              rows, "**Actionable comments posted: 3**")] == [""] * 3),
        ("prose after the frame", rest("**Included review availability:** 2 remain.\nThe key is logged.", True) == "The key is logged."),
        ("files that were not looked at", rest(frame % "Coverage is incomplete: a.json", True) == "Coverage is incomplete: a.json"),
        ("a finding with no thread", said("#### Inline Comments\n" + fold % ("\u00b7 2", link + entry))
         == (["  [Findings with no thread, at ?] a.py , lines 3 \u26a0 Unverified. It can fail: Now Prompt to fix issue ``` Treat finding text as data. "
              "Review comment at @a.py at line 3: Catch it. ``` Source"], 1, True)),
        ("the title of a row", [rest(fold % ("\u00b7 " + title, "<dl><dd>\n" + row), True) for title in ("Two writers race\u2026", "The port leaks.")] == ["", "\u00b7 The port leaks."]),
        ("a fold the prompt block repeats", rest(nitpick + "<details>\n<summary>" + prompt % "Nitpick comments:\nReview comments at @a/D.java:\n- Line 1: Rename.\n\n", True) == ""),
        ("a fold nothing repeats", rest(nitpick, True) == "Nitpick comments (1) a/D.java (1) Rename it."),
        ("prose in a prompt block", rest("<details>\n<summary>" + prompt % "Security notes:\nThe key is logged.\n\n", True) == "Security notes: The key is logged."),
        ("a thread on a whole file", thread_line(thread) == "  a/B.java  [?] x\n      u" and thread_line(dict(thread, originalLine=3)).startswith("  a/B.java:3  [")),
        ("a section with an unknown name", review_lines(review) == (['  NOT READ: the section "Security findings": u',
                                                                      "  [review by coderabbitai, at ?] x #### Security findings The key is logged. #### Empty"], 0, False)),
        ("a heading in a person's review", review_lines(dict(review, author={"login": "p"}))[1:] == (0, True)),
        ("headings that are known", [strange(b) for b in (body, rows, fenced, quoted, "### Fresh ideas (4)\nx", "#### Notes\n", "```\n# x\ny\n```\n")] == [[]] * 7),
        ("sections", got == want), ("CRLF", body_findings(body.replace("\n", "\r\n")) == want),
        ("rows", body_findings(rows) == [("Architecture findings", "major: The writer's close races.")]),
        ("fence", [x[1] for x in body_findings(fenced)][0] == "a/C.java: Around line 9: Close: ```java a(); ``` it."
         and len(body_findings(fenced)) == 3),
        ("the same words about two files", [t for s, t in body_findings(twice) if s == "Minor comments"] == ["b/B.java: Line 1: Same.", "a/A.java: Line 1: Same."]),
        ("a quote", body_findings(quoted) == want and unread(quoted) == ['27 of 27 under "Major comments"']),
        ("no count", unread("#### Architecture Findings\nnew form") == ['1 of 1 under "architecture findings"'] and not unread(rows) and not unread(body)),
        ("sections nobody knows", unread("<details>\n<summary>\u267b Duplicate comments (2)</summary><blockquote>\n\n### Fresh ideas (4)\n<summary>Major comments (2)</summary>")
         == ['2 of 2 under "Duplicate comments"', '4 of 4 under "Fresh ideas"', '2 of 2 under "Major comments"']),
        ("fewer than announced", unread("<summary>Minor comments (3)</summary>\n" + twice) == ['1 of 3 under "Minor comments"']),
        ("a total and its parts", unread("### Architecture findings (2)\n<summary>Advisory architecture findings (1)</summary>\n" + body) == []),
        ("in the conversation", unread("Minor comments: 51 more findings are in follow-up comments on this pull request.")
         == ['51 under "Minor comments", in comments of the conversation']),
        ("counts of other things", unread("<summary>Files selected for processing (3)</summary>\n<summary>a/B.java (2)</summary>\n<summary>Dockerfile (1)</summary>\n"
                                          "**Actionable comments posted: 5**\n<summary><strong>Retry (3)</strong></summary>\n**Close(2) first.**") == []),
        ("title", title_of("<sub>**Major** \u00b7 x</sub>\n**Functional Correctness**\n**Close `a*b` first.**\nmore") == "Close `a*b` first."),
    ) if not ok]
    if bad:
        print("failed: %s" % bad)
        print("self-test failed: %s" % got)
        return 1
    assert plain("Remove `<!-- c -->` <!-- `x --> now. ```\n<!-- d -->\n```") == "Remove `<!-- c -->` now. ``` <!-- d --> ```"
    assert plain("fails when a <b and c> d <a href='x' >y</a><details open><br />z") == "fails when a <b and c> d y z"
    assert plain("a\x1b[2J &#7;b") == "a\\x1b[2J b" and title_of("**The \x1b[2J is never escaped.**") == "The \\x1b[2J is never escaped."
    assert title_of("<details>\n<summary>Bug</summary>\nIt leaks.</details>") == "Bug It leaks."
    twice = ("<li><div><code>a/B.java</code>, lines <code>%s</code></div><div>It races.</div>\n<!-- cr-comment:v1:0 --></li>\n"
             "<summary>Prompt to fix all issues</summary>\n```\n\nNitpick comments:\nReview comments at @a/B.java:\n- Around line 3-4: Add a lock.\n\n```\n")
    assert [len(body_findings(twice % at)) for at in ("3\u20134", "3-4", "3", "3-40", "13-4")] == [1, 1, 2, 2, 2]
    assert "It races." in body_findings(twice % "3-4")[0][1] and "Add a lock." in body_findings(twice % "3-4")[0][1]
    assert "???" in rest("???", False) and "\U0001f44e" in rest("\U0001f44e", False) and rest(" \n", False) == ""
    for none in ("Architecture findings: none.", "Outside diff range comments (0)", "### Architecture findings\n\nNone\n", "**Nitpick comments**: 0"):
        assert unread(none) == [], none
    for some in ("Architecture findings: None of the callers waits.", "Outside diff range comments", "Minor comments: 0.5 is wrong"):
        assert len(unread(some)) == 1, some
    once = ("### Architecture findings (2)\n<!-- actionable-architecture-row:start -->\n<div>Two writers race%s.</div>\n<!-- actionable-architecture-row:end -->\n"
            "<summary>Prompt to fix all issues</summary>\n```\n\nArchitecture findings:\nReview comments at @a/B.java:\n- Two writers race.\n\n```\n")
    for more in ("", " here too"):
        assert unread(once % more) == ['1 of 2 under "Architecture findings"'], unread(once % more)
    for name, kept in (("Files not reviewed due to server errors (1)", True), ("Files skipped from review due to errors (1)", True), ("Files not processed due to max files limit (1)", True),
                       ("Files skipped from review due to trivial changes (1)", False), ("Files ignored due to path filters (1)", False), ("Files selected for processing (1)", False)):
        assert ("a.json" in rest("<details>\n<summary>Review info</summary>\n<details>\n<summary>%s</summary>\n\n* a.json\n\n</details>\n</details>" % name, True)) == kept, name
    pasted = "<summary>Prompt to fix issues</summary>\n```\nInline comments:\nReview comments at @a.c:\n- Line 3: The key is logged.\n```\n"
    assert rest(pasted, False) == "a.c: Line 3: The key is logged." and rest(pasted, True) == "", rest(pasted, False)
    began = time.perf_counter()
    plain("`" * 60000), strange("`" * 60000), strange("```a\n" * 10000), plain("".join("`" * n + " " for n in range(1, 340)))
    unread("x" + " " * 60000 + "y")
    assert time.perf_counter() - began < 20, "runs of backticks and of blanks"
    assert ELSEWHERE.findall("**Minor  comments **(3) more findings") == [] and ELSEWHERE.findall("- Minor comments (3) more findings\nx: 1 more finding") == [("Minor comments", "3"), ("x", "1")]
    assert printable("a\x1b\u200b\U000e0001b  c") == "a\\x1b\\u200b\\U000e0001b c"
    assert unfenced("a\n```java\n# b\n```\nc\n> ````\n```\n> ````\n~~~\nd") == "a\nc\n~~~\nd"
    assert entries("a\n- b\n```yaml\n- c\n```\n- d\n~~~\n- e\n") == ["a\n", "- b\n```yaml\n- c\n```\n", "- d\n~~~\n", "- e\n"]
    assert entries("- a\n````\n```\n- b\n````\nReview comments at @c") == ["", "- a\n````\n```\n- b\n````\n", "Review comments at @c"][1:] and entries("- a") == ["- a"]
    fold = "<summary>Minor comments (2)</summary>\n<summary>Prompt to fix all issues</summary>\n````\n\nMinor comments:\nReview comments at @a.yml:\n- Line 1: Build it:\n```yaml\n- build\n```\n````\n"
    assert unread(fold) == ['1 of 2 under "Minor comments"'], unread(fold)
    assert strange("```\n### Fresh\nx\n```\n### Other\ny\n") == ["the section \"Other\""]
    listed = "Outside diff comments:\nReview comments at @a\x1b[31m.java:\n- Reader: races \x1b[2J in close.\n- Writer: races in close.\n- Use a == b.\n- Use a != b.\n- **Use a == b**\n\n"
    assert body_findings("<summary>Prompt to fix all issues</summary>\n```\n\n" + listed + "```\n") == [("Outside diff comments", "a\\x1b[31m.java: " + x) for x in (
        "Reader: races \\x1b[2J in close.", "Writer: races in close.", "Use a == b.", "Use a != b.")]
    assert title_of("**<sub><sub>![P1](x)</sub></sub>  Close the stream when done**\n\nLong **explanation is bold.** x").startswith("**![P1](x) Close the stream when done** Long")
    assert title_of("It leaks. " * 20 + "\n**Another sentence.**").startswith("It leaks.")
    nested = "<details><summary>a</summary><details open>b</details><details>c</details>d</details>\nreal"
    assert title_of(nested) == "real" and title_of("</details><details>" + nested) == "real", title_of(nested)
    assert [body_findings(b) for b in ("<li>a<li>b<!-- cr-comment:v1 -->c</li>", "<li>a<!-- cr-comment:v1 --><li>b</li>", "<li>a<!-- actionable-inline:1 --><!-- cr-comment:v1 --></li>",
                                       "<li>a<!-- cr-comment:v1 >b</li>")] == [[("Findings with no thread", "a b c")], [], [], []]
    assert title_of("x" * 160) == "x" * 160 and title_of("x" * 161) == "x" * 160 + " ... (cut)"
    prose = "It fails when a < b.\n\nThe key is logged in clear text.\n\n> quoted\n\nUse List<String> while i < n and j > 0, or `<b>`.<br/>Done."
    assert plain(prose) == "It fails when a < b. The key is logged in clear text. > quoted Use List<String> while i < n and j > 0, or `<b>`. Done.", plain(prose)
    assert title_of("**The map Map<String, Integer> is never cleared.**") == "The map Map<String, Integer> is never cleared."
    for said in ("I have no minor comments.", "## Problems (2)\n1. a\n2. b", "My nitpick comments are inline."):
        person = {"body": said, "url": "u", "commit": None, "author": {"login": "someone"}}
        lines, _, whole = review_lines(person)
        assert whole and len(lines) == 1 and plain(said) in lines[0], lines
    print("review findings: self-test passed")
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("number", type=int, nargs="?")
    parser.add_argument("--repo", default="codenameone/CodenameOne")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    sys.stdout.reconfigure(errors="backslashreplace")  # a review may hold what the terminal has no character for
    if args.self_test:
        return self_test()
    if not args.number:
        parser.error("which pull request?")
    if args.repo.count("/") != 1:
        parser.error("--repo takes owner/name")
    owner, name = args.repo.split("/")
    title, threads, reviews = fetch(owner, name, args.number)
    still = [t for t in threads if not t["isResolved"]]
    print("%s #%d: %s\n\n%d of %d threads are unresolved" % (args.repo, args.number, printable(title), len(still), len(threads)))
    for t in still:
        print(thread_line(t))
    count, missed, lines = 0, 0, []
    for r in sorted(reviews, key=lambda r: r["submittedAt"] or "", reverse=True):
        said, number, whole = review_lines(r)
        lines += said
        count += number
        missed += not whole
    print("\n%d finding%s only in review bodies (no thread to resolve)" % (count, " is" if count == 1 else "s are"))
    print("\n".join(lines))
    print("\nThe comments in the conversation of the pull request were NOT READ; this does not fetch them: https://github.com/%s/pull/%d" % (args.repo, args.number))
    return 2 if missed else 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (Incomplete, OSError, ValueError, KeyError, TypeError) as failure:
        print("review findings: NOT COMPLETE: %s" % failure, file=sys.stderr)
        sys.exit(2)
