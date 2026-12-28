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
package com.codename1.tools.advisor;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The rules of the stores on what the application does and says.
final class StoreRules {
    private static final String TEXT = "Read the text of ";

    /// What shows one user what another wrote.
    private static final String POSTS = "(?i)\\b(postComment|uploadPhoto|sendText|sendMedia|createPost|publishPost"
            + "|comments?Endpoint)\\b|/(posts|comments|messages|reviews)\\b";
    private static final Pattern ANY_POST = Pattern.compile(POSTS);
    private static final String FRAMEWORK_MAIL = "com/codename1/(ui/(Display|CN)|messaging/Message)#sendMessage";
    private static final String MODEL = "com/codename1/ai/(Llm\\w*|\\w+Client)(#.*)?";
    /// What may do so.
    private static final String OPEN_POSTS = "\\b(sendMessage|ChatView)\\b";
    private static final Pattern CHAT_VIEW = Pattern.compile("(?i)\\bChatView\\b");
    private static final Pattern SEND = Pattern.compile("\\bsendMessage\\b");
    private static final Pattern MAIL = Pattern.compile("\\b(Display\\.getInstance\\(\\)|CN|Message)\\s*\\.\\s*sendMessage\\b");
    private final Findings out;
    private final Hints hints;
    private final ClassIndex index;
    private final Sources sources;

    StoreRules(Findings out, Hints hints, ClassIndex index, Sources sources) {
        this.out = out;
        this.hints = hints;
        this.index = index;
        this.sources = sources;
    }

    void run() {
        payments();
        accounts();
        ai();
        userContent();
        claims();
        tracking();
        completeness();
        networking();
        security();
        dynamicCode();
        words();
    }

    private String at(ClassIndex.Use u) {
        return Permissions.where(u, sources);
    }

    private String read() {
        return TEXT + sources.count() + " source files.";
    }

    /// The rules that find something, or miss it, in the text of the sources.
    static final Set<String> TEXT_RULES = Collections.unmodifiableSet(new LinkedHashSet<String>(Arrays.asList(
            "PREPROMPT-ALLOW", "PHOTOS-MULTISELECT-UNUSED", "PHOTOS-MULTISELECT-OFF", "PHOTOS-FULL-ACCESS",
            "SUB-NO-DISCLOSURE", "EXTERNAL-PAYMENT", "LOOTBOX-ODDS", "NO-ACCOUNT-DELETION", "AI-NO-CONSENT",
            "AI-NO-REPORT", "UGC-MODERATION", "MEDICAL-CLAIM", "RATING-INCENTIVE", "NO-PRIVACY-LINK", "PLACEHOLDER",
            "LOCAL-BACKEND", "STAGING-BACKEND", "REMOTE-FLAGS", "IPV4-LITERAL", "CLEARTEXT", "SECRET-IN-CLIENT",
            "INSECURE-TOKEN", "LOGS-PII", "DEEPLINK-VALIDATE", "OTHER-PLATFORM", "NEGATIVE-APPLE")));

    /// What sells a subscription, or asks whether there is one. Every buyer implements the callback
    /// for subscriptions and reads receipts, so neither tells.
    private static final String SUBSCRIPTIONS = "com/codename1/payment/(Purchase#(subscribe|isSubscribed"
            + "|isSubscriptionSupported|getExpiryDate|setReceiptStore)|CommerceManager#(subscribe|getOfferings)"
            + "|CommercePackage#(isSubscription|getPeriod|getTrialPeriod)|(center|paywall)/.*)";

    /// Whether anything asks the store, or a library that sells through it, for what was bought. A
    /// method of the application's own called restore may be about a session.
    private boolean restores() {
        for (ClassIndex.Use u : index.find("com/codename1/payment/(.*#(restore|showRestore).*|(center|paywall)/.*)"
                + "|(?!com/codename1/).*#restore(Purchases|Transactions)?")) {
            int member = u.api.indexOf('#');
            if (member < 0 || !index.isApplication(u.api.substring(0, member))) {
                return true;
            }
        }
        return false;
    }

