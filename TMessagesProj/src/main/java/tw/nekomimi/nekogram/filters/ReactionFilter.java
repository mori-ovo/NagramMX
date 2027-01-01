package tw.nekomimi.nekogram.filters;

import android.text.TextUtils;
import android.util.SparseBooleanArray;

import androidx.core.util.Consumer;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.helpers.AyuFilter;
import xyz.nextalone.nagram.NaConfig;

public class ReactionFilter {

    public record ReactionCountResult(ArrayList<TLRPC.ReactionCount> counts, int totalCount, boolean hasReactionsFromOtherUsers) {
    }

    public static boolean shouldFilter(int currentAccount, TLRPC.Message message) {
        return message != null && shouldFilter(currentAccount, MessageObject.getDialogId(message));
    }

    public static boolean shouldFilter(int currentAccount, long dialogId) {
        if (NaConfig.INSTANCE.getHideReactions().Bool()) {
            return true;
        }
        if (!NekoConfig.ignoreBlocked.Bool() || dialogId >= 0L) {
            return false;
        }
        int account = currentAccount >= 0 ? currentAccount : UserConfig.selectedAccount;
        return ChatObject.isMegagroup(MessagesController.getInstance(account).getChat(-dialogId));
    }

    public static boolean isBlockedPeer(int currentAccount, long dialogId, long peerId) {
        if (NaConfig.INSTANCE.getHideReactions().Bool()) {
            return true;
        }
        if (!shouldFilter(currentAccount, dialogId) || peerId == 0L) {
            return false;
        }
        int account = currentAccount >= 0 ? currentAccount : UserConfig.selectedAccount;
        if (MessagesController.getInstance(account).blockePeers.indexOfKey(peerId) >= 0) {
            return true;
        }
        if (peerId > 0L) {
            return AyuFilter.isCustomFilteredPeer(peerId);
        }
        return AyuFilter.isBlockedChannel(peerId);
    }

    public static boolean hasUnreadReactions(int currentAccount, TLRPC.Message message) {
        return message != null && hasUnreadReactions(currentAccount, MessageObject.getDialogId(message), message.reactions);
    }

