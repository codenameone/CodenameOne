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
package com.codename1.builders;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The build side of in-app purchase through several Android stores in one APK.
 *
 * <p>{@code android.billing.stores} lists the stores besides Google Play whose
 * billing the application carries ({@code amazon}, {@code huawei},
 * {@code samsung}, {@code onestore}, {@code rustore}); Play is always included.
 * The build adds each store's SDK, keeps its port adapter source, and generates
 * a {@code createBillingSupport} that hands the choice to the port's
 * {@code StoreBilling}, which picks at run time from the channel a store
 * variant carries or the installing store, and falls back to Play. It is
 * opt-in so an application that sells only on Play ships no other store's
 * code.
 *
 * <p>The legacy {@code android.billing.store=amazon} still builds an
 * Amazon-only application (no Play Billing), exactly as before.
 *
 * <p>SDK pins were checked for 16 KB page alignment (none ships native code),
 * for install permissions and exported components in their manifests, and
 * against OSV, at the versions below and their whole dependency closures. A
 * new pin needs the same audit: {@code scripts/check-android-dependency-alignment.py}
 * in the Codename One repository, and the merged manifest's permissions.
 */
public final class StoreBillingFragments {

    public static final String PLAY = AmazonBillingFragments.STORE_PLAY;
    public static final String AMAZON = AmazonBillingFragments.STORE_AMAZON;
    public static final String HUAWEI = "huawei";
    public static final String SAMSUNG = "samsung";
    public static final String ONESTORE = "onestore";
    public static final String RUSTORE = "rustore";

    /** The stores {@code android.billing.stores} accepts, in the order they are generated. */
    static final String[] OPTIONAL = {AMAZON, HUAWEI, SAMSUNG, ONESTORE, RUSTORE};

    static final String HUAWEI_IAP = "com.huawei.hms:iap:6.16.6.306";
    static final String SAMSUNG_IAP = "com.samsung.developer:iap:6.6.0";
    static final String ONESTORE_IAP = "com.onestorecorp.sdk:sdk-iap:21.04.00";
    static final String RUSTORE_PAY = "ru.rustore.sdk:pay:11.3.0";

    /**
     * Huawei's and RuStore's own repositories, each limited to its vendor's
     * groups so neither can answer for any other artifact of the build.
     */
    static final String HUAWEI_REPOSITORY = "maven { url 'https://developer.huawei.com/repo/'\n"
            + "        content { includeGroupByRegex 'com\\\\.huawei\\\\..*' } }";
    static final String RUSTORE_REPOSITORY = "maven { url 'https://nexus-external.rustore.ru/repository/maven-rustore-exposed'\n"
            + "        content { includeGroupByRegex 'ru\\\\.rustore\\\\..*' } }";

    /** Samsung IAP and RuStore Pay declare minSdk 23 in their manifests. */
    static final int SAMSUNG_RUSTORE_MIN_SDK = 23;

    private StoreBillingFragments() {
    }

    /**
     * The stores this build carries, Play first, or throws with the message the
     * developer sees.
     *
     * @param store {@code android.billing.store} ({@code play} or {@code amazon})
     * @param stores {@code android.billing.stores}, comma separated
     */
    public static Set<String> parse(String store, String stores) {
        String legacyRefusal = AmazonBillingFragments.refusalFor(store);
        if (legacyRefusal != null) {
            throw new IllegalArgumentException(legacyRefusal);
        }
        Set<String> out = new LinkedHashSet<>();
        boolean list = stores != null && stores.trim().length() > 0;
        if (AmazonBillingFragments.isAmazon(store) && !list) {
            // The legacy single-store build: Amazon only, no Play Billing.
            out.add(AMAZON);
            return out;
        }
        out.add(PLAY);
        if (AmazonBillingFragments.isAmazon(store)) {
            out.add(AMAZON);
        }
        if (list) {
            for (String raw : stores.split(",")) {
                String s = raw.trim();
                if (s.length() == 0 || PLAY.equalsIgnoreCase(s) || "google".equalsIgnoreCase(s)) {
                    continue;
                }
                String known = null;
                for (String k : OPTIONAL) {
                    // Compared without folding: toLowerCase() is locale sensitive.
                    if (k.equalsIgnoreCase(s)) {
                        known = k;
                    }
                }
                if (known == null && "galaxy".equalsIgnoreCase(s)) {
                    known = SAMSUNG;
                }
                if (known == null) {
                    throw new IllegalArgumentException("android.billing.stores lists \"" + s
                            + "\", which is not a store Codename One bills through. Use any of: "
                            + String.join(", ", OPTIONAL) + ".");
                }
                out.add(known);
            }
        }
        // Ordered as OPTIONAL so the generated source does not depend on hint order.
        Set<String> ordered = new LinkedHashSet<>();
        if (out.contains(PLAY)) {
            ordered.add(PLAY);
        }
        for (String k : OPTIONAL) {
            if (out.contains(k)) {
                ordered.add(k);
            }
        }
        return ordered;
    }