    private void payments() {
        List<ClassIndex.Use> buy = index.find("com/codename1/payment/(Purchase#getInAppPurchase|PurchaseCallback(#.*)?"
                + "|CommerceManager#.*|paywall/.*)|com/codename1/ui/(Display|CN)#getInAppPurchase");
        boolean subscribes = !index.find(SUBSCRIPTIONS).isEmpty();
        if (buy.isEmpty()) {
            for (String id : new String[] {"IAP-NO-RESTORE", "SUB-NO-MANAGE", "SUB-NO-DISCLOSURE"}) {
                out.notApplicable(id, "No class buys anything through the store.");
            }
        } else {
            out.feature("iap");
            String where = at(buy.get(0));
            if (!restores()) {
                // Coins are used up, and there is nothing to restore; which of the two a product is
                // stands in the store alone.
                out.add("IAP-NO-RESTORE", subscribes ? Outcome.BLOCKER : Outcome.WARNING, where, "The application sells "
                        + "through the store, and nothing restores a purchase." + (subscribes ? ""
                        : " Apple refuses that for anything bought for good."), "Add a \"Restore purchases\" button that calls "
                        + "Purchase.getInAppPurchase().restore()" + (subscribes ? "." : ", unless everything sold is used up."));
            }
            out.settle("IAP-NO-RESTORE", "A class restores purchases.");
            if (!subscribes) {
                out.notApplicable("SUB-NO-MANAGE", "No class sells a subscription.");
                out.notApplicable("SUB-NO-DISCLOSURE", "No class sells a subscription.");
            } else {
                out.feature("subscriptions");
                if (index.find(".*#manageSubscriptions|com/codename1/payment/center/.*").isEmpty()) {
                    out.warning("SUB-NO-MANAGE", where, "The application sells subscriptions, and nothing opens the page "
                            + "to cancel one. Cancelling has to be as easy as subscribing.",
                            "In the settings, when isManageSubscriptionsSupported(), offer manageSubscriptions(sku).");
                }
                if (sources.grep("(?i)auto(matically)?[- ]renew|renews? auto").isEmpty()) {
                    out.warning("SUB-NO-DISCLOSURE", where, "No text says that the subscription renews by itself.",
                            "Beside the buy button, show the price, the period, what is included, that it renews and how "
                            + "to cancel, with links to the privacy policy and the terms.");
                }
                out.settle("SUB-NO-MANAGE", "A class calls manageSubscriptions().");
                out.settle("SUB-NO-DISCLOSURE", "A text says that it renews.");
            }
        }
        for (Sources.Hit h : sources.grep("(?i)(checkout\\.stripe\\.com|paypal\\.com/(checkout|donate)|buy\\.stripe\\.com"
                + "|patreon\\.com|ko-fi\\.com|buymeacoffee)")) {
            out.add("EXTERNAL-PAYMENT", buy.isEmpty() ? Outcome.NOTE : Outcome.WARNING, h.where,
                    "A link to a checkout or a donation page outside the store.",
                    "Keep it for goods and services used outside the application. Digital goods and donations to the "
                    + "developer go through Purchase.");
        }
        out.settle("EXTERNAL-PAYMENT", read());
        for (Sources.Hit h : sources.grep("(?i)\\b(loot ?box|gacha|mystery box|random reward)")) {
            out.feature("lootbox");
            out.warning("LOOTBOX-ODDS", h.where, "A random reward. Both stores want the odds shown before it is bought.",
                    "Show the odds of each item beside the buy button.");
        }
        out.settle("LOOTBOX-ODDS", read());
    }

