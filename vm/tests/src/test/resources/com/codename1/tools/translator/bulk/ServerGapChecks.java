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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.Externalizable;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InvalidClassException;
import java.io.NotSerializableException;
import java.io.ObjectInput;
import java.io.ObjectInputStream;
import java.io.ObjectOutput;
import java.io.ObjectOutputStream;
import java.io.OptionalDataException;
import java.io.OutputStreamWriter;
import java.io.Serializable;
import java.io.StreamCorruptedException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/// What issue #6543 found missing for a server: two charsets, bounded thread
/// pools, HMAC, java.nio.file and the object streams.
public final class ServerGapChecks {
    private ServerGapChecks() {
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            String s = Integer.toHexString(bytes[i] & 0xff);
            sb.append(s.length() == 1 ? "0" : "").append(s);
        }
        return sb.toString();
    }

    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) values[i];
        }
        return out;
    }

    /// Externalizable, as a session store writes one.
    public static class Note implements Externalizable {
        private static final long serialVersionUID = 42L;
        String title;
        int count;
        byte[] body = new byte[0];
        Object link;

        public Note() {
        }

        Note(String title, int count, byte[] body, Object link) {
            this.title = title;
            this.count = count;
            this.body = body;
            this.link = link;
        }

        public void writeExternal(ObjectOutput out) throws IOException {
            out.writeUTF(title);
            out.writeInt(count);
            out.writeInt(body.length);
            out.write(body);
            out.writeObject(link);
            out.writeLong(-2L);
            out.writeDouble(1.5);
            out.writeBoolean(true);
            out.writeChar('\u20ac');
            out.writeShort(-3);
            out.writeByte(200);
            out.writeFloat(0.25f);
        }

        public void readExternal(ObjectInput in) throws IOException, ClassNotFoundException {
            title = in.readUTF();
            count = in.readInt();
            body = new byte[in.readInt()];
            in.readFully(body);
            link = in.readObject();
            title += in.readLong() + "/" + in.readDouble() + "/" + in.readBoolean() + "/" + in.readChar()
                    + "/" + in.readShort() + "/" + in.readUnsignedByte() + "/" + in.readFloat();
        }
    }

    /// A subclass, whose superclass the stream describes too. Leaves data unread.
    public static final class Memo extends Note {
        private static final long serialVersionUID = -7L;

        public Memo() {
        }

        Memo(String title) {
            super(title, 1, new byte[0], null);
        }

        public void writeExternal(ObjectOutput out) throws IOException {
            super.writeExternal(out);
            out.writeInt(9);
            out.writeObject("unread");
            out.writeInt(10);
        }
    }

    /// Has no constructor a stream can call.
    public static final class Closed implements Externalizable {
        private static final long serialVersionUID = 1L;

        Closed(int x) {
        }

        public void writeExternal(ObjectOutput out) {
        }

        public void readExternal(ObjectInput in) {
        }
    }

    /// Declares no serialVersionUID.
    public static final class Unnumbered implements Externalizable {
        public Unnumbered() {
        }

        public void writeExternal(ObjectOutput out) {
        }

        public void readExternal(ObjectInput in) {
        }
    }

    /// The JDK would call its readResolve.
    public static class Resolved implements Externalizable {
        private static final long serialVersionUID = 1L;

        public Resolved() {
        }

        public void writeExternal(ObjectOutput out) {
        }

        public void readExternal(ObjectInput in) {
        }

        protected Object readResolve() {
            return this;
        }
    }

    /// Inherits a readResolve.
    public static final class Inherited extends Resolved {
        private static final long serialVersionUID = 1L;

        public Inherited() {
        }
    }

    /// Serializable by reflection alone.
    static final class Plain implements Serializable {
    }

    private static byte[] written(Object... objects) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ObjectOutputStream out = new ObjectOutputStream(bytes);
        for (Object o : objects) {
            out.writeObject(o);
        }
        out.close();
        return bytes.toByteArray();
    }

    private static ObjectInputStream reader(byte[] data) throws IOException {
        return new ObjectInputStream(new ByteArrayInputStream(data));
    }

    private static void show(String key, Note n) {
        Bulk.p(key, (n instanceof Memo) + ":" + n.title + ":" + n.count + ":" + n.body.length);
    }

    private static void delete(File f) {
        File[] children = f.isDirectory() ? f.listFiles() : null;
        if (children != null) {
            for (File c : children) {
                delete(c);
            }
        }
        f.delete();
    }

    private static List<String> names(Stream<Path> paths, Path root) {
        List<String> out = paths.map(p -> root.relativize(p).toString()).collect(Collectors.toList());
        Collections.sort(out);
        return out;
    }

    private static ThreadPoolExecutor pool(int core, int max, int capacity) {
        return new ThreadPoolExecutor(core, max, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(capacity));
    }

    private static Runnable waiting(CountDownLatch started, CountDownLatch release) {
        return () -> {
            started.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
    }

    public static void run() {
        charsets();
        pools();
        macs();
        files();
        objects();
    }

    private static void charsets() {
        Bulk.check("ServerGap.charsetNamesAndAliases", () -> {
            for (String n : new String[] {"UTF-16BE", "utf_16be", "X-UTF-16BE", "UnicodeBigUnmarked", "ISO-10646-UCS-2",
                "windows-1252", "CP1252", "ibm-1252", "ibm1252", "cp5348"}) {
                Bulk.p(n, Charset.forName(n).name());
            }
            Bulk.p("constant", StandardCharsets.UTF_16BE.name());
            Bulk.p("reader", new InputStreamReader(new ByteArrayInputStream(new byte[0]), "UTF-16BE").getEncoding()
                    + "," + new InputStreamReader(new ByteArrayInputStream(new byte[0]), "windows-1252").getEncoding());
        });
        Bulk.check("ServerGap.windows1252BothWays", () -> {
            byte[] all = new byte[256];
            for (int i = 0; i < all.length; i++) {
                all[i] = (byte) i;
            }
            String text = new String(all, "windows-1252");
            Bulk.p("decoded", text);
            Bulk.p("back", hex(text.getBytes("windows-1252")));
            Bulk.p("unmappable", hex("a\u0100\ud83d\ude00\ud83d!\u0080\u009f\ufffd".getBytes(Charset.forName("windows-1252"))));
        });
        Bulk.check("ServerGap.utf16beBothWays", () -> {
            String text = "a\u00e9\u20ac\ud83d\ude00\u0000z";
            byte[] encoded = text.getBytes(StandardCharsets.UTF_16BE);
            Bulk.p("encoded", hex(encoded));
            Bulk.p("same", text.equals(new String(encoded, "UTF-16BE")));
            Bulk.p("part", new String(encoded, 2, 4, StandardCharsets.UTF_16BE));
            Bulk.p("empty", new String(new byte[0], StandardCharsets.UTF_16BE).length() + "," + "".getBytes("UTF-16BE").length);
            Bulk.p("lone", hex("x\ud83dy\ude00\ud83d".getBytes("UTF-16BE")));
            int[][] bad = {{0}, {0, 65, 0}, {0xd8, 0}, {0xd8, 0, 0}, {0xd8, 0, 0, 65, 0, 66}, {0xdc, 0, 0, 66},
                {0xd8, 0, 0xd8, 0, 0xdc, 0}, {0xfe, 0xff, 0, 65}};
            for (int i = 0; i < bad.length; i++) {
                Bulk.p("bad" + i, new String(bytes(bad[i]), "UTF-16BE"));
            }
        });
        Bulk.check("ServerGap.readersAndWritersUseTheCharsets", () -> {
            for (String cs : new String[] {"UTF-16BE", "windows-1252"}) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                OutputStreamWriter w = new OutputStreamWriter(out, cs);
                w.write("line \u20ac\u00e9");
                w.write('!');
                w.close();
                Bulk.p(cs, hex(out.toByteArray()));
                InputStreamReader r = new InputStreamReader(new ByteArrayInputStream(out.toByteArray()), cs);
                StringBuilder sb = new StringBuilder();
                int c;
                while ((c = r.read()) >= 0) {
                    sb.append((char) c);
                }
                Bulk.p(cs + ".read", sb);
            }
        });
        Bulk.check("ServerGap.writeBytes", () -> {
            if (Bulk.skipOnHotSpot(Bulk.hotSpotIsJava8(), "writeBytes is Java 11")) {
                return;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(1);
            out.writeBytes(bytes(1, 2, 3));
            out.writeBytes(new byte[0]);
            out.writeBytes(bytes(4));
            Bulk.p("bytes", hex(out.toByteArray()));
            Bulk.pThrown("null", NullPointerException.class, () -> out.writeBytes(null));
        });
    }

    private static void pools() {
        Bulk.check("ServerGap.aBoundedPoolGrowsThenRejects", () -> {
            ThreadPoolExecutor pool = pool(1, 2, 1);
            CountDownLatch release = new CountDownLatch(1);
            CountDownLatch first = new CountDownLatch(1);
            CountDownLatch third = new CountDownLatch(1);
            AtomicInteger queued = new AtomicInteger();
            pool.execute(waiting(first, release));
            first.await();
            pool.execute(() -> queued.incrementAndGet());
            Bulk.p("queued", pool.getPoolSize() + "," + pool.getQueue().size() + "," + pool.getQueue().remainingCapacity());
            pool.execute(waiting(third, release));
            third.await();
            Bulk.p("grown", pool.getPoolSize() + "," + pool.getActiveCount() + "," + pool.getTaskCount());
            Bulk.pThrown("rejected", RejectedExecutionException.class, () -> pool.execute(() -> { }));
            Bulk.pThrown("submitRejected", RejectedExecutionException.class, () -> pool.submit(() -> 1));
            release.countDown();
            pool.shutdown();
            Bulk.p("ended", pool.awaitTermination(20, TimeUnit.SECONDS));
            Bulk.p("ran", queued.get() + "," + pool.getCompletedTaskCount() + "," + pool.getLargestPoolSize()
                    + "," + pool.getPoolSize() + "," + pool.isTerminated() + "," + pool.isTerminating());
            Bulk.pThrown("afterShutdown", RejectedExecutionException.class, () -> pool.execute(() -> { }));
        });
        Bulk.check("ServerGap.rejectionPolicies", () -> {
            ThreadPoolExecutor pool = pool(1, 1, 1);
            CountDownLatch release = new CountDownLatch(1);
            CountDownLatch first = new CountDownLatch(1);
            List<String> ran = Collections.synchronizedList(new ArrayList<String>());
            pool.execute(waiting(first, release));
            first.await();
            pool.execute(() -> ran.add("oldest"));
            pool.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
            Thread me = Thread.currentThread();
            pool.execute(() -> ran.add("caller " + (Thread.currentThread() == me)));
            pool.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
            pool.execute(() -> ran.add("discarded"));
            pool.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardOldestPolicy());
            pool.execute(() -> ran.add("newest"));
            pool.setRejectedExecutionHandler((r, e) -> ran.add("custom " + (e == pool)));
            pool.execute(() -> ran.add("never"));
            release.countDown();
            pool.shutdown();
            pool.awaitTermination(20, TimeUnit.SECONDS);
            Bulk.p("ran", ran);
            pool.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
            pool.execute(() -> ran.add("after shutdown"));
            Bulk.p("size", ran.size());
        });
        Bulk.check("ServerGap.shutdownNowAnswersWhatWaited", () -> {
            ThreadPoolExecutor pool = pool(1, 1, 5);
            CountDownLatch first = new CountDownLatch(1);
            AtomicInteger interrupted = new AtomicInteger();
            pool.execute(() -> {
                first.countDown();
                try {
                    Thread.sleep(60000);
                } catch (InterruptedException e) {
                    interrupted.incrementAndGet();
                }
            });
            first.await();
            Runnable a = () -> interrupted.addAndGet(100);
            Runnable b = () -> interrupted.addAndGet(100);
            pool.execute(a);
            pool.execute(b);
            Bulk.p("removed", pool.remove(a) + "," + pool.remove(a));
            List<Runnable> left = pool.shutdownNow();
            Bulk.p("left", left.size() + "," + (left.get(0) == b));
            Bulk.p("ended", pool.awaitTermination(20, TimeUnit.SECONDS));
            Bulk.p("interrupted", interrupted.get());
        });
        Bulk.check("ServerGap.poolHooksAndResults", () -> {
            List<String> calls = Collections.synchronizedList(new ArrayList<String>());
            ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<Runnable>()) {
                protected void beforeExecute(Thread t, Runnable r) {
                    calls.add("before " + (t == Thread.currentThread()));
                }

                protected void afterExecute(Runnable r, Throwable t) {
                    calls.add("after " + t);
                }

                protected void terminated() {
                    calls.add("terminated");
                }
            };
            Future<Integer> f = pool.submit(() -> 7);
            Bulk.p("result", f.get().intValue());
            Future<Integer> bad = pool.submit(() -> {
                throw new IOException("x");
            });
            Bulk.pThrown("failed", java.util.concurrent.ExecutionException.class, () -> bad.get());
            pool.shutdown();
            pool.awaitTermination(20, TimeUnit.SECONDS);
            Bulk.p("calls", calls);
        });
        Bulk.check("ServerGap.poolArguments", () -> {
            Bulk.pThrown("core", IllegalArgumentException.class, () -> pool(-1, 1, 1));
            Bulk.pThrown("max", IllegalArgumentException.class, () -> pool(0, 0, 1));
            Bulk.pThrown("less", IllegalArgumentException.class, () -> pool(2, 1, 1));
            Bulk.pThrown("queue", NullPointerException.class,
                    () -> new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, null));
            ThreadPoolExecutor pool = pool(1, 3, 4);
            Bulk.pThrown("task", NullPointerException.class, () -> pool.execute(null));
            pool.setMaximumPoolSize(5);
            pool.setCorePoolSize(4);
            pool.setKeepAliveTime(2, TimeUnit.MINUTES);
            pool.allowCoreThreadTimeOut(true);
            Bulk.p("set", pool.getCorePoolSize() + "," + pool.getMaximumPoolSize() + ","
                    + pool.getKeepAliveTime(TimeUnit.SECONDS) + "," + pool.allowsCoreThreadTimeOut());
            pool.shutdown();
            Bulk.p("empty", pool.awaitTermination(20, TimeUnit.SECONDS));
        });
        Bulk.check("ServerGap.manyTasksThroughASmallPool", () -> {
            ThreadPoolExecutor pool = pool(2, 4, 8);
            pool.setKeepAliveTime(1, TimeUnit.MILLISECONDS);
            pool.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
            AtomicInteger sum = new AtomicInteger();
            for (int i = 0; i < 5000; i++) {
                final int n = i;
                pool.execute(() -> sum.addAndGet(n));
            }
            pool.shutdown();
            Bulk.p("ended", pool.awaitTermination(60, TimeUnit.SECONDS));
            Bulk.p("sum", sum.get());
        });
    }

    private static void macs() {
        Bulk.check("ServerGap.hmac", () -> {
            byte[] shortKey = "key".getBytes("UTF-8");
            byte[] longKey = new byte[200];
            for (int i = 0; i < longKey.length; i++) {
                longKey[i] = (byte) (i * 7);
            }
            byte[] data = "The quick brown fox jumps over the lazy dog".getBytes("UTF-8");
            for (String name : new String[] {"HmacSHA256", "HmacSHA1", "HmacSHA512", "hmacsha384"}) {
                Mac mac = Mac.getInstance(name);
                Bulk.p(name, mac.getAlgorithm() + "," + mac.getMacLength());
                mac.init(new SecretKeySpec(shortKey, name));
                Bulk.p(name + ".short", hex(mac.doFinal(data)));
                mac.update(data, 0, 10);
                mac.update(data[10]);
                mac.update(data, 11, data.length - 11);
                Bulk.p(name + ".again", hex(mac.doFinal()));
                mac.update(data);
                mac.reset();
                Bulk.p(name + ".empty", hex(mac.doFinal()));
                mac.init(new SecretKeySpec(longKey, 3, 180, name));
                Bulk.p(name + ".long", hex(mac.doFinal(data)));
            }
            Bulk.pThrown("algorithm", NoSuchAlgorithmException.class, () -> Mac.getInstance("HmacNothing"));
            Bulk.pThrown("noKey", IllegalStateException.class, () -> Mac.getInstance("HmacSHA256").doFinal());
            Bulk.pThrown("nullKey", InvalidKeyException.class, () -> Mac.getInstance("HmacSHA256").init(null));
        });
        Bulk.check("ServerGap.secretKeySpec", () -> {
            SecretKeySpec k = new SecretKeySpec(bytes(1, 2, 3), 1, 2, "AES");
            Bulk.p("key", k.getAlgorithm() + "," + k.getFormat() + "," + hex(k.getEncoded()));
            Bulk.p("equal", k.equals(new SecretKeySpec(bytes(2, 3), "aes")) + ","
                    + k.equals(new SecretKeySpec(bytes(2, 4), "AES")));
            Bulk.pThrown("empty", IllegalArgumentException.class, () -> new SecretKeySpec(new byte[0], "AES"));
            Bulk.pThrown("null", IllegalArgumentException.class, () -> new SecretKeySpec(null, "AES"));
        });
    }

    private static void files() {
        Bulk.check("ServerGap.pathArithmetic", () -> {
            String[] all = {"", "/", "a", "/a/b/c", "a//b/", "a/./b/../c", "../x", "/../y", "a/..", "."};
            for (String s : all) {
                Path p = Paths.get(s);
                Bulk.p("<" + s + ">", p + "|" + p.normalize() + "|" + p.getParent() + "|" + p.getFileName() + "|"
                        + p.getNameCount() + "|" + p.isAbsolute() + "|" + p.getRoot() + "|" + p.resolve("n/m")
                        + "|" + p.resolve("/abs") + "|" + p.resolveSibling("s"));
            }
            Path base = Paths.get("/srv", "files");
            Bulk.p("inside", base.resolve("../../etc/passwd").normalize().startsWith(base) + ","
                    + base.resolve("x/../y").normalize().startsWith(base) + ","
                    + Paths.get("/srv/files2").startsWith(base));
            Bulk.p("relative", base.relativize(Paths.get("/srv/other/z")));
            Bulk.p("ends", base.endsWith("files") + "," + base.endsWith("iles"));
            Bulk.p("equal", base.equals(Paths.get("/srv//files/")) + "," + base.compareTo(Paths.get("/srv/a")));
            Bulk.p("file", base.toFile().getPath() + "," + new File("a/b").toPath());
        });
        Bulk.check("ServerGap.filesMoveAndWalk", () -> {
            File dir = new File("server-gap-files");
            delete(dir);
            Path root = dir.toPath();
            Files.createDirectories(root.resolve("a/b"));
            Files.createDirectories(root.resolve("a/b"));
            Files.write(root.resolve("a/one.txt"), "one".getBytes("UTF-8"));
            Files.write(root.resolve("a/b/two.txt"), "two".getBytes("UTF-8"));
            Files.write(root.resolve("a/b/two.txt"), "+".getBytes("UTF-8"), StandardOpenOption.APPEND);
            Bulk.p("walk", names(Files.walk(root), root));
            Bulk.p("depth1", names(Files.walk(root, 1), root));
            Bulk.p("depth0", names(Files.walk(root, 0), root));
            Bulk.p("file", names(Files.walk(root.resolve("a/one.txt")), root));
            Bulk.p("list", names(Files.list(root.resolve("a")), root));
            Bulk.p("parentFirst", Files.walk(root).findFirst().get().equals(root));
            Path one = root.resolve("a/one.txt");
            Path two = root.resolve("a/b/two.txt");
            Bulk.pThrown("moveOnto", FileAlreadyExistsException.class, () -> Files.move(one, two));
            Files.move(one, two, StandardCopyOption.ATOMIC_MOVE);
            Bulk.p("replaced", new String(Files.readAllBytes(two), "UTF-8") + "," + Files.exists(one));
            Files.copy(two, one);
            Files.write(one, "new".getBytes("UTF-8"));
            Files.move(one, two, StandardCopyOption.REPLACE_EXISTING);
            Bulk.p("again", new String(Files.readAllBytes(two), "UTF-8") + "," + Files.size(two));
            Files.move(root.resolve("a/b"), root.resolve("c"), StandardCopyOption.ATOMIC_MOVE);
            Bulk.p("directory", names(Files.walk(root), root));
            Bulk.pThrown("missing", NoSuchFileException.class, () -> Files.move(one, two));
            Bulk.pThrown("missingAtomic", NoSuchFileException.class,
                    () -> Files.move(one, two, StandardCopyOption.ATOMIC_MOVE));
            Bulk.pThrown("noDirectory", FileSystemException.class, () -> Files.write(root.resolve("q/r"), new byte[1]));
            Bulk.pThrown("walkMissing", NoSuchFileException.class, () -> Files.walk(root.resolve("q")));
            Bulk.pThrown("notEmpty", DirectoryNotEmptyException.class, () -> Files.delete(root.resolve("c")));
            Bulk.pThrown("createNew", FileAlreadyExistsException.class,
                    () -> Files.write(root.resolve("c/two.txt"), new byte[1], StandardOpenOption.CREATE_NEW));
            Bulk.p("deleted", Files.deleteIfExists(root.resolve("c/two.txt")) + ","
                    + Files.deleteIfExists(root.resolve("c/two.txt")));
            Bulk.p("kinds", Files.isDirectory(root) + "," + Files.isRegularFile(root) + "," + Files.notExists(one));
            delete(dir);
        });
        Bulk.check("ServerGap.filesNeverDeleteADirectorysContents", () -> {
            File dir = new File("server-gap-caf\u00e9");
            delete(dir);
            Path root = dir.toPath();
            Files.createDirectory(root);
            Path inside = root.resolve("Inside");
            Files.createDirectory(inside);
            Files.write(inside.resolve("kept.txt"), "kept".getBytes("UTF-8"));
            for (Path p : new Path[] {root, root.toAbsolutePath(), inside}) {
                Bulk.p("link", Files.isSymbolicLink(p) + "," + Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS));
                Bulk.pThrown("notEmpty", DirectoryNotEmptyException.class, () -> Files.delete(p));
            }
            // Another spelling of the same directory where the volume ignores case.
            Path other = root.resolve("INSIDE");
            Bulk.p("spelling", Files.exists(other)
                    ? Bulk.thrown(DirectoryNotEmptyException.class, () -> Files.delete(other))
                    : "DirectoryNotEmptyException");
            Bulk.p("top", Files.isSymbolicLink(Paths.get("/usr")) + ","
                    + Files.isDirectory(Paths.get("/usr"), LinkOption.NOFOLLOW_LINKS));
            Path accented = inside.resolve("\u00fc \u4e2d.txt");
            Files.write(accented, new byte[2]);
            Bulk.p("accentedPath", accented.toFile().getAbsolutePath().endsWith("caf\u00e9/Inside/\u00fc \u4e2d.txt"));
            long total = 0;
            for (Object found : Files.walk(root).toArray()) {
                total += Files.isRegularFile((Path) found) ? Files.size((Path) found) : 100;
            }
            Bulk.p("accentedWalk", total);
            Bulk.p("kept", Files.size(inside.resolve("kept.txt")));
            Bulk.p("toNothing", dir.renameTo(new File("")));
            delete(dir);
        });
        Bulk.check("ServerGap.filesText", () -> {
            if (Bulk.skipOnHotSpot(Bulk.hotSpotIsJava8(), "readString is Java 11")) {
                return;
            }
            Path p = Paths.get("server-gap-text");
            Files.writeString(p, "caf\u00e9 \ud83d\ude00");
            Bulk.p("text", Files.readString(p));
            Files.write(p, new byte[] {(byte) 0xef, (byte) 0xbb, (byte) 0xbf, 65});
            Bulk.p("mark", Files.readString(p).length());
            Files.writeString(p, "\u20ac", Charset.forName("windows-1252"));
            // Not readString: JDK 19 misreads a single byte charset there (JDK-8299600).
            Bulk.p("windows", new String(Files.readAllBytes(p), "windows-1252") + "," + Files.size(p));
            Bulk.pThrown("malformed", CharacterCodingException.class, () -> Files.readString(p));
            Bulk.pThrown("unmappable", CharacterCodingException.class,
                    () -> Files.writeString(p, "\u20ac", StandardCharsets.ISO_8859_1));
            Files.delete(p);
        });
    }

    private static void objects() {
        Bulk.check("ServerGap.objectStreamBytes", () -> {
            Bulk.p("simple", hex(written("text", null, "", "\u20ac\u0000")));
            Bulk.p("note", hex(written(new Note("t", 5, bytes(1, 2), null))));
            Bulk.p("memo", hex(written(new Memo("m"), new Note("n", 1, new byte[0], "s"))));
            Bulk.p("long", hex(written(new Note("big", 1, new byte[1500], null))));
            String shared = "shared";
            Bulk.p("references", hex(written(shared, shared, new Note(shared, 1, new byte[0], shared))));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ObjectOutputStream out = new ObjectOutputStream(bytes);
            out.writeInt(3);
            out.write(new byte[2000]);
            out.flush();
            out.writeUTF("after");
            out.writeObject(shared);
            out.reset();
            out.writeObject(shared);
            out.writeBytes("ab");
            out.writeChars("cd");
            out.close();
            Bulk.p("mixed", hex(bytes.toByteArray()));
        });
        Bulk.check("ServerGap.objectStreamRoundTrip", () -> {
            Note inner = new Note("inner", 2, new byte[1500], null);
            ObjectInputStream in = reader(written(new Note("outer", 1, bytes(9), inner), inner, new Memo("memo"), "end"));
            Note outer = (Note) in.readObject();
            show("outer", outer);
            show("inner", (Note) outer.link);
            Bulk.p("same", in.readObject() == outer.link);
            show("memo", (Note) in.readObject());
            Bulk.p("end", in.readObject());
            Bulk.p("eof", in.read());
            Bulk.pThrown("past", EOFException.class, () -> in.readObject());
            char[] many = new char[70000];
            java.util.Arrays.fill(many, 'x');
            Bulk.p("longString", ((String) reader(written(new String(many))).readObject()).length());
        });
        Bulk.check("ServerGap.objectStreamRefusals", () -> {
            Bulk.pThrown("plain", NotSerializableException.class, () -> written(new Object()));
            Bulk.pThrown("header", StreamCorruptedException.class, () -> reader(new byte[8]));
            Bulk.pThrown("short", EOFException.class, () -> reader(new byte[1]));
            byte[] good = written(new Note("t", 5, bytes(1, 2), null));
            byte[] uid = good.clone();
            // magic 4, TC_OBJECT, TC_CLASSDESC, name length 2, name, then the uid
            uid[8 + Note.class.getName().length()] ^= 1;
            Bulk.pThrown("uid", InvalidClassException.class, () -> reader(uid).readObject());
            byte[] name = good.clone();
            name[8] = 'Z';
            Bulk.pThrown("name", ClassNotFoundException.class, () -> reader(name).readObject());
            byte[] cut = java.util.Arrays.copyOf(good, good.length - 6);
            Bulk.pThrown("cut", IOException.class, () -> reader(cut).readObject());
            Bulk.pThrown("constructor", InvalidClassException.class, () -> reader(written(new Closed(1))).readObject());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ObjectOutputStream out = new ObjectOutputStream(bytes);
            out.writeInt(1);
            out.close();
            Bulk.pThrown("data", OptionalDataException.class, () -> reader(bytes.toByteArray()).readObject());
        });
        Bulk.cn1Only("ServerGap.objectStreamsNeedNoReflection", () -> {
            Bulk.expectEquals("NotSerializableException",
                    Bulk.thrown(NotSerializableException.class, () -> written(new Plain())), "a plain Serializable");
            Bulk.expectEquals("InvalidClassException",
                    Bulk.thrown(InvalidClassException.class, () -> written(new Unnumbered())), "no serialVersionUID");
            Bulk.expectEquals("InvalidClassException",
                    Bulk.thrown(InvalidClassException.class, () -> written(new Resolved())), "readResolve");
            Bulk.expectEquals("InvalidClassException",
                    Bulk.thrown(InvalidClassException.class, () -> written(new Inherited())), "inherited readResolve");
        });
    }
}
