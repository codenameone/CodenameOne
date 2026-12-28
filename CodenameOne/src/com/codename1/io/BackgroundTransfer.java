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
package com.codename1.io;

import com.codename1.impl.HandlesSilentFailure;
import com.codename1.ui.CN;
import com.codename1.ui.events.ActionListener;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// File downloads and uploads with progress and a completion listener.
///
/// Transfers run on the network thread and report on the EDT. They continue
/// while the app is in the background for as long as the operating system
/// keeps the process alive. `#isProcessIndependent()` tells whether the
/// platform hands transfers to a system service that also survives the
/// process; it answers false on every platform today, so a transfer that
/// matters should be restarted when the app launches and finds it
/// incomplete.
///
/// ```java
/// String dest = FileSystemStorage.getInstance().getAppHomePath() + "video.mp4";
/// BackgroundTransfer.download("https://example.com/video.mp4", dest,
///         new BackgroundTransfer.Listener() {
///     public void onProgress(BackgroundTransfer.Transfer t, long done, long total) {
///         Log.p("Downloaded " + done + " of " + total);
///     }
///
///     public void onComplete(BackgroundTransfer.Transfer t, boolean success, int status) {
///         Log.p("Download finished: " + success);
///     }
/// });
/// ```
public final class BackgroundTransfer {
    private static final List<Transfer> ACTIVE = new ArrayList<Transfer>();
    private static final ProgressHolder PROGRESS = new ProgressHolder();
    /// The temporary files of downloads that ended without an answer, which are
    /// not used again while the application runs.
    private static final Set<String> ABANDONED = new HashSet<String>();

    private BackgroundTransfer() {
    }

    /// Receives transfer progress and completion on the EDT.
    public interface Listener {
        /// Called as bytes move.
        ///
        /// #### Parameters
        ///
        /// - `transfer`: the transfer
        ///
        /// - `done`: bytes transferred so far
        ///
        /// - `total`: total bytes, or -1 when unknown
        void onProgress(Transfer transfer, long done, long total);

        /// Called once when the transfer ends.
        ///
        /// #### Parameters
        ///
        /// - `transfer`: the transfer
        ///
        /// - `success`: true when the server answered with a 2xx status
        ///
        /// - `status`: the HTTP status, or -1 for a network error or cancel
        void onComplete(Transfer transfer, boolean success, int status);
    }

    /// A transfer started by `#download` or `#upload`.
    public static final class Transfer {
        private final String url;
        private final String path;
        private final boolean upload;
        private final Listener listener;
        private ConnectionRequest request;
        private boolean done;
        /// Where a download goes until it is complete.
        String part;

        Transfer(String url, String path, boolean upload, Listener listener) {
            this.url = url;
            this.path = path;
            this.upload = upload;
            this.listener = listener;
        }

        /// The remote URL.
        ///
        /// #### Returns
        ///
        /// the URL
        public String getUrl() {
            return url;
        }

        /// The local file path.
        ///
        /// #### Returns
        ///
        /// the `FileSystemStorage` path
        public String getPath() {
            return path;
        }

        /// True for an upload.
        ///
        /// #### Returns
        ///
        /// true for an upload, false for a download
        public boolean isUpload() {
            return upload;
        }

        /// True once the transfer completed, failed or was cancelled.
        ///
        /// #### Returns
        ///
        /// true when finished
        public boolean isDone() {
            return done;
        }

        /// Cancels the transfer. The listener gets `onComplete` with false.
        public void cancel() {
            if (!done && request != null) {
                request.kill();
                finish(-1);
            }
        }

        void progress(long sent, long total) {
            if (!done && listener != null) {
                listener.onProgress(this, sent, total);
            }
        }

        void finish(int responseCode) {
            if (done) {
                return;
            }
            done = true;
            int status = responseCode;
            boolean ok = status >= 200 && status < 300;
            // A download goes to a temporary file beside the target; only a
            // complete 2xx response replaces the target.
            if (!upload && !commitDownload(part, path, ok) && ok) {
                status = -1;
            }
            if (part != null && status < 0) {
                // Its network thread can be at it still: a timeout is told before
                // the request is killed. What that writes yet, a download to this
                // target deletes when the application runs the next time.
                ABANDONED.add(part);
            }
            ACTIVE.remove(this);
            if (ACTIVE.isEmpty() && PROGRESS.listener != null) {
                NetworkManager.getInstance().removeProgressListener(PROGRESS.listener);
                PROGRESS.listener = null;
            }
            if (listener != null) {
                listener.onComplete(this, status >= 200 && status < 300, status);
            }
        }
    }

    /// True when transfers are handed to a system service that survives the
    /// app process.
    ///
    /// #### Returns
    ///
    /// false on every platform today
    public static boolean isProcessIndependent() {
        return false;
    }

