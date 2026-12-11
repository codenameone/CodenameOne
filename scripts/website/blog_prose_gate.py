#!/usr/bin/env python3
"""Diff-scoped, net-new blog prose gate.

The developer guide runs its prose checks whole-corpus because the guide is one
actively maintained book. The blog is 854 posts, most of them historical
archives carrying pre-existing nits. A whole-file gate would block any PR that
touches an old post on legacy issues the author never introduced — exactly the
"month of review" trap.

So this gate is NET-NEW: for every blog post changed in the PR, it runs the
checks on both the base (merge-base) and head versions of the file and fails
only on findings the diff INTRODUCED. Editing an old post is painless — you are
only responsible for not adding new problems; the backlog stays grandfathered.

Checks:
  * Vale          (subprocess; uses docs/website/.vale.ini)
  * Paragraph cap (in-process; check_paragraph_capitalization.find_lowercase_paragraphs)
  * Guide anchors (in-process; validates /developer-guide/#... against AsciiDoc IDs)
  * LanguageTool  (in-process; render_blog_prose_html + run_languagetool;
                   skipped automatically if language_tool_python is unavailable)

A finding "signature" is (tool, rule, matched-text) with multiplicity, so line
shifts never look like new findings and N pre-existing copies stay suppressed.
"""

import argparse
import collections
import json
import os
import re
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import blog_text  # noqa: E402
import check_paragraph_capitalization as capcheck  # noqa: E402
import collect_blog_findings as cbf  # noqa: E402 — share the stylistic deny-list

REPO_ROOT_DEFAULT = os.path.dirname(os.path.dirname(HERE))
VALE_CONFIG = "docs/website/.vale.ini"
DEV_GUIDE_ACCEPT = "docs/developer-guide/languagetool-accept.txt"
BLOG_ACCEPT = "scripts/website/languagetool-accept-blog.txt"

# Self-certifying language weakens technical copy. State the limitation, evidence,
# or boundary directly instead of telling the reader how to judge the claim.
SELF_CERTIFYING_RE = re.compile(
    r"\b(?:honest|honestly|honesty|truthful|truthfully|truthfulness|truthefully|"
    r"frankly|candid|candidly|candor)\b"
    r"|\b(?:to be honest|in all honesty|the truth is|to tell the truth|"
    r"to be transparent|in all candor)\b",
    re.IGNORECASE,
)

DEV_GUIDE_ANCHOR_LINK_RE = re.compile(
    r"\]\((?:https?://(?:www\.)?codenameone\.com)?"
    r"/developer-guide/#([A-Za-z0-9_.:-]+)(?:\s+[^)]*)?\)"
)
ASCIIDOC_HEADING_RE = re.compile(r"^(={1,6})\s+(.+?)\s*$", re.MULTILINE)
ASCIIDOC_BLOCK_ID_RE = re.compile(
    r"^\s*(?:\[\[([^,\]]+)(?:,[^\]]*)?\]\]|\[#([^\]]+)\])\s*$",
    re.MULTILINE,
)
ASCIIDOC_ATTRIBUTE_LIST_RE = re.compile(r"^\s*\[([^\]\n]+)\]\s*$", re.MULTILINE)


# --------------------------------------------------------------------------- #
# git helpers
# --------------------------------------------------------------------------- #
def _git(args, repo_root):
    return subprocess.run(
        ["git", *args], cwd=repo_root, capture_output=True, text=True
    )


def merge_base(base_ref, repo_root):
    r = _git(["merge-base", base_ref, "HEAD"], repo_root)
    if r.returncode == 0 and r.stdout.strip():
        return r.stdout.strip()
    return base_ref


def changed_posts(base_sha, repo_root):
    r = _git(
        [
            "diff",
            "--name-only",
            "--diff-filter=ACMR",
            base_sha,
            "HEAD",
            "--",
            "docs/website/content/blog/*.md",
            "docs/website/social/linkedin/*.md",
        ],
        repo_root,
    )
    if r.returncode != 0:
        sys.stderr.write(r.stderr)
        return []
    return [p for p in r.stdout.splitlines() if p.strip()]


def base_content(base_sha, path, repo_root):
    r = _git(["show", f"{base_sha}:{path}"], repo_root)
    return r.stdout if r.returncode == 0 else ""


def head_content(path, repo_root):
    full = os.path.join(repo_root, path)
    if not os.path.exists(full):
        return ""
    with open(full, "r", encoding="utf-8") as fh:
        return fh.read()