    private void accounts() {
        List<ClassIndex.Use> social = index.find("(com/codename1/social/(GoogleConnect|FacebookConnect|MicrosoftConnect"
                + "|Auth0Connect|FirebaseAuth))#.*");
        List<ClassIndex.Use> apple = index.find("com/codename1/social/AppleSignIn#.*");
        List<Sources.Hit> login = sources.grep("(?i)(\\bsignIn\\(|\\bsignUp\\(|\\bcreateAccount|\"(sign in|log in|login|sign up"
                + "|create account)\")");
        List<ClassIndex.Use> own = index.find("com/codename1/(social/Login|io/oidc/OidcClient|io/webauthn/WebAuthnClient)#.*");
        if (social.isEmpty() && apple.isEmpty() && login.isEmpty() && own.isEmpty()) {
            out.notApplicable("SIWA-MISSING", "Nothing signs a user in.");
            out.notApplicable("NO-ACCOUNT-DELETION", "Nothing signs a user in.");
            return;
        }
        out.feature("accounts");
        if (social.isEmpty()) {
            out.notApplicable("SIWA-MISSING", "No class signs in with another company's account.");
        } else if (apple.isEmpty()) {
            out.blocker("SIWA-MISSING", at(social.get(0)), "The application signs in with another company's account and "
                    + "not with Apple's.", "Offer com.codename1.social.AppleSignIn beside the others, with Apple's button.");
        }
        out.settle("SIWA-MISSING", "A class uses AppleSignIn.");
        if (sources.grep("(?i)delete (my |your |the |this )?account|delete[A-Za-z]*Account|removeAccount|account deletion"
                + "|close (my |your )?account").isEmpty()) {
            String where = !login.isEmpty() ? login.get(0).where
                    : at(!social.isEmpty() ? social.get(0) : !apple.isEmpty() ? apple.get(0) : own.get(0));
            out.blocker("NO-ACCOUNT-DELETION", where, "The application has accounts, and no text or method deletes one.",
                    "Add \"Delete account\" to the settings. It has to delete the account and its data on the server. Play "
                    + "also wants a web page that does it.");
        }
        out.settle("NO-ACCOUNT-DELETION", "A text or a method deletes the account.");
    }

    private void ai() {
        List<ClassIndex.Use> uses = index.find("com/codename1/ai/((OpenAiClient|AnthropicClient|GeminiClient"
                + "|ImageGenerator|LlmEndpoint)(#.*)?|LlmClient#(openai|anthropic|gemini|ollama|localOpenAiCompatible))");
        List<Sources.Hit> hosts = sources.grep("(?i)api\\.openai\\.com|api\\.anthropic\\.com"
                + "|generativelanguage\\.googleapis\\.com|api\\.mistral\\.ai|api\\.groq\\.com|openrouter\\.ai");
        // A model on the device sends nothing anywhere, and what it writes can offend all the same.
        List<ClassIndex.Use> device = index.find("com/codename1/ai/((SystemLlmClient|LocalLlmClient)(#.*)?"
                + "|LlmClient#(system|local))");
        if (device.isEmpty() && uses.isEmpty()) {
            // Something talks to a model, and what it is was decided out of sight.
            uses = index.find("com/codename1/ai/(LlmClient|LlmChatBinding)(#.*)?");
        }
        boolean service = !uses.isEmpty() || !hosts.isEmpty();
        if (!service) {
            out.notApplicable("AI-NO-CONSENT", "Nothing talks to an AI service.");
            if (device.isEmpty()) {
                out.notApplicable("AI-NO-REPORT", "Nothing generates content.");
                return;
            }
        }
        out.feature("ai");
        String where = !uses.isEmpty() ? at(uses.get(0)) : hosts.isEmpty() ? at(device.get(0)) : hosts.get(0).where;
        if (service && sources.grep("(?i)(consent|(?<!@)opt[- ]?in|agree|I understand).{0,80}\\b(AI|OpenAI|Anthropic|Gemini|model|assistant)\\b"
                + "|\\b(AI|OpenAI|Anthropic|Gemini)\\b.{0,80}(consent|opt[- ]?in|agree)").isEmpty()) {
            out.blocker("AI-NO-CONSENT", where, "Data goes to an AI service, and no text asks the user first.",
                    "Before the first request, name the service and what it receives, and let the user agree. Name it in "
                    + "the privacy policy too.");
        }
        out.settle("AI-NO-CONSENT", "A text asks for consent.");
        if (sources.grep("(?i)\\b(report|flag)\\b.{0,40}\\b(response|answer|message|output|image)").isEmpty()) {
            out.warning("AI-NO-REPORT", where, "Generated content cannot be reported.",
                    "Let the user report an answer, and filter what goes in and what comes out.");
        }
        out.settle("AI-NO-REPORT", "A text offers to report it.");
    }