    /// Downloads a URL into a file.
    ///
    /// #### Parameters
    ///
    /// - `url`: the URL to fetch
    ///
    /// - `destinationPath`: the `FileSystemStorage` path to write. The data
    ///   goes to the same path plus `.part` first, or `.part2` and so on while
    ///   another download uses that, and replaces the target only when the
    ///   response succeeded; a failed or cancelled download leaves the target
    ///   as it was. While it is replaced the old file has the same path plus
    ///   `.part.old`
    ///
    /// - `listener`: progress and completion listener; may be null
    ///
    /// #### Returns
    ///
    /// the transfer
    public static Transfer download(String url, String destinationPath, Listener listener) {
        if (url == null || destinationPath == null) {
            throw new IllegalArgumentException("url and destinationPath are required");
        }
        Transfer t = new Transfer(url, destinationPath, false, listener);
        DownloadRequest r = new DownloadRequest(t);
        r.setUrl(url);
        r.setPost(false);
        recover(destinationPath);
        t.part = freePart(destinationPath);
        deleteOldParts(destinationPath);
        r.setDestinationFile(t.part);
        start(t, r);
        return t;
    }

    /// Uploads a file as a multipart form POST.
    ///
    /// #### Parameters
    ///
    /// - `url`: the URL to post to
    ///
    /// - `filePath`: the `FileSystemStorage` path of the file
    ///
    /// - `fieldName`: the form field name
    ///
    /// - `mimeType`: the file MIME type
    ///
    /// - `listener`: progress and completion listener; may be null
    ///
    /// #### Returns
    ///
    /// the transfer
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the file cannot be read
    public static Transfer upload(String url, String filePath, String fieldName, String mimeType,
            Listener listener) throws IOException {
        if (url == null || filePath == null || fieldName == null) {
            throw new IllegalArgumentException("url, filePath and fieldName are required");
        }
        Transfer t = new Transfer(url, filePath, true, listener);
        UploadRequest r = new UploadRequest(t);
        r.setUrl(url);
        r.addData(fieldName, filePath, mimeType == null ? "application/octet-stream" : mimeType);
        start(t, r);
        return t;
    }

    static String partPath(String destinationPath) {
        return destinationPath + ".part";
    }

    /// Where the old file is while it is replaced. A name of ours: an application
    /// can keep a `.old` of its own.
    static String asidePath(String destinationPath) {
        return partPath(destinationPath) + ".old";
    }

