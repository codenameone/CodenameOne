#!/usr/bin/env python3
"""Tests for the adapter mechanics that do not need a real build or device.

    python3 scripts/flutter-bench/test_platforms.py

Marker timing against real child processes, and how a desktop artifact
directory is resolved to the binary to launch and the code to size. The
measurements themselves still need real builds; see test_benchlib.py.
"""

import collections
import contextlib
import io
import os
import stat
import subprocess
import sys
import tempfile
import time
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import benchlib  # noqa: E402
import platforms  # noqa: E402


def _child(code):
    return subprocess.Popen([sys.executable, "-u", "-c", code],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, bufsize=1)


class TimeStreamDeadlines(unittest.TestCase):
    """The limits hold whatever the child does, because the clock enforces them."""

    def setUp(self):
        self._saved = (platforms.LAUNCH_TIMEOUT_S, platforms.SETTLE_S)
        platforms.LAUNCH_TIMEOUT_S = 2.0
        platforms.SETTLE_S = 1.0
        self.adapter = platforms.Adapter()

    def tearDown(self):
        platforms.LAUNCH_TIMEOUT_S, platforms.SETTLE_S = self._saved

    def _time(self, side, code):
        proc = _child(code)
        try:
            started = time.time()
            result = self.adapter._time_stream(side, platforms._LineReader(proc.stdout), started)
            return result, time.time() - started
        finally:
            proc.kill()
            proc.wait()

    def test_a_silent_hang_is_abandoned_at_the_launch_timeout(self):
        (upper, lower), elapsed = self._time("codenameone", "import time; time.sleep(60)")
        self.assertIsNone(upper)
        self.assertLess(elapsed, 5.0, "a blocking read would have waited out the child")

    def _unmarked(self, code, launches=1):
        """What the harness said on stderr about `launches` launches of `code`."""
        saved = platforms.Adapter._unmarked_reported
        platforms.Adapter._unmarked_reported = collections.Counter()
        err = io.StringIO()
        try:
            with contextlib.redirect_stderr(err):
                for _ in range(launches):
                    (upper, _), _ = self._time("codenameone", code)
                    self.assertIsNone(upper)
        finally:
            platforms.Adapter._unmarked_reported = saved
        return err.getvalue()

    def test_a_launch_with_no_marker_shows_what_it_printed(self):
        # The gallery died in its first layout and every desktop leg of the nightly
        # said only "cold=--": the exception was in the output this loop read
        # and dropped. FIRSTFRAME-INVALID is not the marker, so it lands here too.
        said = self._unmarked(
            "import time; print('java.lang.ExceptionInInitializerError');"
            "print('BENCH:FIRSTFRAME-INVALID after=3ms'); time.sleep(60)")
        self.assertIn("| java.lang.ExceptionInInitializerError", said)
        self.assertIn("| BENCH:FIRSTFRAME-INVALID after=3ms", said)

    def test_the_first_lines_survive_an_application_that_keeps_logging(self):
        # The first exception is the evidence, and a broken application lives
        # for the whole launch timeout: a tail alone would show only the noise.
        total = platforms.UNMARKED_HEAD_LINES + platforms.UNMARKED_TAIL_LINES + 50
        said = self._unmarked(
            "import time; print('the first exception');"
            "[print('noise %%d' %% i) for i in range(%d)]; print('the last line');"
            "time.sleep(60)" % (total - 2))
        self.assertIn("| the first exception", said)
        self.assertIn("| the last line", said)
        self.assertIn("... 50 line(s) not shown ...", said)
        self.assertIn("it wrote %d line(s)" % total, said)

    def test_unmarked_launches_are_explained_a_few_times_not_every_round(self):
        said = self._unmarked("import time; print('boom'); time.sleep(60)",
                              launches=platforms.UNMARKED_REPORTS + 1)
        self.assertEqual(said.count("never printed its start-up marker"),
                         platforms.UNMARKED_REPORTS)

    def test_a_silent_unmarked_launch_says_so(self):
        said = self._unmarked("import time; time.sleep(60)")
        self.assertIn("wrote nothing at all", said)

    def test_a_quiet_app_after_its_marker_is_let_go_at_settle(self):
        # What a HEALTHY app does: print the marker, then nothing. The loop used
        # to wait for another line before it would look at the settle time.
        (upper, _), elapsed = self._time(
            "codenameone", "import time; print('BENCH:FIRSTFRAME'); time.sleep(60)")
        self.assertIsNotNone(upper)
        self.assertLess(elapsed, 2.5)
        self.assertGreaterEqual(elapsed, 0.9, "the idle period is still waited for")

    def test_the_idle_period_is_counted_from_the_marker_not_the_launch(self):
        # A side that reaches its marker late still gets the full SETTLE_S
        # before memory is sampled; a deadline from launch cut it to nothing.
        # The marker also lands close to LAUNCH_TIMEOUT_S, which bounds only
        # the wait FOR the marker.
        (upper, _), elapsed = self._time(
            "codenameone", "import time; time.sleep(1.5); print('BENCH:FIRSTFRAME');"
                           "time.sleep(60)")
        self.assertIsNotNone(upper)
        self.assertGreaterEqual(elapsed, upper / 1000.0 + 0.9,
                                "the settle must start at the marker")
        self.assertLess(elapsed, 4.0)

    def test_the_flutter_bracket_is_still_read(self):
        (upper, lower), _ = self._time(
            "flutter", "import time; print('BENCH:FIRSTCONTENT'); time.sleep(0.2);"
                       "print('BENCH:RASTERDONE'); time.sleep(60)")
        self.assertIsNotNone(lower)
        self.assertIsNotNone(upper)
        self.assertLessEqual(lower, upper)

    def test_an_exact_present_time_replaces_the_bracket(self):
        # RASTERDONE printed ~500ms after a frame that finished rasterising 400ms
        # before it: the figure is when that frame was on screen, and a point.
        (upper, lower), _ = self._time(
            "flutter", "import time; print('BENCH:FIRSTCONTENT'); time.sleep(0.5);"
                       "print('BENCH:RASTERDONE after=1ms presentedAgoUs=400000');"
                       "time.sleep(60)")
        self.assertIsNone(lower, "an exact figure is not a bracket")
        self.assertGreater(upper, 50.0)
        self.assertLess(upper, 350.0, "the reported delay must be subtracted")

    def test_an_impossible_present_time_is_not_believed(self):
        # A delay longer than the launch itself can only be two clocks that do
        # not agree; the bracket is kept rather than a negative start-up.
        (upper, lower), _ = self._time(
            "flutter", "import time; print('BENCH:FIRSTCONTENT'); time.sleep(0.2);"
                       "print('BENCH:RASTERDONE presentedAgoUs=99000000'); time.sleep(60)")
        self.assertIsNotNone(lower)
        self.assertGreaterEqual(upper, 150.0)

    def test_an_exit_ends_the_wait(self):
        (upper, _), elapsed = self._time("codenameone", "print('unrelated')")
        self.assertIsNone(upper)
        self.assertLess(elapsed, 1.5)