# --------------------------------------------------------------------------- #
# checkers — each returns a list of {signature, file, line, message} findings
# --------------------------------------------------------------------------- #
def run_vale(text, rel, repo_root):
    if not text.strip():
        return []
    with tempfile.NamedTemporaryFile(
        "w", suffix=".md", delete=False, encoding="utf-8"
    ) as tf:
        tf.write(text)
        tmp = tf.name
    try:
        r = subprocess.run(
            ["vale", "--config", VALE_CONFIG, "--minAlertLevel=suggestion",
             "--output=JSON", tmp],
            cwd=repo_root, capture_output=True, text=True,
        )
        out = r.stdout.strip()
        # Vale answers a JSON object, "{}" when the text is clean. Anything else is
        # Vale failing to run -- most often E100 because the style packages were never
        # synced -- and reading that as "no findings" passed every post locally while
        # CI, which syncs them, failed the same text.
        if r.returncode not in (0, 1) or (not out and r.returncode != 0):
            raise SystemExit(
                f"vale could not check {rel} (exit {r.returncode}): "
                f"{(r.stderr or out).strip()[:400]}\n"
                f"Run `vale sync --config {VALE_CONFIG}` and try again.")
        if not out:
            return []
        data = json.loads(out)
    except json.JSONDecodeError as exc:
        raise SystemExit(f"vale gave unreadable output on {rel}: {exc}")
    except OSError as exc:
        raise SystemExit(f"vale could not be started for {rel}: {exc}")
    finally:
        os.unlink(tmp)
    findings = []
    for items in data.values():
        for it in items:
            findings.append({
                "signature": ("vale", it.get("Check", ""), it.get("Match", "")),
                "file": rel,
                "line": it.get("Line", 0),
                "message": f"{it.get('Check','')}: {it.get('Message','')}",
            })
    return findings


def run_capcheck(text, rel):
    _fm, body, body_start = blog_text.split_front_matter(text)
    out = []
    for f in capcheck.find_lowercase_paragraphs(body, body_start, rel):
        out.append({
            # Key on the offending word, NOT the excerpt: editing an unrelated
            # typo in the same paragraph shifts the excerpt and would otherwise
            # make a pre-existing lowercase-start look "net-new".
            "signature": ("cap", "ParagraphCapitalization", f["word"]),
            "file": rel,
            "line": f["line"],
            "message": f"Paragraph starts with lowercase '{f['word']}' — {f['excerpt']}",
        })
    return out


def run_self_certifying_language(text, rel):
    front_matter, body, body_start = blog_text.split_front_matter(text)
    segments = ((front_matter, 1), (blog_text.author_body(body), body_start))
    out = []
    for segment, start_line in segments:
        for match in SELF_CERTIFYING_RE.finditer(segment):
            phrase = match.group(0)
            out.append({
                "signature": ("house", "SelfCertifyingLanguage", phrase.lower()),
                "file": rel,
                "line": start_line + segment.count("\n", 0, match.start()),
                "message": (
                    "SelfCertifyingLanguage: state the evidence, limitation, or boundary "
                    f"directly instead of using [{phrase}]"
                ),
            })
    return out


def asciidoc_default_anchor(heading):
    """Return the default Asciidoctor section ID for a heading."""
    plain = re.sub(r"[`*_#]", "", heading).lower()
    normalized = re.sub(r"[^a-z0-9]+", "_", plain).strip("_")
    return f"_{normalized}" if normalized else ""


def split_asciidoc_attributes(attributes):
    """Split an attribute list without treating commas inside quotes as separators."""
    fields = []
    current = []
    quote = None
    escaped = False
    for char in attributes:
        if escaped:
            current.append(char)
            escaped = False
            continue
        if char == "\\" and quote:
            current.append(char)
            escaped = True
            continue
        if char in ('"', "'"):
            if quote == char:
                quote = None
            elif quote is None:
                quote = char
            current.append(char)
            continue
        if char == "," and quote is None:
            fields.append("".join(current))
            current = []
            continue
        current.append(char)
    fields.append("".join(current))
    return fields


def asciidoc_long_form_ids(source):
    """Return id= values from AsciiDoc attribute lists."""
    ids = []
    for attribute_list in ASCIIDOC_ATTRIBUTE_LIST_RE.finditer(source):
        for field in split_asciidoc_attributes(attribute_list.group(1)):
            name, separator, raw_value = field.partition("=")
            if not separator or name.strip().lower() != "id":
                continue
            value = raw_value.strip()
            if len(value) >= 2 and value[0] == value[-1] and value[0] in ('"', "'"):
                value = value[1:-1]
            if value:
                ids.append(value)
    return ids


