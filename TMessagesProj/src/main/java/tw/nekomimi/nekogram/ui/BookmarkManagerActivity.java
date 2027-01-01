package tw.nekomimi.nekogram.ui;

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

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;

import tw.nekomimi.nekogram.ui.cells.BookmarksChatCell;
import xyz.nextalone.nagram.helper.BookmarksHelper;

public class BookmarkManagerActivity extends BaseFragment {

    private static final int CLEAR_ALL_BOOKMARKS = 1;

    private final ArrayList<DialogBookmarkItem> items = new ArrayList<>();
    private RecyclerListView listView;
    private ListAdapter adapter;
    private TextView emptyView;

    private static final class DialogBookmarkItem {
        final long dialogId;
        final int count;
        final TLObject peer;
        final String title;
        final String subtitle;

        DialogBookmarkItem(long dialogId, int count, TLObject peer, String title, String subtitle) {
            this.dialogId = dialogId;
            this.count = count;
            this.peer = peer;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public SimpleActionBar createSimpleActionBar(Context context) {
        simpleActionBar = super.createSimpleActionBar(context);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(getString(R.string.BookmarksManager));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == CLEAR_ALL_BOOKMARKS) {
                    confirmClearAll();
                }
            }
        });
        simpleActionBar.createMenu().addItem(CLEAR_ALL_BOOKMARKS, R.drawable.msg_delete);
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
            presentFragment(new BookmarksActivity(items.get(position).dialogId));
        });

        loadDialogs();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        loadDialogs();
    }

    private void loadDialogs() {
        items.clear();
        Map<Long, Integer> counts = BookmarksHelper.getBookmarkedDialogsCounts(currentAccount);
        for (Map.Entry<Long, Integer> entry : counts.entrySet()) {
            long dialogId = entry.getKey();
            int count = entry.getValue();
            TLObject peer = null;
            String title;
            String subtitle;
            if (DialogObject.isUserDialog(dialogId)) {
                TLRPC.User user = getMessagesController().getUser(dialogId);
                peer = user;
                if (user != null) {
                    title = UserObject.isUserSelf(user) ? getString(R.string.SavedMessages) : UserObject.getUserName(user);
                    subtitle = !TextUtils.isEmpty(user.username) ? ("@" + user.username) : String.valueOf(dialogId);
                } else {
                    title = getString(R.string.HiddenName);
                    subtitle = String.valueOf(dialogId);
                }
            } else {
                TLRPC.Chat chat = getMessagesController().getChat(-dialogId);
                peer = chat;
                if (chat != null) {
                    title = !TextUtils.isEmpty(chat.title) ? chat.title : getString(R.string.HiddenName);
                    subtitle = ChatObject.isChannelAndNotMegaGroup(chat)
                            ? getString(R.string.FilterNameChannels)
                            : getString(R.string.FilterNameGroups);
                } else {
                    title = getString(R.string.HiddenName);
                    subtitle = String.valueOf(dialogId);
                }
            }
            items.add(new DialogBookmarkItem(dialogId, count, peer, title, subtitle));
        }
        items.sort(Comparator.comparingInt((DialogBookmarkItem it) -> it.count).reversed());
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        if (emptyView != null) {
            emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private void confirmClearAll() {
        if (items.isEmpty() || getParentActivity() == null) {
            return;
        }
        new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(getString(R.string.ClearAllBookmarks))
                .setMessage(getString(R.string.ClearAllBookmarks))
                .setPositiveButton(getString(R.string.Delete), (d, w) -> {
                    BookmarksHelper.clearAllBookmarks(currentAccount);
                    loadDialogs();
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
            BookmarksChatCell cell = new BookmarksChatCell(context);
            cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            return new RecyclerListView.Holder(cell);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            DialogBookmarkItem item = items.get(position);
            ((BookmarksChatCell) holder.itemView).setData(item.peer, item.title, item.subtitle, item.count, position < items.size() - 1);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }
}
