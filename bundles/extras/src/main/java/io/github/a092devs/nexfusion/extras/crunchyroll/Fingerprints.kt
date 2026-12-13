package io.github.a092devs.nexfusion.extras.crunchyroll

import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.InstructionLocation.MatchAfterImmediately
import io.github.a092devs.nexfusion.morphe.InstructionLocation.MatchAfterWithin
import io.github.a092devs.nexfusion.morphe.Opcode
import io.github.a092devs.nexfusion.morphe.ResourceType
import io.github.a092devs.nexfusion.morphe.checkCast
import io.github.a092devs.nexfusion.morphe.fieldAccess
import io.github.a092devs.nexfusion.morphe.findMethodDirect
import io.github.a092devs.nexfusion.morphe.literal
import io.github.a092devs.nexfusion.morphe.methodCall
import io.github.a092devs.nexfusion.morphe.newInstance
import io.github.a092devs.nexfusion.morphe.opcode
import io.github.a092devs.nexfusion.morphe.resourceLiteral
import io.github.a092devs.nexfusion.morphe.string

// ============================================================================
// UI: Cast, Feed & Promos, Modals & Prompts, Screenshots, Splash
// ============================================================================

internal object CastDependenciesCtorGateFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    custom = {
        declaredClass {
            addInterface("com.ellation.crunchyroll.cast.dependencies.CastDependencies")
        }
    },
    filters = listOf(
        opcode(Opcode.SGET_OBJECT),
        methodCall(returnType = "Z", parameters = listOf("L"), location = MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT, location = MatchAfterImmediately()),
        opcode(Opcode.IPUT_BOOLEAN, location = MatchAfterImmediately()),
    ),
)

internal object PlayServicesStatusCheckerIsCastApiAvailableFingerprint : Fingerprint(
    definingClass = "Lcom/ellation/crunchyroll/cast/PlayServicesStatusCheckerImpl;",
    name = "isCastApiAvailable",
    accessFlags = listOf(AccessFlags.PUBLIC),
    parameters = emptyList(),
    returnType = "Z",
)

internal object HomeFeedInteractorConstructorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    parameters = listOf("L", "L"),
    filters = listOf(
        string("homeFeedGateway"),
        string("arcVisibilityProvider"),
    ),
)

internal object HomeFeedArcInjectFingerprint : Fingerprint(
    classFingerprint = HomeFeedInteractorConstructorFingerprint,
    returnType = "Ljava/lang/Object;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Ljava/util/List;", "L"),
    filters = listOf(
        string("call to 'resume' before 'invoke' with coroutine"),
        opcode(Opcode.NEW_INSTANCE),
        methodCall(
            definingClass = "Ljava/util/ArrayList;",
            name = "add",
            parameters = listOf("I", "Ljava/lang/Object;"),
            returnType = "V",
        ),
    ),
)

internal fun createFeedItemClassFingerprint(toStringPrefix: String) = Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    filters = listOf(string(toStringPrefix)),
)

internal val HomeFeedItemVisibilityFilterFingerprint = findMethodDirect {
    val mediaCard = createFeedItemClassFingerprint("MediaCardItem(id=")().declaredClass!!
    val feedItemInterface = mediaCard.interfaces.firstOrNull()?.name
    Fingerprint(
        returnType = "Z",
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
        parameters = listOf(if (feedItemInterface != null) "L${feedItemInterface.replace('.', '/')};" else "L"),
        filters = listOf(
            opcode(Opcode.INSTANCE_OF),
            methodCall(name = "isEmpty", returnType = "Z"),
            opcode(Opcode.INSTANCE_OF),
            methodCall(name = "isEmpty", returnType = "Z"),
        ),
    )()
}

internal object GoPremiumButtonViewFingerprint : Fingerprint(
    definingClass = "Lcom/ellation/crunchyroll/ui/button/GoPremiumButtonViewKt;",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    parameters = listOf("L", "L", "L", "L", "I", "I"),
    filters = listOf(string("onButtonClick")),
)

internal object PromotionalFabProviderConstructorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    parameters = listOf("L", "L", "L"),
    filters = listOf(string("authenticatedUrlProvider")),
)

