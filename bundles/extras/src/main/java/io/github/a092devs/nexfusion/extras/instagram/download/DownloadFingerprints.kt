package io.github.a092devs.nexfusion.extras.instagram.download

import io.github.a092devs.nexfusion.morphe.Opcode
import io.github.a092devs.nexfusion.morphe.findClassDirect
import io.github.a092devs.nexfusion.morphe.findFieldDirect
import io.github.a092devs.nexfusion.morphe.findMethodDirect
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import io.github.a092devs.nexfusion.morphe.opcodeEnum
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Modifier

// Ported from crimera/piko (GPL-3.0).

internal const val USER_SESSION_CLASS = "com.instagram.common.session.UserSession"
internal const val MEDIA_CLASS = "com.instagram.feed.media.Media"
internal const val MEDIA_OPTION_CLASS = "com.instagram.feed.media.mediaoption.MediaOption\$Option"

internal fun DexKitBridge.resolveMediaClassData(): ClassData {
    val creatorFieldTypes = runCatching {
        methodsUsingStrings("MediaOptionsOverflowMenuCreator").single()
            .declaredClass?.fields?.map { it.typeName }?.toSet() ?: emptySet()
    }.getOrDefault(emptySet())
    val reelFieldTypes = runCatching {
        findClass { matcher { className("com.instagram.model.reels.ReelItem", StringMatchType.Equals) } }
            .firstOrNull()?.fields?.map { it.typeName }?.toSet() ?: emptySet()
    }.getOrDefault(emptySet())
    val preferred = creatorFieldTypes + reelFieldTypes

    val byStrings = findClass {
        matcher {
            addMethod { usingStrings(listOf("image_versions2"), StringMatchType.Equals) }
            addMethod { usingStrings(listOf("video_versions"), StringMatchType.Equals) }
            addMethod { usingStrings(listOf("carousel_media"), StringMatchType.Equals) }
        }
    }
    byStrings.firstOrNull { it.name in preferred }?.let { return it }

    val byHashes = findClass {
        matcher {
            addMethod { usingNumbers("image_versions2".hashCode()) }
            addMethod { usingNumbers("video_versions".hashCode()) }
            addMethod { usingNumbers("carousel_media".hashCode()) }
        }
    }
    byHashes.firstOrNull { it.name in preferred }?.let { return it }

    val shared = creatorFieldTypes.intersect(reelFieldTypes).filter {
        it != USER_SESSION_CLASS && !it.startsWith("java.") && !it.startsWith("android.")
    }
    shared.firstNotNullOfOrNull { name ->
        findClass { matcher { className(name, StringMatchType.Equals) } }.firstOrNull()
    }?.let { return it }

    // Check creatorFieldTypes + sheetHelperTypes directly for any class that has ImageInfo, ExtendedImageUrl, or User getter
    val sheetHelperTypes = runCatching {
        (methodsUsingStrings("MediaOverflowBottomSheetHelper") + methodsUsingStrings("SimplifiedMediaOverflowBottomSheet"))
            .flatMap { m -> (m.declaredClass?.fields?.map { it.typeName }.orEmpty()) + m.paramTypeNames }
            .toSet()
    }.getOrDefault(emptySet())
    val candidateNames = (creatorFieldTypes + sheetHelperTypes).filter {
        it != USER_SESSION_CLASS &&
            !it.startsWith("java.") &&
            !it.startsWith("android.") &&
            !it.startsWith("androidx.") &&
            !it.startsWith("com.instagram.common.")
    }
    for (name in candidateNames) {
        val cls = findClass {
            matcher {
                className(name, StringMatchType.Equals)
                addField { type = "com.instagram.pando.livetree.LiveTreeJNI" }
                addField { type = "com.instagram.model.mediasize.ExtendedImageUrl" }
            }
        }.firstOrNull() ?: findClass {
            matcher {
                className(name, StringMatchType.Equals)
                addField { type = "com.instagram.model.mediasize.ExtendedImageUrl" }
            }
        }.firstOrNull() ?: findClass {
            matcher {
                className(name, StringMatchType.Equals)
                addMethod {
                    returnType = "com.instagram.model.mediasize.ImageInfo"
                }
            }
        }.firstOrNull() ?: findClass {
            matcher {
                className(name, StringMatchType.Equals)
                addMethod {
                    returnType = USER_CLASS
                    paramCount = 0
                }
            }
        }.firstOrNull()
        if (cls != null) return cls
    }

    return (byStrings + byHashes).firstOrNull { !it.name.contains("AudioExample") && !it.name.contains("NotePog") }
        ?: findClass {
            matcher {
                addField { type = "com.instagram.model.mediasize.ExtendedImageUrl" }
                addField { type = "java.util.List" }
                addField { type = "long" }
            }
        }.firstOrNull()
        ?: (byStrings + byHashes).firstOrNull()
        ?: findClass { matcher { className(MEDIA_CLASS, StringMatchType.Equals) } }.single()
}

