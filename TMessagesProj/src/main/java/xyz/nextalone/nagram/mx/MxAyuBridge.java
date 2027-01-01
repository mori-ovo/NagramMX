package xyz.nextalone.nagram.mx;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.messages.AyuMessagesController;
import com.radolyn.ayugram.messages.AyuSavePreferences;
import com.radolyn.ayugram.proprietary.AyuHistoryHook;
import com.radolyn.ayugram.proprietary.AyuMessageUtils;
import com.radolyn.ayugram.utils.LastSeenHelper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import xyz.nextalone.nagram.NaConfig;

/**
 * Thin-Hook facade isolating NagramMX's AyuGram integration from Telegram core files
 * to keep upstream NextAlone/Nagram merges minimal and conflict-free.
 */
public final class MxAyuBridge {

    private static final long PERMIT_TTL_MS = 10_000L;
    private static final ConcurrentHashMap<Long, ConcurrentHashMap<Integer, Long>> PERMITTED_DELETES = new ConcurrentHashMap<>();

    private MxAyuBridge() {
    }

    public static boolean shouldKeepDisappearingMedia() {
        return NaConfig.INSTANCE.getKeepDisappearingMedia().Bool()
                || NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool();
    }

    public static boolean shouldBlockDialogClear(int onlyHistory) {
        return onlyHistory == 3 && NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool();
    }

    public static boolean shouldKeepDeletedMedia(int accountId, long dialogId) {
        if (!NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool()) {
            return false;
        }
        try {
            return AyuMessageUtils.shouldSaveMedia(accountId, dialogId);
        } catch (Throwable t) {
            FileLog.e(t);
            return false;
        }
    }