    /// Whether a class of the source file a line is in uses something.
    private boolean isIn(Sources.Hit h, String api) {
        for (ClassIndex.Use u : index.find(api)) {
            if (u.library == null && u.sourceFile != null
                    && (h.path.equals(u.sourceFile) || h.path.endsWith('/' + u.sourceFile))) {
                return true;
            }
        }
        return false;
    }

    /// Whether every sendMessage of a line opens the mail application. One beside another says nothing of it.
    private boolean mailsOnly(Sources.Hit h) {
        String statement = h.before + h.read;
        Set<Integer> mails = new HashSet<Integer>();
        Matcher m = MAIL.matcher(statement);
        while (m.find()) {
            if (!m.group(1).equals("Message") || isIn(h, FRAMEWORK_MAIL)) {
                mails.add(m.end());
            }
        }
        Matcher call = SEND.matcher(statement);
        boolean any = false;
        while (call.find()) {
            if (call.end() > h.before.length()) {
                any = true;
                if (!mails.contains(call.end())) {
                    return false;
                }
            }
        }
        return any;
    }

    private void userContent() {
        List<Sources.Hit> posts = sources.grep(POSTS + "|" + OPEN_POSTS);
        // Whether every sendMessage the application declares is in a file that opens the mail application,
        // and the classes that do.
        boolean mails = false;
        boolean others = false;
        Set<String> mailers = new HashSet<String>();
        for (Sources.Hit h : sources.grep("\\b(?!(return|new|else|throw|await)\\b)\\w+(<[^;(]*>)?(\\[\\])*\\s+sendMessage\\s*\\(")) {
            mails = true;
            others |= !isIn(h, FRAMEWORK_MAIL);
            mailers.add(h.path.substring(h.path.lastIndexOf('/') + 1).replaceAll("\\.\\w+$", ""));
        }
        // The files that name such a class: what they call may be its method.
        Set<String> callers = new HashSet<String>();
        if (mails && !others) {
            for (Sources.Hit h : sources.grep("\\b(" + String.join("|", mailers) + ")\\b")) {
                callers.add(h.path);
            }
        }
        Sources.Hit open = null;
        for (Iterator<Sources.Hit> it = posts.iterator(); it.hasNext();) {
            Sources.Hit h = it.next();
            if (ANY_POST.matcher(h.read).find()) {
                continue;
            }
            boolean chat = CHAT_VIEW.matcher(h.read).find();
            // The framework's chat view also shows a model's answers, and its sendMessage opens the mail
            // application; a method of the application's own by that name may do either.
            boolean harmless = chat ? isIn(h, "com/codename1/ai/LlmChatBinding(#.*)?") : mailsOnly(h);
            boolean unclear = chat ? !index.find(MODEL).isEmpty() : isIn(h, FRAMEWORK_MAIL) || isIn(h, MODEL)
                    || callers.contains(h.path);
            if (harmless || unclear) {
                open = harmless || open != null ? open : h;
                it.remove();
            }
        }
        if (posts.isEmpty() && open != null) {
            out.note("UGC-MODERATION", open.where, "This may show one user what another wrote. If it does, users have to be "
                    + "able to report content and to block a user.",
                    "Add both, or dismiss this when it only sends a mail or shows the answers of a model.");
            return;
        }
        if (posts.isEmpty()) {
            out.notApplicable("UGC-MODERATION", "Nothing shows one user what another wrote.");
            return;
        }
        out.feature("ugc");
        boolean report = !sources.grep("(?i)\\breport (user|post|content|message|abuse)|\\breportUser|\\breportContent"
                + "|\"Report\"").isEmpty();
        boolean block = !sources.grep("(?i)\\bblock (user|this user)|\\bblockUser|\"Block\"").isEmpty();
        if (!report || !block) {
            out.warning("UGC-MODERATION", posts.get(0).where, "Users write for each other, and nothing offers to "
                    + (report ? "block a user." : block ? "report content." : "report content or block a user."),
                    "Add both, filter objectionable content, act on a report within 24 hours, and publish a contact.");
        }
        out.settle("UGC-MODERATION", "Texts or methods offer to report and to block.");
    }

