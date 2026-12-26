// Ported from heval99/Heval-Morphe-Patches (GPL-3.0).
// https://github.com/heval99/Heval-Morphe-Patches
// Copyright (C) 2026 heval99 and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.sofascore.fingerprints

import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.Opcode
import io.github.a092devs.nexfusion.morphe.StringComparisonType
import io.github.a092devs.nexfusion.morphe.fieldAccess
import io.github.a092devs.nexfusion.morphe.findMethodDirect
import io.github.a092devs.nexfusion.morphe.methodCall
import io.github.a092devs.nexfusion.morphe.string
import org.luckypray.dexkit.query.enums.StringMatchType

private const val USER_ACCOUNT_CLASS = "Lcom/sofascore/local_persistance/UserAccount;"
private const val PROFILE_DATA_CLASS = "Lcom/sofascore/model/profile/ProfileData;"
private const val CONTEXT = "Landroid/content/Context;"

internal val sofascoreGetForceAdsMethod = findMethodDirect {
    Fingerprint(
        definingClass = USER_ACCOUNT_CLASS,
        name = "getForceAds",
    ).run()!!
}

internal val sofascoreGetForceHideAdsMethod = findMethodDirect {
    Fingerprint(
        definingClass = USER_ACCOUNT_CLASS,
        name = "getForceHideAds",
    ).run()!!
}

internal val sofascoreGetHasServerAdsMethod = findMethodDirect {
    Fingerprint(
        definingClass = USER_ACCOUNT_CLASS,
        name = "getHasServerAds",
    ).run()!!
}

internal val sofascoreUserAccountHasPremiumMethod = findMethodDirect {
    Fingerprint(
        definingClass = USER_ACCOUNT_CLASS,
        name = "getHasPremium",
    ).run()!!
}

internal val sofascoreProfileDataHasPremiumMethod = findMethodDirect {
    Fingerprint(
        definingClass = PROFILE_DATA_CLASS,
        name = "getHasPremium",
    ).run()!!
}

internal val sofascoreAdSdkStartupMethod = findMethodDirect {
    Fingerprint(
        filters = listOf(
            methodCall(definingClass = "Lcom/vungle/ads/VunglePrivacySettings;", name = "setGDPRStatus"),
            methodCall(definingClass = "Ljava/lang/Thread;", name = "start"),
        ),
    ).run()!!
}

internal val sofascoreOddsEnabledMethod = findMethodDirect {
    Fingerprint(
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = "Z",
        parameters = listOf(CONTEXT, "Landroid/content/SharedPreferences;"),
        filters = listOf(string("PREF_PROVIDER_ODDS_ENABLE", StringComparisonType.CONTAINS)),
    ).run()!!
}

internal val sofascoreOddsProvidersDisabledMethod = findMethodDirect {
    Fingerprint(
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = "Z",
        parameters = listOf(CONTEXT),
        filters = listOf(string("ODDS_PROVIDERS_DISABLED", StringComparisonType.CONTAINS)),
    ).run()!!
}

internal val sofascorePromotionsEnabledMethod = findMethodDirect {
    Fingerprint(
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = "Z",
        parameters = listOf(CONTEXT),
        filters = listOf(string("PREF_PROMOTIONS_ENABLE", StringComparisonType.CONTAINS)),
    ).run()!!
}

internal val sofascoreBet365SignUpLinkMethod = findMethodDirect {
    Fingerprint(
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = "Ljava/lang/String;",
        parameters = listOf(CONTEXT),
        filters = listOf(string("https://www.bet365.com/olp/open-account?affiliate=", StringComparisonType.STARTS_WITH)),
    ).run()!!
}

internal val sofascoreSpainGamblingWarningMethod = findMethodDirect {
    Fingerprint(
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = "V",
        parameters = listOf(CONTEXT),
        strings = listOf("SpainGamblingMessageDialog", "SPAIN_GAMBLING_MESSAGE_INDEX"),
    ).run()!!
}