    public static boolean hasUnreadReactions(int currentAccount, long dialogId, TLRPC.TL_messageReactions reactions) {
        if (NaConfig.INSTANCE.getHideReactions().Bool()) {
            return false;
        }
        if (reactions == null || reactions.recent_reactions == null) {
            return false;
        }
        if (!shouldFilter(currentAccount, dialogId)) {
            for (int i = 0; i < reactions.recent_reactions.size(); i++) {
                TLRPC.MessagePeerReaction reaction = reactions.recent_reactions.get(i);
                if (reaction != null && reaction.unread) {
                    return true;
                }
            }
            return false;
        }
        for (int i = 0; i < reactions.recent_reactions.size(); i++) {
            TLRPC.MessagePeerReaction reaction = reactions.recent_reactions.get(i);
            if (reaction != null && reaction.unread && !isBlockedPeer(currentAccount, dialogId, MessageObject.getPeerId(reaction.peer_id))) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasReactions(int currentAccount, TLRPC.Message message) {
        return message != null && hasReactions(currentAccount, MessageObject.getDialogId(message), message.reactions);
    }

    public static boolean hasReactions(int currentAccount, long dialogId, TLRPC.TL_messageReactions reactions) {
        if (NaConfig.INSTANCE.getHideReactions().Bool()) {
            return false;
        }
        if (reactions == null || reactions.results == null) {
            return false;
        }
        if (!shouldFilter(currentAccount, dialogId)) {
            return !reactions.results.isEmpty();
        }
        for (int i = 0; i < reactions.results.size(); i++) {
            if (getFilteredReactionCount(currentAccount, dialogId, reactions, reactions.results.get(i)) > 0) {
                return true;
            }
        }
        return false;
    }

    public static TLRPC.MessagePeerReaction getFirstReaction(int currentAccount, long dialogId, TLRPC.TL_messageReactions reactions) {
        if (NaConfig.INSTANCE.getHideReactions().Bool()) {
            return null;
        }
        if (reactions == null || reactions.recent_reactions == null || reactions.recent_reactions.isEmpty()) {
            return null;
        }
        if (!shouldFilter(currentAccount, dialogId)) {
            return reactions.recent_reactions.get(0);
        }
        for (int i = 0; i < reactions.recent_reactions.size(); i++) {
            TLRPC.MessagePeerReaction reaction = reactions.recent_reactions.get(i);
            if (reaction != null && !isBlockedPeer(currentAccount, dialogId, MessageObject.getPeerId(reaction.peer_id))) {
                return reaction;
            }
        }
        return null;
    }

    public static ArrayList<TLRPC.ReactionCount> getReactionCounts(int currentAccount, long dialogId, TLRPC.TL_messageReactions reactions) {
        if (NaConfig.INSTANCE.getHideReactions().Bool() || reactions == null || reactions.results == null) {
            return new ArrayList<>();
        }
        if (!shouldFilter(currentAccount, dialogId)) {
            return reactions.results;
        }
        boolean changed = false;
        ArrayList<TLRPC.ReactionCount> visible = new ArrayList<>(reactions.results.size());
        for (int i = 0; i < reactions.results.size(); i++) {
            TLRPC.ReactionCount reactionCount = reactions.results.get(i);
            int visibleCount = getFilteredReactionCount(currentAccount, dialogId, reactions, reactionCount);
            if (visibleCount <= 0 && (reactionCount == null || !reactionCount.chosen)) {
                changed = true;
                continue;
            }
            if (reactionCount != null && visibleCount == reactionCount.count) {
                visible.add(reactionCount);
            } else {
                changed = true;
                visible.add(copyReactionCountWithCount(reactionCount, visibleCount));
            }
        }
        return changed ? visible : reactions.results;
    }

    public static int getReactionCount(int currentAccount, long dialogId, TLRPC.TL_messageReactions reactions, TLRPC.ReactionCount reactionCount) {
        if (reactionCount == null || NaConfig.INSTANCE.getHideReactions().Bool()) {
            return 0;
        }
        if (!shouldFilter(currentAccount, dialogId)) {
            return reactionCount.count;
        }
        return getFilteredReactionCount(currentAccount, dialogId, reactions, reactionCount);
    }

    private static int getFilteredReactionCount(int currentAccount, long dialogId, TLRPC.TL_messageReactions reactions, TLRPC.ReactionCount reactionCount) {
        if (reactionCount == null) {
            return 0;
        }
        int count = reactionCount.count;
        if (reactions == null || reactions.recent_reactions == null || reactions.recent_reactions.isEmpty()) {
            return count;
        }
        for (int i = 0; i < reactions.recent_reactions.size(); i++) {
            TLRPC.MessagePeerReaction reaction = reactions.recent_reactions.get(i);
            if (reaction != null && isBlockedPeer(currentAccount, dialogId, MessageObject.getPeerId(reaction.peer_id)) && reactionsEqual(reaction.reaction, reactionCount.reaction)) {
                count--;
            }
        }
        return Math.max(0, count);
    }

    private static TLRPC.ReactionCount copyReactionCountWithCount(TLRPC.ReactionCount reactionCount, int count) {
        TLRPC.TL_reactionCount copy = new TLRPC.TL_reactionCount();
        if (reactionCount == null) {
            copy.count = Math.max(0, count);
            return copy;
        }
        copy.flags = reactionCount.flags;
        copy.chosen_order = reactionCount.chosen_order;
        copy.chosen = reactionCount.chosen;
        copy.lastDrawnPosition = reactionCount.lastDrawnPosition;
        copy.reaction = reactionCount.reaction;
        copy.count = Math.max(0, count);
        return copy;
    }

    private static boolean reactionsEqual(TLRPC.Reaction reaction, TLRPC.Reaction reaction1) {
        if (reaction instanceof TLRPC.TL_reactionEmoji && reaction1 instanceof TLRPC.TL_reactionEmoji) {
            return TextUtils.equals(((TLRPC.TL_reactionEmoji) reaction).emoticon, ((TLRPC.TL_reactionEmoji) reaction1).emoticon);
        }
        if (reaction instanceof TLRPC.TL_reactionCustomEmoji && reaction1 instanceof TLRPC.TL_reactionCustomEmoji) {
            return ((TLRPC.TL_reactionCustomEmoji) reaction).document_id == ((TLRPC.TL_reactionCustomEmoji) reaction1).document_id;
        }
        return reaction instanceof TLRPC.TL_reactionPaid && reaction1 instanceof TLRPC.TL_reactionPaid;
    }
}
