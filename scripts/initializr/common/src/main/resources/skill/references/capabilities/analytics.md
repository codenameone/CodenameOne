# com.codename1.analytics

Public API in `com.codename1.analytics` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AbstractAnalyticsProvider |  | com.codename1.analytics.AbstractAnalyticsProvider | Convenience base class for AnalyticsProvider implementations. | 
Analytics | analytics, Firebase Analytics, Google Analytics, track event, logEvent, Mixpanel, Amplitude, Matomo, telemetry events | com.codename1.analytics.Analytics | The application-facing entry point for analytics. | 
AnalyticsCapability |  | com.codename1.analytics.AnalyticsCapability | Enumerates the analytics features a provider (or a server-side subscription tier) may support. | 
AnalyticsConsent |  | com.codename1.analytics.AnalyticsConsent | An immutable snapshot of the consent the user has granted, broken down by category so that an application can honour granular choices (for example allowing crash reporting while declining behavioural analytics). | 
AnalyticsContext |  | com.codename1.analytics.AnalyticsContext | Immutable bundle of ambient information shared with every provider through AnalyticsProvider#init(AnalyticsContext). | 
AnalyticsCrashReport |  | com.codename1.analytics.AnalyticsCrashReport | A crash / exception report routed to providers that advertise AnalyticsCapability#CRASH_REPORTING. | 
AnalyticsEvent |  | com.codename1.analytics.AnalyticsEvent | An immutable analytics event: a named action with an optional category and an ordered set of parameters. | 
AnalyticsProvider |  | com.codename1.analytics.AnalyticsProvider | The analytics service provider interface (SPI). | 
AnalyticsService | legacy analytics (use Analytics) | com.codename1.analytics.AnalyticsService | (deprecated) The legacy analytics entry point, retained for backward compatibility. | 
AppClipHandoffCallback |  | com.codename1.analytics.invite.AppClipHandoffCallback | Receives the answer to AppClipHandoffSource#requestHandoff. | 
AppClipHandoffSource |  | com.codename1.analytics.invite.AppClipHandoffSource | Reads the invite code an iOS App Clip left behind for the full application. | 
CodenameOneAnalyticsProvider |  | com.codename1.analytics.CodenameOneAnalyticsProvider | The Codename One first-party analytics provider. | 
com.codename1.analytics |  | com.codename1.analytics | The analytics API tracks how your application is used in the field through a generic provider SPI. | 
com.codename1.analytics.invite |  | com.codename1.analytics.invite | Invite / referral attribution: who invited whom, who installed because of it, and what that invited cohort went on to do. | 
ConsentMode |  | com.codename1.analytics.ConsentMode | Controls the default behaviour of Analytics before the application has recorded an explicit consent choice from the user. | 
FirebaseAnalyticsProvider |  | com.codename1.analytics.FirebaseAnalyticsProvider | A provider that forwards analytics to the native Firebase Analytics SDK. | 
GoogleAnalyticsProvider |  | com.codename1.analytics.GoogleAnalyticsProvider | A provider for Google Analytics 4 using the Measurement Protocol (v2). | 
InstallReferrerCallback |  | com.codename1.analytics.invite.InstallReferrerCallback | Receives the answer from an InstallReferrerSource. | 
InstallReferrerSource |  | com.codename1.analytics.invite.InstallReferrerSource | Reads the referrer the application store recorded when this application was installed. | 
InstallSource |  | com.codename1.analytics.invite.InstallSource | Records where the app was installed from (the Play campaign, source and medium) as analytics dimensions, for every application that reports to the Codename One analytics provider -- not only the ones that use Invites. | 
Invite |  | com.codename1.analytics.invite.Invite | An invite that has been minted and is ready to share. | 
InviteAttribution |  | com.codename1.analytics.invite.InviteAttribution | The invite that caused this install or open. | 
InviteListener |  | com.codename1.analytics.invite.InviteListener | Receives the invite that caused this install, if there was one. | 
InviteRequest |  | com.codename1.analytics.invite.InviteRequest | Describes the invite to mint. | 
Invites | referral links, invite friends, deferred deep link, Firebase Dynamic Links, Branch | com.codename1.analytics.invite.Invites | Invite a friend, and follow the invitation through to what it caused. | 
LegacyAnalyticsProviderAdapter |  | com.codename1.analytics.LegacyAnalyticsProviderAdapter | Bridges a legacy AnalyticsService subclass into the new AnalyticsProvider SPI so that custom analytics implementations written against the deprecated API can participate in the Analytics facade alongside modern provid... | 
LoggingAnalyticsProvider |  | com.codename1.analytics.LoggingAnalyticsProvider | A provider that simply logs every call (and records them in memory) instead of sending data anywhere. | 
MatomoAnalyticsProvider |  | com.codename1.analytics.MatomoAnalyticsProvider | A privacy-first provider targeting Matomo (formerly Piwik) through its HTTP Tracking API. | 
