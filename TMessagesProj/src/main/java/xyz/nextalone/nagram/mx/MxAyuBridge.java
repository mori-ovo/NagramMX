package xyz.nextalone.nagram.mx;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.messages.AyuMessagesController;
import com.radolyn.ayugram.messages.AyuSavePreferences;
import com.radolyn.ayugram.proprietary.AyuHistoryHook;
import com.radolyn.ayugram.proprietary.AyuMessageUtils;
import com.radolyn.ayugram.utils.LastSeenHelper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;

import xyz.nextalone.nagram.NaConfig;

/**
 * Thin-Hook facade isolating NagramMX's AyuGram integration from Telegram core files
 * to keep upstream NextAlone/Nagram merges minimal and conflict-free.
 */
public final class MxAyuBridge {

    private MxAyuBridge() {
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

    public static void onMessagesDeleted(int accountId, MessagesStorage storage, long dialogId, ArrayList<Integer> messageIds) {
        if (!NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool() || storage == null || messageIds == null || messageIds.isEmpty()) {
            return;
        }
        try {
            AyuMessagesController controller = AyuMessagesController.getInstance();
            ArrayList<Integer> savedIds = new ArrayList<>();
            for (int i = 0; i < messageIds.size(); i++) {
                Integer msgIdObj = messageIds.get(i);
                if (msgIdObj == null || msgIdObj <= 0) continue;
                int msgId = msgIdObj;
                TLRPC.Message msg = storage.getMessage(dialogId, msgId);
                if (msg != null) {
                    msg.dialog_id = dialogId;
                    AyuSavePreferences prefs = new AyuSavePreferences(msg, accountId);
                    prefs.setDialogId(dialogId);
                    controller.onMessageDeleted(prefs);
                    savedIds.add(msgId);
                }
            }
            if (!savedIds.isEmpty()) {
                AndroidUtilities.runOnUIThread(() ->
                        NotificationCenter.getInstance(accountId).postNotificationName(AyuConstants.MESSAGES_DELETED_NOTIFICATION, dialogId, savedIds)
                );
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
