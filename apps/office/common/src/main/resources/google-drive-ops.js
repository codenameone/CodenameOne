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

// Every Google Drive call Quantum Office makes on a signed-in Google web session. One
// plain script, no imports, no template literals (the app fills numbered dollar-brace placeholders
// around it): the same file runs unchanged in the app's hidden browser and in a browser
// extension's background script. See google-drive-ops.README.md for the message contract.
//
// Nothing here is a documented Google contract. It is what drive.google.com itself does:
// the public Drive v3 paths and JSON on clients6.google.com, signed with
// "SAPISIDHASH <time>_<sha1(time + ' ' + SAPISID + ' ' + origin)>" and the page's own
// public key. Google can change any of it; the symptom is then an "http" or "signedOut"
// error on every call.
(function (root) {
    'use strict';

    function failure(code, status, message) {
        var e = new Error(message);
        e.code = code;
        e.status = status || 0;
        return e;
    }

    function toBase64(bytes) {
        var s = '';
        for (var i = 0; i < bytes.length; i += 32768) {
            s += String.fromCharCode.apply(null, bytes.subarray(i, i + 32768));
        }
        return btoa(s);
    }

    function fromBase64(text) {
        var s = atob(text || '');
        var out = new Uint8Array(s.length);
        for (var i = 0; i < s.length; i++) {
            out[i] = s.charCodeAt(i);
        }
        return out;
    }

    function utf8(s) {
        return new TextEncoder().encode(s);
    }

    function join(parts) {
        var n = 0;
        var i;
        for (i = 0; i < parts.length; i++) {
            n += parts[i].length;
        }
        var out = new Uint8Array(n);
        var at = 0;
        for (i = 0; i < parts.length; i++) {
            out.set(parts[i], at);
            at += parts[i].length;
        }
        return out;
    }

    function hex(buffer) {
        var x = new Uint8Array(buffer);
        var h = '';
        for (var i = 0; i < x.length; i++) {
            h += (x[i] < 16 ? '0' : '') + x[i].toString(16);
        }
        return h;
    }

    var BOUNDARY = 'cn1-office-google-ops';

    // env: {api, origin, key, cookie(name) -> Promise<string|null>, fetch(url, init) -> Promise<Response>}
    function create(env) {
        function signature() {
            return Promise.resolve(env.cookie('SAPISID')).then(function (sid) {
                return sid || env.cookie('__Secure-3PAPISID');
            }).then(function (sid) {
                if (!sid) {
                    throw failure('signedOut', 0, 'No Google session cookie.');
                }
                var ts = Math.floor(Date.now() / 1000);
                return crypto.subtle.digest('SHA-1', utf8(ts + ' ' + sid + ' ' + env.origin)).then(function (d) {
                    return 'SAPISIDHASH ' + ts + '_' + hex(d);
                });
            });
        }

        // one request; answers the Response, or throws signedOut/http/network
        function request(method, path, query, type, body) {
            var url = env.api + path + '?' + (query ? query + '&' : '') + (env.key ? 'key=' + env.key : '');
            return signature().then(function (auth) {
                var headers = {'Authorization': auth, 'X-Origin': env.origin, 'X-Goog-AuthUser': '0'};
                if (type) {
                    headers['Content-Type'] = type;
                }
                return env.fetch(url, {method: method, headers: headers, body: body || null,
                    credentials: 'include', redirect: 'manual'}).catch(function (e) {
                    throw failure('network', 0, String(e));
                });
            }).then(function (r) {
                // a signed-out request is sent to the sign-in page; never read that as data
                if (r.type === 'opaqueredirect' || r.status === 401) {
                    throw failure('signedOut', r.status, 'Google asked to sign in again.');
                }
                if (!r.ok) {
                    return r.text().then(function (t) {
                        throw failure('http', r.status, 'Google Drive answered ' + r.status + ': ' + t.substring(0, 200));
                    });
                }
                return r;
            });
        }

        function json(method, path, query, type, body) {
            return request(method, path, query, type, body).then(function (r) {
                return r.json();
            });
        }

        function q(s) {
            return encodeURIComponent(s);
        }

        var FILES = '/drive/v3/files';
        var META = 'id,name,mimeType,modifiedTime,version,parents,capabilities(canEdit)';

        function file(f, folders, root) {
            var parent = f.parents && f.parents.length ? f.parents[0] : null;
            var folder = parent === null ? null : parent === root ? 'My Drive' : (folders[parent] || null);
            return {id: f.id, name: f.name, mimeType: f.mimeType, modifiedTime: f.modifiedTime || null,
                version: f.version === undefined ? null : String(f.version),
                canEdit: !(f.capabilities && f.capabilities.canEdit === false), folder: folder};
        }

        function multipart(meta, type, data) {
            return join([
                utf8('--' + BOUNDARY + '\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n'
                    + JSON.stringify(meta) + '\r\n--' + BOUNDARY + '\r\nContent-Type: ' + type + '\r\n\r\n'),
                fromBase64(data),
                utf8('\r\n--' + BOUNDARY + '--\r\n')]);
        }

        var ops = {
            // -> {email}
            account: function () {
                return json('GET', '/drive/v3/about', 'fields=' + q('user(emailAddress)')).then(function (a) {
                    return {email: a.user ? a.user.emailAddress : null};
                });
            },
            // {types: [mime], shared, nameFolders} -> {files: [{id, name, mimeType, modifiedTime, version, canEdit, folder}]}
            list: function (a) {
                var types = (a.types || []).map(function (t) {
                    return "mimeType='" + t + "'";
                }).join(' or ');
                var filter = '(' + types + ') and trashed=false' + (a.shared ? ' and sharedWithMe' : '');
                return json('GET', FILES, 'q=' + q(filter) + '&orderBy=' + q('modifiedTime desc')
                    + '&fields=' + q('files(' + META + ')') + '&pageSize=1000').then(function (listed) {
                    var files = listed.files || [];
                    if (!a.nameFolders || !files.length) {
                        return {files: files.map(function (f) {
                            return file(f, {}, null);
                        })};
                    }
                    return json('GET', FILES + '/root', 'fields=id').then(function (rootFolder) {
                        return json('GET', FILES, 'q=' + q("mimeType='application/vnd.google-apps.folder' and trashed=false")
                            + '&fields=' + q('files(id,name)') + '&pageSize=1000').then(function (fl) {
                            var names = {};
                            (fl.files || []).forEach(function (f) {
                                names[f.id] = f.name;
                            });
                            return {files: files.map(function (f) {
                                return file(f, names, rootFolder.id);
                            })};
                        });
                    });
                });
            },
            // {id} -> the file's {id, name, mimeType, modifiedTime, version, canEdit}
            revision: function (a) {
                return json('GET', FILES + '/' + q(a.id), 'fields=' + q(META)).then(function (f) {
                    return file(f, {}, null);
                });
            },
            // {id, exportAs: {googleMime: officeMime}} -> {data (Base64), file}
            // a Google Doc, Sheet or Slides file is exported; any other file is downloaded
            export: function (a) {
                return ops.revision(a).then(function (f) {
                    var as = a.exportAs ? a.exportAs[f.mimeType] : null;
                    var go = as ? request('GET', FILES + '/' + q(a.id) + '/export', 'mimeType=' + q(as))
                        : request('GET', FILES + '/' + q(a.id), 'alt=media');
                    return go.then(function (r) {
                        return r.arrayBuffer();
                    }).then(function (ab) {
                        return {data: toBase64(new Uint8Array(ab)), file: f};
                    });
                });
            },
            // {id, data (Base64), type, name?, expectVersion?} -> {id, version}
            // replaces the file's content; a Google file keeps its type (Drive converts the
            // upload) and its id, sharing and history. With expectVersion, a file changed
            // since is refused with "conflict" and left alone
            update: function (a) {
                var check = a.expectVersion ? ops.revision(a).then(function (f) {
                    if (f.version !== null && f.version !== String(a.expectVersion)) {
                        throw failure('conflict', 0, 'The file is at version ' + f.version + ', not '
                            + a.expectVersion + '.');
                    }
                }) : Promise.resolve();
                var meta = a.name ? {name: a.name} : {};
                return check.then(function () {
                    return json('PATCH', '/upload' + FILES + '/' + q(a.id), 'uploadType=multipart&fields=id,version',
                        'multipart/related; boundary=' + BOUNDARY, multipart(meta, a.type, a.data));
                }).then(function (r) {
                    return {id: r.id, version: r.version === undefined ? null : String(r.version)};
                });
            },
            // {name, data (Base64), type, as?} -> {id, version}; "as" a Google type converts
            // the upload into a new Google file of that type
            create: function (a) {
                var meta = {name: a.name, mimeType: a.as || a.type};
                return json('POST', '/upload' + FILES, 'uploadType=multipart&fields=id,version',
                    'multipart/related; boundary=' + BOUNDARY, multipart(meta, a.type, a.data)).then(function (r) {
                    return {id: r.id, version: r.version === undefined ? null : String(r.version)};
                });
            }
        };

        return {
            // {id, op, args} -> Promise of {id, ok, result} or {id, ok: false, error: {code, status, message}}
            handle: function (message) {
                var m = message || {};
                var op = Object.prototype.hasOwnProperty.call(ops, m.op) ? ops[m.op] : null;
                if (!op) {
                    return Promise.resolve({id: m.id, ok: false,
                        error: {code: 'unknownOp', status: 0, message: 'No operation ' + m.op}});
                }
                return Promise.resolve().then(function () {
                    return op(m.args || {});
                }).then(function (result) {
                    return {id: m.id, ok: true, result: result};
                }, function (e) {
                    return {id: m.id, ok: false, error: {code: e.code || 'failed', status: e.status || 0,
                        message: String(e.message || e)}};
                });
            }
        };
    }

    root.GoogleDriveOps = {version: 1, create: create};
})(typeof globalThis !== 'undefined' ? globalThis : this);
