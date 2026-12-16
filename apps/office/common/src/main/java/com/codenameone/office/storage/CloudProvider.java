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
package com.codenameone.office.storage;

import com.codename1.io.JSONParser;
import com.codename1.io.Util;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/// What a signed-in web storage provider (OneDrive) needs: a bearer token, JSON, and
/// ISO 8601 times. Google Drive is not one: it is reached through Drive for desktop's
/// synced folder.
public abstract class CloudProvider implements StorageProvider {
    /// The file extension the suite stores under.
    public static final String EXTENSION = ".cn1office";

    /// Supplies the OAuth access token; the app's sign-in screen implements it with
    /// `Oauth2`, tests with a constant.
    public interface TokenSource {
        /// The current access token.
        ///
        /// #### Returns
        ///
        /// the token, or null when the user is not signed in
        String token();
    }

    private final Http http;
    private final TokenSource tokens;

    /// A provider.
    ///
    /// #### Parameters
    ///
    /// - `http`: the network
    /// - `tokens`: the token source
    protected CloudProvider(Http http, TokenSource tokens) {
        this.http = http;
        this.tokens = tokens;
    }

    /// Sends a request with the bearer token and fails on a non-2xx status.
    ///
    /// #### Parameters
    ///
    /// - `method`: the HTTP method
    /// - `url`: the URL
    /// - `contentType`: the body's type, or null
    /// - `body`: the body, or null
    ///
    /// #### Returns
    ///
    /// the response body
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network error, a missing sign-in or an error status
    protected byte[] call(String method, String url, String contentType, byte[] body) throws IOException {
        return call(method, url, contentType, body, null);
    }

    /// Sends a request with extra headers, such as `If-Match`.
    ///
    /// #### Parameters
    ///
    /// - `method`: the HTTP method
    /// - `url`: the URL
    /// - `contentType`: the body's type, or null
    /// - `body`: the body, or null
    /// - `extra`: more headers, or null
    ///
    /// #### Returns
    ///
    /// the response body
    ///
    /// #### Throws
    ///
    /// - `RevisionConflictException`: on 412 Precondition Failed
    /// - `CloudException`: on any other error status
    /// - `IOException`: on a network error or a missing sign-in
    protected byte[] call(String method, String url, String contentType, byte[] body, Map<String, String> extra)
            throws IOException {
        String t = tokens.token();
        if (t == null) {
            throw new IOException("Not signed in to " + getName());
        }
        Map<String, String> h = new LinkedHashMap<String, String>();
        h.put("Authorization", "Bearer " + t);
        if (contentType != null) {
            h.put("Content-Type", contentType);
        }
        if (extra != null) {
            h.putAll(extra);
        }
        Http.Reply r = http.send(method, url, h, body);
        if (!r.ok()) {
            String msg = getName() + " answered " + r.getStatus() + " for " + method + " " + url;
            if (r.getStatus() == 412) {
                throw new RevisionConflictException(msg);
            }
            byte[] err = r.getBody();
            String text = null;
            if (err != null && err.length > 0) {
                try {
                    text = new String(err, 0, Math.min(err.length, 4096), "UTF-8");
                } catch (java.io.UnsupportedEncodingException ignore) {
                    text = null;
                }
            }
            throw new CloudException(r.getStatus(), msg, text);
        }
        return r.getBody();
    }

    /// The size of one piece of a streamed upload or download: 10 MiB, a multiple of both
    /// the 256 KiB Drive asks of a resumable upload's chunks and the 320 KiB Graph asks of
    /// an upload session's fragments. No request body or reply is ever larger, however big
    /// the file.
    public static final int CHUNK = 10 * 1024 * 1024;

    /// How many times one piece is retried, after asking the service how much it holds,
    /// before the transfer gives up.
    static final int RETRIES = 4;

    private int chunk = CHUNK;

    /// Sets the piece size; tests use a small one. It must stay a multiple of 320 KiB in
    /// use, and of 256 KiB for Drive.
    ///
    /// #### Parameters
    ///
    /// - `bytes`: the size
    void setChunk(int bytes) {
        chunk = bytes;
    }

