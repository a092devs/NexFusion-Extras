package io.github.a092devs.nexfusion.extras.alarmy

import io.github.a092devs.nexfusion.Patch
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Modifier

private val premiumStateGateMethods = findMethodListDirect {
    val toStringMethod = findMethod {
        matcher {
            name = "toString"
            usingStrings("PremiumState(expirationTimeMillis=")
        }
    }.single()
    val stateClass = toStringMethod.declaredClass
        ?: error("PremiumState class not found")

    stateClass.methods.filter {
        Modifier.isPublic(it.modifiers) &&
            Modifier.isFinal(it.modifiers) &&
            it.paramCount == 0 &&
            it.returnTypeName == "boolean"
    }.ifEmpty {
        error("No boolean gate methods found on ${stateClass.name}")
    }
}

val UnlockPremium = patch(
    name = "Unlock Premium",
    description = "Turns on the app's premium state (premium features, no ads) as if a lifetime premium were active.",
) {
    runCatching {
        ::premiumStateGateMethods.dexMethodList.forEach { method ->
            method.hookMethod(XC_MethodReplacement.returnConstant(true))
        }
    }.onFailure {
        PatcherLog.error(it) { "Alarmy: UnlockPremium hook failed" }
    }
}

val AlarmyPatches: Array<Patch> = arrayOf(
    UnlockPremium,
)
