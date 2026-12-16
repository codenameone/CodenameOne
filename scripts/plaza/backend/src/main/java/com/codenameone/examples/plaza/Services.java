/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza;

import com.codename1.backend.Config;
import com.codename1.backend.annotations.Bean;
import com.codename1.backend.annotations.Configuration;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.push.CloudPush;
import com.codename1.appkit.server.push.CloudPushSender;
import com.codename1.appkit.server.push.ConsolePushSender;
import com.codename1.appkit.server.push.MisconfiguredPushSender;
import com.codename1.appkit.server.push.PushSender;
import com.codename1.appkit.server.push.RecordingPushSender;
import com.codenameone.examples.plaza.feed.CdnPurger;
import com.codenameone.examples.plaza.feed.CloudflareCdnPurger;
import com.codenameone.examples.plaza.feed.LoggingCdnPurger;
import com.codenameone.examples.plaza.sms.ConsoleSmsSender;
import com.codenameone.examples.plaza.sms.MessageBirdSmsSender;
import com.codenameone.examples.plaza.sms.MisconfiguredSmsSender;
import com.codenameone.examples.plaza.sms.SmsSender;
import com.codenameone.examples.plaza.sms.TwilioSmsSender;
import com.codenameone.examples.plaza.sms.VonageSmsSender;

import java.io.IOException;

/// The services this server reaches outside itself for, each behind an
/// interface and each chosen here from the settings.
///
/// Each is named by one setting -- `plaza.sms.provider` and
/// `plaza.push.provider` -- and, when that is
/// not set, a development profile (dev, test, local) gets the one that needs no
/// account: codes and notifications printed on the console. Any other profile gets the real provider,
/// and when its settings are missing the server still starts, logs a
/// configuration error naming each missing setting, and fails every call to
/// that provider with the same message. It never quietly falls back to a
/// development stand-in.
///
/// Every setting is also read from the environment, in upper case with `_`
/// for each `.` (`PLAZA_SMS_TWILIO_TOKEN`), which is where secrets belong.
@Configuration
public class Services {
    /// `plaza.sms.provider` is one of:
    ///
    /// - `twilio`: `plaza.sms.twilio.sid`, `.token` and `.from`
    /// - `vonage`: `plaza.sms.vonage.key`, `.secret` and `.from`
    /// - `messagebird`: `plaza.sms.messagebird.key` and `.originator`
    /// - `console`: prints the message, on a development profile only
    ///
    /// Unset, it is `console` on a development profile and `twilio` otherwise.
    @Bean
    public SmsSender smsSender(Config config,
            @Value("${plaza.sms.provider:}") String chosen,
            @Value("${plaza.sms.twilio.sid:}") String twilioSid,
            @Value("${plaza.sms.twilio.token:}") String twilioToken,
            @Value("${plaza.sms.twilio.from:}") String twilioFrom,
            @Value("${plaza.sms.vonage.key:}") String vonageKey,
            @Value("${plaza.sms.vonage.secret:}") String vonageSecret,
            @Value("${plaza.sms.vonage.from:}") String vonageFrom,
            @Value("${plaza.sms.messagebird.key:}") String birdKey,
            @Value("${plaza.sms.messagebird.originator:}") String birdOriginator) {
        String kind = chosen.trim().length() > 0 ? chosen.trim()
                : config.isDevelopmentProfile() ? "console" : "twilio";
        if ("console".equalsIgnoreCase(kind)) {
            if (!config.isDevelopmentProfile()) {
                return new MisconfiguredSmsSender("plaza.sms.provider=console only prints codes "
                        + "and is refused on the '" + config.getProfile() + "' profile; set it to "
                        + "twilio, vonage or messagebird");
            }
            return new ConsoleSmsSender();
        }
        if ("twilio".equalsIgnoreCase(kind)) {
            String missing = missing("plaza.sms.twilio.", new String[] {"sid", twilioSid,
                "token", twilioToken, "from", twilioFrom});
            return missing.length() > 0 ? new MisconfiguredSmsSender(unset("SMS", "twilio",
                    missing)) : new TwilioSmsSender(twilioSid, twilioToken, twilioFrom);
        }
        // tag::plaza-sms-choice[]
        if ("vonage".equalsIgnoreCase(kind)) {
            String missing = missing("plaza.sms.vonage.", new String[] {"key", vonageKey,
                "secret", vonageSecret, "from", vonageFrom});
            return missing.length() > 0 ? new MisconfiguredSmsSender(unset("SMS", "vonage",
                    missing)) : new VonageSmsSender(vonageKey, vonageSecret, vonageFrom);
        }
        // end::plaza-sms-choice[]
        if ("messagebird".equalsIgnoreCase(kind)) {
            String missing = missing("plaza.sms.messagebird.", new String[] {"key", birdKey,
                "originator", birdOriginator});
            return missing.length() > 0 ? new MisconfiguredSmsSender(unset("SMS", "messagebird",
                    missing)) : new MessageBirdSmsSender(birdKey, birdOriginator);
        }
        return new MisconfiguredSmsSender("plaza.sms.provider is '" + kind + "', which is "
                + "none of twilio, vonage, messagebird or console");
    }

