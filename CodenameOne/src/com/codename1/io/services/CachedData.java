/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.io.services;

import com.codename1.io.Externalizable;
import com.codename1.io.Util;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/// Cached data class for use with the cached data service
public class CachedData implements Externalizable {
    private byte[] data;
    private String url;
    private String etag;
    private String modified;

    // lock to prevent multiple requests to the same data
    private boolean fetching;

    /// {@inheritDoc}
    @Override
    public int getVersion() {
        return 1;
    }

    /// {@inheritDoc}
    @Override
    public void externalize(DataOutputStream out) throws IOException {
        Util.writeUTF(url, out);
        Util.writeUTF(etag, out);
        Util.writeUTF(modified, out);
        out.writeInt(data.length);
        out.write(data);
    }

    /// {@inheritDoc}
    @Override
    public void internalize(int version, DataInputStream in) throws IOException {
        url = Util.readUTF(in);
        etag = Util.readUTF(in);
        modified = Util.readUTF(in);
        data = new byte[in.readInt()]; // NOPMD InputSizedArray - read from the storage of the app
        in.readFully(data);
    }

    @Override
    public String getObjectId() {
        return "CachedData";
    }

    /// #### Returns
    ///
    /// the data
    public byte[] getData() {
        return data;
    }

    /// #### Parameters
    ///
    /// - `data`: the data to set
    public void setData(byte[] data) {
        this.data = data;
    }

    /// #### Returns
    ///
    /// the url
    public String getUrl() {
        return url;
    }

    /// #### Parameters
    ///
    /// - `url`: the url to set
    public void setUrl(String url) {
        this.url = url;
    }

    /// #### Returns
    ///
    /// the etag
    String getEtag() {
        return etag;
    }

    /// #### Parameters
    ///
    /// - `etag`: the etag to set
    void setEtag(String etag) {
        this.etag = etag;
    }

    /// #### Returns
    ///
    /// the modified
    String getModified() {
        return modified;
    }

    /// #### Parameters
    ///
    /// - `modified`: the modified to set
    void setModified(String modified) {
        this.modified = modified;
    }

    /// #### Returns
    ///
    /// the fetching
    boolean isFetching() {
        return fetching;
    }

    /// #### Parameters
    ///
    /// - `fetching`: the fetching to set
    void setFetching(boolean fetching) {
        this.fetching = fetching;
    }

}