internal object PromotionalFabRenderFingerprint : Fingerprint(
    classFingerprint = PromotionalFabProviderConstructorFingerprint,
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("L", "L", "I"),
    filters = listOf(string("modifier")),
)

internal object ArcFabConfigProviderFingerprint : Fingerprint(
    returnType = "L",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    filters = listOf(string("cr_arc")),
)

internal object SeriesPromoErrorEmitterFingerprint : Fingerprint(
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Ljava/lang/String;", "Ljava/lang/Exception;"),
    filters = listOf(string("Error loading series promo for ")),
)

internal object SeriesPromoLoadFingerprint : Fingerprint(
    classFingerprint = SeriesPromoErrorEmitterFingerprint,
    returnType = "Ljava/lang/Object;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    parameters = listOf("L", "Ljava/lang/String;", "L", "L"),
    filters = listOf(string("call to 'resume' before 'invoke' with coroutine")),
)

internal object SeriesPromoConfigClinitFingerprint : Fingerprint(
    name = "<clinit>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.STATIC, AccessFlags.CONSTRUCTOR),
    parameters = emptyList(),
    filters = listOf(string("com.ellation.crunchyroll.features.configs.SeriesGetTicketsPromoConfigImpl")),
)

internal object BrazeBeforeInAppMessageDisplayedFingerprint : Fingerprint(
    name = "beforeInAppMessageDisplayed",
    returnType = "Lcom/braze/ui/inappmessage/InAppMessageOperation;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("L"),
    filters = listOf(
        string("Braze IAM deferred: display not allowed for current profile"),
    ),
)

internal object InAppReviewLauncherConstructorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    parameters = listOf("L", "L", "L", "L", "L"),
    filters = listOf(string("inAppReviewStore"), string("flowLauncher")),
)

internal object InAppReviewBindToLifecycleFingerprint : Fingerprint(
    classFingerprint = InAppReviewLauncherConstructorFingerprint,
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Landroidx/appcompat/app/"),
    filters = listOf(string("lifecycle"), string("minActiveState")),
)

internal object InAppUpdatesModuleInitFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    filters = listOf(
        string("in_app_updates"),
        fieldAccess(opcode = Opcode.IGET_BOOLEAN, type = "Z"),
    ),
)

internal object MembershipCardDialogFingerprint : Fingerprint(
    filters = listOf(
        string("getViewModel()Lcom/ellation/crunchyroll/presentation/settings/membership/card/ui/MembershipCardViewModelImpl;"),
    ),
)

internal object MembershipCardOnViewCreatedFingerprint : Fingerprint(
    classFingerprint = MembershipCardDialogFingerprint,
    name = "onViewCreated",
    parameters = listOf("Landroid/view/View;", "Landroid/os/Bundle;"),
    filters = listOf(
        opcode(Opcode.CONST_16),
        methodCall(definingClass = "Landroid/view/Window;", name = "setFlags", parameters = listOf("I", "I")),
    ),
)

internal object ArcActivityOnStartFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/crarc/presentation/ArcActivity;",
    name = "onStart",
    returnType = "V",
    parameters = emptyList(),
)

internal object AnimatedSplashViewModelConstructorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    parameters = listOf("L", "L", "L", "L", "L"),
    filters = listOf(string("playbackProvider")),
)

internal object RazorPayPreloadFingerprint : Fingerprint(
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    parameters = listOf("Landroid/content/Context;"),
    filters = listOf(
        newInstance("Landroid/webkit/WebView;"),
        string("https://api.razorpay.com/v1/checkout/public"),
        methodCall(definingClass = "Landroid/webkit/WebView;", name = "loadUrl", parameters = listOf("Ljava/lang/String;")),
    ),
)

// ============================================================================
// Performance & Privacy
// ============================================================================

internal object GoogleEngageBroadcastReceiverFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/googleengage/data/entripoints/GoogleEngageBroadcastReceiver;",
    name = "onReceive",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Landroid/content/Context;", "Landroid/content/Intent;"),
    returnType = "V",
)