    private void claims() {
        List<Sources.Hit> health = sources.grep("(?i)\"[^\"]*\\b(heart rate|step count|calories|sleep tracking|blood|glucose"
                + "|workout|diagnos\\w*)\\b[^\"]*\"");
        if (!health.isEmpty() || !index.find("com/codename1/health/.*").isEmpty()) {
            out.feature("health");
        }
        if (!sources.grep("(?i)\"[^\"]*\\b(place a bet|wager|casino|poker|slot machine|sweepstakes?)\\b[^\"]*\"").isEmpty()) {
            out.feature("gambling");
        }
        for (Sources.Hit h : sources.grep("(?i)\"[^\"]*\\b(diagnoses|cures|treats|clinically proven|medical[- ]grade)\\b"
                + "[^\"]*\"")) {
            out.warning("MEDICAL-CLAIM", h.where, "A text makes a medical claim.",
                    "Remove it, or have the approval that supports it ready for the reviewer.");
        }
        out.settle("MEDICAL-CLAIM", read());
        for (Sources.Hit h : sources.grep("(?i)\"[^\"]*\\b(rate us (5|five)|(5|five)[- ]stars? (review|rating)"
                + "|(give|leave) us (5|five))\\b[^\"]*\"")) {
            out.warning("RATING-INCENTIVE", h.where, "A text asks for a rating of five stars.",
                    "Ask with the system prompt only, with no reward and no wish for the answer.");
        }
        out.settle("RATING-INCENTIVE", read());
        if (sources.grep("(?i)privacy").isEmpty()) {
            out.warning("NO-PRIVACY-LINK", "", "No text in the application mentions privacy.",
                    "Link the privacy policy from the settings or the sign-up screen.");
        }
        out.settle("NO-PRIVACY-LINK", "A text mentions privacy.");
    }

    private void tracking() {
        List<ClassIndex.Use> track = index.find("(?i).*/(AppTrackingTransparency|AdMob\\w*|FacebookAds|AppsFlyer\\w*|Adjust"
                + "|Branch)#.*|com/codename1/ads/(AdManager|BannerAd|InterstitialAd|RewardedAd|NativeAdLoader|AppOpenAd"
                + "|RewardedInterstitialAd)#.*|.*#(requestTrackingAuthorization|advertisingIdentifier)");
        // A class of the application's own may be called Branch.
        for (Iterator<ClassIndex.Use> i = track.iterator(); i.hasNext();) {
            if (index.isApplication(i.next().api.replaceAll("#.*", ""))) {
                i.remove();
            }
        }
        if (track.isEmpty()) {
            out.notApplicable("ATT-MISSING", "No class uses an advertising or attribution SDK.");
            return;
        }
        out.feature("tracking");
        String hint = "ios.NSUserTrackingUsageDescription";
        if (hints.text(hint) == null) {
            boolean tracks = false;
            for (ClassIndex.Use u : track) {
                tracks |= !u.api.startsWith("com/codename1/ads/");
            }
            out.add("ATT-MISSING", tracks ? Outcome.BLOCKER : Outcome.WARNING, at(track.get(0)), (tracks
                    ? "An advertising or attribution SDK is used, and " : "Ads are shown, and ") + hint + " has no text.",
                    (tracks ? "" : "Not needed when every request asks for ads that are not personalized. Otherwise: ")
                    + "Show the tracking question before the SDK starts, set the text, and list the data in "
                    + "the privacy labels.").with(Fix.write(hint, "Show ads for things you like instead of random ones"));
        }
        out.settle("ATT-MISSING", hint + " is set.");
    }

    /// The labels of a host before the one that names the stage. The last label is not one: pub.dev.
    private static final String HOST = "([a-z0-9-]+\\.)*([a-z0-9-]+-)?";
    private static final String STAGE = "(staging|stage|dev|test|sandbox)";

