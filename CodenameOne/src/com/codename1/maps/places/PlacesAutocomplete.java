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
package com.codename1.maps.places;

import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.maps.LatLng;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.List;
import java.util.Timer;

/// A search field that suggests places as the user types and resolves the
/// chosen one to a `PlaceDetails`.
///
/// Typing is debounced, so a request goes out only after the user pauses
/// (300 ms by default) and only for input of at least `minChars`
/// characters. Answers to older input are dropped. One session token covers
/// the requests of a search, and a new one starts after each selection.
///
/// The default provider is `PhotonPlacesProvider`, which needs no key.
///
/// ```java
/// Form f = new Form("Where to?", new BorderLayout());
/// PlacesAutocomplete search = new PlacesAutocomplete(new PhotonPlacesProvider());
/// search.addSelectionListener(new SuccessCallback<PlaceDetails>() {
///     public void onSucess(PlaceDetails place) {
///         Log.p(place.getName() + " at " + place.getLocation());
///     }
/// });
/// f.add(BorderLayout.NORTH, search);
/// f.show();
/// ```
///
/// UIIDs: `PlacesAutocomplete` for the container, `PlacesAutocompleteField`
/// for the field and `PlacesAutocompleteItem` for each suggestion.
public class PlacesAutocomplete extends Container {
    private final PlacesProvider provider;
    private final TextField field = new TextField();
    private final Container results = new Container(BoxLayout.y());
    private final List<SuccessCallback<PlaceDetails>> listeners = new ArrayList<SuccessCallback<PlaceDetails>>();
    private final List<SuccessCallback<Throwable>> errorListeners = new ArrayList<SuccessCallback<Throwable>>();
    private String sessionToken;
    private LatLng bias;
    private int debounceMs = 300;
    private int minChars = 3;
    private int sequence;
    private Timer pending;

    /// Creates the component with the keyless Photon provider.
    public PlacesAutocomplete() {
        this(new PhotonPlacesProvider());
    }

    /// Creates the component.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the place search service
    public PlacesAutocomplete(PlacesProvider provider) {
        super(new BorderLayout());
        this.provider = provider;
        setUIID("PlacesAutocomplete");
        field.setUIID("PlacesAutocompleteField");
        field.setHint("Search places");
        add(BorderLayout.NORTH, field);
        add(BorderLayout.CENTER, results);
        field.addDataChangedListener(new Changed(this));
    }

    /// The text field, to set a hint or style it.
    ///
    /// #### Returns
    ///
    /// the field
    public TextField getField() {
        return field;
    }

    /// Prefers results near a point, such as the user's location.
    ///
    /// #### Parameters
    ///
    /// - `bias`: the point, or null
    public void setLocationBias(LatLng bias) {
        this.bias = bias;
    }

    /// Sets the pause after typing before a search, 300 ms by default.
    ///
    /// #### Parameters
    ///
    /// - `debounceMs`: the delay in milliseconds
    public void setDebounce(int debounceMs) {
        this.debounceMs = debounceMs;
    }

    /// Sets the shortest input that searches, 3 by default.
    ///
    /// #### Parameters
    ///
    /// - `minChars`: the minimum length
    public void setMinChars(int minChars) {
        this.minChars = minChars;
    }