    /// Puts the old file back when the process ended while it was replaced, or
    /// deletes it when the new one was there already.
    private static void recover(String destinationPath) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String aside = asidePath(destinationPath);
        if (fs.exists(aside)) {
            if (fs.exists(destinationPath)) {
                fs.delete(aside);
            } else {
                fs.rename(aside, nameOf(destinationPath));
            }
        }
    }

    /// A temporary file no other transfer writes: two can have one target.
    private static String freePart(String destinationPath) {
        String result = partPath(destinationPath);
        for (int i = 2; isPart(result); i++) {
            result = partPath(destinationPath) + i;
        }
        return result;
    }

    /// Deletes what an application that ended left of downloads to this target,
    /// those behind the first, which the next download overwrites.
    private static void deleteOldParts(String destinationPath) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String part = partPath(destinationPath);
        String[] names;
        try {
            names = fs.listFiles(part.substring(0, part.lastIndexOf('/') + 1));
        } catch (IOException err) {
            // They take up space, which is no reason not to download.
            Log.e(err);
            return;
        }
        if (names == null) {
            return;
        }
        String prefix = nameOf(part);
        for (String path : names) {
            String name = nameOf(path);
            if (name.startsWith(prefix) && isNumber(name, prefix.length())) {
                String old = part + name.substring(prefix.length());
                if (!isPart(old)) {
                    fs.delete(old);
                }
            }
        }
    }

    private static boolean isNumber(String text, int start) {
        for (int i = start; i < text.length(); i++) {
            if (text.charAt(i) < '0' || text.charAt(i) > '9') {
                return false;
            }
        }
        return start < text.length();
    }

    private static boolean isPart(String path) {
        if (ABANDONED.contains(path)) {
            return true;
        }
        for (Transfer t : ACTIVE) {
            if (path.equals(t.part)) {
                return true;
            }
        }
        return false;
    }

    private static String nameOf(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /// Moves a finished download into place, or deletes what a failed or
    /// cancelled one left behind. Answers whether the target now holds the
    /// download.
    static boolean commitDownload(String partPath, String destinationPath, boolean success) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        try {
            if (!success) {
                if (fs.exists(partPath)) {
                    fs.delete(partPath);
                }
                return false;
            }
            if (!fs.exists(partPath)) {
                return false;
            }
            // Not every port replaces a file by renaming another one to it. The
            // old one is only put aside, and comes back when that fails.
            String aside = asidePath(destinationPath);
            boolean replaces = fs.exists(destinationPath);
            if (replaces) {
                if (fs.exists(aside)) {
                    fs.delete(aside);
                }
                fs.rename(destinationPath, nameOf(aside));
            }
            boolean moved = false;
            try {
                fs.rename(partPath, nameOf(destinationPath));
                moved = !fs.exists(partPath) && fs.exists(destinationPath);
            } finally {
                if (moved) {
                    if (replaces && fs.exists(aside)) {
                        fs.delete(aside);
                    }
                } else {
                    if (replaces && !fs.exists(destinationPath)) {
                        fs.rename(aside, nameOf(destinationPath));
                    }
                    if (fs.exists(partPath)) {
                        fs.delete(partPath);
                    }
                }
            }
            return moved;
        } catch (RuntimeException err) {
            Log.e(err);
            return false;
        }
    }

    /// The transfers that have not finished yet.
    ///
    /// #### Returns
    ///
    /// a copy of the active transfers
    public static Transfer[] getActiveTransfers() {
        return ACTIVE.toArray(new Transfer[ACTIVE.size()]);
    }

    private static void start(Transfer t, ConnectionRequest r) {
        t.request = r;
        r.setFailSilently(true);
        r.setReadResponseForErrors(false);
        ACTIVE.add(t);
        if (PROGRESS.listener == null) {
            PROGRESS.listener = new ProgressListener();
            NetworkManager.getInstance().addProgressListener(PROGRESS.listener);
        }
        NetworkManager.getInstance().addToQueue(r);
    }

    static Transfer findTransfer(ConnectionRequest req) {
        for (Transfer t : ACTIVE) {
            if (t.request == req) { //NOPMD CompareObjectsWithEquals
                return t;
            }
        }
        return null;
    }

    private static final class ProgressHolder {
        private ProgressListener listener;
    }

    private static final class ProgressListener implements ActionListener<NetworkEvent> {
        @Override
        public void actionPerformed(NetworkEvent evt) {
            Transfer t = findTransfer(evt.getConnectionRequest());
            if (t == null) {
                return;
            }
            int type = evt.getProgressType();
            if (type == NetworkEvent.PROGRESS_TYPE_INPUT || type == NetworkEvent.PROGRESS_TYPE_OUTPUT) {
                t.progress(evt.getSentReceived(), evt.getLength());
            }
        }
    }

    private static final class DownloadRequest extends ConnectionRequest implements HandlesSilentFailure {
        private final Transfer transfer;

        DownloadRequest(Transfer transfer) {
            this.transfer = transfer;
        }

        // Identity: two transfers of the same URL are separate requests, and
        // ConnectionRequest's value equality would let the queue merge them.
        @Override
        public boolean equals(Object o) {
            return o == this; //NOPMD CompareObjectsWithEquals
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }

        @Override
        protected void postResponse() {
            transfer.finish(getResponseCode());
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            CN.callSerially(new Finish(transfer, code));
        }

        /// Also by the network manager, for one that cannot wait: a request that
        /// is killed tells nobody.
        @Override
        public void kill() {
            super.kill();
            CN.callSerially(new Finish(transfer, -1));
        }

        @Override
        protected void handleIOException(IOException err) {
            CN.callSerially(new Finish(transfer, -1));
        }

        @Override
        protected void handleRuntimeException(RuntimeException err) {
            CN.callSerially(new Finish(transfer, -1));
        }
    }

    private static final class UploadRequest extends MultipartRequest implements HandlesSilentFailure {
        private final Transfer transfer;

        UploadRequest(Transfer transfer) {
            this.transfer = transfer;
        }

        // Identity: two transfers of the same URL are separate requests, and
        // ConnectionRequest's value equality would let the queue merge them.
        @Override
        public boolean equals(Object o) {
            return o == this; //NOPMD CompareObjectsWithEquals
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }

        @Override
        protected void postResponse() {
            transfer.finish(getResponseCode());
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            CN.callSerially(new Finish(transfer, code));
        }

        /// Also by the network manager, for one that cannot wait: a request that
        /// is killed tells nobody.
        @Override
        public void kill() {
            super.kill();
            CN.callSerially(new Finish(transfer, -1));
        }

        @Override
        protected void handleIOException(IOException err) {
            CN.callSerially(new Finish(transfer, -1));
        }

        @Override
        protected void handleRuntimeException(RuntimeException err) {
            CN.callSerially(new Finish(transfer, -1));
        }
    }

    private static final class Finish implements Runnable {
        private final Transfer transfer;
        private final int status;

        Finish(Transfer transfer, int status) {
            this.transfer = transfer;
            this.status = status;
        }

        @Override
        public void run() {
            transfer.finish(status);
        }
    }
}