class ComputeReading(unittest.TestCase):
    """A compute run is complete only when the app says so."""

    def setUp(self):
        self._saved = platforms.COMPUTE_TIMEOUT_S
        platforms.COMPUTE_TIMEOUT_S = 3.0

    def tearDown(self):
        platforms.COMPUTE_TIMEOUT_S = self._saved

    def _read(self, code):
        proc = _child(code)
        try:
            return platforms.Adapter._read_compute(
                platforms._LineReader(proc.stdout), time.time() + platforms.COMPUTE_TIMEOUT_S,
                "codenameone")
        finally:
            proc.kill()
            proc.wait()

    def test_collects_every_workload_until_done(self):
        got = self._read("print('noise'); print('BENCH:COMPUTE name=recursion checksum=7 ms=12');"
                         "print('BENCH:COMPUTE-DONE'); import time; time.sleep(60)")
        self.assertEqual(got, {"recursion": ("7", 12)})

    def test_an_app_that_dies_midway_is_not_a_result(self):
        with self.assertRaises(platforms.Unavailable) as ctx:
            self._read("print('BENCH:COMPUTE name=recursion checksum=7 ms=12')")
        self.assertIn("exited before finishing", str(ctx.exception))

    def test_a_run_that_stops_reporting_names_where_it_stalled(self):
        saved = platforms.COMPUTE_IDLE_S
        platforms.COMPUTE_IDLE_S = 1.0
        try:
            with self.assertRaises(platforms.Unavailable) as ctx:
                self._read("print('BENCH:COMPUTE name=intArithmetic checksum=1 ms=5');"
                           "import time; time.sleep(60)")
        finally:
            platforms.COMPUTE_IDLE_S = saved
        self.assertIn("stalled", str(ctx.exception))
        self.assertIn("it was running longArithmetic", str(ctx.exception))

    def test_an_app_that_hangs_is_abandoned_at_the_timeout(self):
        started = time.time()
        with self.assertRaises(platforms.Unavailable) as ctx:
            self._read("import time; time.sleep(60)")
        self.assertIn("did not finish", str(ctx.exception))
        self.assertLess(time.time() - started, 6.0)


