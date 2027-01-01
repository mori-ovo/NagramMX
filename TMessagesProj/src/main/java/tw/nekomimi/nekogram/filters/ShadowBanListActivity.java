package tw.nekomimi.nekogram.filters;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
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
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.ProfileActivity;

import java.util.ArrayList;

import tw.nekomimi.nekogram.helpers.AyuFilter;

public class ShadowBanListActivity extends BaseFragment {

    private static final int MENU_ADD = 1;
    private static final int MENU_CLEAR_ALL = 2;

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_ENTRY = 1;

    private final ArrayList<RowItem> rows = new ArrayList<>();
    private RecyclerListView listView;
    private ListAdapter adapter;
    private TextView emptyView;

    private static final class RowItem {
        final int type;
        final boolean isChannel;
        final long id;
        final String title;
        final String subtitle;

        RowItem(int type, boolean isChannel, long id, String title, String subtitle) {
            this.type = type;
            this.isChannel = isChannel;
            this.id = id;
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
        simpleActionBar.setTitle(getString(R.string.ShadowBan));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_ADD) {
                    showAddPeerDialog();
                } else if (id == MENU_CLEAR_ALL) {
                    confirmClearAll();
                }
            }
        });
        var menu = simpleActionBar.createMenu();
        menu.addItem(MENU_ADD, R.drawable.msg_add);
        menu.addItem(MENU_CLEAR_ALL, R.drawable.msg_delete);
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
        emptyView.setText(getString(R.string.NoBlockedUsers));
        emptyView.setTextSize(15);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        root.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        listView.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= rows.size()) return;
            RowItem item = rows.get(position);
            if (item.type != TYPE_ENTRY) return;
            Bundle args = new Bundle();
            if (item.isChannel) {
                args.putLong("chat_id", item.id);
            } else {
                args.putLong("user_id", item.id);
            }
            presentFragment(new ProfileActivity(args));
        });

        listView.setOnItemLongClickListener((view, position) -> {
            if (position < 0 || position >= rows.size()) return false;
            RowItem item = rows.get(position);
            if (item.type != TYPE_ENTRY) return false;
            ItemOptions.makeOptions(this, view)
                    .add(R.drawable.msg_delete, getString(R.string.UnshadowBan), true, () -> {
                        if (item.isChannel) {
                            AyuFilter.removeBlockedChannel(item.id);
                        } else {
                            AyuFilter.removeCustomFilteredPeer(item.id);
                        }
                        reloadRows();
                    })
                    .show();
            return true;
        });

        reloadRows();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        reloadRows();
    }

    private void reloadRows() {
        rows.clear();
        ArrayList<Long> users = new ArrayList<>(AyuFilter.getCustomFilteredPeers());
        ArrayList<Long> channels = new ArrayList<>(AyuFilter.getBlockedChannels());

        if (!users.isEmpty()) {
            rows.add(new RowItem(TYPE_HEADER, false, 0L, getString(R.string.BookmarksFilterUsers), null));
            for (long uid : users) {
                TLRPC.User user = getMessagesController().getUser(uid);
                String name = user != null ? UserObject.getUserName(user) : ("User #" + uid);
                String sub = (user != null && !TextUtils.isEmpty(user.username)) ? ("@" + user.username + " · " + uid) : ("ID: " + uid);
                rows.add(new RowItem(TYPE_ENTRY, false, uid, name, sub));
            }
        }
        if (!channels.isEmpty()) {
            rows.add(new RowItem(TYPE_HEADER, true, 0L, getString(R.string.FilterNameChannels), null));
            for (long cid : channels) {
                TLRPC.Chat chat = getMessagesController().getChat(cid);
                String name = (chat != null && !TextUtils.isEmpty(chat.title)) ? chat.title : ("Channel #" + cid);
                rows.add(new RowItem(TYPE_ENTRY, true, cid, name, "ID: -100" + cid));
            }
        }

        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        if (emptyView != null) {
            emptyView.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private void showAddPeerDialog() {
        Context context = getParentActivity();
        if (context == null) return;
        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setHint("User ID or -100ChannelID");
        editText.setInputType(InputType.TYPE_CLASS_TEXT);
        editText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        editText.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        FrameLayout container = new FrameLayout(context);
        container.addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 24, 8, 24, 8));

        new AlertDialog.Builder(context, getResourceProvider())
                .setTitle(getString(R.string.ShadowBan))
                .setView(container)
                .setPositiveButton(getString(R.string.Add), (d, w) -> {
                    String raw = editText.getText() != null ? editText.getText().toString().trim() : "";
                    try {
                        long id = Long.parseLong(raw);
                        if (raw.startsWith("-100")) {
                            long cid = Long.parseLong(raw.substring(4));
                            AyuFilter.addBlockedChannel(cid);
                            BulletinFactory.of(this).createSuccessBulletin(AndroidUtilities.replaceTags(getString(R.string.ShadowBanChannelAdded))).show();
                        } else if (id < 0) {
                            AyuFilter.addBlockedChannel(-id);
                            BulletinFactory.of(this).createSuccessBulletin(AndroidUtilities.replaceTags(getString(R.string.ShadowBanChannelAdded))).show();
                        } else if (id > 0) {
                            AyuFilter.addCustomFilteredPeer(id);
                            BulletinFactory.of(this).createSuccessBulletin(AndroidUtilities.replaceTags(getString(R.string.ShadowBanAdded))).show();
                        }
                        reloadRows();
                    } catch (NumberFormatException ignored) {
                    }
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    private void confirmClearAll() {
        if (rows.isEmpty() || getParentActivity() == null) return;
        new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(getString(R.string.ShadowBan))
                .setMessage(getString(R.string.ClearAll))
                .setPositiveButton(getString(R.string.Delete), (d, w) -> {
                    AyuFilter.clearCustomFilteredPeers();
                    AyuFilter.clearBlockedChannels();
                    reloadRows();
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
            return holder.getItemViewType() == TYPE_ENTRY;
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view;
            if (viewType == TYPE_HEADER) {
                HeaderCell cell = new HeaderCell(context);
                cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                view = cell;
            } else {
                TextDetailSettingsCell cell = new TextDetailSettingsCell(context);
                cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                view = cell;
            }
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            RowItem item = rows.get(position);
            if (item.type == TYPE_HEADER) {
                ((HeaderCell) holder.itemView).setText(item.title);
            } else {
                boolean divider = position + 1 < rows.size() && rows.get(position + 1).type == TYPE_ENTRY;
                ((TextDetailSettingsCell) holder.itemView).setTextAndValue(item.title, item.subtitle, divider);
            }
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }
    }
}
