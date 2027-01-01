package tw.nekomimi.nekogram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;

import xyz.nextalone.nagram.helper.BookmarksHelper;

public class BookmarksActivity extends BaseFragment {

    private static final int CLEAR_DIALOG_BOOKMARKS = 1;

    private final long dialogId;
    private final ArrayList<BookmarkEntry> items = new ArrayList<>();
    private RecyclerListView listView;
    private ListAdapter adapter;
    private TextView emptyView;

    private static final class BookmarkEntry {
        final int messageId;
        final String title;
        final String subtitle;

        BookmarkEntry(int messageId, String title, String subtitle) {
            this.messageId = messageId;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    public BookmarksActivity(long dialogId) {
        this.dialogId = dialogId;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public SimpleActionBar createSimpleActionBar(Context context) {
        simpleActionBar = super.createSimpleActionBar(context);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(getDialogTitle());
        simpleActionBar.setSubtitle(getString(R.string.BookmarksManager));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == CLEAR_DIALOG_BOOKMARKS) {
                    confirmClearDialogBookmarks();
                }
            }
        });
        simpleActionBar.createMenu().addItem(CLEAR_DIALOG_BOOKMARKS, R.drawable.msg_delete);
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
        emptyView.setText(getString(R.string.NoBookmarks));
        emptyView.setTextSize(15);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        root.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        listView.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= items.size()) return;
            openMessageInChat(items.get(position).messageId);
        });

        listView.setOnItemLongClickListener((view, position) -> {
            if (position < 0 || position >= items.size()) return false;
            BookmarkEntry entry = items.get(position);
            ItemOptions options = ItemOptions.makeOptions(this, view);
            options.add(R.drawable.msg_message, getString(R.string.ShowInChat), () -> openMessageInChat(entry.messageId));
            if (!TextUtils.isEmpty(entry.title)) {
                options.add(R.drawable.msg_copy, getString(R.string.Copy), () -> {
                    AndroidUtilities.addToClipboard(entry.title);
                    BulletinFactory.of(this).createCopyBulletin(getString(R.string.MessageCopied)).show();
                });
            }
            options.add(R.drawable.msg_delete, getString(R.string.RemoveBookmark), true, () -> {
                BookmarksHelper.removeBookmark(currentAccount, dialogId, entry.messageId);
                loadBookmarks();
            });
            options.show();
            return true;
        });

        loadBookmarks();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        loadBookmarks();
    }

    private String getDialogTitle() {
        if (DialogObject.isUserDialog(dialogId)) {
            TLRPC.User user = getMessagesController().getUser(dialogId);
            if (user != null) {
                return UserObject.isUserSelf(user) ? getString(R.string.SavedMessages) : UserObject.getUserName(user);
            }
        } else {
            TLRPC.Chat chat = getMessagesController().getChat(-dialogId);
            if (chat != null && !TextUtils.isEmpty(chat.title)) {
                return chat.title;
            }
        }
        return getString(R.string.BookmarksManager);
    }

    private void loadBookmarks() {
        int[] ids = BookmarksHelper.getBookmarkedMessageIds(currentAccount, dialogId);
        if (ids.length == 0) {
            items.clear();
            updateUi();
            return;
        }
        getMessagesStorage().getStorageQueue().postRunnable(() -> {
            ArrayList<BookmarkEntry> loaded = new ArrayList<>(ids.length);
            for (int i = ids.length - 1; i >= 0; i--) {
                int msgId = ids[i];
                // Must use getMessageInternal while already running on storageQueue
                TLRPC.Message msg = getMessagesStorage().getMessageInternal(dialogId, msgId);
                String preview;
                String meta;
                if (msg != null) {
                    MessageObject obj = new MessageObject(currentAccount, msg, false, false);
                    CharSequence text = !TextUtils.isEmpty(obj.caption) ? obj.caption : obj.messageText;
                    preview = !TextUtils.isEmpty(text) ? text.toString() : ("#" + msgId);
                    meta = LocaleController.formatDateTime(msg.date, true) + " · #" + msgId;
                } else {
                    preview = "#" + msgId;
                    meta = getString(R.string.DeletedMessage) + " · #" + msgId;
                }
                loaded.add(new BookmarkEntry(msgId, preview, meta));
            }
            AndroidUtilities.runOnUIThread(() -> {
                items.clear();
                items.addAll(loaded);
                updateUi();
            });
        });
    }

    private void updateUi() {
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        if (emptyView != null) {
            emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private void openMessageInChat(int messageId) {
        Bundle args = new Bundle();
        if (DialogObject.isUserDialog(dialogId)) {
            args.putLong("user_id", dialogId);
        } else {
            args.putLong("chat_id", -dialogId);
        }
        args.putInt("message_id", messageId);
        presentFragment(new ChatActivity(args));
    }

    private void confirmClearDialogBookmarks() {
        if (items.isEmpty() || getParentActivity() == null) {
            return;
        }
        new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(getString(R.string.ClearAllBookmarks))
                .setMessage(getString(R.string.ClearAllBookmarks))
                .setPositiveButton(getString(R.string.Delete), (d, w) -> {
                    BookmarksHelper.clearDialogBookmarks(currentAccount, dialogId);
                    loadBookmarks();
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_delete, getString(R.string.ClearAllBookmarksNotification)).show();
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
            BookmarkEntry entry = items.get(position);
            TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
            cell.setTextAndValue(entry.title, entry.subtitle, position < items.size() - 1);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }
}
