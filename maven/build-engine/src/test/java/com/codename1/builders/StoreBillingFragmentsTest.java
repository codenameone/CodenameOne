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

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What {@code android.billing.stores} puts into a generated project. Each check
 * guards something no build reports: a store variant that bills through Play,
 * an adapter compiled without its SDK, a vendor repository that could answer
 * for another artifact, or an application that silently falls back to Play.
 */
class StoreBillingFragmentsTest {

    @Test
    public void playAloneIsTheDefault() {
        assertTrue(StoreBillingFragments.parse(null, null).equals(set("play")), "no hints is Play");
        assertTrue(StoreBillingFragments.parse("play", "  ").equals(set("play")), "blank list is Play");
        assertTrue(StoreBillingFragments.parse(null, "play,google").equals(set("play")), "Play by name adds nothing");
    }

    @Test
    public void theLegacyAmazonHintStillBuildsAmazonOnly() {
        assertTrue(StoreBillingFragments.parse("amazon", null).equals(set("amazon")), "amazon alone has no Play");
        assertTrue(StoreBillingFragments.parse("amazon", "huawei").equals(set("play", "amazon", "huawei")),
                "with a list the legacy hint is one more store");
    }

    @Test
    public void storesAreAddedToPlayInAFixedOrder() {
        Set<String> s = StoreBillingFragments.parse(null, " RuStore, HUAWEI ,amazon,galaxy,huawei");
        assertTrue(s.equals(set("play", "amazon", "huawei", "samsung", "rustore")), "parsed " + s);
        assertTrue(Arrays.asList(s.toArray()).equals(Arrays.asList("play", "amazon", "huawei", "samsung", "rustore")),
                "order is fixed, not the hint's: " + s);
    }