    /** The Gradle dependency lines for {@code stores}. */
    public static String dependencies(Set<String> stores, String playBillingVersion) {
        StringBuilder sb = new StringBuilder();
        if (stores.contains(PLAY)) {
            sb.append(AmazonBillingFragments.dependency(false, playBillingVersion));
        }
        if (stores.contains(AMAZON)) {
            sb.append(AmazonBillingFragments.dependency(true, playBillingVersion));
        }
        if (stores.contains(HUAWEI)) {
            sb.append(" implementation '").append(HUAWEI_IAP).append("'\n");
        }
        if (stores.contains(SAMSUNG)) {
            sb.append(" implementation '").append(SAMSUNG_IAP).append("'\n");
        }
        if (stores.contains(ONESTORE)) {
            sb.append(" implementation '").append(ONESTORE_IAP).append("'\n");
        }
        if (stores.contains(RUSTORE)) {
            sb.append(" implementation '").append(RUSTORE_PAY).append("'\n");
        }
        return sb.toString();
    }

    /** The repositories to add to {@code android.repositories} ({@code ;}-separated entries). */
    public static List<String> repositories(Set<String> stores) {
        List<String> out = new ArrayList<>();
        if (stores.contains(HUAWEI)) {
            out.add(HUAWEI_REPOSITORY);
        }
        if (stores.contains(RUSTORE)) {
            out.add(RUSTORE_REPOSITORY);
        }
        return out;
    }

    /** The minSdk the stores' SDKs need, or 0 for no floor beyond the build's own. */
    public static int minimumSdk(Set<String> stores) {
        return stores.contains(SAMSUNG) || stores.contains(RUSTORE) ? SAMSUNG_RUSTORE_MIN_SDK : 0;
    }

    /** Manifest permissions; only Play's billing permission is ours to declare. */
    public static String permissions(Set<String> stores) {
        return stores.contains(PLAY) ? AmazonBillingFragments.permissions(false) : "";
    }

    /**
     * Application-level manifest entries: Amazon's receiver, and RuStore's
     * console id and return scheme (read by its SDK from the application's
     * meta-data).
     */
    public static String applicationEntries(Set<String> stores, String xApplication) {
        StringBuilder sb = new StringBuilder();
        sb.append(AmazonBillingFragments.receiver(stores.contains(AMAZON), xApplication));
        if (stores.contains(RUSTORE)) {
            sb.append("        <meta-data android:name=\"console_app_id_value\""
                    + " android:value=\"@string/cn1_rustore_console_app_id\" />\n");
            sb.append("        <meta-data android:name=\"sdk_pay_scheme_value\""
                    + " android:value=\"@string/cn1_rustore_pay_scheme\" />\n");
        }
        return sb.toString();
    }

