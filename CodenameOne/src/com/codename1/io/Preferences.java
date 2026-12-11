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
package com.codename1.io;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.Map;
import java.util.Set;

/// Simple map like class to store application and Codename One preference
/// settings in the `com.codename1.io.Storage`.
///
/// Simple usage of the class for storing a `String` token:
///
/// ```java
/// // save a token to storage
/// String myToken = "abc123";
/// Preferences.set("token", myToken);
///
/// // get the token from storage or null if it isn't there
/// String token = Preferences.get("token", null);
/// ```
///
/// Notice that this class might get somewhat confusing with primitive numbers e.g. if you use
/// `Preferences.set("primitiveLongValue", myLongNumber)` then invoke
/// `Preferences.get("primitiveLongValue", 0)` you might get an exception!
///
/// This would happen because the value is physically a `Long` object but you are trying to get an
/// `Integer`.
///
/// The workaround is to remain consistent and use code like this `Preferences.get("primitiveLongValue", (long)0)`.
public final class Preferences {
    private static final HashMap<String, ArrayList<PreferenceListener>> listenerMap = new HashMap<String, ArrayList<PreferenceListener>>();
    private static Hashtable<String, Object> p;
    private static String preferencesLocation = "CN1Preferences";

    /// Block instantiation of preferences
    private Preferences() {
    }

    /// Returns the location within the storage of the preferences file to an arbitrary name. This is useful in a case
    /// of encryption where we would want preferences to use a different file name.
    ///
    /// #### Returns
    ///
    /// the storage file name
    public static String getPreferencesLocation() {
        return preferencesLocation;
    }

    /// Sets the location within the storage of the preferences file to an arbitrary name. This is useful in a case
    /// of encryption where we would want preferences to use a different file name.
    ///
    /// #### Parameters
    ///
    /// - `storageFileName`: the name of the preferences file
    public static void setPreferencesLocation(String storageFileName) {
        preferencesLocation = storageFileName;
        p = null;
    }

    private synchronized static Hashtable<String, Object> get() {
        if (p == null) {
            if (Storage.getInstance().exists(preferencesLocation)) {
                p = (Hashtable<String, Object>) Storage.getInstance().readObject(preferencesLocation, false);
            }
            if (p == null) {
                p = new Hashtable<String, Object>();
            }
        }
        return p;
    }

    private static synchronized void save() {
        Storage.getInstance().writeObject(preferencesLocation, p, false);
    }

    /// Sets a preference value, supported values are Strings, numbers and boolean
    ///
    /// #### Parameters
    ///
    /// - `pref`: the key any unique none null value that doesn't start with cn1
    ///
    /// - `o`: a String a number or boolean
    private static void set(String pref, Object o) {
        Object prior;
        // the change and the save that persists it have to be one step. save()
        // serializes the map by writing an entry count and then walking it, so a
        // change landing from another thread in between wrote a file whose count did
        // not match its contents, and every preference in it read back as garbage.
        // Listeners fire outside the lock, they are free to call back in here.
        synchronized (Preferences.class) {
            // The stored object, so fireChange compares like with like; listeners
            // still receive its String form, see fireChange.
            prior = get().get(pref);
            if (o == null) {
                get().remove(pref);
            } else {
                get().put(pref, o);
            }
            save();
        }
        fireChange(pref, prior, o);
    }

    /// Sets a set of preference values as a batch, and performs a single save.
    ///
    /// #### Parameters
    ///
    /// - `values`: The key/value pairs to set in preferences.
    public static void set(Map<String, Object> values) {
        ArrayList<Object[]> changeParams = new ArrayList<Object[]>();
        synchronized (Preferences.class) {
            for (Map.Entry<String, Object> entry : values.entrySet()) {
                String pref = entry.getKey();
                Object o = entry.getValue();
                Object prior = get().get(pref);
                if (o == null) {
                    get().remove(pref);
                } else {
                    get().put(pref, o);
                }
                changeParams.add(new Object[]{pref, prior, o});
            }
            save();
        }
        for (Object[] params : changeParams) {
            fireChange((String) params[0], params[1], params[2]);
        }
    }