    private void completeness() {
        for (Sources.Hit h : sources.grep("(?i)lorem ipsum|\"coming soon[\\s.!\\u2026]*\"|\"under construction|\"test button"
                + "|\"todo:\\s+\\w|(?-i:\"TODO (?!(?i:lists?|apps?|items?)\\b))|\"placeholder (text|title|image|label|description)"
                + "|(setText|Label|Button|TextField)\\s*\\(\\s*\"placeholder\"")) {
            out.blocker("PLACEHOLDER", h.where, "Placeholder text: " + h.text,
                    "Replace it with real content, or remove the screen.");
        }
        for (Sources.Hit h : sources.grep("(?i)\"coming soon(?![\\s.!\\u2026]*\")"
                + "|(setText|Label|Button|TextField)\\s*\\(\\s*\"(?-i:TODO)\"")) {
            out.warning("PLACEHOLDER", h.where, "This may be placeholder text: " + h.text,
                    "Replace it with real content, or dismiss it when it is meant for the user.");
        }
        out.settle("PLACEHOLDER", read());
        for (Sources.Hit h : sources.grep(LocalAddress.REGEX)) {
            if (LocalAddress.of(h) == Outcome.BLOCKER) {
                out.blocker("LOCAL-BACKEND", h.where, "The application talks to the developer's own machine, which the "
                        + "reviewer cannot reach.", "Deploy the server and use its public https address.");
            } else {
                out.note("LOCAL-BACKEND", h.where, "An address on the developer's own machine. It looks like one a sign-in "
                        + "returns to, which is fine.", "Check that the application never fetches it.");
            }
        }
        for (Sources.Hit h : sources.grep(LocalAddress.NETWORK)) {
            out.warning("LOCAL-BACKEND", h.where, "An address of a private network, which the reviewer cannot reach.",
                    "Deploy the server and use its public https address. Dismiss it for a device in the user's own network.");
        }
        for (Sources.Hit h : sources.grep(LocalAddress.HOST)) {
            out.note("LOCAL-BACKEND", h.where, "The name of the developer's own machine.",
                    "Check that the application makes no address of it.");
        }
        out.settle("LOCAL-BACKEND", read());
        for (Sources.Hit h : sources.grep("(?i)(https?|wss?)://(" + HOST + STAGE + "(-[a-z0-9-]+)?\\.(?!to\\b)|[^\"\\s/]*\\b(ngrok|trycloudflare)\\b"
                + "|[^\"\\s]*/" + STAGE + "(/|\"|$))")) {
            if (!h.text.contains("sandbox.itunes") && !h.text.contains("sandbox.paypal")) {
                out.warning("STAGING-BACKEND", h.where, "The address of a staging server or a tunnel.",
                        "Use the production address in the build that is published.");
            }
        }
        out.settle("STAGING-BACKEND", read());
        if (hints.setting("codename1.version") == null) {
            out.note("NO-VERSION", hints.settingsPath(), "codename1.version is not set.",
                    "Set it, and raise it with every upload.");
        }
        out.settle("NO-VERSION", "Version " + hints.setting("codename1.version") + '.');
        for (Sources.Hit h : first(sources.grep("(?i)\\b(remoteConfig|featureFlag|isFeatureEnabled|killSwitch"
                + "|enableAfterReview|hiddenFeature)\\b"))) {
            out.note("REMOTE-FLAGS", h.where, "Features are switched from a server. One that is turned on after the review "
                    + "is a rejection.", "Show the reviewer every feature that will ship, and name the switches in the notes.");
        }
        out.settle("REMOTE-FLAGS", read());
        List<ClassIndex.Use> web = index.find("com/codename1/(ui/BrowserComponent|components/WebBrowser)(#.*)?");
        if (web.isEmpty()) {
            out.notApplicable("WEB-WRAPPER", "No class shows a web page.");
        } else {
            out.feature("web");
            // The index has one use for each class, and one class can make every screen.
            int forms = Math.max(index.screens(), Math.max(index.find("com/codename1/ui/Form#<init>").size(),
                    sources.grep("(\\bForm\\s*\\(|(extends|:)\\s+Form\\b)").size()));
            // The forms of the old GUI builder are in its resource file.
            if (forms <= 2 && index.find("com/codename1/ui/util/UIBuilder(#.*)?").isEmpty()) {
                out.warning("WEB-WRAPPER", at(web.get(0)), "A web page, and hardly a screen beside it.",
                        "Build the main screens in the application, and keep the browser for links and documents.");
            }
            out.settle("WEB-WRAPPER", "The classes make their own screens in " + forms + " places.");
        }
    }

    private static <T> List<T> first(List<T> l) {
        return l.isEmpty() ? l : l.subList(0, 1);
    }