val mediaClassRef = findClassDirect { resolveMediaClassData() }

/** Methods using all [strings], preferring exact matches over partial ones. */
private fun DexKitBridge.findMethodWithStrings(
    strings: List<String>,
    block: MethodMatcher.() -> Unit = {},
): List<MethodData> {
    fun query(matchType: StringMatchType) = findMethod {
        matcher {
            block()
            usingStrings(strings, matchType)
        }
    }
    return query(StringMatchType.Equals).ifEmpty { query(StringMatchType.Contains) }
}

private fun DexKitBridge.methodsUsingStrings(vararg strings: String) = findMethodWithStrings(strings.toList())

private val MethodData.isStatic get() = Modifier.isStatic(modifiers)

/**
 * Builds the options of the post overflow menu, like Piko's fingerprint it is the lambda using "TEXT_POST_APP_INACTIVE".
 */
val overflowMenuOptionsMethod = findMethodDirect {
    methodsUsingStrings("TEXT_POST_APP_INACTIVE").single()
}

/**
 * Creates the options of the post overflow menu, its module name is "MediaOptionsOverflowMenuCreator".
 */
val overflowMenuCreatorClass = findClassDirect {
    methodsUsingStrings("MediaOptionsOverflowMenuCreator").single().declaredClass!!
}

/**
 * Handles the option tapped in the post overflow menu.
 */
val overflowMenuOptionClickMethod = findMethodDirect {
    findMethodWithStrings(listOf("MediaOptionsOverflowHelper")) {
        returnType = "void"
        paramTypes(MEDIA_OPTION_CLASS)
    }.single()
}

/**
 * The getter of a media value by its JSON key. Instagram 447 keeps many posts in a native live tree instead of the
 * fields of `Media`, and these getters read either.
 */
private fun DexKitBridge.mediaGetter(key: String, returnType: String): MethodData {
    val mediaName = resolveMediaClassData().name
    return findMethodWithStrings(listOf(key)) {
        declaredClass(mediaName)
        paramCount = 0
        this.returnType = returnType
    }.firstOrNull() ?: pandoGetter(mediaName, key, returnType)
}

val mediaImageInfoGetter = findMethodDirect {
    mediaGetter("image_versions2", "com.instagram.model.mediasize.ImageInfo")
}

val mediaVideoVersionsGetter = findMethodDirect {
    mediaGetter("video_versions", "java.util.List")
}

val mediaCarouselGetter = findMethodDirect {
    mediaGetter("carousel_media", "java.util.List")
}

val mediaDashManifestGetter = findMethodDirect {
    val mediaName = resolveMediaClassData().name
    runCatching { pandoGetter(mediaName, "video_dash_manifest", "java.lang.String") }
        .getOrElse { mediaGetter("video_dash_manifest", "java.lang.String") }
}

internal const val USER_CLASS = "com.instagram.user.model.User"

/**
 * The getter of a value of Instagram's live tree by the key it reads: a parameterless getter of [type] returning
 * [returnType] whose body loads the hash of the key. HushGram pins its pando getters this way and `username`
 * needs it, as its getter holds no string, only the number. Verified on 451: `Media.A3R` reads "user" as both
 * the key's string and its hash 3599307, and `User.A8D` reads -265713450 for "username".
 */
private fun DexKitBridge.pandoGetter(type: String, key: String, returnType: String) =
    findMethod {
        matcher {
            declaredClass(type)
            paramCount = 0
            this.returnType = returnType
            usingNumbers(key.hashCode())
        }
    }.single()

