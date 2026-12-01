package io.github.a092devs.nexfusion.extras.telegram.fingerprints

import io.github.a092devs.nexfusion.morphe.Fingerprint

object tg_userConfig_isPremiumMethod : Fingerprint(
    definingClass = "Lorg/telegram/messenger/UserConfig;",
    name = "isPremium",
    parameters = emptyList(),
    returnType = "Z",
)

object tg_messagesController_getSponsoredMessagesMethod : Fingerprint(
    definingClass = "Lorg/telegram/messenger/MessagesController;",
    name = "getSponsoredMessages",
)

object tg_messagesController_isChatNoForwardsMethod : Fingerprint(
    definingClass = "Lorg/telegram/messenger/MessagesController;",
    name = "isChatNoForwards",
    returnType = "Z",
)

object tg_chatActivity_hasSelectedNoforwardsMethod : Fingerprint(
    definingClass = "Lorg/telegram/ui/ChatActivity;",
    name = "hasSelectedNoforwardsMessage",
    returnType = "Z",
)

object tg_messageObject_canForwardMessageMethod : Fingerprint(
    definingClass = "Lorg/telegram/messenger/MessageObject;",
    name = "canForwardMessage",
    returnType = "Z",
)

object tg_storyItemHolder_allowScreenshotsMethod : Fingerprint(
    definingClass = "Lorg/telegram/ui/Stories/PeerStoriesView\$StoryItemHolder;",
    name = "allowScreenshots",
    returnType = "Z",
)

object tg_connectionsManager_sendRequestInternalMethod : Fingerprint(
    definingClass = "Lorg/telegram/tgnet/ConnectionsManager;",
    name = "sendRequestInternal",
)

object tg_fileLoadOperation_updateParamsMethod : Fingerprint(
    definingClass = "Lorg/telegram/messenger/FileLoadOperation;",
    name = "updateParams",
)

object tg_fileUploadOperation_calcTotalPartsCountMethod : Fingerprint(
    definingClass = "Lorg/telegram/messenger/FileUploadOperation;",
    name = "calcTotalPartsCount",
)

object tg_sharedConfig_isAppUpdateAvailableMethod : Fingerprint(
    definingClass = "Lorg/telegram/messenger/SharedConfig;",
    name = "isAppUpdateAvailable",
    returnType = "Z",
)