def developer_guide_sources(repo_root, git_ref=None):
    """Yield (path, source) pairs from the worktree or a Git revision."""
    guide_root = os.path.join(repo_root, "docs", "developer-guide")
    if git_ref is None:
        for root, _dirs, files in os.walk(guide_root):
            for name in files:
                if not name.endswith((".asciidoc", ".adoc")):
                    continue
                full_path = os.path.join(root, name)
                rel_path = os.path.relpath(full_path, repo_root)
                with open(full_path, "r", encoding="utf-8") as fh:
                    yield rel_path, fh.read()
        return

    listed = _git(
        ["ls-tree", "-r", "--name-only", git_ref, "--", "docs/developer-guide"],
        repo_root,
    )
    if listed.returncode != 0:
        raise RuntimeError(
            f"could not list developer guide files at {git_ref}: {listed.stderr.strip()}"
        )
    for rel_path in listed.stdout.splitlines():
        if not rel_path.endswith((".asciidoc", ".adoc")):
            continue
        shown = _git(["show", f"{git_ref}:{rel_path}"], repo_root)
        if shown.returncode != 0:
            raise RuntimeError(
                f"could not read {rel_path} at {git_ref}: {shown.stderr.strip()}"
            )
        yield rel_path, shown.stdout


def developer_guide_anchors(repo_root, git_ref=None):
    """Collect generated and explicit IDs from the single-page developer guide."""
    anchors = set()
    generated_counts = collections.Counter()
    guide_entry = "docs/developer-guide/developer-guide.asciidoc"
    for rel_path, source in developer_guide_sources(repo_root, git_ref):
        normalized_rel_path = rel_path.replace(os.sep, "/")
        skipped_document_title = False
        for match in ASCIIDOC_HEADING_RE.finditer(source):
            level = len(match.group(1))
            if (
                normalized_rel_path == guide_entry
                and level == 1
                and not skipped_document_title
            ):
                skipped_document_title = True
                continue
            anchor = asciidoc_default_anchor(match.group(2))
            if anchor:
                generated_counts[anchor] += 1
        for match in ASCIIDOC_BLOCK_ID_RE.finditer(source):
            anchors.add(match.group(1) or match.group(2))
        anchors.update(asciidoc_long_form_ids(source))
    for anchor, count in generated_counts.items():
        anchors.add(anchor)
        for occurrence in range(2, count + 1):
            anchors.add(f"{anchor}_{occurrence}")
    return anchors


def run_developer_guide_anchor_links(text, rel, anchors):
    """Find links into the developer guide whose fragment does not exist."""
    out = []
    for match in DEV_GUIDE_ANCHOR_LINK_RE.finditer(text):
        anchor = match.group(1)
        if anchor in anchors:
            continue
        out.append({
            "signature": ("link", "DeveloperGuideAnchor", anchor),
            "file": rel,
            "line": text.count("\n", 0, match.start()) + 1,
            "message": (
                "DeveloperGuideAnchor: "
                f"/developer-guide/#{anchor} does not match a guide section ID"
            ),
        })
    return out


SNIPPET_ROOT = "docs/demos/common/src/main/snippets/developer-guide"
_TAG_START_RE = re.compile(r"tag::([\w.-]+)\[\]")
_TAG_END_RE = re.compile(r"end::([\w.-]+)\[\]")
# CommonMark allows up to three spaces before a fence; four is indented code.
_FENCE_OPEN_RE = re.compile(r"^ {0,3}(`{3,}|~{3,})[ \t]*([\w+#.-]*)")


def _fenced_blocks(text):
    """(start offset, info language, body) for every fenced block.

    CommonMark closes a fence with the same character, at least as many of
    them as opened it, and nothing but whitespace after; a regex backreference
    accepts only the exact opener and silently skips a block closed with a
    longer fence."""
    lines = text.splitlines(keepends=True)
    offset, i = 0, 0
    while i < len(lines):
        opener = _FENCE_OPEN_RE.match(lines[i])
        if not opener:
            offset += len(lines[i])
            i += 1
            continue
        start, mark = offset, opener.group(1)
        offset += len(lines[i])
        i += 1
        body = []
        while i < len(lines):
            raw = lines[i].rstrip("\r\n")
            stripped = raw.strip()
            offset += len(lines[i])
            i += 1
            # A closer, like an opener, may sit at most three spaces in.
            if (len(raw) - len(raw.lstrip(" ")) <= 3 and len(stripped) >= len(mark)
                    and stripped == mark[0] * len(stripped)):
                break
            body.append(lines[i - 1])
        yield start, opener.group(2), "".join(body)


