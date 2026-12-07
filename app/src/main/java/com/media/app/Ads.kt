package com.media.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.lang.ref.WeakReference
import kotlin.math.min

// ============================================================================
//  ADS - rewarded videos the player chooses, and an interstitial at breaks
//
//  At launch: Google's consent form where the law asks for one (UMP), then
//  the Mobile Ads SDK, then both ads loaded and kept ready. If the consent
//  check cannot reach Google (offline at launch) it is tried again, so a
//  session that starts offline still gets its ads once the phone is back.
//
//  Rewarded (one unit, four places, all opt-in):
//    - Try again on the lose screen: the run goes on once the reward is
//      earned; with no ad to show it is free, so no one is ever stuck.
//    - Start with 2 shields, by Play (Progress.shieldBoost).
//    - Double coins on the results.
//    - Free coins in the orb shop, Coins.ADS_PER_DAY a day.
//
//  Interstitial: only at a break (leaving a results screen; Restart or
//  Quit after a fall), only as Breaks allows: not at a new player's first
//  break, one per 90 s of any full-screen ad at most, not in the app's
//  first minute. Never during play. If none is loaded the game goes on at
//  once: nothing waits for an ad.
//
//  The IDs come from the build (app/build.gradle.kts): Google's test IDs
//  unless a release is given the app's own.
// ============================================================================

object Ads {
    enum class State { OFF, LOADING, READY, FAILED }
    /** How a rewarded ad went: watched to the reward, closed before it, or none could be shown. */
    enum class Result { EARNED, CLOSED, UNAVAILABLE }

    /** The rewarded ad, for the buttons that offer one. */
    var state by mutableStateOf(State.OFF)
        private set
    /** Settings shows "Privacy choices" when the consent form asks for a way back to it. */
    var privacyOptions by mutableStateOf(false)
        private set
    /** True while an ad is on screen. */
    var showing by mutableStateOf(false)
        private set
    /** The SDK is up (consent allows ads): Try again shows an ad. Until then it is free. */
    var enabled by mutableStateOf(false)
        private set

    private var started = false
    private var initialized = false
    private var app: Context? = null
    private var ad: RewardedAd? = null
    private var loadedAt = 0L
    private var failures = 0
    private val main = Handler(Looper.getMainLooper())
    /** A rewarded ad can be shown up to an hour after it loaded: a little less, to be safe. */
    private const val AD_LIFETIME_MS = 55 * 60_000L
    private val unitId get() = BuildConfig.ADMOB_REWARDED_ID

    // The interstitial between levels.
    private var inter: InterstitialAd? = null
    private var interLoading = false
    private var interLoadedAt = 0L
    private var interFailures = 0
    /** When the app started, and when a full-screen ad last closed (elapsed ms). */
    private var startedAt = 0L
    private var lastFullScreen = 0L
    /** Off while a test drives the game (MainActivity's debug launch). */
    var interstitials = true
    private var consentTries = 0

    /** Off under Robolectric (the screens rendered on the JVM): no Play services there. */
    private val off = Build.FINGERPRINT == "robolectric"

    /** From MainActivity.onCreate: consent first, then the SDK and the first ad. */
    fun start(activity: Activity) {
        if (started || off) return
        started = true
        app = activity.applicationContext
        startedAt = SystemClock.elapsedRealtime()
        gather(activity)
    }