    /// Sets a preference value
    ///
    /// #### Parameters
    ///
    /// - `pref`: the key any unique none null value that doesn't start with cn1
    ///
    /// - `s`: a String
    public static void set(String pref, String s) {
        set(pref, (Object) s);
    }

    /// Sets a preference value
    ///
    /// #### Parameters
    ///
    /// - `pref`: the key any unique none null value that doesn't start with cn1
    ///
    /// - `i`: a number
    public static void set(String pref, int i) {
        set(pref, Integer.valueOf(i));
    }

    /// Sets a preference value
    ///
    /// #### Parameters
    ///
    /// - `pref`: the key any unique none null value that doesn't start with cn1
    ///
    /// - `l`: a number
    public static void set(String pref, long l) {
        set(pref, Long.valueOf(l));
    }

    /// Sets a preference value
    ///
    /// #### Parameters
    ///
    /// - `pref`: the key any unique none null value that doesn't start with cn1
    ///
    /// - `d`: a number
    public static void set(String pref, double d) {
        set(pref, Double.valueOf(d));
    }

    /// Sets a preference value
    ///
    /// #### Parameters
    ///
    /// - `pref`: the key any unique none null value that doesn't start with cn1
    ///
    /// - `f`: a number
    public static void set(String pref, float f) {
        set(pref, Float.valueOf(f));
    }

    /// Deletes a value for the given setting
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference value
    public static void delete(String pref) {
        Object prior;
        synchronized (Preferences.class) {
            // The stored object, so fireChange compares like with like; listeners
            // still receive its String form, see fireChange.
            prior = get().get(pref);
            get().remove(pref);
            save();
        }
        fireChange(pref, prior, null);
    }

    /// Remove all preferences
    public static void clearAll() {
        // We only need to save prior values for Preferences that actually have listeners.
        Hashtable<String, Object> priorValues = null;
        synchronized (Preferences.class) {
            if (!listenerMap.isEmpty()) {

                // Save all the Preferences for which there are registered listeners.
                priorValues = new Hashtable<String, Object>();
                for (String key : listenerMap.keySet()) {
                    final Object currentValue = get().get(key);
                    // We can't put null values in the hashtable. But we don't need to, because if we could we'd just be calling
                    // fireChange(Pref, null, null) and fireChange would do nothing.
                    if (currentValue != null) {
                        priorValues.put(key, currentValue);
                    }
                }
            }
            get().clear();
            save();
        }
        if (priorValues != null) {
            for (String key : listenerMap.keySet()) {
                fireChange(key, priorValues.get(key), null);
            }
        }
    }

    static Set<String> keySet() {
        return p.keySet();
    }

    /// Sets a preference value
    ///
    /// #### Parameters
    ///
    /// - `pref`: the key any unique none null value that doesn't start with cn1
    ///
    /// - `b`: the value
    public static void set(String pref, boolean b) {
        if (b) {
            set(pref, Boolean.TRUE);
        } else {
            set(pref, Boolean.FALSE);
        }
    }

    /// Gets the value as a String
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static String get(String pref, String def) {
        Object t = get().get(pref);
        if (t == null) {
            return def;
        }
        return t.toString();
    }

    /// Gets the value as a String if the value is null def is returned and saved
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static String getAndSet(String pref, String def) {
        Object t = get().get(pref);
        if (t == null) {
            set(pref, def);
            return def;
        }
        return t.toString();
    }

    /// Gets the value as a number if the value is null def is returned and saved
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static int getAndSet(String pref, int def) {
        Integer t = (Integer) get().get(pref);
        if (t == null) {
            set(pref, def);
            return def;
        }
        return t.intValue();
    }

    /// Gets the value as a number
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static int get(String pref, int def) {
        Integer t = (Integer) get().get(pref);
        if (t == null) {
            return def;
        }
        return t.intValue();
    }

    /// Gets the value as a number if the value is null def is returned and saved
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static long getAndSet(String pref, long def) {
        Long t = (Long) get().get(pref);
        if (t == null) {
            set(pref, def);
            return def;
        }
        return t.longValue();
    }

    /// Gets the value as a number
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static long get(String pref, long def) {
        Long t = (Long) get().get(pref);
        if (t == null) {
            return def;
        }
        return t.longValue();
    }