    /**
     * The URI scheme a RuStore payment finished in a bank application returns
     * to. RuStore accepts letters, digits, {@code +}, {@code -} and {@code .},
     * starting with a letter; the package name qualifies once its underscores
     * are replaced.
     */
    public static String rustoreScheme(String packageName) {
        StringBuilder sb = new StringBuilder("cn1pay.");
        for (int i = 0; i < packageName.length(); i++) {
            char c = packageName.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                // Intent filter schemes match case-sensitively and must be lower case.
                c = (char) (c + ('a' - 'A'));
            }
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-' || c == '+';
            sb.append(ok ? c : '-');
        }
        return sb.toString();
    }

    /** The intent filter on the main activity that receives {@link #rustoreScheme}. */
    public static String rustoreIntentFilter(String packageName) {
        return "<intent-filter>\n"
                + "    <action android:name=\"android.intent.action.VIEW\" />\n"
                + "    <category android:name=\"android.intent.category.DEFAULT\" />\n"
                + "    <category android:name=\"android.intent.category.BROWSABLE\" />\n"
                + "    <data android:scheme=\"" + rustoreScheme(packageName) + "\" />\n"
                + "</intent-filter>\n";
    }

    /** {@code res/values} content carrying RuStore's ids, or null without RuStore. */
    public static String rustoreValues(Set<String> stores, String consoleAppId, String packageName) {
        if (!stores.contains(RUSTORE)) {
            return null;
        }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n"
                + "    <string name=\"cn1_rustore_console_app_id\" translatable=\"false\">"
                + digitsOnly(consoleAppId) + "</string>\n"
                + "    <string name=\"cn1_rustore_pay_scheme\" translatable=\"false\">"
                + rustoreScheme(packageName) + "</string>\n"
                + "</resources>\n";
    }

    /**
     * ONE store's license key as source text: base64 characters only, so a
     * pasted key can never close the string literal it is written into.
     */
    public static String base64Only(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; s != null && i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '+' || c == '/'
                    || c == '=') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Samsung IAP's operation mode from {@code android.samsung.iapMode}: {@code test} or
     * {@code testFailure}, or null for production (the adapter's default).
     */
    public static String samsungMode(String hint) {
        if (hint == null) {
            return null;
        }
        String h = hint.trim();
        if ("test".equalsIgnoreCase(h)) {
            return "test";
        }
        if ("testFailure".equalsIgnoreCase(h) || "test_failure".equalsIgnoreCase(h)) {
            return "testFailure";
        }
        return null;
    }

    private static String digitsOnly(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; s != null && i < s.length(); i++) {
            if (s.charAt(i) >= '0' && s.charAt(i) <= '9') {
                sb.append(s.charAt(i));
            }
        }
        return sb.toString();
    }

    /**
     * The build hints a store needs before it can bill, as a refusal, or null.
     *
     * @param hasAgconnect whether {@code native/android/agconnect-services.json} exists
     */
    public static String missingSetup(Set<String> stores, boolean hasAgconnect, String rustoreConsoleId,
            String onestoreKey) {
        if (stores.contains(HUAWEI) && !hasAgconnect) {
            return "android.billing.stores includes huawei, which needs agconnect-services.json from"
                    + " AppGallery Connect (Project settings > General information) in native/android.";
        }
        if (stores.contains(RUSTORE) && digitsOnly(rustoreConsoleId).length() == 0) {
            return "android.billing.stores includes rustore, which needs the android.rustore.consoleAppId"
                    + " build hint: the number in your app's RuStore Console address.";
        }
        if (stores.contains(ONESTORE) && base64Only(onestoreKey).length() < 16) {
            return "android.billing.stores includes onestore, which needs the android.onestore.publicKey build hint:"
                    + " the license key from ONE store's Developer Center (In-App > License management).";
        }
        return null;
    }

    /** The port adapter source of each store, by file name. */
    static String sourceOf(String store) {
        switch (store) {
            case PLAY:
                return "BillingSupport.java";
            case AMAZON:
                return "AmazonBillingSupport.java";
            case HUAWEI:
                return "HuaweiBillingSupport.java";
            case SAMSUNG:
                return "SamsungBillingSupport.java";
            case ONESTORE:
                return "OneStoreBillingSupport.java";
            default:
                return "RuStoreBillingSupport.java";
        }
    }

    /**
     * The adapter sources to delete. Only Play's and Amazon's are in the port's
     * sources (they predate the rule below); each goes when this build has no
     * SDK for it.
     */
    public static String[] sourcesToRemove(boolean purchase, Set<String> stores) {
        List<String> out = new ArrayList<>();
        for (String k : new String[] {PLAY, AMAZON}) {
            if (!purchase || !stores.contains(k)) {
                out.add(sourceOf(k));
            }
        }
        return out.toArray(new String[0]);
    }

    /**
     * The adapter sources to copy in. The other stores' adapters are not in the
     * port's sources: they ship in the port jar under
     * {@code com/codename1/android/optional/billing/}, so a builder that knows
     * nothing of them still compiles every app, and only a build that lists the
     * store, and so has its SDK, gets the file.
     */
    public static String[] sourcesToInstall(boolean purchase, Set<String> stores) {
        List<String> out = new ArrayList<>();
        for (String k : OPTIONAL) {
            if (purchase && stores.contains(k) && !AMAZON.equals(k)) {
                out.add(sourceOf(k));
            }
        }
        return out.toArray(new String[0]);
    }

    /**
     * What the application tag needs for these stores, appended to
     * {@code android.xapplication_attr}. Huawei's IAP library declares
     * {@code android:allowBackup="false"}, which the manifest merger refuses to
     * reconcile with the application's own value unless told the application wins.
     */
    public static String applicationAttr(Set<String> stores, String current) {
        String c = current == null ? "" : current;
        if (!stores.contains(HUAWEI) || attributeAt(c, "tools:replace") >= 0) {
            // A project with its own tools:replace owns the list.
            return "";
        }
        return " tools:replace=\"android:allowBackup\" ";
    }

    /**
     * The project's own application attributes, with {@code android:allowBackup}
     * added to a {@code tools:replace} list they already carry: an attribute
     * cannot be written twice, so {@link #applicationAttr} leaves such a project
     * alone and the list is extended in place.
     */
    public static String withAllowBackupReplaced(Set<String> stores, String current) {
        return withAllowBackupReplaced0(stores, current);
    }

    /**
     * Whether these attributes set {@code android:allowBackup} themselves. The
     * name alone is not that: it is also what a {@code tools:replace} list says.
     */
    public static boolean declaresAllowBackup(String attrs) {
        if (attrs == null) {
            return false;
        }
        return attributeAt(attrs, "android:allowBackup") >= 0;
    }

    /**
     * Where attribute {@code name} starts in {@code s}, or -1. Text inside another
     * attribute's quoted value is skipped, and the name must start the string or
     * follow white space and be followed by an equals sign.
     */
    private static int attributeAt(String s, String name) {
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (quote != 0) {
                if (ch == quote) {
                    quote = 0;
                }
            } else if (ch == '"' || ch == '\'') {
                quote = ch;
            } else if ((i == 0 || isXmlSpace(s.charAt(i - 1))) && s.startsWith(name, i)
                    && valueStart(s, i + name.length()) >= 0) {
                return i;
            }
        }
        return -1;
    }

    /** Where an attribute's value opens, given the offset after its name; -1 when no sign follows. */
    private static int valueStart(String s, int i) {
        while (i < s.length() && isXmlSpace(s.charAt(i))) {
            i++;
        }
        if (i >= s.length() || s.charAt(i) != '=') {
            return -1;
        }
        i++;
        while (i < s.length() && isXmlSpace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static boolean isXmlSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r';
    }

    private static String withAllowBackupReplaced0(Set<String> stores, String current) {
        if (current == null || !stores.contains(HUAWEI)) {
            return current;
        }
        // Either quote, and white space on either side of the sign: XML takes all of it.
        int at = attributeAt(current, "tools:replace");
        int from = at < 0 ? -1 : valueStart(current, at + "tools:replace".length());
        if (from < 0 || from >= current.length()
                || (current.charAt(from) != '"' && current.charAt(from) != '\'')) {
            return current;
        }
        int end = current.indexOf(current.charAt(from), from + 1);
        if (end < 0) {
            return current;
        }
        String list = current.substring(from + 1, end);
        if (list.contains("android:allowBackup")) {
            return current;
        }
        return current.substring(0, end) + (list.trim().length() == 0 ? "" : ",") + "android:allowBackup"
                + current.substring(end);
    }

    /**
     * The generated activity's {@code createBillingSupport}. One store builds it
     * directly, as before; several go through {@code StoreBilling}, whose
     * factory constructs each adapter by name so R8 keeps them and nothing is
     * looked up reflectively.
     */
    public static String createBillingSupport(Set<String> stores) {
        String pkg = "com.codename1.impl.android.";
        if (stores.size() == 1) {
            String only = stores.iterator().next();
            return "    protected " + pkg + "IBillingSupport createBillingSupport() {\n"
                    + "        return new " + pkg + sourceOf(only).replace(".java", "") + "(this);\n"
                    + "    }\n\n";
        }
        StringBuilder names = new StringBuilder();
        StringBuilder branches = new StringBuilder();
        for (String s : stores) {
            names.append(names.length() > 0 ? ", " : "").append('"').append(s).append('"');
            branches.append("                if (\"").append(s).append("\".equals(store)) {\n")
                    .append("                    return new ").append(pkg).append(sourceOf(s).replace(".java", ""))
                    .append("(activity);\n                }\n");
        }
        return "    protected " + pkg + "IBillingSupport createBillingSupport() {\n"
                + "        final " + pkg + "CodenameOneActivity activity = this;\n"
                + "        return " + pkg + "StoreBilling.create(this, new String[] {" + names + "},\n"
                + "            new " + pkg + "StoreBilling.Factory() {\n"
                + "            public " + pkg + "IBillingSupport create(String store) {\n"
                + branches
                + "                return null;\n"
                + "            }\n"
                + "        });\n"
                + "    }\n\n";
    }
}