    /** The consent check, and the SDK once ads may be asked for. Tried again while it cannot reach Google. */
    private fun gather(activity: Activity) {
        val info = try { UserMessagingPlatform.getConsentInformation(activity) } catch (e: Exception) {
            Log.w("Hopsody", "ads: no consent information", e); return
        }
        info.requestConsentInfoUpdate(
            activity, ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { err ->
                    if (err != null) Log.w("Hopsody", "ads: consent form: ${err.message}")
                    privacyOptions = info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                    if (info.canRequestAds()) initialize()
                }
            },
            { err ->
                Log.w("Hopsody", "ads: consent update: ${err.message}")
                // Offline at launch, most likely: again in 20 s, 40 s ... up to 8 tries.
                if (!initialized && ++consentTries <= 8) {
                    val ref = WeakReference(activity)
                    main.postDelayed({ ref.get()?.takeIf { !it.isFinishing && !it.isDestroyed }?.let { gather(it) } }, 20_000L * consentTries)
                }
            }
        )
        // Consent given in an earlier session: no need to wait for the update.
        if (info.canRequestAds()) initialize()
    }

    private fun initialize() {
        if (initialized) return
        initialized = true
        val c = app ?: return
        // The SDK's start-up is slow work: off the main thread.
        Thread({
            MobileAds.initialize(c) { main.post { enabled = true; load(); loadInterstitial() } }
        }, "ads").start()
    }

    /** Loads a rewarded ad if none is ready or on its way. */
    fun load() {
        val c = app ?: return
        if (!enabled || state == State.LOADING || state == State.READY || showing) return
        state = State.LOADING
        RewardedAd.load(c, unitId, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(loaded: RewardedAd) {
                ad = loaded
                loadedAt = SystemClock.elapsedRealtime()
                failures = 0
                state = State.READY
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                ad = null
                state = State.FAILED
                failures++
                Log.i("Hopsody", "ads: no rewarded ad (${error.code}: ${error.message})")
                // Try again later, waiting longer each time: 15 s, 30 s, 1 min, 2 min at most.
                val wait = min(120_000L, 15_000L shl min(failures - 1, 3))
                main.postDelayed({ if (state == State.FAILED) { state = State.OFF; load() } }, wait)
            }
        })
    }

    /** Ready to show now. An ad kept past the hour it is good for is let go and a fresh one asked for. */
    val ready: Boolean get() {
        if (state != State.READY || ad == null) return false
        if (SystemClock.elapsedRealtime() - loadedAt < AD_LIFETIME_MS) return true
        ad = null
        state = State.OFF
        load()
        return false
    }

    /**
     * Shows the rewarded ad. [onDone] runs once, on the main thread, after
     * the ad has closed: EARNED if it was watched to its reward. UNAVAILABLE
     * at once if there is none.
     */
    fun show(activity: Activity, onDone: (Result) -> Unit) {
        val a = ad
        if (showing) return
        if (a == null || off) { onDone(Result.UNAVAILABLE); return }
        ad = null
        state = State.OFF
        var earned = false
        var done = false
        fun end(r: Result) {
            if (done) return
            done = true
            showing = false
            lastFullScreen = SystemClock.elapsedRealtime()
            onDone(r)
            load()
        }
        a.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() = end(if (earned) Result.EARNED else Result.CLOSED)
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                Log.w("Hopsody", "ads: could not show (${error.code}: ${error.message})")
                end(Result.UNAVAILABLE)
            }
        }
        showing = true
        a.show(activity) { earned = true }
    }

    /** Loads the interstitial if none is ready or on its way. */
    private fun loadInterstitial() {
        val c = app ?: return
        if (!enabled || interLoading || inter != null) return
        interLoading = true
        InterstitialAd.load(c, BuildConfig.ADMOB_INTERSTITIAL_ID, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(loaded: InterstitialAd) {
                inter = loaded
                interLoadedAt = SystemClock.elapsedRealtime()
                interLoading = false
                interFailures = 0
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                inter = null
                interLoading = false
                interFailures++
                Log.i("Hopsody", "ads: no interstitial (${error.code}: ${error.message})")
                // It is never waited for: try again unhurried, 30 s up to 5 min.
                main.postDelayed({ loadInterstitial() }, min(300_000L, 30_000L shl min(interFailures - 1, 4)))
            }
        })
    }

    /**
     * A break (leaving a results screen; Restart or Quit after a fall): an
     * interstitial if one is due and loaded, then [then] once it has
     * closed; otherwise [then] at once. A tap while an ad is up is ignored.
     */
    fun atBreak(activity: Activity, then: () -> Unit) {
        if (showing) return
        if (off) { then(); return }
        val prefs = activity.getSharedPreferences("ads", Context.MODE_PRIVATE)
        val left = prefs.getInt("breaks", 0) + 1
        val since = prefs.getInt("sinceBreak", 0) + 1
        val now = SystemClock.elapsedRealtime()
        // One kept past the hour it is good for is let go, and a fresh one asked for.
        if (inter != null && now - interLoadedAt >= AD_LIFETIME_MS) { inter = null; loadInterstitial() }
        val a = inter
        val due = interstitials && enabled && Breaks.due(left, since, now - lastFullScreen, now - startedAt)
        if (a == null || !due) {
            prefs.edit().putInt("breaks", left).putInt("sinceBreak", since).apply()
            then()
            return
        }
        prefs.edit().putInt("breaks", left).putInt("sinceBreak", 0).apply()
        inter = null
        var done = false
        fun end() {
            if (done) return
            done = true
            showing = false
            lastFullScreen = SystemClock.elapsedRealtime()
            then()
            loadInterstitial()
        }
        a.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() = end()
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                Log.w("Hopsody", "ads: could not show the interstitial (${error.code}: ${error.message})")
                end()
            }
        }
        showing = true
        a.show(activity)
    }

    /** A rewarded video can be offered now (for a button that only shows when one can). */
    val offerable: Boolean get() = enabled && !showing && state == State.READY

    /** The screens rendered on the JVM (ScreenShots): drawn as they are with ads on. */
    internal fun pretendEnabled() { enabled = true }
    /** ...and with a rewarded video loaded, for the buttons that only show then. */
    internal fun pretendReady() { enabled = true; state = State.READY }
    /** ...and back to no ads, so one render's ad does not leak into the next. */
    internal fun pretendOff() { enabled = false; state = State.OFF }

    /** Settings' "Privacy choices": the consent form again. */
    fun privacyChoices(activity: Activity) {
        if (off) return
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { err ->
            if (err != null) Log.w("Hopsody", "ads: privacy options: ${err.message}")
            val info = UserMessagingPlatform.getConsentInformation(activity)
            if (info.canRequestAds()) initialize()
        }
    }
}

/** The activity a composable's context belongs to. */
tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