    /// The piece size a streamed transfer uses.
    ///
    /// #### Returns
    ///
    /// the size in bytes
    protected int chunk() {
        return chunk;
    }

    /// Sends one request and returns whatever came back, any status: what a resumable
    /// transfer needs, since a 308 or a 202 is progress and a 5xx is a piece to retry.
    ///
    /// #### Parameters
    ///
    /// - `method`: the HTTP method
    /// - `url`: the URL
    /// - `headers`: the headers, or null
    /// - `body`: the body, or null
    /// - `auth`: false for a pre-authenticated URL (a Graph upload or download URL), which
    ///   refuses a bearer token
    ///
    /// #### Returns
    ///
    /// the reply
    ///
    /// #### Throws
    ///
    /// - `IOException`: when nothing answered, or no one is signed in
    protected Http.Reply raw(String method, String url, Map<String, String> headers, byte[] body, boolean auth)
            throws IOException {
        Map<String, String> h = new LinkedHashMap<String, String>();
        if (auth) {
            String t = tokens.token();
            if (t == null) {
                throw new IOException("Not signed in to " + getName());
            }
            h.put("Authorization", "Bearer " + t);
        }
        if (headers != null) {
            h.putAll(headers);
        }
        return http.send(method, url, h, body);
    }

    /// The size of a file on this device.
    protected static long fileSize(String path) {
        return com.codename1.io.FileSystemStorage.getInstance().getLength(path);
    }

    /// Reads the piece of a file that starts at `offset` into `buf`, reopening the file
    /// at that offset when `in` is not already there. The stream is the caller's.
    ///
    /// #### Returns
    ///
    /// the byte count read, short only at the end of the file
    protected static int fill(java.io.InputStream in, byte[] buf, int len) throws IOException {
        int n = 0;
        while (n < len) {
            int r = in.read(buf, n, len - n);
            if (r < 0) {
                break;
            }
            n += r;
        }
        return n;
    }

    /// Opens a file on this device positioned at `offset`.
    protected static java.io.InputStream openAt(String path, long offset) throws IOException {
        java.io.InputStream in = com.codename1.io.FileSystemStorage.getInstance().openInputStream(path);
        long left = offset;
        while (left > 0) {
            long s = in.skip(left);
            if (s <= 0) {
                if (in.read() < 0) {
                    in.close();
                    throw new IOException("File " + path + " is shorter than " + offset);
                }
                s = 1;
            }
            left -= s;
        }
        return in;
    }

    /// The body of one piece of an upload: `buf` itself when the piece fills it, so no
    /// copy of a whole chunk is made per request except the last, shorter one.
    protected static byte[] piece(byte[] buf, int n) {
        if (n == buf.length) {
            return buf;
        }
        byte[] b = new byte[n];
        System.arraycopy(buf, 0, b, 0, n);
        return b;
    }

    /// Downloads a URL to a file in ranged pieces, each at most [#chunk()] bytes, writing
    /// a `.part` file beside `target` and renaming it over `target` when it is whole. A
    /// failed piece is asked for again from where the file stops.
    ///
    /// #### Parameters
    ///
    /// - `url`: the content URL
    /// - `auth`: whether the URL wants the bearer token
    /// - `target`: the file to write
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the download fails
    protected void download(String url, boolean auth, String target) throws IOException {
        com.codename1.io.FileSystemStorage fs = com.codename1.io.FileSystemStorage.getInstance();
        String part = target + ".part";
        if (fs.exists(part)) {
            fs.delete(part);
        }
        java.io.OutputStream out = fs.openOutputStream(part);
        long at = 0;
        long total = -1;
        int failures = 0;
        try {
            while (total < 0 || at < total) {
                Map<String, String> h = new LinkedHashMap<String, String>();
                h.put("Range", "bytes=" + at + "-" + (at + chunk - 1));
                Http.Reply r;
                try {
                    r = raw("GET", url, h, null, auth);
                } catch (IOException e) {
                    failures++;
                    if (failures > RETRIES) {
                        throw e;
                    }
                    continue;
                }
                if (r.getStatus() == 416 && at == 0) {
                    break; // an empty file has no first byte to ask for
                }
                if (r.getStatus() == 200) {
                    // no ranges here: the whole body came back, which only a small file
                    // should do; written as it is
                    out.write(r.getBody());
                    break;
                }
                if (r.getStatus() != 206) {
                    if (r.getStatus() >= 500) {
                        failures++;
                        if (failures <= RETRIES) {
                            continue;
                        }
                    }
                    throw new CloudException(r.getStatus(), getName() + " answered " + r.getStatus()
                            + " for a piece of " + url);
                }
                failures = 0;
                byte[] b = r.getBody();
                out.write(b);
                at += b.length;
                total = rangeTotal(r.header("Content-Range"), at, b.length, chunk);
            }
        } finally {
            out.close();
        }
        if (fs.exists(target)) {
            fs.delete(target);
        }
        fs.rename(part, target.substring(target.lastIndexOf('/') + 1));
    }