    /// Gets the value as a number if the value is null def is returned and saved
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static double getAndSet(String pref, double def) {
        Double t = (Double) get().get(pref);
        if (t == null) {
            set(pref, def);
            return def;
        }
        return t.doubleValue();
    }

    /// Gets the value as a number
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static double get(String pref, double def) {
        Double t = (Double) get().get(pref);
        if (t == null) {
            return def;
        }
        return t.doubleValue();
    }

    /// Gets the value as a number if the value is null def is returned and saved
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static float getAndSet(String pref, float def) {
        Float t = (Float) get().get(pref);
        if (t == null) {
            set(pref, def);
            return def;
        }
        return t.floatValue();
    }

    /// Gets the value as a number
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static float get(String pref, float def) {
        Float t = (Float) get().get(pref);
        if (t == null) {
            return def;
        }
        return t.floatValue();
    }

    /// Gets the value as a number if the value is null def is returned and saved
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static boolean getAndSet(String pref, boolean def) {
        Boolean t = (Boolean) get().get(pref);
        if (t == null) {
            set(pref, def);
            return def;
        }
        return t.booleanValue();
    }


    /// Gets the value as a number
    ///
    /// #### Parameters
    ///
    /// - `pref`: the preference key
    ///
    /// - `def`: the default value
    ///
    /// #### Returns
    ///
    /// the default value or the value
    public static boolean get(String pref, boolean def) {
        Boolean t = (Boolean) get().get(pref);
        if (t == null) {
            return def;
        }
        return t.booleanValue();
    }

    /// Fires the PreferenceListeners if priorValue and value are not equal.
    ///
    /// #### Parameters
    ///
    /// - `pref`: The preference name
    ///
    /// - `priorValue`: The prior value, which may be null
    ///
    /// - `value`: The new value, which may be null
    private static void fireChange(final String pref, final Object priorValue, final Object value) {
        //noinspection EqualsReplaceableByObjectsCall,ObjectEquality
        boolean valueChanged = (priorValue != value) && ((priorValue == null) || !priorValue.equals(value)); //NOPMD CompareObjectsWithEquals
        if (valueChanged) {
            // Compared as stored, but handed on as text: listeners have always
            // received the prior value as a String (get(pref, null)), and code that
            // casts it would crash on iOS, where a failed cast does not throw.
            String prior = priorValue == null ? null : priorValue.toString();
            ArrayList<PreferenceListener> listenerList = listenerMap.get(pref);
            if (listenerList != null) {
                // Loop backwards, in case the listener removes itself.
                for (int i = listenerList.size() - 1; i >= 0; --i) {
                    // either value could be null
                    PreferenceListener listener = listenerList.get(i);
                    listener.preferenceChanged(pref, prior, value);
                }
            }
        }
    }

    /// Adds a preference listener for the specified property to the list of listeners. When calling this method, it is
    /// advisable to also read the current value and set it, since the value may have changed since the last time the
    /// listener was removed. (Should this return the current value of the preference?)
    ///
    /// #### Parameters
    ///
    /// - `pref`: The preference to listen to
    ///
    /// - `listener`: The listener to add, which cannot be null.
    public static void addPreferenceListener(String pref, PreferenceListener listener) {
        if (listener == null) {
            // fail fast. Without this, it will fail when the listener is fired, when it's harder to trace back.
            throw new NullPointerException("Null PreferenceListener not allowed");
        }
        ArrayList<PreferenceListener> listenerList = listenerMap.get(pref);
        if (listenerList == null) {
            listenerList = new ArrayList<PreferenceListener>();
            listenerMap.put(pref, listenerList);
        }
        listenerList.add(listener);
    }

    /// Remove the listener for the specified preference.
    ///
    /// #### Parameters
    ///
    /// - `pref`: The preference that the listener listens to
    ///
    /// - `listener`: The listener to remove
    ///
    /// #### Returns
    ///
    /// true if the listener was removed, false if it was not found.
    public static boolean removePreferenceListener(String pref, PreferenceListener listener) {
        ArrayList<PreferenceListener> listenerList = listenerMap.get(pref);
        if (listenerList != null) {
            return listenerList.remove(listener);
        }
        return false;
    }
}