def _macho(code, data, cputype=0x0100000C, symbols=()):
    """A thin 64-bit Mach-O: __TEXT,__text of `code` instruction bytes, __DATA,__data of `data`.

    `symbols` are (name, section ordinal) pairs for an LC_SYMTAB; ordinal 2 is
    __TEXT,__const (also `data` bytes) and 0 an undefined reference.
    """
    import struct
    def section(name, seg, size, flags):
        return struct.pack("<16s16sQQIIIIIIII", name, seg, 0, size, 0, 0, 0, 0, flags, 0, 0, 0)
    def segment(seg, sections):
        body = b"".join(sections)
        return struct.pack("<II16sQQQQiiII", 0x19, 72 + len(body), seg, 0, 0, 0, 0, 7, 5,
                           len(sections), 0) + body
    text = segment(b"__TEXT", [section(b"__text", b"__TEXT", code, 0x80000400),
                               section(b"__const", b"__TEXT", data, 0)])
    datas = segment(b"__DATA", [section(b"__data", b"__DATA", data, 0),
                                section(b"__bss", b"__DATA", data, 0x1)])
    commands = text + datas
    tail = b""
    if symbols:
        strings = b"\0" + b"".join(name + b"\0" for name, _ in symbols)
        table, at = b"", 1
        for name, ordinal in symbols:
            table += struct.pack("<IBBHQ", at, 0x0F if ordinal else 0x01, ordinal, 0, 0)
            at += len(name) + 1
        start = 32 + len(commands) + 24
        commands += struct.pack("<IIIIII", 0x2, 24, start, len(symbols), start + len(table), len(strings))
        tail = table + strings
    header = struct.pack("<IiiIIIII", 0xFEEDFACF, cputype, 0, 2, 3 if symbols else 2, len(commands), 0, 0)
    return header + commands + tail + b"\0" * (code + data)


def _fat(*slices):
    """A universal binary holding `slices` as (cputype, thin Mach-O) pairs."""
    import struct
    head = struct.pack(">II", 0xCAFEBABE, len(slices))
    offset = 8 + 20 * len(slices)
    table, bodies = b"", b""
    for cputype, body in slices:
        table += struct.pack(">iiIII", cputype, 0, offset + len(bodies), len(body), 0)
        bodies += body
    return head + table + bodies


def _stripped_elf(text, rodata, cn1res):
    """A symbol-less ELF64 with .text, .rodata, .cn1res and a .shstrtab."""
    import struct
    names = b"\0.text\0.rodata\0.cn1res\0.shstrtab\0"
    header = bytearray(64)
    header[:4] = b"\x7fELF"
    header[4], header[5] = 2, 1
    struct.pack_into("<Q", header, 0x28, 64)
    struct.pack_into("<HHH", header, 0x3A, 64, 5, 4)
    sections = bytearray(64 * 5)
    base = 64 + 64 * 5
    for index, (name, flags, size) in enumerate(
            [(1, 0x6, text), (7, 0x2, rodata), (15, 0x2, cn1res)], start=1):
        struct.pack_into("<IIQ", sections, 64 * index, name, 1, flags)
        struct.pack_into("<Q", sections, 64 * index + 0x20, size)
    struct.pack_into("<IIQQQQ", sections, 256, 23, 3, 0, 0, base, len(names))
    return bytes(header + sections) + names + b"\0" * (text + rodata + cn1res)