    // the total of "bytes 0-99/1234"; with no total known, a short piece is the last
    static long rangeTotal(String contentRange, long at, int got, int asked) {
        if (contentRange != null) {
            int slash = contentRange.lastIndexOf('/');
            if (slash > 0 && slash < contentRange.length() - 1 && contentRange.charAt(slash + 1) != '*') {
                try {
                    return Long.parseLong(contentRange.substring(slash + 1).trim());
                } catch (NumberFormatException ignore) {
                    // read as unknown below
                }
            }
        }
        return got < asked ? at : Long.MAX_VALUE;
    }

    /// A cache file for a download, named for the file and its revision so a new revision
    /// never overwrites one an open deck still streams its clips from.
    protected static String cacheFile(String id, String revision, String ext) {
        StringBuilder b = new StringBuilder("cloud-");
        String key = id + "-" + (revision == null ? "0" : revision);
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            b.append(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' ? c : '_');
        }
        String dir = com.codename1.io.FileSystemStorage.getInstance().getAppHomePath() + "cloud-cache/";
        com.codename1.io.FileSystemStorage.getInstance().mkdir(dir);
        return dir + b + "." + ext;
    }

    /// Downloads a file to a cache file on this device, for a deck that is opened by path
    /// and streams its clips from there.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file
    /// - `ext`: its format's extension
    ///
    /// #### Returns
    ///
    /// the cache file, or null when the file can only be loaded whole
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the download fails
    public abstract String loadToFile(String id, String ext) throws IOException;

    // the revision each file had when it was loaded or last saved here: an eTag, a
    // Drive version number. Saving checks it, so a file changed elsewhere since is a
    // RevisionConflictException rather than a silent overwrite.
    private final Map<String, String> revisions = new java.util.HashMap<String, String>();

    /// The revision a file had when this provider last loaded or saved it.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file id
    ///
    /// #### Returns
    ///
    /// the service's revision token, or null when none is known
    public String getRevision(String id) {
        return revisions.get(id);
    }

    /// Forgets the known revision so the next save overwrites whatever the service
    /// holds: the "keep mine" answer to a `RevisionConflictException`. Loading the file
    /// again is the "take theirs" answer, and merging is loading it and applying the
    /// local edits to it.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file id
    public void overwriteNextSave(String id) {
        revisions.remove(id);
    }

    /// Records a file's revision.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file id
    /// - `revision`: the revision, null to forget it
    protected void setRevision(String id, String revision) {
        if (revision == null) {
            revisions.remove(id);
        } else {
            revisions.put(id, revision);
        }
    }

    /// Parses a JSON object.
    ///
    /// #### Parameters
    ///
    /// - `json`: UTF-8 bytes
    ///
    /// #### Returns
    ///
    /// the object's map
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it does not parse
    protected static Map<String, Object> json(byte[] json) throws IOException {
        return new JSONParser().parseJSON(new InputStreamReader(new ByteArrayInputStream(json), "UTF-8"));
    }