internal val sofascoreWeeklyAlarmOnReceiveMethod = findMethodDirect {
    Fingerprint(
        definingClass = "Lcom/sofascore/results/weeklyChallenge/WeeklyAlarmReceiver;",
        name = "onReceive",
        returnType = "V",
        parameters = listOf(CONTEXT, "Landroid/content/Intent;"),
    ).run()!!
}

internal val sofascoreWeeklyChallengeCheckMethod = findMethodDirect {
    Fingerprint(
        definingClass = "Lcom/sofascore/results/service/WeeklyChallengeWorker;",
        returnType = "Z",
        parameters = emptyList(),
        strings = listOf("weekly_challenge"),
    ).run()!!
}

internal val sofascorePromotionModalOnViewCreatedMethod = findMethodDirect {
    Fingerprint(
        definingClass = "Lcom/sofascore/results/event/details/view/promotion/PromotionModal;",
        name = "onViewCreated",
    ).run()!!
}

internal val sofascoreAnalyticsEventMethod = findMethodDirect {
    Fingerprint(
        returnType = "V",
        parameters = listOf("Ljava/lang/String;", "Lcom/sofascore/model/FirebaseBundle;"),
        filters = listOf(
            string("event_date", StringComparisonType.CONTAINS),
            string("event_timestamp", StringComparisonType.CONTAINS),
        ),
    ).run()!!
}

internal val sofascoreInAppMessagingDataCollectionMethod = findMethodDirect {
    Fingerprint(
        returnType = "Z",
        parameters = emptyList(),
        filters = listOf(
            string("firebase_inapp_messaging_auto_data_collection_enabled", StringComparisonType.EQUALS),
            string("auto_init", StringComparisonType.EQUALS),
        ),
    ).run()!!
}

internal val sofascorePerformanceMonitoringEnabledMethod = findMethodDirect {
    Fingerprint(
        returnType = "Z",
        parameters = emptyList(),
        filters = listOf(
            string("fpr_enabled", StringComparisonType.CONTAINS),
            string("fpr_disabled_android_versions", StringComparisonType.CONTAINS),
            string("com.google.firebase.perf.SdkEnabled", StringComparisonType.CONTAINS),
        ),
    ).run()!!
}

internal val sofascoreFeedUpdateCardMethod = findMethodDirect {
    Fingerprint(
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = "Z",
        parameters = listOf(CONTEXT),
        strings = listOf("feed_min_version", "PREF_FEED_UPDATE_ON_VERSION"),
    ).run()!!
}

internal val sofascoreLoadOrCueVideoMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            paramTypes("java.lang.Object", "boolean", "java.lang.String", "float")
            usingStrings(listOf("loadVideo", "cueVideo"), StringMatchType.Equals)
        }
    }.firstOrNull() ?: findMethod {
        matcher {
            returnType = "void"
            usingStrings(listOf("loadVideo", "cueVideo"), StringMatchType.Equals)
        }
    }.first { m ->
        m.paramCount == 4 &&
            m.paramTypeNames[1] == "boolean" &&
            m.paramTypeNames[2] == "java.lang.String" &&
            m.paramTypeNames[3] == "float"
    }
}

internal val sofascoreCustomTabOpenerMethod = findMethodDirect {
    Fingerprint(
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = "V",
        parameters = listOf(CONTEXT, "Ljava/lang/String;"),
        filters = listOf(
            string(
                "org.chromium.chrome.browser.customtabs.EXTRA_DISABLE_DOWNLOAD_BUTTON",
                StringComparisonType.EQUALS,
            ),
        ),
    ).run()!!
}

internal val sofascoreLocalInboxMessagesMethod = findMethodDirect {
    Fingerprint(
        name = "invokeSuspend",
        returnType = "Ljava/lang/Object;",
        parameters = listOf("Ljava/lang/Object;"),
        filters = listOf(
            string("app_session", StringComparisonType.EQUALS),
            fieldAccess(
                definingClass = "Lcom/sofascore/model/newNetwork/InboxMessageType;",
                name = "LOCAL_WELCOME",
                opcode = Opcode.SGET_OBJECT,
            ),
        ),
    ).run()!!
}