def _elf(text, rodata, symbols=()):
    """A minimal ELF64 with an executable .text and a non-executable .rodata.

    `symbols` are (name, st_size, defined[, st_value]) for a .dynsym; a
    defined one lives in .rodata.
    """
    import struct
    if symbols:
        strings = b"\0" + b"".join(sym[0] + b"\0" for sym in symbols)
        dynsym, at = bytearray(24), 1
        for sym in symbols:
            name, size, defined = sym[:3]
            value = sym[3] if len(sym) > 3 else 0
            dynsym += struct.pack("<IBBHQQ", at, 0x11, 0, 2 if defined else 0, value, size)
            at += len(name) + 1
        header = bytearray(64)
        header[:4] = b"\x7fELF"
        header[4], header[5] = 2, 1
        struct.pack_into("<Q", header, 0x28, 64)
        struct.pack_into("<HH", header, 0x3A, 64, 5)
        sections = bytearray(64 * 5)
        base = 64 + 64 * 5
        struct.pack_into("<IIQ", sections, 64, 0, 1, 0x6)
        struct.pack_into("<Q", sections, 64 + 0x20, text)
        struct.pack_into("<IIQ", sections, 128, 0, 1, 0x2)
        struct.pack_into("<Q", sections, 128 + 0x20, rodata)
        struct.pack_into("<IIQQQQIIQQ", sections, 192, 0, 11, 0x2, 0, base, len(dynsym), 4, 1, 8, 24)
        struct.pack_into("<IIQQQQIIQQ", sections, 256, 0, 3, 0x2, 0, base + len(dynsym), len(strings), 0, 0, 1, 0)
        return bytes(header + sections) + bytes(dynsym) + strings + b"\0" * (text + rodata)
    header = bytearray(64)
    header[:4] = b"\x7fELF"
    header[4], header[5] = 2, 1                        # 64-bit, little-endian
    struct.pack_into("<Q", header, 0x28, 64)           # e_shoff
    struct.pack_into("<HH", header, 0x3A, 64, 3)       # e_shentsize, e_shnum
    sections = bytearray(64 * 3)                       # [0] is the null section
    struct.pack_into("<IIQ", sections, 64 + 0, 0, 1, 0x6)   # .text: PROGBITS, ALLOC|EXECINSTR
    struct.pack_into("<Q", sections, 64 + 0x20, text)
    struct.pack_into("<IIQ", sections, 128 + 0, 0, 1, 0x2)  # .rodata: PROGBITS, ALLOC
    struct.pack_into("<Q", sections, 128 + 0x20, rodata)
    return bytes(header + sections) + b"\0" * (text + rodata)


def _pe(code, data, data_name=b".data"):
    """A minimal PE with one executable and one data section named `data_name`."""
    import struct
    image = bytearray(0x40 + 24 + 80)
    image[:2] = b"MZ"
    struct.pack_into("<I", image, 0x3C, 0x40)
    image[0x40:0x44] = b"PE\0\0"
    struct.pack_into("<H", image, 0x40 + 6, 2)         # NumberOfSections
    struct.pack_into("<H", image, 0x40 + 20, 0)        # SizeOfOptionalHeader
    table = 0x40 + 24
    struct.pack_into("<I", image, table + 16, code)
    struct.pack_into("<I", image, table + 36, 0x60000020)   # CODE|EXECUTE|READ
    image[table + 40:table + 40 + len(data_name)] = data_name
    struct.pack_into("<I", image, table + 40 + 16, data)
    struct.pack_into("<I", image, table + 40 + 36, 0x40000040)  # INITIALIZED_DATA|READ
    return bytes(image) + b"\0" * (code + data)