internal object GoogleEngagePublisherFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Landroid/content/Context;"),
    returnType = "V",
    filters = listOf(
        string("PUBLISH_TYPE"),
        string("PUBLISH_CONTINUATION"),
        string("GoogleEngage"),
        string("Upload Continuation"),
    ),
)

internal object ContinueWatchingWidgetReceiverOnEnabledFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/appwidgets/continuewatching/ContinueWatchingWidgetReceiver;",
    name = "onEnabled",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Landroid/content/Context;"),
    returnType = "V",
)

internal object ContinueWatchingPeriodicSchedulerFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/appwidgets/continuewatching/ContinueWatchingWorker\$a;",
    name = "a",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    parameters = listOf("Landroid/content/Context;", "Z"),
    returnType = "V",
)

internal object FirebaseSessionServiceBinderFingerprint : Fingerprint(
    definingClass = "Lcom/google/firebase/sessions/SessionLifecycleServiceBinderImpl;",
    name = "bindToService",
    accessFlags = listOf(AccessFlags.PUBLIC),
    parameters = listOf("Landroid/os/Messenger;", "Landroid/content/ServiceConnection;"),
    returnType = "V",
)

internal object DataTransportJobInfoSchedulerFingerprint : Fingerprint(
    definingClass = "Lcom/google/android/datatransport/runtime/scheduling/jobscheduling/JobInfoScheduler;",
    name = "schedule",
    accessFlags = listOf(AccessFlags.PUBLIC),
    parameters = listOf("Lcom/google/android/datatransport/runtime/TransportContext;", "I", "Z"),
    returnType = "V",
)

internal object GoogleEngageWorkerDoWorkFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/googleengage/data/GoogleEngageServiceWorker;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("L"),
    returnType = "Ljava/lang/Object;",
    filters = listOf(string("GoogleEngage"), string("Google Engage Feature is disabled")),
)

internal object ContinueWatchingWorkerDoWorkFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/appwidgets/continuewatching/ContinueWatchingWorker;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("L"),
    returnType = "Ljava/lang/Object;",
    filters = listOf(string("call to 'resume' before 'invoke' with coroutine"), string("trackInstall")),
)

internal object DatadogWorkManagerSchedulerFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    parameters = listOf("Landroid/content/Context;", "Ljava/lang/String;", "L"),
    returnType = "V",
    filters = listOf(string("DatadogBackgroundUpload/"), string("DatadogUploadWorker")),
)

internal object DatadogUploadWorkerDoWorkFingerprint : Fingerprint(
    definingClass = "Lcom/datadog/android/core/UploadWorker;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    returnType = "Landroidx/work/",
    filters = listOf(string("_dd.sdk.instanceName")),
)

internal object OneTrustConsentLoggingWorkerFingerprint : Fingerprint(
    definingClass = "Lcom/onetrust/otpublishers/headless/cmp/api/OTCMPConsentLoggingWorker;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    returnType = "Landroidx/work/",
    filters = listOf(string("OT_CMP_SDK_LAST_WORKER_ID"), string("CPWorker")),
)

internal object SegmentAnalyticsBuildFingerprint : Fingerprint(
    definingClass = "Lcom/segment/analytics/Analytics\$Builder;",
    name = "build",
    accessFlags = listOf(AccessFlags.PUBLIC),
    parameters = emptyList(),
    returnType = "Lcom/segment/analytics/Analytics;",
)

internal object MuxEventAdmissionFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("L"),
    returnType = "V",
    filters = listOf(string("viewstart"), string("viewend"), string("MuxStatsEventQueue")),
)

internal object CrashlyticsAutomaticPermissionFingerprint : Fingerprint(
    definingClass = "Lcom/google/firebase/crashlytics/internal/common/DataCollectionArbiter;",
    name = "isAutomaticDataCollectionEnabled",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.DECLARED_SYNCHRONIZED),
    parameters = emptyList(),
    returnType = "Z",
)

internal object CrashlyticsNdkPrepareNativeSessionFingerprint : Fingerprint(
    definingClass = "Lcom/google/firebase/crashlytics/ndk/FirebaseCrashlyticsNdk;",
    name = "prepareNativeSession",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.DECLARED_SYNCHRONIZED),
    parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;", "J", "Lcom/google/firebase/crashlytics/internal/model/StaticSessionData;"),
    returnType = "V",
)