EXCERPT_MARKER = "<!-- snippet-excerpt: <what was left out and why> -->"
# The waiver must say what it waives, so a reviewer reads the reason next to
# the block; a bare marker would wave any cut-down config through.
_EXCERPT_MARKER_RE = re.compile(r"<!--\s*snippet-excerpt:\s*(\S[^>]*?)\s*-->")
# Code is excerpted on purpose all the time; config is not. A systemd unit,
# an environment file or a Caddyfile cut down from the guide's copy still
# looks complete and is exactly what a reader pastes onto a server.
_EXCERPT_CHECKED_LANGS = {"", "ini", "text", "txt", "env", "conf", "caddyfile", "systemd", "properties", "toml", "yaml", "yml"}


def _snippet_lines(line):
    line = line.strip()
    if not line or line.startswith("#") or line.startswith("//"):
        return None
    return line


def guide_snippet_tags(repo_root):
    """Every tagged region of the guide's non-Java snippet files, as line sets."""
    tags = {}
    root = os.path.join(repo_root, SNIPPET_ROOT)
    if not os.path.isdir(root):
        return tags
    for dirpath, _dirs, files in os.walk(root):
        for name in files:
            if name.endswith((".java", ".kt")):
                continue
            path = os.path.join(dirpath, name)
            try:
                with open(path, encoding="utf-8") as fh:
                    lines = fh.read().splitlines()
            except (OSError, UnicodeDecodeError):
                continue
            open_tags = {}
            for line in lines:
                start = _TAG_START_RE.search(line)
                end = _TAG_END_RE.search(line)
                if start:
                    open_tags[start.group(1)] = []
                    continue
                if end:
                    body = open_tags.pop(end.group(1), None)
                    if body is not None:
                        rel = os.path.relpath(path, repo_root)
                        tags[f"{rel}#{end.group(1)}"] = body
                    continue
                norm = _snippet_lines(line)
                if norm:
                    for body in open_tags.values():
                        body.append(norm)
    return tags


def run_truncated_guide_snippets(text, rel, tags):
    """Find config blocks that copy part of a guide snippet and drop the rest.

    "Server for $1 Per Month" showed the guide's systemd unit without its
    [Unit] and [Install] sections, so "systemctl enable" registered nothing
    and the apps did not start after a reboot. Every line of the block was
    right; the lines it left out were the bug."""
    out = []
    for start, lang, content in _fenced_blocks(text):
        if lang.lower() not in _EXCERPT_CHECKED_LANGS:
            continue
        before = text[:start].rstrip().rsplit("\n", 1)[-1]
        if _EXCERPT_MARKER_RE.search(before):
            continue
        block = [n for n in (_snippet_lines(l) for l in content.splitlines()) if n]
        if len(block) < 3:
            continue
        block_count = collections.Counter(block)
        # A whole snippet can sit inside a bigger one (a tag nested in
        # another), so a block that copies ANY snippet whole is complete; only
        # otherwise is it held to the closest snippet it is a part of.
        # Counted, not as sets: a Caddyfile closes two blocks with "}", and a
        # copy that drops one of them is not whole.
        candidates = []
        for name, body in tags.items():
            body_count = collections.Counter(body)
            if block_count - body_count:
                continue
            candidates.append((name, list((body_count - block_count).elements())))
        if not candidates or any(not missing for _name, missing in candidates):
            continue
        name, missing = min(candidates, key=lambda c: len(c[1]))
        out.append({
            # The omitted lines are part of the signature, so dropping one
            # more line from a block that already left some out is net new.
            "signature": ("code", "TruncatedGuideSnippet", name, tuple(missing)),
            "file": rel,
            "line": text.count("\n", 0, start) + 1,
            "message": (
                f"TruncatedGuideSnippet: this block copies part of {name} and "
                f"leaves out {len(missing)} line(s), starting with {missing[0]!r}. "
                f"Copy the whole snippet, or put {EXCERPT_MARKER} on the line "
                "above the fence, and say in the prose what was left out."
            ),
        })
    return out