private fun DexKitBridge.resolveUserGetter(): MethodData =
    findMethod {
        matcher {
            declaredClass(resolveMediaClassData().name)
            paramCount = 0
            usingNumbers("user".hashCode())
        }
    }.firstOrNull { m ->
        m.returnType?.findMethod {
            matcher {
                paramCount = 0
                returnType = "java.lang.String"
                usingNumbers("username".hashCode())
            }
        }?.isNotEmpty() == true
    } ?: pandoGetter(resolveMediaClassData().name, "user", USER_CLASS)

/** The poster of a media, its `user`. */
val mediaUserGetter = findMethodDirect { resolveUserGetter() }

/** A user's `username`, for the per-username folders. */
val userUsernameGetter = findMethodDirect {
    val userType = resolveUserGetter().returnTypeName ?: USER_CLASS
    pandoGetter(userType, "username", "java.lang.String")
}

private fun DexKitBridge.resolveLiveTreeInterfaceClass(): ClassData? {
    fun MethodData.isLiveTreeListMethod(): Boolean {
        if (paramCount != 1 || paramTypeNames[0] != "int" || returnTypeName != "com.google.common.collect.ImmutableList") {
            return false
        }
        val cls = declaredClass ?: return false
        val methods = cls.methods
        return methods.any { it.paramCount == 1 && it.paramTypeNames[0] == "int" && it.returnTypeName == "java.lang.String" } &&
            methods.any { it.paramCount == 1 && it.paramTypeNames[0] == "int" && it.returnTypeName == cls.name }
    }

    val mediaCls = resolveMediaClassData()
    val callers = findMethod {
        matcher {
            paramTypes(mediaCls.name)
            usingNumbers("carousel_media".hashCode())
        }
    }
    val treeListCall = callers.flatMap { it.invokes }.firstOrNull {
        it.declaredClassName != mediaCls.name && it.isLiveTreeListMethod()
    }
    if (treeListCall != null) return treeListCall.declaredClass

    // Instagram 460+: Media live-tree calls go through an interface (e.g. X/08mW) whose callers don't take Media directly.
    val hashCallers = findMethod {
        matcher {
            usingNumbers("carousel_media".hashCode())
        }
    }
    return hashCallers.flatMap { it.invokes }.firstOrNull { it.isLiveTreeListMethod() }?.declaredClass
}

/** `Media` LiveTreeJNI `(int hash, Class) -> Object` getter (e.g. `C1L` for `image_versions2`). */
val mediaLiveTreeClassGetter = findMethodDirect {
    val mediaCls = resolveMediaClassData()
    findMethod {
        matcher {
            declaredClass(mediaCls.name)
            paramTypes("int", "java.lang.Class")
            returnType = "java.lang.Object"
        }
    }.single()
}

/** `Media` LiveTreeJNI `(int hash) -> ImmutableList` optional getter (e.g. `Cm0` for `carousel_media`, `video_versions`). */
val mediaLiveTreeListGetter = findMethodDirect {
    val mediaCls = resolveMediaClassData()
    val treeIface = resolveLiveTreeInterfaceClass()
    val callers = findMethod {
        matcher {
            paramTypes(mediaCls.name)
            usingNumbers("carousel_media".hashCode())
        }
    }.ifEmpty {
        findMethod { matcher { usingNumbers("carousel_media".hashCode()) } }
    }
    val targetName = callers.flatMap { it.invokes }.firstOrNull {
        it.paramCount == 1 &&
            it.paramTypeNames[0] == "int" &&
            it.returnTypeName == "com.google.common.collect.ImmutableList" &&
            (it.declaredClassName == mediaCls.name || it.declaredClassName == treeIface?.name)
    }?.name
    val targetClass = treeIface?.takeIf {
        findMethod {
            matcher {
                declaredClass(mediaCls.name)
                paramTypes("int")
                returnType = "com.google.common.collect.ImmutableList"
            }
        }.isEmpty()
    } ?: mediaCls
    if (targetName != null) {
        findMethod {
            matcher {
                declaredClass(targetClass.name)
                name = targetName
                paramTypes("int")
                returnType = "com.google.common.collect.ImmutableList"
            }
        }.single()
    } else {
        findMethod {
            matcher {
                declaredClass(targetClass.name)
                paramTypes("int")
                returnType = "com.google.common.collect.ImmutableList"
            }
        }.first()
    }
}