    private void networking() {
        for (Sources.Hit h : sources.grep("(https?|wss?)://(?!127\\.0\\.0\\.1\\b|10\\.0\\.2\\.2\\b|0\\.0\\.0\\.0\\b|"
                + LocalAddress.PRIVATE + ")(\\d{1,3}\\.){3}\\d{1,3}")) {
            out.warning("IPV4-LITERAL", h.where, "An address in numbers. Apple reviews on a network with IPv6 only, "
                    + "where it cannot be reached.", "Use a host name.");
        }
        out.settle("IPV4-LITERAL", read());
        for (Sources.Hit h : sources.grep("\"(http|ws)://(?!localhost|127\\.|10\\.0\\.2\\.2|schemas\\.|www\\.w3\\.org)"
                + "[^\"]+\"")) {
            out.note("CLEARTEXT", h.where, "An http:// or ws:// address. iOS and Android refuse it unless it is exempted, and the "
                    + "Data safety form asks whether data is encrypted.", "Use https or wss.");
        }
        out.settle("CLEARTEXT", read());
    }

    private void security() {
        for (Sources.Hit h : sources.grep("\"sk-[A-Za-z0-9_-]{16,}\"")) {
            out.blocker("SECRET-IN-CLIENT", h.where, "The key of a paid service is in the code, where anyone can read it.",
                    "Call the service from the server, and cancel this key.");
        }
        // The key of a map or of Firebase belongs in the application, and has the form of a Gemini one.
        boolean gemini = !index.find("com/codename1/ai/(GeminiClient(#.*)?|LlmClient#gemini)").isEmpty()
                || !sources.grep("generativelanguage\\.googleapis\\.com").isEmpty();
        for (Sources.Hit h : sources.grep("\"AIza[0-9A-Za-z_-]{30,}\"")) {
            if (gemini) {
                out.blocker("SECRET-IN-CLIENT", h.where, "The key of a Google service is in the code of an application that "
                        + "uses Gemini, where anyone can read it.", "Call Gemini from the server, and cancel this key. Dismiss it "
                        + "when it is the key of a map or of Firebase.");
            } else {
                out.note("SECRET-IN-CLIENT", h.where, "The key of a Google service is in the code, where anyone can read it.",
                        "Restrict the key in the Google Cloud console to this application and to the services it uses.");
            }
        }
        out.settle("SECRET-IN-CLIENT", read());
        for (Sources.Hit h : sources.grep("(?i)(Preferences\\.set|Storage\\.getInstance\\(\\)\\.writeObject)\\(\\s*"
                + "\"[^\"]*(token|password|secret|session|jwt|apikey|api_key|credential)"
                // A counter, a flag or a time is none.
                + "(?![^\"]*(count|shown|seen|enabled|length|start|time|date|expiry|expires)\")(?![^\"]*\"\\s*,\\s*((true|false)\\b|-?\\d))")) {
            out.warning("INSECURE-TOKEN", h.where, "A credential is written to plain storage, which is also backed up.",
                    "Keep it in com.codename1.security.SecureStorage.");
        }
        out.settle("INSECURE-TOKEN", read());
        for (Sources.Hit h : sources.grep("(?i)Log\\.p\\(.*(password|token|email|ssn|creditcard)")) {
            out.note("LOGS-PII", h.where, "A log line may print personal data or a credential.",
                    "Remove it from the release.");
        }
        out.settle("LOGS-PII", read());
        List<Sources.Hit> links = sources.grep("\"AppArg\"|\\bgetAppArg\\(");
        boolean acts = false;
        for (Sources.Hit h : links) {
            for (String line : sources.lines(h.path)) {
                acts |= line.matches("(?i).*\\b(delete\\w*|transfer\\w*|pay(ment)?|purchase\\w*|resetPassword|logout|signIn)"
                        + "\\(.*");
            }
        }
        if (links.isEmpty()) {
            out.notApplicable("DEEPLINK-VALIDATE", "Nothing reads the link the application was opened with.");
        } else if (acts) {
            out.note("DEEPLINK-VALIDATE", links.get(0).where, "The file that reads the link also pays, deletes or signs "
                    + "in.", "Check the link, and ask on screen before it does any of these.");
        }
        out.settle("DEEPLINK-VALIDATE", "The classes that read the link do nothing sensitive.");
        String attr = "android.xapplication_attr";
        boolean debug = hints.on("android.onDeviceDebug");
        if (debug || hints.get(attr, "").matches("(?s).*android:debuggable\\s*=\\s*[\"']true.*")) {
            String hint = debug ? "android.onDeviceDebug" : attr;
            Check c = out.blocker("ANDROID-DEBUGGABLE", hints.where(hint), hint + " makes the application debuggable, and "
                    + "Play refuses it.", debug ? "Remove the hint before the store build."
                    : "Take android:debuggable out of " + attr + '.');
            if (debug) {
                c.with(Fix.remove(hint));
            }
        }
        out.settle("ANDROID-DEBUGGABLE", "Read android.onDeviceDebug and " + attr + '.');
        if (!out.has("accounts")) {
            out.notApplicable("ANDROID-BACKUP", "Nothing signs a user in.");
        } else if (!"false".equalsIgnoreCase(hints.get("android.allowBackup"))
                && index.find("com/codename1/(security/SecureStorage|androidcompat/jdk/KeyGenerator)#.*"
                        + "|com/codename1/androidcompat/jdk/KeyStore#(setEntry|getKey|getEntry)").isEmpty()) {
            out.note("ANDROID-BACKUP", hints.where("android.allowBackup"), "The application has accounts, and what it keeps "
                    + "in Storage goes to the user's cloud backup.",
                    "Keep credentials in SecureStorage, or turn the backup off.").with(Fix.set("android.allowBackup", "false"));
        }
        out.settle("ANDROID-BACKUP", "Credentials are in SecureStorage or the Android key store, or the backup is off.");
    }

