#!/usr/bin/env python3
"""Pins what check-ios-mrc-block-writes.py reports and what it lets through.

The first case is the bug that shipped: CN1OidcBrowser.m stored an
autoreleased string into a __block variable from a completion handler, and
read it on the waiting thread after the main thread's pool had drained.
"""

import importlib.util
import os
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location(
    "gate", os.path.join(HERE, "check-ios-mrc-block-writes.py"))
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)


def findings(body):
    with tempfile.NamedTemporaryFile("w", suffix=".m", delete=False) as handle:
        handle.write(body)
        path = handle.name
    try:
        return gate.check_file(path)
    finally:
        os.unlink(path)


WAIT = "    dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);\n"


def native(store, after="    use(result);\n", decl="    __block NSString *result = nil;\n"):
    return ("void f(void) {\n" + decl +
            "    dispatch_async(dispatch_get_main_queue(), ^{\n"
            "        " + store + "\n"
            "        dispatch_semaphore_signal(sem);\n"
            "    });\n" + WAIT + after + "}\n")


class MrcBlockWritesTest(unittest.TestCase):

    def test_the_oidc_bug_is_reported(self):
        self.assertEqual(1, len(findings(native("result = [callbackURL absoluteString];"))))

    def test_trailing_star_declaration_is_reported(self):
        self.assertEqual(1, len(findings(native(
            "result = [x description];", decl="    NSString * __block result = nil;\n"))))

    def test_parameterised_completion_block_is_reported(self):
        body = ("void f(void) {\n    __block NSError *failure = nil;\n"
                "    [s startWithCompletion:^(NSURL * _Nullable u, NSError * _Nullable error) {\n"
                "        failure = error;\n    }];\n" + WAIT + "    use(failure);\n}\n")
        self.assertEqual(1, len(findings(body)))

    def test_owned_values_pass(self):
        for store in ("result = [[u absoluteString] copy];", "result = [s retain];",
                      "result = [[NSString alloc] initWithFormat:@\"%d\", 1];",
                      "result = nil;", "result = @\"literal\";",
                      "result = [s mutableCopy];"):
            self.assertEqual([], findings(native(store)), store)

    def test_retained_later_in_the_block_passes(self):
        self.assertEqual([], findings(native("result = [x description]; [result retain];")))

    def test_not_read_after_the_block_passes(self):
        self.assertEqual([], findings(native("result = [x description]; use(result);", after="")))

    def test_arc_only_branch_passes_and_mrc_branch_does_not(self):
        arc = "\n#if __has_feature(objc_arc)\n        result = s;\n#else\n        result = [s retain];\n#endif"
        self.assertEqual([], findings(native(arc)))
        mrc = "\n#ifndef CN1_USE_ARC\n        result = s;\n#endif"
        self.assertEqual(1, len(findings(native(mrc))))

    def test_annotation_needs_a_reason(self):
        self.assertEqual([], findings(native("result = s; // mrr: held by the peer")))
        self.assertEqual(1, len(findings(native("result = s; // mrr:"))))

    def test_arc_files_are_skipped(self):
        body = '#if !__has_feature(objc_arc)\n#error "requires ARC"\n#endif\n'
        self.assertEqual([], findings(body + native("result = [u absoluteString];")))

    def test_comments_and_strings_do_not_count(self):
        self.assertEqual(1, len(findings(native(
            "/* result = [u copy]; */ result = [u description]; // [result retain]"))))

    def test_c_and_scalar_types_are_ignored(self):
        body = native("data = CN1_ARRAY_DATA(arr);", after="    use(data);\n",
                      decl="    __block JAVA_ARRAY_INT *data = 0;\n")
        self.assertEqual([], findings(body))

    def test_unowned_store_read_by_a_later_completion_is_reported(self):
        # CN1SmartHome.m's mode-write key: stored outside, read in a callback.
        body = ("void f(void) {\n    __block NSString *key = nil;\n"
                "    void (^write)(void) = ^{\n"
                "        [c writeValue:v completionHandler:^(NSError *e) { use(key); }];\n"
                "    };\n"
                "    key = [NSString stringWithFormat:@\"%d\", 1];\n"
                "    write();\n}\n")
        self.assertEqual(1, len(findings(body)))
        self.assertEqual([], findings(body.replace(
            "[NSString stringWithFormat:", "[[NSString alloc] initWithFormat:")))


class ArcFlagTest(unittest.TestCase):

    def flagged(self, line):
        code = gate.re.sub(r"(^|\s)(#|//).*$", "", line)
        return bool(gate.ARC_FLAG.search(code)) and not gate.ARC_FLAG_PER_FILE.search(code)

    def test_compiles_with_arc_are_flagged(self):
        for line in ('subprocess.run(["xcrun", "clang", "-fobjc-arc", "-fblocks"])',
                     '    "$CC" $FLAGS -fobjc-arc -c "$F" -o out.o',
                     '                  -fobjc-arc \\',
                     'for O in -fno-objc-arc -fobjc-arc; do',
                     '    clang -fobjc-arc',
                     'clang -fobjc-arc foo.m -o foo'):
            self.assertTrue(self.flagged(line), line)

    def test_mrc_prose_and_per_file_choice_pass(self):
        for line in ('clang -fno-objc-arc -c x.m',
                     '"-fobjc-arc" if name in arc else "-fno-objc-arc",',
                     'print("%d file(s) built with -fobjc-arc (%s)")',
                     'them with a per-file `-fobjc-arc` because the port',
                     '# NO -fobjc-arc. The production target'):
            self.assertFalse(self.flagged(line), line)

    def test_tree_has_no_arc_compiles(self):
        self.assertEqual([], gate.check_arc_flags())


if __name__ == "__main__":
    sys.exit(0 if unittest.main(exit=False).result.wasSuccessful() else 1)
