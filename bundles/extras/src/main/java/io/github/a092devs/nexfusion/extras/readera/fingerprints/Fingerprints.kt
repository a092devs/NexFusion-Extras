// Ported from hxreborn/morphe-patches (GPL-3.0).
// https://github.com/hxreborn/morphe-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.readera.fingerprints

import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.Opcode
import io.github.a092devs.nexfusion.morphe.literal
import io.github.a092devs.nexfusion.morphe.methodCall

object readEra_toolbarPromoModeMethod : Fingerprint(
    accessFlags = listOf(AccessFlags.PRIVATE, AccessFlags.STATIC),
    returnType = "I",
    parameters = emptyList(),
    filters = listOf(
        methodCall(definingClass = "Ljava/util/concurrent/TimeUnit;", name = "toDays"),
        literal(-2),
    ),
)

object readEra_startupNagDispatchMethod : Fingerprint(
    definingClass = "Lorg/readera/MainActivity;",
    accessFlags = listOf(AccessFlags.PUBLIC),
    returnType = "V",
    parameters = listOf("Z"),
    filters = listOf(
        methodCall(
            parameters = listOf("Landroid/app/Activity;"),
            returnType = "V",
            opcodes = listOf(Opcode.INVOKE_STATIC),
        ),
    ),
)

object readEra_speechPingMethod : Fingerprint(
    definingClass = "Lorg/readera/SpeechService;",
    name = "onEventMainThread",
    strings = listOf("SpeechService EventTextToSpeechPlay ping:%d"),
)

object readEra_speechModelMethod : Fingerprint(
    strings = listOf("SpeechModel setPlaying %b"),
)

object readEra_ttsPrefsEventMethod : Fingerprint(
    strings = listOf("PrefsTtsFragment EventPrefsChanged"),
)