/** `Media` LiveTreeJNI `(int hash) -> TreeNode` optional getter (e.g. `Cm9` for `user`). */
val mediaLiveTreeNodeGetter = findMethodDirect {
    val mediaCls = resolveMediaClassData()
    val treeIface = resolveLiveTreeInterfaceClass()
    val treeIfaceName = treeIface?.name
    val callers = findMethod {
        matcher {
            paramTypes(mediaCls.name)
            usingNumbers("carousel_media".hashCode())
        }
    }
    val targetName = callers.flatMap { it.invokes }.firstOrNull {
        it.paramCount == 1 &&
            it.paramTypeNames[0] == "int" &&
            (treeIfaceName == null || it.returnTypeName == treeIfaceName)
    }?.name ?: treeIfaceName?.let { ifaceName ->
        findMethod {
            matcher {
                usingNumbers("image_versions2".hashCode())
            }
        }.flatMap { it.invokes }.firstOrNull {
            it.paramCount == 1 &&
                it.paramTypeNames[0] == "int" &&
                it.declaredClassName == ifaceName &&
                it.returnTypeName == ifaceName
        }?.name
    }
    val hasOnMedia = treeIfaceName != null && findMethod {
        matcher {
            declaredClass(mediaCls.name)
            paramTypes("int")
            returnType = treeIfaceName
        }
    }.isNotEmpty()
    val ownerClass = if (hasOnMedia || treeIface == null) mediaCls else treeIface
    if (targetName != null && treeIfaceName != null) {
        findMethod {
            matcher {
                declaredClass(ownerClass.name)
                name = targetName
                paramTypes("int")
                returnType = treeIfaceName
            }
        }.single()
    } else {
        findMethod {
            matcher {
                declaredClass(ownerClass.name)
                paramTypes("int")
                if (treeIfaceName != null) returnType = treeIfaceName
            }
        }.first { it.returnTypeName == treeIfaceName }
    }
}

/** LiveTreeJNI `(int hash) -> String` optional getter (e.g. `Cm6` for `video_dash_manifest`, `username`). */
val liveTreeStringGetter = findMethodDirect {
    val treeIface = resolveLiveTreeInterfaceClass() ?: resolveMediaClassData()
    val targetName = findMethod {
        matcher {
            usingNumbers("username".hashCode())
        }
    }.flatMap { it.invokes }.firstOrNull {
        it.paramCount == 1 &&
            it.paramTypeNames[0] == "int" &&
            it.declaredClassName == treeIface.name &&
            it.returnTypeName == "java.lang.String"
    }?.name
    if (targetName != null) {
        findMethod {
            matcher {
                declaredClass(treeIface.name)
                name = targetName
                paramTypes("int")
                returnType = "java.lang.String"
            }
        }.single()
    } else {
        findMethod {
            matcher {
                declaredClass(treeIface.name)
                paramTypes("int")
                returnType = "java.lang.String"
            }
        }.first()
    }
}

/**
 * Module names of the bottom sheets showing the menu of a post: the reels menu, also used for posts shown like
 * reels, and the simplified menu of the "≡" button of posts in the home feed.
 */
internal val SHEET_MENU_MODULES = listOf(
    "ClipsOrganicMediaItemViewMoreOptionsController",
    "SimplifiedMediaOverflowBottomSheet",
    "MediaOverflowBottomSheetHelper",
    "ClipsLongPressOverflowBottomSheet",
)

/**
 * The bottom sheet builder created right after a menu module name, like in Piko's reels menu hook.
 */
private fun MethodData.sheetMenuBuilderClass(): ClassData? {
    val instructions = instructions
    val moduleIndex = instructions.indexOfFirst { it.string in SHEET_MENU_MODULES }
    if (moduleIndex < 0) return null
    return instructions.drop(moduleIndex + 1).firstOrNull { it.opcodeEnum == Opcode.NEW_INSTANCE }?.classRef
}

/**
 * Show the bottom sheet menus of posts and reels. The home feed filters the options of its simplified menu to a few
 * allowed ones, so the download item is added to the sheet itself.
 */
val sheetMenuMethods = findMethodListDirect {
    SHEET_MENU_MODULES.flatMap { module -> findMethodWithStrings(listOf(module)) }
        .filter { it.sheetMenuBuilderClass() != null }
        .distinctBy { it.descriptor }
}

