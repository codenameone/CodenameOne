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
package com.codenameone.developerguide.snippets;

import com.codename1.cloud.FirebaseRemoteConfigProvider;
import com.codename1.cloud.RemoteConfig;
import com.codename1.cloud.firebase.DocumentSnapshot;
import com.codename1.cloud.firebase.FirebaseAuthTokenProvider;
import com.codename1.cloud.firebase.FirebaseStorage;
import com.codename1.cloud.supabase.Supabase;
import com.codename1.cloud.supabase.SupabaseRealtime;
import com.codename1.cloud.supabase.SupabaseSession;
import com.codename1.cloud.firebase.Firestore;
import com.codename1.cloud.firebase.ListenerRegistration;
import com.codename1.cloud.firebase.QuerySnapshot;
import com.codename1.cloud.firebase.SnapshotListener;
import com.codename1.cloud.firebase.WriteBatch;
import com.codename1.io.Log;
import com.codename1.util.SuccessCallback;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Snippets for the Firestore and Remote Config sections of the guide.
public class CloudSnippets {

    public void firestoreBasics() {
        // tag::firestore-basics[]
        Firestore db = new Firestore("my-project");
        db.setTokenProvider(new FirebaseAuthTokenProvider());

        Map<String, Object> city = new HashMap<String, Object>();
        city.put("name", "San Francisco");
        city.put("state", "CA");
        city.put("population", 870000);
        db.set("cities/SF", city);

        db.runQuery(com.codename1.cloud.firebase.Query.collection("cities")
                .where("state", "==", "CA")
                .orderBy("population", false)
                .limit(10)).ready(new SuccessCallback<List<DocumentSnapshot>>() {
            public void onSucess(List<DocumentSnapshot> docs) {
                for (DocumentSnapshot d : docs) {
                    Log.p(d.getId() + ": " + d.get("population"));
                }
            }
        });

        Map<String, Object> change = new HashMap<String, Object>();
        change.put("population", 880000);
        db.commit(new WriteBatch()
                .update("cities/SF", change)
                .delete("cities/OLD"));
        // end::firestore-basics[]
    }

    public ListenerRegistration firestoreListen() {
        // tag::firestore-listen[]
        Firestore db = new Firestore("my-project");
        db.setTokenProvider(new FirebaseAuthTokenProvider());
        ListenerRegistration reg = db.addSnapshotListener(com.codename1.cloud.firebase.Query.collection("messages"),
                new SnapshotListener() {
                    public void onSnapshot(QuerySnapshot snap) {
                        for (DocumentSnapshot added : snap.getAdded()) {
                            Log.p("New message: " + added.get("text"));
                        }
                    }

                    public void onError(Throwable error) {
                        Log.p("Listener retrying: " + error);
                    }
                });
        // Later, when the screen closes:
        reg.remove();
        // end::firestore-listen[]
        return reg;
    }

    public void remoteConfig() {
        // tag::remote-config[]
        final RemoteConfig config = new RemoteConfig(new FirebaseRemoteConfigProvider(
                "my-project", "WEB_API_KEY", "1:1234567890:web:abcdef"));
        Map<String, Object> defaults = new HashMap<String, Object>();
        defaults.put("new_checkout", Boolean.FALSE);
        defaults.put("max_items", 20);
        config.setDefaults(defaults);
        config.setMinimumFetchInterval(60 * 60 * 1000);
        config.fetchAndActivate().ready(new SuccessCallback<Boolean>() {
            public void onSucess(Boolean changed) {
                Log.p("New checkout: " + config.getBoolean("new_checkout"));
            }
        });
        // end::remote-config[]
    }

    public void firebaseStorage() {
        // tag::firebase-storage[]
        byte[] photo = new byte[0]; // the JPEG bytes from the camera or gallery
        FirebaseStorage storage = new FirebaseStorage("my-project.appspot.com");
        storage.setTokenProvider(new FirebaseAuthTokenProvider());
        storage.uploadResumable("photos/beach.jpg", photo, "image/jpeg", new FirebaseStorage.UploadProgress() {
            public void onProgress(long sent, long total) {
                Log.p("Uploaded " + (sent * 100 / total) + "%");
            }
        });
        storage.getDownloadUrl("photos/beach.jpg").ready(new SuccessCallback<String>() {
            public void onSucess(String url) {
                Log.p("Share " + url);
            }
        });
        // end::firebase-storage[]
    }

    public void supabaseQueries() {
        // tag::supabase-queries[]
        Supabase supabase = new Supabase("https://xyzcompany.supabase.co", "public-anon-key");
        supabase.auth().signIn("ada@example.com", "secret").ready(new SuccessCallback<SupabaseSession>() {
            public void onSucess(SupabaseSession session) {
                Log.p("Signed in as " + session.getUserId());
            }
        });

        supabase.from("todos").select("id,title,done")
                .eq("done", false)
                .order("created_at", false)
                .limit(20)
                .execute().ready(new SuccessCallback<List<Map<String, Object>>>() {
            public void onSucess(List<Map<String, Object>> rows) {
                Log.p(rows.size() + " open todos");
            }
        });

        Map<String, Object> todo = new HashMap<String, Object>();
        todo.put("title", "Buy milk");
        supabase.from("todos").insert(todo).returning(true).execute();
        // end::supabase-queries[]
    }

    public void supabaseRealtime() {
        // tag::supabase-realtime[]
        Supabase supabase = new Supabase("https://xyzcompany.supabase.co", "public-anon-key");
        supabase.realtime().channel("todos")
                .onPostgresChanges("*", "public", "todos", null, new SupabaseRealtime.ChangeListener() {
                    public void onChange(String type, Map<String, Object> record, Map<String, Object> oldRecord) {
                        Log.p(type + " " + record);
                    }
                })
                .subscribe();
        // end::supabase-realtime[]
    }
}
