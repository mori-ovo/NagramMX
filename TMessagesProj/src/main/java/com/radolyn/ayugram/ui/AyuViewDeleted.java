package com.radolyn.ayugram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.radolyn.ayugram.database.entities.DeletedMessage;
import com.radolyn.ayugram.database.entities.DeletedMessageFull;
import com.radolyn.ayugram.messages.AyuMessagesController;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.List;

public class AyuViewDeleted extends BaseFragment {

    private static final int CLEAR_DELETED = 1;

    private final long dialogId;
    private final long mergeDialogId;
    private final ArrayList<DeletedEntry> items = new ArrayList<>();

    private RecyclerListView listView;
    private ListAdapter adapter;
    private TextView emptyView;

    private static final class DeletedEntry {
        final int messageId;
        final String text;
        final String meta;

        DeletedEntry(int messageId, String text, String meta) {
            this.messageId = messageId;
            this.text = text;
            this.meta = meta;
        }
    }

    public AyuViewDeleted(long dialogId, long mergeDialogId) {
        this.dialogId = dialogId;
        this.mergeDialogId = mergeDialogId;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public SimpleActionBar createSimpleActionBar(Context context) {
        simpleActionBar = super.createSimpleActionBar(context);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(getString(R.string.ViewDeleted));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == CLEAR_DELETED) {
                    confirmClearDeleted();
                }
            }
        });
        simpleActionBar.createMenu().addItem(CLEAR_DELETED, R.drawable.msg_delete);
        return simpleActionBar;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        FrameLayout root = new FrameLayout(context);
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundGray, getResourceProvider());
        fragmentView = root;

        listView = new RecyclerListView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setVerticalScrollBarEnabled(false);
        adapter = new ListAdapter(context);
        listView.setAdapter(adapter);
        root.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        emptyView = new TextView(context);
        emptyView.setText(getString(R.string.NoResult));
        emptyView.setTextSize(15);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        root.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        listView.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= items.size()) return;
            DeletedEntry entry = items.get(position);
            if (!TextUtils.isEmpty(entry.text)) {
                AndroidUtilities.addToClipboard(entry.text);
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.MessageCopied)).show();
            }
        });

        listView.setOnItemLongClickListener((view, position) -> {
            if (position < 0 || position >= items.size()) return false;
            DeletedEntry entry = items.get(position);
            ItemOptions.makeOptions(this, view)
                    .add(R.drawable.msg_copy, getString(R.string.Copy), () -> {
                        AndroidUtilities.addToClipboard(entry.text);
                        BulletinFactory.of(this).createCopyBulletin(getString(R.string.MessageCopied)).show();
                    })
                    .show();
            return true;
        });

        loadDeletedMessages();
        return fragmentView;
    }

    private void loadDeletedMessages() {
        long userId = getUserConfig().getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            List<DeletedMessageFull> saved = AyuMessagesController.getInstance().getLatestMessages(userId, dialogId, 200);
            ArrayList<DeletedEntry> loaded = new ArrayList<>();
            if (saved != null) {
                for (DeletedMessageFull full : saved) {
                    if (full == null || full.message == null) continue;
                    DeletedMessage m = full.message;
                    String text = !TextUtils.isEmpty(m.text) ? m.text : ("[" + getString(R.string.AttachMedia) + "]");
                    String sender = resolveSender(m.fromId);
                    String time = LocaleController.formatDateTime(m.date, true);
                    String meta = TextUtils.isEmpty(sender) ? (time + " · #" + m.messageId) : (sender + " · " + time + " · #" + m.messageId);
                    loaded.add(new DeletedEntry(m.messageId, text, meta));
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                items.clear();
                items.addAll(loaded);
                if (adapter != null) adapter.notifyDataSetChanged();
                if (emptyView != null) emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    private String resolveSender(long fromId) {
        if (fromId > 0) {
            TLRPC.User user = getMessagesController().getUser(fromId);
            if (user != null) return UserObject.getUserName(user);
        } else if (fromId < 0) {
            TLRPC.Chat chat = getMessagesController().getChat(-fromId);
            if (chat != null && !TextUtils.isEmpty(chat.title)) return chat.title;
        }
        return "";
    }

    private void confirmClearDeleted() {
        if (items.isEmpty() || getParentActivity() == null) return;
        new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(getString(R.string.ClearDeleted))
                .setMessage(getString(R.string.ClearDeletedAlertMessage))
                .setPositiveButton(getString(R.string.Delete), (d, w) -> {
                    AyuMessagesController.getInstance().deleteCurrent(dialogId, mergeDialogId, () -> {
                        AndroidUtilities.runOnUIThread(this::loadDeletedMessages);
                    });
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        ListAdapter(Context context) {
            this.context = context;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            TextDetailSettingsCell cell = new TextDetailSettingsCell(context);
            cell.setMultilineDetail(true);
            cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            return new RecyclerListView.Holder(cell);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            DeletedEntry entry = items.get(position);
            ((TextDetailSettingsCell) holder.itemView).setTextAndValue(entry.text, entry.meta, position < items.size() - 1);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }
}