def _lt_module():
    """Import run_languagetool lazily; return None if unavailable."""
    try:
        import importlib.util
        path = os.path.join(REPO_ROOT_DEFAULT, "scripts", "developer-guide",
                            "run_languagetool.py")
        spec = importlib.util.spec_from_file_location("run_languagetool", path)
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
        return mod
    except Exception as exc:  # noqa: BLE001
        sys.stderr.write(f"LanguageTool module unavailable: {exc}\n")
        return None


def make_lt_context(accept_path):
    """Build ONE shared LanguageTool server reused across every post.

    Spinning up a server per post (the naive approach) is fine for a typical PR
    of a few posts but melts down on a large PR — so we start it once here and
    thread it through. Returns None (LanguageTool skipped) if the module or
    language_tool_python is unavailable, so the gate degrades to Vale + cap.
    """
    mod = _lt_module()
    if mod is None:
        return None
    try:
        import language_tool_python
        tool = language_tool_python.LanguageTool("en-US")
        tool.disabled_rules.update(mod.DISABLED_RULES)
    except Exception as exc:  # noqa: BLE001
        sys.stderr.write(f"LanguageTool unavailable; running Vale + cap only: {exc}\n")
        return None
    return {"mod": mod, "tool": tool, "accept_re": mod.load_accept_patterns(accept_path)}


def lt_findings(text, rel, lt_ctx):
    if not text.strip():
        return []
    mod, tool, accept_re = lt_ctx["mod"], lt_ctx["tool"], lt_ctx["accept_re"]
    try:
        html = blog_text.body_to_html(text)
    except ImportError as exc:
        # python-markdown not installed — degrade gracefully (Vale + cap run).
        sys.stderr.write(f"python-markdown unavailable; skipping LanguageTool: {exc}\n")
        return None
    with tempfile.NamedTemporaryFile(
        "w", suffix=".html", delete=False, encoding="utf-8"
    ) as tf:
        tf.write(html)
        tmp = tf.name
    try:
        extracted = mod.extract_text(tmp)
    finally:
        os.unlink(tmp)
    disabled = set(mod.DISABLED_RULES)
    out = []
    for global_offset, chunk in mod.chunk_text(extracted):
        try:
            matches = tool.check(chunk)
        except Exception as exc:  # noqa: BLE001 — advisory check must never crash the gate
            sys.stderr.write(f"LanguageTool failed on {rel}: {exc}\n")
            continue
        for m in matches:
            rid = mod._attr(m, "rule_id", "ruleId", default="")
            # Skip rules disabled in run_languagetool AND the blog stylistic
            # deny-list, so the gate agrees with the findings collector the sweep
            # used (otherwise a grammar fix like "all of" -> "all of the" trips
            # ALL_OF_THE and the gate fails on the sweep's own improvements).
            if rid in disabled or rid in cbf.LT_STYLISTIC_DENY or any(
                rid.startswith(p) for p in cbf.LT_STYLISTIC_DENY_PREFIXES
            ):
                continue
            flagged = mod._flagged_text(m)
            loff = mod._attr(m, "offset", default=0)
            llen = mod._attr(m, "error_length", "errorLength", default=0)
            after = chunk[loff + llen:loff + llen + 64]
            if mod.is_accepted(flagged, accept_re, surrounding_after=after):
                continue
            out.append({
                # Key on the flagged token, NOT the surrounding context snippet:
                # a nearby edit shifts the snippet and would otherwise make a
                # pre-existing, deliberately-kept finding (e.g. "thru", a proper
                # name, a British spelling) look "net-new".
                "signature": ("lt", rid, flagged),
                "file": rel,
                "line": extracted.count("\n", 0, global_offset + m.offset) + 1,
                "message": f"{rid}: {mod._attr(m, 'message', default='')} [{flagged}]",
            })
    return out


# --------------------------------------------------------------------------- #
# net-new diff
# --------------------------------------------------------------------------- #
def net_new(head_findings, base_findings):
    """Return head findings whose signature isn't already present in base."""
    base_counts = collections.Counter(f["signature"] for f in base_findings)
    new = []
    for f in head_findings:
        sig = f["signature"]
        if base_counts.get(sig, 0) > 0:
            base_counts[sig] -= 1
        else:
            new.append(f)
    return new