    /// Adds a listener called on the EDT when the user picks a suggestion.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addSelectionListener(SuccessCallback<PlaceDetails> l) {
        listeners.add(l);
    }

    /// Removes a selection listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeSelectionListener(SuccessCallback<PlaceDetails> l) {
        listeners.remove(l);
    }

    /// Adds a listener told when a search or a details lookup fails. The list
    /// of suggestions is cleared either way, so stale ones are never offered.
    ///
    /// #### Parameters
    ///
    /// - `l`: receives the failure
    public void addErrorListener(SuccessCallback<Throwable> l) {
        errorListeners.add(l);
    }

    /// Removes a listener added with `#addErrorListener(SuccessCallback)`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeErrorListener(SuccessCallback<Throwable> l) {
        errorListeners.remove(l);
    }

    /// The session token of the current search, created on first use.
    ///
    /// #### Returns
    ///
    /// the token
    public String getSessionToken() {
        if (sessionToken == null) {
            sessionToken = Util.randomToken(24);
        }
        return sessionToken;
    }

    void textChanged() {
        sequence++;
        if (pending != null) {
            pending.cancel();
            pending = null;
        }
        String text = field.getText();
        if (text == null || text.trim().length() < minChars) {
            showPredictions(new ArrayList<PlacePrediction>(), sequence);
            return;
        }
        pending = CN.setTimeout(debounceMs, new Search(this, sequence));
    }

    /// Runs the search for the current text now, skipping the debounce.
    public void search() {
        search(++sequence);
    }

    void search(int seq) {
        pending = null;
        if (seq != sequence) {
            return;
        }
        provider.autocomplete(field.getText().trim(), getSessionToken(), bias)
                .ready(new Results(this, seq))
                .except(new Failed(this, seq));
    }

    void showPredictions(List<PlacePrediction> predictions, int seq) {
        if (seq != sequence) {
            return;
        }
        results.removeAll();
        for (PlacePrediction p : predictions) {
            Button b = new Button(p.toString(), "PlacesAutocompleteItem");
            b.addActionListener(new Pick(this, p));
            results.add(b);
        }
        if (getComponentForm() != null) {
            getComponentForm().revalidate();
        }
    }

    void pick(PlacePrediction p) {
        String token = getSessionToken();
        sessionToken = null;
        field.setText(p.getMainText());
        sequence++;
        if (pending != null) {
            pending.cancel();
            pending = null;
        }
        results.removeAll();
        if (getComponentForm() != null) {
            getComponentForm().revalidate();
        }
        provider.getDetails(p.getPlaceId(), token).ready(new Picked(this))
                .except(new Failed(this, -1));
    }

    void failed(Throwable t, int seq) {
        // seq -1: a details lookup, which has already cleared the list
        if (seq >= 0) {
            if (seq != sequence) {
                return;
            }
            showPredictions(new ArrayList<PlacePrediction>(), seq);
        }
        if (errorListeners.isEmpty()) {
            Log.e(t);
            return;
        }
        for (int i = 0; i < errorListeners.size(); i++) { //NOPMD ForLoopCanBeForeach - a callback may remove itself; a for-each would throw
            errorListeners.get(i).onSucess(t);
        }
    }

    private static final class Failed implements SuccessCallback<Throwable> {
        private final PlacesAutocomplete pa;
        private final int seq;

        Failed(PlacesAutocomplete pa, int seq) {
            this.pa = pa;
            this.seq = seq;
        }

        @Override
        public void onSucess(Throwable t) {
            pa.failed(t, seq);
        }
    }

    void fireSelected(PlaceDetails d) {
        for (int i = 0; i < listeners.size(); i++) { //NOPMD ForLoopCanBeForeach - a callback may remove itself; a for-each would throw
            listeners.get(i).onSucess(d);
        }
    }

    private static final class Changed implements DataChangedListener {
        private final PlacesAutocomplete pa;

        Changed(PlacesAutocomplete pa) {
            this.pa = pa;
        }

        @Override
        public void dataChanged(int type, int index) {
            pa.textChanged();
        }
    }

    private static final class Search implements Runnable {
        private final PlacesAutocomplete pa;
        private final int seq;

        Search(PlacesAutocomplete pa, int seq) {
            this.pa = pa;
            this.seq = seq;
        }

        @Override
        public void run() {
            pa.search(seq);
        }
    }

    private static final class Results implements SuccessCallback<List<PlacePrediction>> {
        private final PlacesAutocomplete pa;
        private final int seq;

        Results(PlacesAutocomplete pa, int seq) {
            this.pa = pa;
            this.seq = seq;
        }

        @Override
        public void onSucess(List<PlacePrediction> value) {
            pa.showPredictions(value, seq);
        }
    }

    private static final class Pick implements ActionListener {
        private final PlacesAutocomplete pa;
        private final PlacePrediction p;

        Pick(PlacesAutocomplete pa, PlacePrediction p) {
            this.pa = pa;
            this.p = p;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            pa.pick(p);
        }
    }

    private static final class Picked implements SuccessCallback<PlaceDetails> {
        private final PlacesAutocomplete pa;

        Picked(PlacesAutocomplete pa) {
            this.pa = pa;
        }

        @Override
        public void onSucess(PlaceDetails value) {
            pa.fireSelected(value);
        }
    }
}