val sheetMenuBuilderClass = findClassDirect {
    sheetMenuMethods().mapNotNull { it.sheetMenuBuilderClass() }.distinctBy { it.name }.single()
}

/**
 * The method of the sheet builder that adds a simple label-and-icon row.
 *
 * 451 uses `(Context, OnClickListener, String, int, boolean)`. 452 dropped the boolean and has three
 * `(Context, OnClickListener, String, int)` overloads, so the one the sheet menus call most is the row
 * adder; the other two are convenience overloads that forward to the full multi-line method.
 */
val sheetMenuAddItemMethod = findMethodDirect {
    val builder = sheetMenuBuilderClass().name
    val candidates = findMethod {
        matcher {
            declaredClass(builder)
            returnType = "void"
        }
    }
    val simpleParameters = listOf(
        "android.content.Context",
        "android.view.View\$OnClickListener",
        "java.lang.String",
        "int",
    )
    val withBoolean = candidates.singleOrNull { it.paramTypeNames == simpleParameters + "boolean" }
    if (withBoolean != null) {
        withBoolean
    } else {
        val menuReferences = sheetMenuMethods().flatMap { method ->
            method.instructions.mapNotNull { it.methodRef }
        }
        candidates.filter { it.paramTypeNames == simpleParameters }
            .maxByOrNull { candidate -> menuReferences.count { it.descriptor == candidate.descriptor } }
            ?: error("Sheet menu add-item method not found")
    }
}

/**
 * The labels of the menu of other people's stories, built by the "ReelOptionsOverflowHelper". Like Piko, the
 * download label is added there.
 */
val storyMenuLabelsMethod = findMethodDirect {
    val matches = findMethodWithStrings(listOf("[INTERNAL] Pause Playback")) {
        returnType = "java.lang.CharSequence[]"
    }
    matches.firstOrNull { m ->
        val clazz = m.declaredClass
        clazz != null && clazz.fields.any { it.typeName == "android.app.Activity" }
    } ?: matches.single()
}

/**
 * Shows the story menu sheet with its rows, the method creating the sheet whose module is
 * "stories_mimicry_menu_bottom_sheet".
 */
val storyMenuSheetMethod = findMethodDirect {
    val sheetClasses = methodsUsingStrings("stories_mimicry_menu_bottom_sheet")
        .mapNotNull { it.declaredClassName }
        .toSet()
    sheetClasses.asSequence()
        .flatMap { cls ->
            findMethod {
                matcher {
                    returnType = "void"
                    addInvoke {
                        declaredClass(cls)
                    }
                }
            }.asSequence()
        }
        .first { method ->
            "java.util.List" in method.paramTypeNames &&
                "kotlin.jvm.functions.Function1" in method.paramTypeNames
        }
}

/**
 * A row of the story menu sheet. Instagram 451 creates it with
 * `(?, ImageUrl, ?, Integer, String title, String subtitle, String, Function0 onClick, int icon, boolean...)`,
 * and 452 adds two `Integer` values before the strings. The row class is the one the sheet builds, so its
 * constructor is resolved from the sheet method instead of pinning a parameter list that changes between
 * releases.
 */
val storyMenuRowConstructor = findMethodDirect {
    val rowClasses = storyMenuSheetMethod().instructions
        .mapNotNull { it.classRef?.name }
        .distinct()

    rowClasses.mapNotNull { className ->
        findMethod {
            matcher {
                declaredClass(className)
                this.name = "<init>"
            }
        }.firstOrNull { constructor ->
            val params = constructor.paramTypeNames
            params.getOrNull(1) == "com.instagram.common.typedurl.ImageUrl" &&
                "kotlin.jvm.functions.Function0" in params &&
                params.count { it == "java.lang.String" } >= 2
        }
    }.first()
}

/**
 * Adds the buttons below the expanded profile picture (Follow, Share profile, Copy link, QR code):
 * `(ViewGroup bar, UserSession, List actions, boolean, boolean)`, inflating a view for each action between spaces.
 */
val profilePictureActionsMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            paramTypes("android.view.ViewGroup", USER_SESSION_CLASS, "java.util.List", "boolean", "boolean")
            addInvoke {
                declaredClass("android.view.LayoutInflater")
                name = "inflate"
            }
            addInvoke {
                declaredClass("android.widget.Space")
                name = "<init>"
            }
        }
    }.single()
}