class DesktopArtifacts(unittest.TestCase):
    """A recipe hands over a DIRECTORY; the adapter finds the binary in it."""

    def setUp(self):
        self.dir = tempfile.mkdtemp()

    def _write(self, rel, content, executable=False):
        path = os.path.join(self.dir, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as handle:
            handle.write(content)
        if executable:
            os.chmod(path, os.stat(path).st_mode | stat.S_IXUSR)
        return path

    def test_linux_bundle_launches_the_executable_and_sizes_every_elf(self):
        launcher, dart, engine = _elf(100, 50), _elf(5000, 3000), _elf(7000, 1000)
        exe = self._write("gallery", launcher, executable=True)
        self._write("lib/libapp.so", dart, executable=True)
        self._write("lib/libflutter_linux_gtk.so", engine)
        self._write("data/flutter_assets/AssetManifest.json", b"{}")
        adapter = platforms.LinuxAdapter(self.dir, self.dir)
        self.assertEqual(exe, adapter._executable("flutter"),
                         "a shared library with an executable bit is not the app")
        self.assertEqual(len(launcher) + len(dart) + len(engine), adapter.code_size("flutter"),
                         "the Dart image and the engine count whole, data included")

    def test_resources_linked_into_the_executable_are_not_code(self):
        # Codename One's native Linux port .incbin's the application's resources
        # between cn1res_<n> and cn1res_<n>_end; only those ranges are removed.
        binary = _elf(4000, 90000, symbols=[
            (b"cn1res_1", 0, True, 0x1000), (b"cn1res_1_end", 0, True, 0x1000 + 60000),
            (b"cn1res_2", 0, True, 0x20000), (b"cn1res_2_end", 0, True, 0x20000 + 25000)])
        self._write("Bench", binary, executable=True)
        self.assertEqual(len(binary) - 85000,
                         platforms.LinuxAdapter(self.dir, self.dir).code_size("codenameone"))

    def test_stripped_release_executable_subtracts_the_resource_section(self):
        # A release build strips every symbol, so the cn1res_<n> ranges are gone;
        # the .cn1res section header survives the strip and names the bytes.
        binary = _stripped_elf(4000, 3000, 85000)
        self._write("Bench", binary, executable=True)
        self.assertEqual(len(binary) - 85000,
                         platforms.LinuxAdapter(self.dir, self.dir).code_size("codenameone"))

    def test_apple_bundle_counts_every_macho_whole(self):
        # Class tables, string pools and Dart snapshot data are all part of the
        # compiled program; neither side embeds resources in a Mach-O.
        runner, app, engine = _macho(100, 9000), _macho(5000, 40000), _macho(7000, 1000)
        self._write("Runner.app/Runner", runner, executable=True)
        self._write("Runner.app/Frameworks/App.framework/App", app)
        self._write("Runner.app/Frameworks/Flutter.framework/Flutter", engine)
        self._write("Runner.app/Info.plist", b"<plist/>")
        self.assertEqual(len(runner) + len(app) + len(engine),
                         benchlib.macho_code_size(os.path.join(self.dir, "Runner.app")))

    def test_a_universal_binary_counts_the_arm64_slice_only(self):
        arm = _macho(4000, 10)
        self._write("Bench.app/Bench", _fat((0x01000007, _macho(9000, 10)), (0x0100000C, arm)))
        self.assertEqual(len(arm), benchlib.macho_code_size(os.path.join(self.dir, "Bench.app")))

    def test_a_java_class_file_is_not_a_universal_binary(self):
        # 0xCAFEBABE is also a class file; its version field is no slice count.
        self._write("Bench.app/A.class", b"\xca\xfe\xba\xbe\x00\x00\x00\x34" + b"\0" * 64)
        binary = _macho(300, 10)
        self._write("Bench.app/Bench", binary)
        self.assertEqual(len(binary), benchlib.macho_code_size(os.path.join(self.dir, "Bench.app")))

    def test_linux_ambiguity_fails_loudly(self):
        self._write("one", _elf(10, 0), executable=True)
        self._write("two", _elf(10, 0), executable=True)
        with self.assertRaises(platforms.Unavailable):
            platforms.LinuxAdapter(self.dir, self.dir)._executable("flutter")

    def test_windows_release_directory_sizes_every_pe_image(self):
        gallery, engine, dart = _pe(100, 400), _pe(9000, 2000), _elf(4000, 0)
        exe = self._write("gallery.exe", gallery)
        self._write("flutter_windows.dll", engine)
        # data/app.so is Flutter's Dart image, an ELF; it counts too.
        self._write("data/app.so", dart)
        adapter = platforms.WindowsAdapter(self.dir, self.dir)
        self.assertEqual(exe, adapter._executable("flutter"))
        self.assertEqual(len(gallery) + len(engine) + len(dart), benchlib.pe_code_size(self.dir))

    def test_windows_resources_section_is_not_code(self):
        # Codename One's Windows build embeds its resources as RCDATA in .rsrc.
        image = _pe(3000, 70000, data_name=b".rsrc")
        self._write("Bench.exe", image)
        self.assertEqual(len(image) - 70000, benchlib.pe_code_size(self.dir))

    def test_a_file_artifact_is_used_as_is(self):
        exe = self._write("Bench", _elf(10, 0), executable=True)
        self.assertEqual(exe, platforms.LinuxAdapter(exe, exe)._executable("codenameone"))


class AndroidInstall(unittest.TestCase):
    """The APK that was sized is the one launched, installed fresh."""

    def setUp(self):
        self.bin = tempfile.mkdtemp()
        self.log = os.path.join(self.bin, "calls.log")
        self.result = os.path.join(self.bin, "install_result")
        with open(self.result, "w") as handle:
            handle.write("Success")
        self.logcat = os.path.join(self.bin, "logcat")
        self._logcat("I System.out: BENCH:FIRSTFRAME after=81ms edtPasses=1")
        adb = os.path.join(self.bin, "adb")
        with open(adb, "w") as handle:
            handle.write("#!/bin/sh\n"
                         "echo \"$*\" >> '%s'\n"
                         "case \"$*\" in *\\ install\\ *|install\\ *) cat '%s';; "
                         "*'package compile'*) echo Success;; "
                         "*'logcat -d'*) cat '%s';; "
                         "*'am start'*) echo 'TotalTime: 123';; esac\n"
                         % (self.log, self.result, self.logcat))
        os.chmod(adb, 0o755)
        self._path = os.environ["PATH"]
        os.environ["PATH"] = self.bin + os.pathsep + self._path
        self._settle = platforms.SETTLE_S
        platforms.SETTLE_S = 0
        apk = os.path.join(self.bin, "app.apk")
        open(apk, "wb").close()
        self.adapter = platforms.AndroidAdapter(
            None, {"codenameone": "com.example.bench", "flutter": "com.x.gallery"},
            {"codenameone": ".Main", "flutter": ".MainActivity"},
            {"codenameone": apk, "flutter": apk})

    def tearDown(self):
        os.environ["PATH"] = self._path
        platforms.SETTLE_S = self._settle

    def _calls(self):
        with open(self.log) as handle:
            return [line.strip() for line in handle]

    def _logcat(self, *lines):
        with open(self.logcat, "w") as handle:
            handle.write("\n".join(lines) + "\n")

    def test_a_launch_that_drew_without_its_marker_is_not_a_measurement(self):
        # `am start -W` answers for a gallery that died in its first layout
        # too, faster than for a working one: the 2026-11-18 nightly published
        # that as an improvement.
        self._logcat("I ActivityManager: Displayed com.example.bench/.Main",
                     "I System.out: java.lang.ExceptionInInitializerError",
                     "I System.out: BENCH:FIRSTFRAME-INVALID after=3ms edtPasses=1")
        saved = platforms.Adapter._unmarked_reported
        platforms.Adapter._unmarked_reported = collections.Counter()
        err = io.StringIO()
        try:
            with contextlib.redirect_stderr(err):
                measured = self.adapter.launch_and_time("codenameone")
        finally:
            platforms.Adapter._unmarked_reported = saved
        self.assertEqual((None, None, None), measured)
        self.assertIn("| I System.out: java.lang.ExceptionInInitializerError", err.getvalue())
        self.assertNotIn("ActivityManager", err.getvalue())
        self.assertFalse([c for c in self._calls() if "meminfo" in c],
                         "no memory figure for a launch that does not count")

    def test_a_marked_launch_is_timed_by_the_platform(self):
        self.assertEqual(123.0, self.adapter.launch_and_time("codenameone")[0])

    def test_uninstalls_then_installs_before_the_first_launch_only(self):
        cold, _, _ = self.adapter.launch_and_time("codenameone")
        self.adapter.launch_and_time("codenameone")
        calls = self._calls()
        installs = [c for c in calls if c.startswith("install")]
        self.assertEqual(1, len(installs), "once per run, not per launch: %s" % calls)
        self.assertLess(calls.index("uninstall com.example.bench"), calls.index(installs[0]))
        first_start = next(i for i, c in enumerate(calls) if "am start" in c)
        self.assertLess(calls.index(installs[0]), first_start, "installed before it is launched")
        compile_at = calls.index("shell cmd package compile -m speed -f com.example.bench")
        self.assertLess(compile_at, first_start, "compiled to steady state before any launch")
        starts = [c for c in calls if "am start" in c]
        self.assertEqual(platforms.ANDROID_WARMUP_LAUNCHES + 2, len(starts),
                         "the untimed warm-up launches, then the two timed ones")
        self.assertEqual(123.0, cold)

    def test_a_failed_install_is_reported_not_measured(self):
        with open(self.result, "w") as handle:
            handle.write("Failure [INSTALL_PARSE_FAILED_NO_CERTIFICATES]")
        with self.assertRaises(platforms.Unavailable) as caught:
            self.adapter.launch_and_time("flutter")
        self.assertIn("NO_CERTIFICATES", str(caught.exception))
        self.assertFalse(any("am start" in c for c in self._calls()),
                         "nothing may be timed when the install failed")


class AndroidSizing(unittest.TestCase):
    """Sizes are for the one ABI a phone is delivered, on both sides."""

    def _apk(self, entries):
        import zipfile
        path = os.path.join(tempfile.mkdtemp(), "app.apk")
        with zipfile.ZipFile(path, "w", zipfile.ZIP_STORED) as archive:
            for name, size in entries:
                archive.writestr(name, b"x" * size)
        return path

    def _adapter(self, apk):
        return platforms.AndroidAdapter(None, {"codenameone": "a", "flutter": "b"},
                                        {"codenameone": ".A", "flutter": ".B"},
                                        {"codenameone": apk, "flutter": apk})

    def test_a_fat_apk_counts_one_abi(self):
        apk = self._apk([("classes.dex", 1000), ("lib/arm64-v8a/libapp.so", 5000),
                         ("lib/x86_64/libapp.so", 5000), ("lib/armeabi-v7a/libapp.so", 5000),
                         ("assets/flutter_assets/a.png", 2000)])
        adapter = self._adapter(apk)
        self.assertEqual(6000, adapter.code_size("flutter"),
                         "the dex and the arm64 libraries, not all three ABIs")
        delivered = adapter.delivered_size("flutter")
        self.assertLess(delivered, os.path.getsize(apk) - 9900)
        self.assertGreater(delivered, 8000, "the arm64 slice, the dex and the assets stay")

    def test_a_single_abi_apk_is_its_own_size(self):
        apk = self._apk([("classes.dex", 4000), ("lib/arm64-v8a/libcn1.so", 700),
                         ("assets/a.png", 2000)])
        adapter = self._adapter(apk)
        self.assertEqual(os.path.getsize(apk), adapter.delivered_size("codenameone"))
        self.assertEqual(4700, adapter.code_size("codenameone"))


if __name__ == "__main__":
    unittest.main()