def build_accept_file(repo_root):
    """Concatenate the guide accept-list with the blog overlay into a temp file."""
    parts = []
    for rel in (DEV_GUIDE_ACCEPT, BLOG_ACCEPT):
        p = os.path.join(repo_root, rel)
        if os.path.exists(p):
            with open(p, "r", encoding="utf-8") as fh:
                parts.append(fh.read())
    fd, path = tempfile.mkstemp(suffix=".txt")
    with os.fdopen(fd, "w", encoding="utf-8") as fh:
        fh.write("\n".join(parts))
    return path


def gate_file(
    path, base_sha, repo_root, lt_ctx, head_guide_anchors, base_guide_anchors,
    snippet_tags=None,
):
    head = head_content(path, repo_root)
    base = base_content(base_sha, path, repo_root)
    new = []
    new += net_new(run_vale(head, path, repo_root), run_vale(base, path, repo_root))
    new += net_new(run_capcheck(head, path), run_capcheck(base, path))
    new += net_new(
        run_self_certifying_language(head, path),
        run_self_certifying_language(base, path),
    )
    new += net_new(
        run_developer_guide_anchor_links(head, path, head_guide_anchors),
        run_developer_guide_anchor_links(base, path, base_guide_anchors),
    )
    if snippet_tags:
        new += net_new(
            run_truncated_guide_snippets(head, path, snippet_tags),
            run_truncated_guide_snippets(base, path, snippet_tags),
        )
    if lt_ctx:
        head_lt = lt_findings(head, path, lt_ctx)
        base_lt = lt_findings(base, path, lt_ctx)
        if head_lt is not None and base_lt is not None:
            new += net_new(head_lt, base_lt)
    return new


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--base-ref", default="origin/master",
                    help="PR base ref to diff against (default: origin/master)")
    ap.add_argument("--repo-root", default=REPO_ROOT_DEFAULT)
    ap.add_argument("--report", help="Write a JSON report of net-new findings here")
    ap.add_argument("--no-languagetool", action="store_true",
                    help="Skip the LanguageTool stage (Vale + cap only)")
    ap.add_argument("paths", nargs="*",
                    help="Explicit post paths; default = git-changed posts")
    args = ap.parse_args()

    repo_root = os.path.abspath(args.repo_root)
    base_sha = merge_base(args.base_ref, repo_root)
    posts = args.paths or changed_posts(base_sha, repo_root)
    if not posts:
        print("No changed blog posts — prose gate passes.")
        if args.report:
            with open(args.report, "w", encoding="utf-8") as fh:
                json.dump({"total": 0, "findings": []}, fh, indent=2)
        return 0

    accept_path = build_accept_file(repo_root)
    head_guide_anchors = developer_guide_anchors(repo_root)
    base_guide_anchors = developer_guide_anchors(repo_root, base_sha)
    snippet_tags = guide_snippet_tags(repo_root)
    lt_ctx = None if args.no_languagetool else make_lt_context(accept_path)
    try:
        all_new = []
        for path in posts:
            all_new.extend(
                gate_file(
                    path,
                    base_sha,
                    repo_root,
                    lt_ctx,
                    head_guide_anchors,
                    base_guide_anchors,
                    snippet_tags,
                )
            )
    finally:
        if lt_ctx:
            try:
                lt_ctx["tool"].close()
            except Exception:  # noqa: BLE001
                pass
        os.unlink(accept_path)

    if args.report:
        os.makedirs(os.path.dirname(args.report) or ".", exist_ok=True)
        with open(args.report, "w", encoding="utf-8") as fh:
            json.dump(
                {"total": len(all_new),
                 "findings": [{k: v for k, v in f.items() if k != "signature"}
                              for f in all_new]},
                fh, indent=2,
            )

    print(f"Checked {len(posts)} changed post(s) against {base_sha[:12]}.")
    if all_new:
        print(f"\n✖ {len(all_new)} net-new prose finding(s) introduced by this PR:\n",
              file=sys.stderr)
        for f in all_new:
            print(f"  {f['file']}:{f['line']}: {f['message']}", file=sys.stderr)
        print(
            "\nThese were introduced by your change (pre-existing issues in the "
            "same file are ignored).\nFix the prose, add a term to "
            "scripts/website/languagetool-accept-blog.txt or the CodenameOne "
            "vocab, or add a `<!-- vale-skip: rule: reason -->` comment.",
            file=sys.stderr,
        )
        return 1
    print("✔ No net-new prose findings — prose gate passes.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