    /// The list under `key`, or an empty one.
    ///
    /// #### Parameters
    ///
    /// - `m`: a parsed object
    /// - `key`: the member name
    ///
    /// #### Returns
    ///
    /// the list
    protected static List<Object> list(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v instanceof List) {
            @SuppressWarnings("unchecked")
            List<Object> l = (List<Object>) v;
            return l;
        }
        return new java.util.ArrayList<Object>();
    }

    /// A string member, or null.
    ///
    /// #### Parameters
    ///
    /// - `m`: a parsed object
    /// - `key`: the member
    ///
    /// #### Returns
    ///
    /// its text
    /// The object under a key of a parsed JSON object, or null.
    ///
    /// #### Parameters
    ///
    /// - `m`: the parsed object
    /// - `key`: the member name
    ///
    /// #### Returns
    ///
    /// the member when it is an object, otherwise null
    protected static Map<String, Object> obj(Object m, String key) {
        if (m instanceof Map) {
            Object v = ((Map<?, ?>) m).get(key);
            if (v instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> o = (Map<String, Object>) v;
                return o;
            }
        }
        return null;
    }

    /// The folders directly inside a folder, by name.
    ///
    /// #### Parameters
    ///
    /// - `parentId`: the folder to look in, null for the top of the drive
    ///
    /// #### Returns
    ///
    /// the folders, each as an entry whose id opens it
    ///
    /// #### Throws
    ///
    /// - `IOException`: the service refused or could not be reached
    public abstract List<FileEntry> listFolders(String parentId) throws IOException;

    /// Creates a folder.
    ///
    /// #### Parameters
    ///
    /// - `parentId`: the folder to create it in, null for the top of the drive
    /// - `name`: the new folder's name
    ///
    /// #### Returns
    ///
    /// the new folder's id
    ///
    /// #### Throws
    ///
    /// - `IOException`: the service refused or could not be reached
    public abstract String createFolder(String parentId, String name) throws IOException;

    /// Saves a new file into a folder.
    ///
    /// #### Parameters
    ///
    /// - `folderId`: the folder, from [#listFolders(String)] or [#createFolder(String, String)]
    /// - `name`: the file name with its extension
    /// - `data`: the file's bytes
    ///
    /// #### Returns
    ///
    /// the new file's id
    ///
    /// #### Throws
    ///
    /// - `IOException`: the service refused or could not be reached
    public abstract String saveInto(String folderId, String name, byte[] data) throws IOException;

    /// Gives a person edit access to a file or folder, and sends them the service's
    /// invitation.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file or folder
    /// - `email`: the person's account address
    ///
    /// #### Throws
    ///
    /// - `IOException`: the service refused or could not be reached
    public abstract void share(String id, String email) throws IOException;

    /// Takes a person's access to a file or folder away again.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file or folder
    /// - `email`: the person's account address
    ///
    /// #### Returns
    ///
    /// the number of grants removed, 0 when the person had none
    ///
    /// #### Throws
    ///
    /// - `IOException`: the service refused or could not be reached
    public abstract int unshare(String id, String email) throws IOException;

    /// The address of the signed in account, which names this person in an encrypted
    /// shared session.
    ///
    /// #### Returns
    ///
    /// the account's email address
    ///
    /// #### Throws
    ///
    /// - `IOException`: the service refused, could not be reached, or named no address
    public abstract String account() throws IOException;

    /// A folder as a relay for encrypted shared editing. The folder reports its changes
    /// incrementally (see [IncrementalFolder]).
    ///
    /// #### Parameters
    ///
    /// - `folderId`: the folder
    ///
    /// #### Returns
    ///
    /// the folder
    public abstract IncrementalFolder folder(String folderId);

    protected static String str(Object m, String key) {
        if (m instanceof Map) {
            Object v = ((Map<?, ?>) m).get(key);
            return v == null ? null : v.toString();
        }
        return null;
    }

    /// Percent-encodes a URL component.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text
    ///
    /// #### Returns
    ///
    /// the encoded text
    protected static String enc(String s) {
        return Util.encodeUrl(s);
    }

    /// The title a stored name shows as: the name without the extension.
    ///
    /// #### Parameters
    ///
    /// - `name`: the file name
    ///
    /// #### Returns
    ///
    /// the title
    protected static String title(String name) {
        if (name == null) {
            return "";
        }
        if (name.endsWith(EXTENSION)) {
            return name.substring(0, name.length() - EXTENSION.length());
        }
        String f = format(name);
        return f == null ? name : name.substring(0, name.length() - f.length() - 1);
    }

    // the formats a cloud file is listed in and saved back as, with their media types
    private static final String[][] FORMATS = {
        {"docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"},
        {"odt", "application/vnd.oasis.opendocument.text"},
        {"rtf", "application/rtf"},
        {"md", "text/markdown"},
        {"adoc", "text/asciidoc"},
        {"tex", "application/x-tex"},
        {"bib", "application/x-bibtex"},
        {"xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"},
        {"ods", "application/vnd.oasis.opendocument.spreadsheet"},
        {"csv", "text/csv"},
        {"pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"},
        {"odp", "application/vnd.oasis.opendocument.presentation"}
    };

    /// The office format a stored name is in, by its extension.
    ///
    /// #### Parameters
    ///
    /// - `name`: the stored name
    ///
    /// #### Returns
    ///
    /// the extension as the name spells it, or null for a native or unknown file
    public static String format(String name) {
        if (name == null) {
            return null;
        }
        int dot = name.lastIndexOf('.');
        if (dot <= 0) {
            return null;
        }
        String ext = name.substring(dot + 1);
        for (String[] f : FORMATS) {
            if (f[0].equalsIgnoreCase(ext)) {
                return ext;
            }
        }
        return null;
    }

    /// The media type of a stored name.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    ///
    /// #### Returns
    ///
    /// the media type, a generic one when the format is unknown
    protected static String mime(String name) {
        String ext = format(name);
        for (String[] f : FORMATS) {
            if (f[0].equalsIgnoreCase(ext)) {
                return f[1];
            }
        }
        return "application/octet-stream";
    }

    /// The media types of the office formats, for a query.
    ///
    /// #### Returns
    ///
    /// the media types
    protected static String[] mimes() {
        String[] out = new String[FORMATS.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = FORMATS[i][1];
        }
        return out;
    }

    // a file opened from a cloud in a format that cannot be written is saved as a new file
    @Override
    public String renameTarget(String id, String name) {
        return null;
    }

    /// Milliseconds since the epoch for an ISO 8601 UTC time such as
    /// `2026-11-27T10:15:30.123Z`; 0 when it does not parse. Both services answer in
    /// UTC, so offsets other than `Z` are not handled.
    ///
    /// #### Parameters
    ///
    /// - `iso`: the time
    ///
    /// #### Returns
    ///
    /// the time in milliseconds
    protected static long time(String iso) {
        if (iso == null || iso.length() < 19) {
            return 0;
        }
        try {
            Calendar c = Calendar.getInstance(TimeZone.getTimeZone("GMT"));
            c.set(Calendar.YEAR, Integer.parseInt(iso.substring(0, 4)));
            c.set(Calendar.MONTH, Integer.parseInt(iso.substring(5, 7)) - 1);
            c.set(Calendar.DAY_OF_MONTH, Integer.parseInt(iso.substring(8, 10)));
            c.set(Calendar.HOUR_OF_DAY, Integer.parseInt(iso.substring(11, 13)));
            c.set(Calendar.MINUTE, Integer.parseInt(iso.substring(14, 16)));
            c.set(Calendar.SECOND, Integer.parseInt(iso.substring(17, 19)));
            int ms = 0;
            if (iso.length() > 20 && iso.charAt(19) == '.') {
                int end = 20;
                while (end < iso.length() && Character.isDigit(iso.charAt(end))) {
                    end++;
                }
                String frac = (iso.substring(20, end) + "000").substring(0, 3);
                ms = Integer.parseInt(frac);
            }
            c.set(Calendar.MILLISECOND, ms);
            return c.getTime().getTime();
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