internal object DatadogSetupFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("L"),
    returnType = "V",
    filters = listOf(string("environmentDomain"), string("trackingConsent"), string("_dd.sdk_core.default")),
)

internal object BrazeSessionManagerClassFingerprint : Fingerprint(
    name = "<init>",
    filters = listOf(string(".intent.BRAZE_SESSION_SHOULD_SEAL")),
)

internal object BrazeSessionSealAlarmFingerprint : Fingerprint(
    classFingerprint = BrazeSessionManagerClassFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    returnType = "V",
    filters = listOf(string("session_id"), methodCall(definingClass = "Landroid/app/AlarmManager;", name = "set")),
)

internal object BrazeFlushReceiverFingerprint : Fingerprint(
    definingClass = "Lcom/braze/BrazeFlushPushDeliveryReceiver;",
    name = "onReceive",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Landroid/content/Context;", "Landroid/content/Intent;"),
    returnType = "V",
)

internal object AppMeasurementContentProviderOnCreateFingerprint : Fingerprint(
    definingClass = "Lcom/google/android/gms/measurement/AppMeasurementContentProvider;",
    name = "onCreate",
    accessFlags = listOf(AccessFlags.PUBLIC),
    parameters = emptyList(),
    returnType = "Z",
)

internal object AdvertisingIdClientGetInfoFingerprint : Fingerprint(
    definingClass = "Lcom/google/android/gms/ads/identifier/AdvertisingIdClient;",
    name = "getAdvertisingIdInfo",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    parameters = listOf("Landroid/content/Context;"),
    returnType = "Lcom/google/android/gms/ads/identifier/AdvertisingIdClient\$Info;",
)

internal object DatadogUploadSchedulerStartFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    returnType = "V",
    filters = listOf(string(": data upload")),
)

internal object TokenCallFactoryFingerprint : Fingerprint(
    definingClass = "Lokhttp3/OkHttpClient;",
    name = "newCall",
    accessFlags = listOf(AccessFlags.PUBLIC),
    parameters = listOf("Lokhttp3/Request;"),
    returnType = "Lokhttp3/Call;",
)

// ============================================================================
// Player
// ============================================================================

internal object PipConfigFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    filters = listOf(string("PipConfigImpl(_isEnabled=")),
)

internal object PictureInPictureManagerFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    filters = listOf(
        string("SecurityException registering pipActionReceiver: "),
        string("IllegalArgumentException registering pipActionReceiver: "),
    ),
)

internal object PictureInPictureIsEnabledFingerprint : Fingerprint(
    classFingerprint = PictureInPictureManagerFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    name = "isEnabled",
    parameters = emptyList(),
    returnType = "Z",
)

internal object WatchScreenUserLeaveHintFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/watchscreen/screen/WatchScreenActivity;",
    name = "onUserLeaveHint",
    returnType = "V",
)

internal object PlayerEventListenerOnPlayWhenReadyChangedFingerprint : Fingerprint(
    name = "onPlayWhenReadyChanged",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Z", "I"),
    filters = listOf(
        string("\$this\$set"),
        methodCall(name = "isPlaying", returnType = "Z"),
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Landroidx/media3/ui/PlayerView;"),
        methodCall(definingClass = "Landroid/view/View;", name = "setKeepScreenOn", parameters = listOf("Z")),
    ),
)

internal object PlaybackExceptionHandlerOnPlayerErrorFingerprint : Fingerprint(
    name = "onPlayerError",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("L"),
    filters = listOf(
        methodCall(definingClass = "Ljava/lang/System;", name = "currentTimeMillis", parameters = emptyList(), returnType = "J"),
        opcode(Opcode.CMP_LONG),
        literal(0x3a98L),
    ),
)

internal object MaturityLabelDataProviderConstructorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    parameters = listOf("L", "L", "L"),
    filters = listOf(string("playerControlsVisibility"), opcode(Opcode.NEW_INSTANCE)),
)

internal object ControlsVisibilityViewModelConstructorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    parameters = listOf("L", "L", "L"),
    filters = listOf(string("playerConfiguration"), string("castStateProvider")),
)