/**
 * A button below the expanded profile picture, created with `(String label, Function0 onClick, int icon, boolean)`.
 */
val profilePictureActionConstructor = findMethodDirect {
    profilePictureActionsMethod().instructions.mapNotNull { it.classRef }.distinctBy { it.name }
        .flatMap { it.methods }
        .single {
            it.isConstructor && it.paramTypeNames ==
                listOf("java.lang.String", "kotlin.jvm.functions.Function0", "int", "boolean")
        }
}

/**
 * Shows the menu of a long pressed story highlight on a profile (Send to, Copy link, Show QR code, Share to, Report),
 * built with the dialog builder of the module "HighlightsTrayDialogHelper".
 */
val highlightMenuMethod = findMethodDirect {
    findMethodWithStrings(listOf("HighlightsTrayDialogHelper")) {
        returnType = "void"
    }.single()
}

/**
 * The dialog builder the highlight menu adds its items to. 451 builds it right after the module
 * name, while 452 creates a lambda first and receives the builder from a helper, so the class is
 * resolved as the one whose `(String, View.OnClickListener)` add method the menu calls the most.
 */
val highlightMenuBuilderClass = findClassDirect {
    val builder = highlightMenuMethod().instructions
        .mapNotNull { it.methodRef }
        .filter {
            it.returnTypeName == "void" &&
                it.paramTypeNames == listOf("java.lang.String", "android.view.View\$OnClickListener")
        }
        .groupBy { it.declaredClassName }
        .maxByOrNull { it.value.size }
        ?.key
        ?: error("Highlight menu builder not found")

    findClass {
        matcher {
            className(builder)
        }
    }.single()
}

/**
 * Adds an item to the highlight menu: `(String label, View.OnClickListener)`, the one the menu calls the most, as
 * the builder has another method of this signature.
 */
val highlightMenuAddMethod = findMethodDirect {
    val builder = highlightMenuBuilderClass().name
    highlightMenuMethod().instructions.mapNotNull { it.methodRef }
        .filter {
            it.declaredClassName == builder && it.returnTypeName == "void" &&
                it.paramTypeNames == listOf("java.lang.String", "android.view.View\$OnClickListener")
        }
        .groupBy { it.descriptor }.values.maxBy { it.size }.first()
}

/**
 * The carousel position of a post, the int field of the post state read by the getter of `EditMediaInfoFragment`
 * returning the current media, like Piko's decoder:
 * `iget-object state; if-eqz; iget position, state; ...; invoke-static (List, int)Media`.
 *
 * 452 reads `List.get(position)` and converts the element separately instead of calling the static
 * `(List, int) -> Media` helper, so either tail is accepted once the state/position pattern matches.
 */
val mediaPositionField = findFieldDirect {
    fun MethodData.positionField(): FieldData? {
        val instructions = instructions.take(20)
        if (instructions.size < 10 || instructions[1].opcodeEnum != Opcode.IF_EQZ) return null
        val state = instructions[0].takeIf { it.opcodeEnum == Opcode.IGET_OBJECT }?.fieldRef ?: return null
        val position = instructions[2].takeIf { it.opcodeEnum == Opcode.IGET }?.fieldRef ?: return null
        if (position.declaredClassName != state.typeName || position.typeName != "int") return null

        val mediaName = resolveMediaClassData().name
        val staticMedia = instructions[9].takeIf { it.opcodeEnum == Opcode.INVOKE_STATIC }?.methodRef
        val hasStaticMedia = staticMedia != null &&
            staticMedia.paramTypeNames == listOf("java.util.List", "int") &&
            (staticMedia.returnTypeName == mediaName || staticMedia.returnTypeName == MEDIA_CLASS)
        val hasListGet = instructions.any { instruction ->
            instruction.opcodeEnum == Opcode.INVOKE_INTERFACE &&
                instruction.methodRef?.declaredClassName == "java.util.List" &&
                instruction.methodRef?.name == "get" &&
                instruction.methodRef?.paramTypeNames == listOf("int")
        }
        if (!hasStaticMedia && !hasListGet) return null

        return position
    }
    findMethod {
        matcher {
            declaredClass("instagram.features.creation.fragment.EditMediaInfoFragment")
            returnType = "java.lang.String"
        }
    }.mapNotNull { it.positionField() }.distinctBy { it.descriptor }.single()
}