    @Test
    public void anUnknownStoreIsRefused() {
        try {
            StoreBillingFragments.parse(null, "huawei,xiaomi");
            throw new AssertionError("xiaomi was accepted");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("xiaomi"), "the refusal names the store");
        }
        try {
            StoreBillingFragments.parse("steam", null);
            throw new AssertionError("a bad legacy hint was accepted");
        } catch (IllegalArgumentException expected) {
            // the legacy refusal
        }
    }

    @Test
    public void eachStoreBringsItsSdkAndNoOther() {
        String play = StoreBillingFragments.dependencies(set("play"), "7.1.1");
        assertTrue(play.contains("com.android.billingclient:billing:7.1.1"), "Play brings billing");
        assertTrue(!play.contains("huawei") && !play.contains("amazon"), "Play brings nothing else: " + play);
        String all = StoreBillingFragments.dependencies(
                StoreBillingFragments.parse(null, "amazon,huawei,samsung,onestore,rustore"), "7.1.1");
        for (String c : new String[] {"com.android.billingclient:billing", "amazon-appstore-sdk",
            StoreBillingFragments.HUAWEI_IAP, StoreBillingFragments.SAMSUNG_IAP, StoreBillingFragments.ONESTORE_IAP,
            StoreBillingFragments.RUSTORE_PAY}) {
            assertTrue(all.contains(c), "missing " + c);
        }
        assertTrue(StoreBillingFragments.minimumSdk(set("play", "huawei")) == 0, "Huawei needs no raise");
        assertTrue(StoreBillingFragments.minimumSdk(set("play", "rustore")) == 23, "RuStore needs 23");
        assertTrue(StoreBillingFragments.minimumSdk(set("play", "samsung")) == 23, "Samsung needs 23");
        assertTrue(StoreBillingFragments.permissions(set("amazon")).isEmpty(), "Amazon-only has no Play permission");
    }

    @Test
    public void vendorRepositoriesServeOnlyTheirOwnGroups() {
        for (String r : StoreBillingFragments.repositories(set("play", "huawei", "rustore"))) {
            assertTrue(r.contains("includeGroupByRegex"), "unfiltered repository " + r);
            assertTrue(r.indexOf(';') < 0, "a repository entry cannot contain the separator: " + r);
        }
        assertTrue(StoreBillingFragments.repositories(set("play", "amazon", "samsung", "onestore")).isEmpty(),
                "Central-hosted SDKs need no repository");
    }

    @Test
    public void missingSetupIsReportedBeforeTheBuild() {
        assertTrue(StoreBillingFragments.missingSetup(set("play", "huawei"), false, "", "")
                .contains("agconnect-services.json"), "Huawei without AGC config");
        assertTrue(StoreBillingFragments.missingSetup(set("play", "rustore"), true, "abc", "")
                .contains("android.rustore.consoleAppId"), "RuStore without a console id");
        assertTrue(StoreBillingFragments.missingSetup(set("play", "onestore"), true, "", " ")
                .contains("android.onestore.publicKey"), "ONE store without a key");
        assertTrue(StoreBillingFragments.missingSetup(set("play", "huawei", "rustore", "onestore"), true, "123",
                "QUJDREVGR0hJSktMTU5PUA==")
                == null, "complete setup");
    }

    @Test
    public void onlyTheCarriedAdaptersAreCompiled() {
        Set<String> removed = set(StoreBillingFragments.sourcesToRemove(true, set("play", "huawei")));
        assertTrue(removed.size() == 1 && removed.contains("AmazonBillingSupport.java"), "Play kept, Amazon removed: " + removed);
        Set<String> added = set(StoreBillingFragments.sourcesToInstall(true, set("play", "huawei", "amazon")));
        assertTrue(added.size() == 1 && added.contains("HuaweiBillingSupport.java"), "only the listed optional adapter: " + added);
        assertTrue(set(StoreBillingFragments.sourcesToRemove(false, set("play", "huawei"))).size() == 2
                && StoreBillingFragments.sourcesToInstall(false, set("play", "huawei")).length == 0,
                "no purchases, no adapters");
        assertTrue(StoreBillingFragments.applicationAttr(set("play", "huawei"), "").contains("tools:replace=\"android:allowBackup\"")
                && StoreBillingFragments.applicationAttr(set("play"), "").isEmpty()
                && StoreBillingFragments.applicationAttr(set("huawei"), "tools:replace=\"android:icon\"").isEmpty()
                && "a=\"b\" tools:replace=\"android:icon,android:allowBackup\" c=\"d\"".equals(
                        StoreBillingFragments.withAllowBackupReplaced(set("huawei"),
                                "a=\"b\" tools:replace=\"android:icon\" c=\"d\""))
                && "tools:replace='android:icon,android:allowBackup'".equals(
                        StoreBillingFragments.withAllowBackupReplaced(set("huawei"), "tools:replace='android:icon'"))
                && "tools:replace=\"android:icon\"".equals(StoreBillingFragments.withAllowBackupReplaced(
                        set("play"), "tools:replace=\"android:icon\"")),
                "Huawei's library declares allowBackup");
        assertTrue(set(StoreBillingFragments.sourcesToRemove(true, set("amazon"))).contains("BillingSupport.java"),
                "Amazon-only drops Play's adapter");
    }

    @Test
    public void severalStoresGoThroughTheRuntimeSelector() {
        String one = StoreBillingFragments.createBillingSupport(set("play"));
        assertTrue(one.contains("new com.codename1.impl.android.BillingSupport(this)") && !one.contains("StoreBilling"),
                "a single store is constructed directly, as before");
        String many = StoreBillingFragments.createBillingSupport(set("play", "huawei", "rustore"));
        assertTrue(many.contains("StoreBilling.create(this, new String[] {\"play\", \"huawei\", \"rustore\"}"), many);
        assertTrue(many.contains("new com.codename1.impl.android.HuaweiBillingSupport(activity)"), many);
        assertTrue(many.contains("new com.codename1.impl.android.RuStoreBillingSupport(activity)"), many);
        assertTrue(!many.contains("Class.forName") && !many.contains("getMethod"), "no reflection");
    }

    @Test
    public void injectedValuesCannotBreakOutOfTheirContext() {
        assertTrue(StoreBillingFragments.base64Only("ab\"+/=\n;x").equals("ab+/=x"), "key is base64 only");
        String scheme = StoreBillingFragments.rustoreScheme("com.example_app.x1");
        assertTrue(scheme.equals("cn1pay.com.example-app.x1"), scheme);
        assertTrue(StoreBillingFragments.rustoreScheme("com.Example.App").equals("cn1pay.com.example.app"),
                "schemes are lower case");
        assertTrue(StoreBillingFragments.missingSetup(set("play", "onestore"), true, "", "\"-----BEGIN-----\"") != null,
                "a key with nothing base64 left in it is refused");
        String values = StoreBillingFragments.rustoreValues(set("play", "rustore"), "12<34>", "a.b");
        assertTrue(values.contains(">1234<"), "console id is digits only: " + values);
        assertTrue(StoreBillingFragments.rustoreValues(set("play"), "1", "a.b") == null, "no RuStore, no values");
        assertTrue("test".equals(StoreBillingFragments.samsungMode(" TEST ")), "test mode");
        assertTrue(StoreBillingFragments.samsungMode("production\"") == null, "anything else is production");
        Set<String> huawei = set("play", "huawei");
        assertTrue("tools:replace = \"android:icon,android:allowBackup\"".equals(
                StoreBillingFragments.withAllowBackupReplaced(huawei, "tools:replace = \"android:icon\"")),
                "white space around the sign");
        assertTrue(StoreBillingFragments.declaresAllowBackup("android:allowBackup = \"false\""), "declared");
        assertTrue(!StoreBillingFragments.declaresAllowBackup("tools:replace=\"android:allowBackup\""),
                "a replace list names the attribute without setting it");
        assertTrue(!StoreBillingFragments.declaresAllowBackup(null), "no attributes");
        assertTrue(!StoreBillingFragments.declaresAllowBackup("android:label=\"android:allowBackup=false\""),
                "a name inside another value is not the attribute");
        assertTrue(StoreBillingFragments.declaresAllowBackup("android:label='x' android:allowBackup=\"true\""),
                "the attribute after a quoted value");
        assertTrue(StoreBillingFragments.withAllowBackupReplaced(set("huawei"),
                "android:label=\"tools:replace\" tools:replace=\"android:icon\"")
                .equals("android:label=\"tools:replace\" tools:replace=\"android:icon,android:allowBackup\""),
                "the list is found past a value naming it");
        assertTrue(!StoreBillingFragments.applicationAttr(set("huawei"), "android:label=\"tools:replace=x\"").isEmpty(),
                "a value naming tools:replace is not a list");
    }

    private static Set<String> set(String... v) {
        return new java.util.LinkedHashSet<>(Arrays.asList(v));
    }
}
