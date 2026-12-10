# com.codename1.ads

Public API in `com.codename1.ads` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AdCallback |  | com.codename1.ads.AdCallback | Single-method callback used throughout the advertising API for asynchronous results (initialization, consent, native ad loading). | 
AdConfig |  | com.codename1.ads.AdConfig | Configuration passed once to AdManager#initialize(AdConfig, AdCallback). | 
AdConsent |  | com.codename1.ads.AdConsent | Manages user privacy consent for advertising. | 
AdConsentController |  | com.codename1.ads.spi.AdConsentController | A provider's consent and privacy controller, backing the public com.codename1.ads.AdConsent facade. | 
AdError |  | com.codename1.ads.AdError | Describes a failure delivered to AdListener#onFailedToLoad(AdError) or AdListener#onShowFailed(AdError). | 
AdFormat |  | com.codename1.ads.AdFormat | The ad formats supported by the modern advertising API. | 
AdListener |  | com.codename1.ads.AdListener | Receives the lifecycle events of an ad. | 
AdManager | ads, AdMob, banner ad, interstitial ad, rewarded ad, google_mobile_ads | com.codename1.ads.AdManager | The entry point of the Codename One advertising API. | 
AdProvider |  | com.codename1.ads.spi.AdProvider | The service provider interface implemented by an ad network library (such as the Google AdMob library). | 
AdRequest |  | com.codename1.ads.AdRequest | Optional targeting metadata attached to an ad load. | 
AdSessionCallback |  | com.codename1.ads.spi.AdSessionCallback | The callback a AdProvider uses to report ad lifecycle events back to the Codename One ads layer. | 
AdsService |  | com.codename1.ads.AdsService | (deprecated) This is an abstract Ads Service. | 
AppOpenAd |  | com.codename1.ads.AppOpenAd | A full screen ad shown while the application is being brought to the foreground, overlaying the launch/splash experience. | 
BannerAd |  | com.codename1.ads.BannerAd | A banner ad that lives inside the Codename One component hierarchy. | 
BannerAdSession |  | com.codename1.ads.spi.BannerAdSession | A provider's handle for a banner ad. | 
com.codename1.ads |  | com.codename1.ads | The modern, pluggable Codename One advertising API. | 
com.codename1.ads.spi |  | com.codename1.ads.spi | Service provider interface (SPI) for the Codename One advertising API. | 
FullScreenAdSession |  | com.codename1.ads.spi.FullScreenAdSession | A provider's handle for a single full screen ad (interstitial, rewarded, rewarded interstitial or app open). | 
InnerActive |  | com.codename1.ads.InnerActive | (deprecated) This is an Ad service implementation by InnerActive see: http://console.inner-active.com/iamp/publisher/register?ref_id=affiliate_CodenameOne | 
InterstitialAd |  | com.codename1.ads.InterstitialAd | A full screen interstitial ad shown at natural break points such as between game levels or activities. | 
NativeAd |  | com.codename1.ads.NativeAd | The assets of a native ad, loaded by NativeAdLoader. | 
NativeAdLoader |  | com.codename1.ads.NativeAdLoader | Loads NativeAd assets that you render with your own components, so the ad matches the look and feel of the surrounding content. | 
NativeAdProvider |  | com.codename1.ads.spi.NativeAdProvider | Optional capability interface implemented by an AdProvider that supports native ads. | 
OnUserEarnedRewardListener |  | com.codename1.ads.OnUserEarnedRewardListener | Invoked when the user finished watching a RewardedAd or RewardedInterstitialAd and earned the configured reward. | 
RewardedAd |  | com.codename1.ads.RewardedAd | An opt-in full screen ad that grants the user a reward for watching it to completion. | 
RewardedInterstitialAd |  | com.codename1.ads.RewardedInterstitialAd | A rewarded interstitial: a full screen ad shown at a transition that can grant a reward but, unlike RewardedAd, is not strictly opt-in. | 
RewardItem |  | com.codename1.ads.RewardItem | The reward earned by a user who finished watching a RewardedAd or RewardedInterstitialAd. | 
ServerSideVerificationOptions |  | com.codename1.ads.ServerSideVerificationOptions | Options for server side verification (SSV) of rewarded ads. | 