internal object ControlsAutoHideTimerFingerprint : Fingerprint(
    classFingerprint = ControlsVisibilityViewModelConstructorFingerprint,
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    filters = listOf(literal(20000L), literal(5000L), literal(4000L)),
)

internal object TapToSeekViewModelGetterFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/player/presentation/playerview/PlayerGesturesLayout;",
    name = "getTapToSeekViewModel",
    accessFlags = listOf(AccessFlags.PRIVATE, AccessFlags.FINAL),
    parameters = emptyList(),
)

internal object ExoplayerInitSeekIncrementFingerprint : Fingerprint(
    name = "init",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    filters = listOf(
        string("loadErrorHandlingPolicy"),
        literal(10000L),
    ),
)

internal object UpNextBannerViewModelConstructorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    parameters = listOf("L", "L", "L", "L", "L", "L", "L"),
    filters = listOf(string("nextEpisodeMetadata"), string("isAutoPlayEnabled"), string("contentAvailabilityProvider")),
)

internal object PlayerSettingsStorageConstructorFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    returnType = "V",
    parameters = listOf("Landroid/content/SharedPreferences;"),
    filters = listOf(
        string("player_audio_language"),
        string("player_subtitles_language"),
        string("player_autoplay_setting"),
        string("stream_over_cellular"),
        string("player_playback_speed_setting"),
    ),
)

internal object PlayerTimelineLayoutInitFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/player/presentation/controls/timeline/PlayerTimelineLayout;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    returnType = "V",
    parameters = listOf("Landroid/content/Context;", "Landroid/util/AttributeSet;", "I"),
)

internal object PlayerTimelineUpdateTimeFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("I"),
    filters = listOf(
        methodCall(definingClass = "Landroid/content/Context;", name = "getString", parameters = listOf("I", "[Ljava/lang/Object;")),
        methodCall(returnType = "Ljava/lang/String;", parameters = listOf("I")),
    ),
)

internal object PlayerViewResizeInvokeFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
    filters = listOf(
        checkCast("Lcom/crunchyroll/player/presentation/playerview/InternalPlayerViewLayout;"),
        methodCall(definingClass = "Landroidx/media3/ui/PlayerView;", name = "setResizeMode", parameters = listOf("I")),
    ),
)

internal object PlayerGesturesAttachAspectFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/player/presentation/playerview/PlayerGesturesLayout;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("L", "Lcom/crunchyroll/player/presentation/playerview/InternalPlayerViewLayout;"),
    filters = listOf(
        newInstance("Landroid/view/ScaleGestureDetector;"),
    ),
)

internal object VideoSkipEventToStringFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    filters = listOf(string("VideoSkipEvent(endMs="), string(", skipEventType=")),
)

internal object SkipSegmentViewModelConstructorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    parameters = listOf("L", "L", "L", "L", "L", "L"),
    filters = listOf(string("playerController"), string("skipSegmentAnalytics")),
)

internal object SkipSegmentOnClickFingerprint : Fingerprint(
    classFingerprint = SkipSegmentViewModelConstructorFingerprint,
    name = "onSkipSegmentClick",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
)

internal object PlayerGesturesConfigDescriptorFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.STATIC, AccessFlags.CONSTRUCTOR),
    returnType = "V",
    parameters = emptyList(),
    filters = listOf(
        string("com.ellation.crunchyroll.features.configs.PlayerGesturesConfigImpl"),
        string("pinch_to_zoom"),
        string("double_tap_to_seek"),
    ),
)

internal object PlayerGesturesOnTouchFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf("Landroid/view/View;", "Landroid/view/MotionEvent;"),
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Lcom/crunchyroll/player/presentation/playerview/PlayerGesturesLayout;"),
        methodCall(definingClass = "Landroid/view/GestureDetector;", name = "onTouchEvent", parameters = listOf("Landroid/view/MotionEvent;")),
    ),
)

internal object PlayerOrientationConfigChangeFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("Landroid/content/res/Configuration;"),
    filters = listOf(
        fieldAccess(opcode = Opcode.SGET_OBJECT, name = "FULL_SCREEN_TOGGLED"),
        fieldAccess(opcode = Opcode.SGET_OBJECT, name = "FULL_SCREEN_DEVICE_ROTATED"),
        fieldAccess(opcode = Opcode.SGET_OBJECT, name = "MINIMIZED"),
    ),
)