    // tag::plaza-push-choice[]
    /// `plaza.push.provider` is one of:
    ///
    /// - `cloud`: the Codename One push service. It needs `plaza.push.app`,
    ///   the app's push id, and `plaza.push.key`, a server key with the push
    ///   scope; both are in the Push section of the Codename One console.
    /// - `console`: prints each notification, on a development profile only.
    /// - `recording`: keeps each notification for the tests to read, on a
    ///   development profile only.
    ///
    /// Unset, it is `recording` on the `test` profile, `console` on the other
    /// development profiles and `cloud` otherwise. A server whose push settings
    /// are missing still starts and still serves the feed: it logs a configuration
    /// error at start-up and again for every notification it could not send.
    @Bean
    public PushSender pushSender(Config config,
            @Value("${plaza.push.provider:}") String chosen,
            @Value("${plaza.push.app:}") String app,
            @Value("${plaza.push.key:}") String key,
            @Value("${plaza.push.url:}") String url) {
        String kind = chosen.trim().length() > 0 ? chosen.trim()
                : "test".equals(config.getProfile()) ? "recording"
                : config.isDevelopmentProfile() ? "console" : "cloud";
        if ("console".equalsIgnoreCase(kind) || "recording".equalsIgnoreCase(kind)) {
            if (!config.isDevelopmentProfile()) {
                return new MisconfiguredPushSender("plaza.push.provider=" + kind
                        + " sends nothing and is refused on the '" + config.getProfile()
                        + "' profile; set it to cloud");
            }
            return "console".equalsIgnoreCase(kind) ? new ConsolePushSender()
                    : new RecordingPushSender();
        }
        if (!"cloud".equalsIgnoreCase(kind)) {
            return new MisconfiguredPushSender("plaza.push.provider is '" + kind
                    + "', which is none of cloud, console or recording");
        }
        String missing = missing("plaza.push.", new String[] {"app", app, "key", key});
        if (missing.length() > 0) {
            return new MisconfiguredPushSender(unset("push", "cloud", missing));
        }
        try {
            CloudPush push = new CloudPush(app.trim(), key.trim());
            return new CloudPushSender(url.trim().length() > 0 ? push.withEndpoint(url.trim())
                    : push);
        } catch (IllegalArgumentException err) {
            return new MisconfiguredPushSender("push provider 'cloud' is misconfigured: "
                    + err.getMessage());
        }
    }
    // end::plaza-push-choice[]

    /// The names, after `prefix`, of the settings in `namesAndValues` whose
    /// value is empty, separated by commas.
    /// The CDN purger: Cloudflare when `plaza.cdn.cloudflare.zone` and
    /// `plaza.cdn.cloudflare.token` are both set, otherwise one that only logs.
    /// A purge failing never fails the request that caused it.
    @Bean
    public CdnPurger cdnPurger(@Value("${plaza.cdn.cloudflare.zone:}") String zone,
            @Value("${plaza.cdn.cloudflare.token:}") String token) {
        if (zone.trim().length() > 0 && token.trim().length() > 0) {
            return new CloudflareCdnPurger(zone.trim(), token.trim());
        }
        if (zone.trim().length() > 0 || token.trim().length() > 0) {
            System.err.println("cdn: set both plaza.cdn.cloudflare.zone and .token; "  // NOPMD SystemPrintln - startup warning
                    + "purges are only logged");
        }
        return new LoggingCdnPurger();
    }

    private static String missing(String prefix, String[] namesAndValues) {
        StringBuilder out = new StringBuilder();
        for (int iter = 0; iter + 1 < namesAndValues.length; iter += 2) {
            if (namesAndValues[iter + 1] == null || namesAndValues[iter + 1].trim().length() == 0) {
                if (out.length() > 0) {
                    out.append(", ");
                }
                out.append(prefix).append(namesAndValues[iter]);
            }
        }
        return out.toString();
    }

    private static String unset(String service, String provider, String missing) {
        return service + " provider '" + provider + "' is not configured; set " + missing;
    }
}
