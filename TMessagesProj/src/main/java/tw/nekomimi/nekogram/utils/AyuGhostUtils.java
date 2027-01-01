package tw.nekomimi.nekogram.utils;

import com.radolyn.ayugram.utils.AyuGhostPreferences;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import tw.nekomimi.nekogram.NekoConfig;

public class AyuGhostUtils {
    private static class AyuStateVariable {
        private final Object sync = new Object();
        public boolean val;
        public int resetAfter;

        public boolean process() {
            synchronized (sync) {
                if (resetAfter == -1) {
                    return val;
                }

                resetAfter -= 1;
                boolean currentVal = val;

                if (resetAfter == 0) {
                    val = false;
                }

                return currentVal;
            }
        }
    }

    private static final AyuStateVariable allowReadPacket = new AyuStateVariable();

    public static void setAllowReadPacket(boolean val, int resetAfter) {
        allowReadPacket.val = val;
        allowReadPacket.resetAfter = resetAfter;
    }

    public static boolean getAllowReadPacket() {
        return NekoConfig.sendReadMessagePackets || allowReadPacket.process();
    }

    public static Long getDialogId(TLRPC.InputPeer peer) {
        if (peer == null) {
            return 0L;
        }
        long dialogId;
        if (peer.chat_id != 0) {
            dialogId = -peer.chat_id;
        } else if (peer.channel_id != 0) {
            dialogId = -peer.channel_id;
        } else {
            dialogId = peer.user_id;
        }

        return dialogId;
    }

    public static Long getDialogId(TLRPC.InputChannel peer) {
        if (peer == null) {
            return 0L;
        }
        return -peer.channel_id;
    }

    // region NagramMX: Per-chat Ghost Mode exclusions
    public static boolean isTypingExcluded(TLObject object) {
        if (object instanceof TLRPC.TL_messages_setTyping) {
            TLRPC.InputPeer peer = ((TLRPC.TL_messages_setTyping) object).peer;
            return peer != null && AyuGhostPreferences.getGhostModeTypingExclusion(getDialogId(peer));
        }
        if (object instanceof TLRPC.TL_messages_setEncryptedTyping) {
            TLRPC.TL_inputEncryptedChat peer = ((TLRPC.TL_messages_setEncryptedTyping) object).peer;
            return peer != null && AyuGhostPreferences.getGhostModeTypingExclusion(peer.chat_id);
        }
        return false;
    }

    public static boolean isReadExcluded(TLObject object) {
        if (object instanceof TLRPC.TL_messages_readHistory) {
            TLRPC.InputPeer peer = ((TLRPC.TL_messages_readHistory) object).peer;
            return peer != null && AyuGhostPreferences.getGhostModeReadExclusion(getDialogId(peer));
        }
        if (object instanceof TLRPC.TL_channels_readHistory) {
            TLRPC.InputChannel channel = ((TLRPC.TL_channels_readHistory) object).channel;
            return channel != null && AyuGhostPreferences.getGhostModeReadExclusion(getDialogId(channel));
        }
        if (object instanceof TLRPC.TL_channels_readMessageContents) {
            TLRPC.InputChannel channel = ((TLRPC.TL_channels_readMessageContents) object).channel;
            return channel != null && AyuGhostPreferences.getGhostModeReadExclusion(getDialogId(channel));
        }
        return false;
    }
    // endregion NagramMX
}