private const val VIDEO_VERSION_CLASS = "com.instagram.api.schemas.VideoVersionIntf"

/**
 * The getter of a value of a video version, called right after its key in the method mapping a video version to
 * JSON, like Piko's video data decoder.
 */
private fun DexKitBridge.videoVersionGetter(key: String): MethodData {
    val mapper = findMethodWithStrings(listOf("fallback", "height", "type", "url", "url_expiration_timestamp_us", "width")) {
        returnType = "java.util.Map"
        paramTypes(VIDEO_VERSION_CLASS)
    }.single { it.isStatic }
    val instructions = mapper.instructions
    val keyIndex = instructions.indexOfFirst { it.string == key }
    return instructions[keyIndex + 1].methodRef!!.also {
        require(it.declaredClassName == VIDEO_VERSION_CLASS && it.paramTypeNames.isEmpty())
    }
}

val videoVersionWidthGetter = findMethodDirect { videoVersionGetter("width") }

val videoVersionHeightGetter = findMethodDirect { videoVersionGetter("height") }

/**
 * Builds the dialog of Instagram's dialog builder, the native dialog Piko shows its download options in.
 */
val igDialogBuildMethod = findMethodDirect {
    findMethodWithStrings(listOf("DialogBuilder - Activity is finishing")) {
        returnType = "android.app.Dialog"
    }.single()
}

/**
 * Shows a dialog of React Native with the dialog builder, the calls of its options name the builder methods.
 */
private fun DexKitBridge.igDialogHelperMethod() = findMethod {
    matcher {
        declaredClass("com.instagram.react.modules.base.IgReactDialogModule")
        name = "showDialogHelper"
    }
}.single()

/**
 * The builder method called after the option [key] is read.
 */
private fun DexKitBridge.igDialogOptionMethod(key: String): MethodData {
    val builder = igDialogBuildMethod().declaredClassName
    val instructions = igDialogHelperMethod().instructions
    val keyIndex = instructions.indexOfFirst { it.string == key }
    require(keyIndex >= 0) { "$key not found" }
    return instructions.drop(keyIndex + 1).first {
        it.opcodeEnum == Opcode.INVOKE_VIRTUAL && it.methodRef?.declaredClassName == builder
    }.methodRef!!
}

val igDialogCancelableMethod = findMethodDirect { igDialogOptionMethod("IS_CANCELABLE") }

val igDialogCanceledOnTouchOutsideMethod = findMethodDirect { igDialogOptionMethod("CANCELED_ON_TOUCH_OUTSIDE") }

val igDialogNegativeButtonMethod = findMethodDirect { igDialogOptionMethod("NEGATIVE_BUTTON_TEXT") }

/**
 * The title of the dialog builder, the first builder field set by the React Native dialog.
 */
val igDialogTitleField = findFieldDirect {
    val builder = igDialogBuildMethod().declaredClassName
    igDialogHelperMethod().instructions.first {
        it.opcodeEnum == Opcode.IPUT_OBJECT && it.fieldRef?.declaredClassName == builder
    }.fieldRef!!
}

/**
 * The flag rounding the bottom corners of the menu of a dialog. The builder rounds the last menu row even when
 * buttons follow it, so like Piko it is cleared. It is set right after the flag of the top corners:
 * `const/4 v, 1; iput-boolean v, adapter, top; iput-boolean v, adapter, bottom`.
 */
val igDialogMenuBottomCornersField = findFieldDirect {
    val buildMethod = igDialogBuildMethod()
    buildMethod.instructions.windowed(3).single { (constant, top, bottom) ->
        val topField = top.fieldRef
        val bottomField = bottom.fieldRef
        constant.opcodeEnum == Opcode.CONST_4 && constant.literal == 1L &&
            top.opcodeEnum == Opcode.IPUT_BOOLEAN && bottom.opcodeEnum == Opcode.IPUT_BOOLEAN &&
            topField != null && bottomField != null &&
            top.registerCount == 2 && bottom.registerCount == 2 &&
            top.register(0) == constant.register(0) && bottom.register(0) == top.register(0) &&
            bottom.register(1) == top.register(1) &&
            topField.declaredClassName == bottomField.declaredClassName &&
            topField.declaredClassName != buildMethod.declaredClassName && topField.name != bottomField.name
    }[2].fieldRef!!
}