    public static void permitDelete(long dialogId, Collection<Integer> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return;
        }
        long expiresAt = System.currentTimeMillis() + PERMIT_TTL_MS;
        ConcurrentHashMap<Integer, Long> map = PERMITTED_DELETES.computeIfAbsent(dialogId, k -> new ConcurrentHashMap<>());
        for (Integer id : messageIds) {
            if (id != null) {
                map.put(id, expiresAt);
            }
        }
    }

    public static boolean isDeletePermitted(long dialogId, int messageId) {
        ConcurrentHashMap<Integer, Long> map = PERMITTED_DELETES.get(dialogId);
        if (map == null) {
            return false;
        }
        Long expiresAt = map.get(messageId);
        if (expiresAt == null) {
            return false;
        }
        if (expiresAt < System.currentTimeMillis()) {
            map.remove(messageId, expiresAt);
            return false;
        }
        return true;
    }

    public static boolean consumeDeletePermitted(long dialogId, int messageId) {
        return isDeletePermitted(dialogId, messageId);
    }

    public static void clearPermittedDeletes() {
        PERMITTED_DELETES.clear();
    }

    /**
     * Handles user-initiated deletion of messages that already live only in AyuGram's local DB.
     *
     * @return number of messages removed from AyuGram's deleted DB
     */
    public static int handlePermittedAyuDeletes(int accountId, long dialogId, ArrayList<Integer> messages) {
        if (!NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool() || messages == null || messages.isEmpty()) {
            return 0;
        }
        try {
            ArrayList<Integer> permitted = new ArrayList<>();
            for (int i = 0; i < messages.size(); i++) {
                Integer msgId = messages.get(i);
                if (msgId != null && isDeletePermitted(dialogId, msgId)) {
                    permitted.add(msgId);
                }
            }
            if (permitted.isEmpty()) {
                return 0;
            }
            long userId = UserConfig.getInstance(accountId).getClientUserId();
            AyuMessagesController controller = AyuMessagesController.getInstance();
            List<Integer> existingIds = controller.getExistingMessageIds(userId, dialogId, permitted);
            if (existingIds != null && !existingIds.isEmpty()) {
                ArrayList<Integer> idsToRemove = new ArrayList<>(existingIds);
                Utilities.globalQueue.postRunnable(() -> {
                    try {
                        controller.deleteMessages(userId, dialogId, idsToRemove);
                    } catch (Throwable t) {
                        FileLog.e(t);
                    }
                });
                for (Integer id : idsToRemove) {
                    consumeDeletePermitted(dialogId, id);
                }
                return idsToRemove.size();
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        return 0;
    }

    private static void bindPersistedAttachPath(int accountId, MessageObject messageObject, File savedFile) {
        if (messageObject == null || messageObject.messageOwner == null || savedFile == null || !savedFile.exists() || savedFile.length() == 0) {
            return;
        }
        String path = savedFile.getAbsolutePath();
        messageObject.messageOwner.attachPath = path;
        messageObject.attachPathExists = true;
        long dialogId = messageObject.getDialogId();
        int msgId = messageObject.getId();
        if (msgId != 0) {
            MessagesStorage.getInstance(accountId).updateMessageAttachPath(dialogId, msgId, path);
        }
    }

    public static File resolveOrSaveSecretVideo(int accountId, MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null) {
            return null;
        }
        try {
            if (!android.text.TextUtils.isEmpty(messageObject.messageOwner.attachPath)) {
                File attach = new File(messageObject.messageOwner.attachPath);
                if (attach.exists() && attach.length() > 0) {
                    messageObject.attachPathExists = true;
                    return attach;
                }
            }
            TLRPC.Document document = messageObject.getDocument();
            FileLoader loader = FileLoader.getInstance(accountId);
            File file = (document != null && messageObject.isLivePhoto())
                    ? loader.getPathToAttach(document, null, true)
                    : loader.getPathToMessage(messageObject.messageOwner);
            String baseName = file != null ? file.getName() : null;
            File existing = AyuMessageUtils.findSavedSecretMedia(baseName, messageObject);
            if (existing != null && existing.exists() && existing.length() > 0) {
                bindPersistedAttachPath(accountId, messageObject, existing);
                return existing;
            }
            if (!shouldKeepDisappearingMedia() || file == null) {
                return null;
            }
            File saved = null;
            File encryptedFile = new File(file.getAbsolutePath() + ".enc");
            if (encryptedFile.exists() && encryptedFile.length() > 0) {
                saved = AyuMessageUtils.decryptAndSaveMedia(file.getName(), encryptedFile, messageObject);
            } else if (file.exists() && file.length() > 0) {
                saved = AyuMessageUtils.copyAndSaveSecretMedia(file.getName(), file, messageObject);
            }
            if (saved != null && saved.exists() && saved.length() > 0) {
                bindPersistedAttachPath(accountId, messageObject, saved);
                onDisappearingMediaExpiring(accountId, messageObject.getDialogId(), messageObject.messageOwner);
                return saved;
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        return null;
    }

    public static File resolveOrSaveSecretPhoto(int accountId, TLRPC.PhotoSize sizeFull, MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null) {
            return null;
        }
        try {
            if (!android.text.TextUtils.isEmpty(messageObject.messageOwner.attachPath)) {
                File attach = new File(messageObject.messageOwner.attachPath);
                if (attach.exists() && attach.length() > 0) {
                    messageObject.attachPathExists = true;
                    return attach;
                }
            }
            File photoFile = sizeFull != null ? FileLoader.getInstance(accountId).getPathToAttach(sizeFull, true) : null;
            String baseName = photoFile != null ? photoFile.getName() : null;
            File existing = AyuMessageUtils.findSavedSecretMedia(baseName, messageObject);
            if (existing != null && existing.exists() && existing.length() > 0) {
                bindPersistedAttachPath(accountId, messageObject, existing);
                return existing;
            }
            if (!shouldKeepDisappearingMedia() || photoFile == null) {
                return null;
            }
            File saved = null;
            File encryptedPhotoFile = new File(photoFile.getAbsolutePath() + ".enc");
            if (encryptedPhotoFile.exists() && encryptedPhotoFile.length() > 0) {
                saved = AyuMessageUtils.decryptAndSaveMedia(photoFile.getName(), encryptedPhotoFile, messageObject);
            } else if (photoFile.exists() && photoFile.length() > 0) {
                saved = AyuMessageUtils.copyAndSaveSecretMedia(photoFile.getName(), photoFile, messageObject);
            }
            if (saved != null && saved.exists() && saved.length() > 0) {
                bindPersistedAttachPath(accountId, messageObject, saved);
                onDisappearingMediaExpiring(accountId, messageObject.getDialogId(), messageObject.messageOwner);
                return saved;
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        return null;
    }

    public static File decryptAndSaveSecretMedia(String fileName, File encryptedFile, MessageObject messageObject) {
        if (!shouldKeepDisappearingMedia() || encryptedFile == null || !encryptedFile.exists()) {
            return null;
        }
        try {
            return AyuMessageUtils.decryptAndSaveMedia(fileName, encryptedFile, messageObject);
        } catch (Throwable t) {
            FileLog.e(t);
            return null;
        }
    }

    public static File decryptAndSaveSecretPhoto(int accountId, TLRPC.PhotoSize sizeFull, MessageObject messageObject) {
        return resolveOrSaveSecretPhoto(accountId, sizeFull, messageObject);
    }

    public static boolean isExpiredDisappearingMedia(TLRPC.Message message) {
        if (message == null || message.media == null) {
            return false;
        }
        TLRPC.MessageMedia media = message.media;
        if (media instanceof TLRPC.TL_messageMediaEmpty) {
            return true;
        }
        if (media.ttl_seconds != 0) {
            if (media instanceof TLRPC.TL_messageMediaPhoto) {
                return media.photo == null || media.photo instanceof TLRPC.TL_photoEmpty;
            }
            if (media instanceof TLRPC.TL_messageMediaDocument) {
                return media.document == null || media.document instanceof TLRPC.TL_documentEmpty;
            }
        }
        return false;
    }

    private static boolean hasRealDisappearingMedia(TLRPC.Message message) {
        if (message == null || message.media == null) {
            return false;
        }
        TLRPC.MessageMedia media = message.media;
        boolean hasTtl = media.ttl_seconds != 0 || message.ttl > 0;
        if (!hasTtl) {
            return false;
        }
        if (media instanceof TLRPC.TL_messageMediaPhoto) {
            return media.photo != null && !(media.photo instanceof TLRPC.TL_photoEmpty);
        }
        if (media instanceof TLRPC.TL_messageMediaDocument) {
            return media.document != null && !(media.document instanceof TLRPC.TL_documentEmpty);
        }
        return false;
    }

    /**
     * Preserves local disappearing media & attachPath when Telegram's server sends an expired
     * TL_photoEmpty / TL_documentEmpty update or history refresh.
     *
     * @return true if expired incoming media was replaced with the preserved local copy
     */
    public static boolean preserveDisappearingMediaIfExpired(TLRPC.Message oldMessage, TLRPC.Message incomingMessage) {
        if (oldMessage == null || incomingMessage == null) {
            return false;
        }
        boolean preservedAttach = false;
        if (android.text.TextUtils.isEmpty(incomingMessage.attachPath) && !android.text.TextUtils.isEmpty(oldMessage.attachPath)) {
            incomingMessage.attachPath = oldMessage.attachPath;
            preservedAttach = true;
        }
        if (hasRealDisappearingMedia(oldMessage) && isExpiredDisappearingMedia(incomingMessage)) {
            incomingMessage.media = oldMessage.media;
            if (oldMessage.ttl != 0 && incomingMessage.ttl == 0) {
                incomingMessage.ttl = oldMessage.ttl;
            }
            return true;
        }
        return preservedAttach && hasRealDisappearingMedia(oldMessage);
    }

    /**
     * Triggers standard Telegram read-contents protocol so the sender's device destroys
     * the disappearing photo/video/voice normally, while preserving the local copy intact.
     */
    public static boolean triggerRemoteDisappearingDestroy(int accountId, long dialogId, TLRPC.EncryptedChat encryptedChat, MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null || messageObject.isOut()) {
            return false;
        }
        try {
            // Ensure local copy is persisted before notifying server/sender
            if (messageObject.getDocument() != null) {
                resolveOrSaveSecretVideo(accountId, messageObject);
            } else if (messageObject.photoThumbs != null && !messageObject.photoThumbs.isEmpty()) {
                TLRPC.PhotoSize sizeFull = FileLoader.getClosestPhotoSizeWithSize(messageObject.photoThumbs, AndroidUtilities.getPhotoSize());
                resolveOrSaveSecretPhoto(accountId, sizeFull, messageObject);
            }
            // Bypass Ghost Mode read-packet block for this explicit user action
            tw.nekomimi.nekogram.utils.AyuGhostUtils.setAllowReadPacket(true, 1);
            if (encryptedChat != null && messageObject.messageOwner.random_id != 0) {
                ArrayList<Long> randomIds = new ArrayList<>();
                randomIds.add(messageObject.messageOwner.random_id);
                org.telegram.messenger.SecretChatHelper.getInstance(accountId).sendMessagesReadMessage(encryptedChat, randomIds, null);
                return true;
            }
            int msgId = messageObject.getId();
            if (msgId > 0) {
                int rawTtl = messageObject.messageOwner.ttl;
                if (rawTtl <= 0 && messageObject.messageOwner.media != null) {
                    rawTtl = messageObject.messageOwner.media.ttl_seconds;
                }
                int ttl = rawTtl == 0x7FFFFFFF ? 0 : Math.max(0, rawTtl);
                // createDeleteTask = false keeps our local copy intact while sending TL_messages_readMessageContents
                org.telegram.messenger.MessagesController.getInstance(accountId).markMessageAsRead2(dialogId, msgId, null, ttl, 0, false);
                return true;
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        return false;
    }

    /**
     * Non-blocking UI-thread safe check for keeping remotely deleted messages inline in ChatActivity.
     */
    public static boolean shouldKeepDeletedInline(int accountId, long dialogId, MessageObject existing) {
        if (existing == null || !NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool()) {
            return false;
        }
        if (AyuSavePreferences.getSaveDeletedExclusion(dialogId)) {
            return false;
        }
        long fromUserId = (existing.messageOwner != null && existing.messageOwner.from_id != null)
                ? existing.messageOwner.from_id.user_id : 0L;
        if (fromUserId != 0L) {
            if (AyuSavePreferences.getSaveDeletedExclusion(fromUserId)) {
                return false;
            }
            TLRPC.User fromUser = org.telegram.messenger.MessagesController.getInstance(accountId).getUser(fromUserId);
            if (fromUser != null) {
                return !fromUser.bot || NaConfig.INSTANCE.getSaveDeletedMessageForBotUser().Bool();
            }
        }
        TLRPC.User dialogUser = org.telegram.messenger.MessagesController.getInstance(accountId).getUser(Math.abs(dialogId));
        if (dialogUser == null) {
            return true;
        }
        return !dialogUser.bot || NaConfig.INSTANCE.getSaveDeletedMessageForBot().Bool();
    }

    public static void onDisappearingMediaExpiring(int accountId, long dialogId, TLRPC.Message message) {
        if (message == null || (!shouldKeepDisappearingMedia() && !NaConfig.INSTANCE.getEnableSaveEditsHistory().Bool())) {
            return;
        }
        try {
            message.dialog_id = dialogId;
            AyuSavePreferences prefs = new AyuSavePreferences(message, accountId);
            prefs.setDialogId(dialogId);
            AyuMessagesController.getInstance().onMessageEditedForce(prefs);
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    public static void onMessagesDeleted(int accountId, MessagesStorage storage, long dialogId, ArrayList<Integer> messageIds) {
        if (!NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool() || storage == null || messageIds == null || messageIds.isEmpty()) {
            return;
        }
        try {
            ArrayList<TLRPC.Message> snapshots = new ArrayList<>();
            ArrayList<Integer> savedIds = new ArrayList<>();
            for (int i = 0; i < messageIds.size(); i++) {
                Integer msgIdObj = messageIds.get(i);
                if (msgIdObj == null || msgIdObj == 0) continue;
                int msgId = msgIdObj;
                if (consumeDeletePermitted(dialogId, msgId)) {
                    continue;
                }
                // Must read synchronously on storageQueue without CountDownLatch self-deadlock
                TLRPC.Message msg = storage.getMessageInternal(dialogId, msgId);
                if (msg != null) {
                    msg.dialog_id = dialogId;
                    snapshots.add(msg);
                    savedIds.add(msgId);
                }
            }
            if (!snapshots.isEmpty()) {
                Utilities.globalQueue.postRunnable(() -> {
                    try {
                        AyuMessagesController controller = AyuMessagesController.getInstance();
                        for (int i = 0; i < snapshots.size(); i++) {
                            TLRPC.Message msg = snapshots.get(i);
                            AyuSavePreferences prefs = new AyuSavePreferences(msg, accountId);
                            prefs.setDialogId(dialogId);
                            controller.onMessageDeleted(prefs, false);
                        }
                        AndroidUtilities.runOnUIThread(() ->
                                NotificationCenter.getInstance(accountId).postNotificationName(AyuConstants.MESSAGES_DELETED_NOTIFICATION, dialogId, savedIds)
                        );
                    } catch (Throwable t) {
                        FileLog.e(t);
                    }
                });
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    public static void onMessageEdited(int accountId, TLRPC.Message oldMessage, TLRPC.Message newMessage) {
        if (!NaConfig.INSTANCE.getEnableSaveEditsHistory().Bool() || oldMessage == null || newMessage == null) {
            return;
        }
        try {
            AyuSavePreferences prefs = new AyuSavePreferences(oldMessage, accountId);
            AyuMessagesController.getInstance().onMessageEdited(prefs, newMessage);
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    public static boolean hasEditHistory(int accountId, long dialogId, int messageId) {
        if (!NaConfig.INSTANCE.getEnableSaveEditsHistory().Bool() || messageId <= 0) {
            return false;
        }
        try {
            long userId = UserConfig.getInstance(accountId).getClientUserId();
            return AyuMessagesController.getInstance().hasAnyRevisions(userId, dialogId, messageId);
        } catch (Throwable t) {
            FileLog.e(t);
            return false;
        }
    }

    public static void saveLastSeen(long userId, int date) {
        if (!NaConfig.INSTANCE.getSaveLocalLastSeen().Bool()) {
            return;
        }
        try {
            LastSeenHelper.saveLastSeen(userId, date);
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    public static void clearAllAyuData(Runnable onDone) {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                AyuMessagesController.getInstance().clean();
            } catch (Throwable t) {
                FileLog.e(t);
            }
            if (onDone != null) {
                AndroidUtilities.runOnUIThread(onDone);
            }
        });
    }

    public static void hookHistoryAsync(int currentAccount, int startId, int endId, long dialogId, int limit, long topicId, int loadType, boolean isChannelComment, long threadMessageId, boolean isTopic) {
        if (!NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool()) {
            return;
        }
        try {
            AyuHistoryHook.doHookAsync(currentAccount, startId, endId, dialogId, limit, topicId, loadType, isChannelComment, threadMessageId, isTopic);
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }
}