    /// Whether the application falls inside what the stores allow is a judgement, so it is
    /// never a blocker.
    private void dynamicCode() {
        List<ClassIndex.Use> uses = index.find("com/codename1/impl/interp/.*|.*/(InterpRuntime|ScriptEngine(Manager)?"
                + "|DexClassLoader|URLClassLoader|GroovyShell)(#.*)?|.*#defineClass|org/mozilla/javascript/.*|org/luaj/.*"
                + "|bsh/Interpreter(#.*)?");
        boolean host = hints.on("ios.interpHost");
        if (uses.isEmpty() && !host) {
            out.settle("DYNAMIC-CODE", "No class loads or interprets code.");
            return;
        }
        out.feature("dynamic-code");
        out.warning("DYNAMIC-CODE", uses.isEmpty() ? hints.where("ios.interpHost") : at(uses.get(0)),
                "The application runs code it did not ship with" + (host ? " (ios.interpHost=true)" : "")
                + ". Apple allows it to teach or test code whose source the user can see and edit (2.5.2), and not to open "
                + "the phone's features to it (4.7.2). Play allows an interpreter, and no downloaded dex, JAR or .so.",
                "Show the source of every program and let the user edit it, fetch no code from a server, and say so in the "
                + "review notes. Otherwise remove the interpreter.");
    }

    private void words() {
        for (Sources.Hit h : sources.grep("(?i)\"[^\"]*\\b(google play|play store|android version|get it on google)\\b"
                + "[^\"]*\"")) {
            out.warning("OTHER-PLATFORM", h.where, "A text names Android or its store, and Apple's reviewer sees it.",
                    "Show it on Android only, or remove it.");
        }
        for (Sources.Hit h : sources.grep("(?i)\"[^\"]*\\b(on the app store|download on the|available on the app store)\\b"
                + "[^\"]*\"")) {
            out.warning("OTHER-PLATFORM", h.where, "A text points to the App Store, which Play rejects.",
                    "Show it on iOS only, or remove it.");
        }
        out.settle("OTHER-PLATFORM", read());
        for (Sources.Hit h : sources.grep("(?i)\"[^\"]*\\b(apple sucks|unlike apple|apple won't let|blame apple)\\b")) {
            out.warning("NEGATIVE-APPLE", h.where, "A text criticises Apple.", "Remove it.");
        }
        out.settle("NEGATIVE-APPLE", read());
    }
}