internal object PlayerToolbarInitFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/player/presentation/controls/toolbar/PlayerToolbar;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    returnType = "V",
    parameters = listOf("Landroid/content/Context;", "Landroid/util/AttributeSet;"),
)

internal object InternalPlayerDispatchTouchFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/player/presentation/playerview/InternalPlayerViewLayout;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf("Landroid/view/MotionEvent;"),
)

internal object PlaybackSpeedConfigToStringFingerprint : Fingerprint(
    returnType = "Ljava/lang/String;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    filters = listOf(string("PlaybackSpeedConfigurationImpl(isEnabled=")),
)

internal object PlayerSettingsViewModelConstructorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    filters = listOf(literal(1.0f), literal(0.75f), literal(0.5f), opcode(Opcode.FILLED_NEW_ARRAY)),
)

internal object SubtitlesRendererLoadTrackFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/subtitles/SubtitlesRendererImpl;",
    name = "loadTrack",
    accessFlags = listOf(AccessFlags.PUBLIC),
    returnType = "J",
    parameters = listOf("Ljava/lang/String;"),
)

internal object SubtitlesControllerSetFrameSizeFingerprint : Fingerprint(
    definingClass = "Lcom/crunchyroll/subtitles/presentation/SubtitlesControllerImpl;",
    name = "setFrameSize",
    accessFlags = listOf(AccessFlags.PRIVATE, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("I", "I"),
)

internal object DownloadQualityPropertyCtorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    filters = listOf(string("preferredSyncQuality")),
)

internal object HighestVideoQualityToStringFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    filters = listOf(string("HighestVideoQuality")),
)

internal object HeightVideoQualityToStringFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    filters = listOf(string("HeightVideoQuality(width=")),
)

internal object QualityTrackSelectorConstructorFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR),
    parameters = listOf("L", "L", "L", "Z"),
    filters = listOf(string("playerState"), string("settingsValuesState")),
)

internal object NotificationsDismissServiceOnStartCommandFingerprint : Fingerprint(
    definingClass = "Lcom/ellation/crunchyroll/presentation/download/notification/NotificationsDismissService;",
    name = "onStartCommand",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Landroid/content/Intent;", "I", "I"),
    returnType = "I",
    filters = listOf(
        methodCall(definingClass = "Landroid/app/Service;", name = "startForeground"),
        string("foreground entered startId="),
    ),
)

internal object NotificationsDismissServiceOnTaskRemovedFingerprint : Fingerprint(
    classFingerprint = NotificationsDismissServiceOnStartCommandFingerprint,
    name = "onTaskRemoved",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Landroid/content/Intent;"),
    returnType = "V",
)

internal object NotificationsDismissServiceWrapperPutFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("L"),
    returnType = "V",
    filters = listOf(
        string("notificationsMap"),
        methodCall(definingClass = "Ljava/util/Map;", name = "remove"),
        methodCall(definingClass = "Ljava/util/Map;", name = "isEmpty", returnType = "Z"),
        methodCall(definingClass = "Ljava/util/Map;", name = "put"),
    ),
)

internal object NotificationsDismissServiceWrapperStopIfEmptyFingerprint : Fingerprint(
    classFingerprint = NotificationsDismissServiceWrapperPutFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    returnType = "V",
    filters = listOf(
        methodCall(
            definingClass = "Landroid/content/Context;",
            name = "stopService",
            parameters = listOf("Landroid/content/Intent;"),
            returnType = "Z",
        ),
    ),
)

internal object ExoDownloadingModuleClassFingerprint : Fingerprint(
    filters = listOf(string("exo-down")),
)

internal object ExoDownloadingModuleGetDownloadManagerFingerprint : Fingerprint(
    classFingerprint = ExoDownloadingModuleClassFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
    filters = listOf(
        string("applicationContext"),
        methodCall(definingClass = "Ljava/util/concurrent/Executors;", name = "newFixedThreadPool"),
    ),
)
