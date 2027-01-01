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

import com.radolyn.ayugram.database.entities.EditedMessage;
import com.radolyn.ayugram.messages.AyuMessagesController;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.List;

public class AyuMessageHistory extends BaseFragment {

    private final long dialogId;
    private final int messageId;
    private final String currentText;
    private final int currentEditDate;
    private final ArrayList<RevisionItem> revisions = new ArrayList<>();

    private RecyclerListView listView;
    private ListAdapter adapter;
    private TextView emptyView;

    private static final class RevisionItem {
        final String text;
        final String timestamp;

        RevisionItem(String text, String timestamp) {
            this.text = text;
            this.timestamp = timestamp;
        }
    }

    public AyuMessageHistory(MessageObject messageObject) {
        this.dialogId = messageObject != null ? messageObject.getDialogId() : 0L;
        this.messageId = messageObject != null ? messageObject.getId() : 0;
        CharSequence raw = messageObject != null
                ? (!TextUtils.isEmpty(messageObject.caption) ? messageObject.caption : messageObject.messageText)
                : null;
        this.currentText = raw != null ? raw.toString() : "";
        this.currentEditDate = (messageObject != null && messageObject.messageOwner != null)
                ? (messageObject.messageOwner.edit_date != 0 ? messageObject.messageOwner.edit_date : messageObject.messageOwner.date)
                : 0;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public SimpleActionBar createSimpleActionBar(Context context) {
        simpleActionBar = super.createSimpleActionBar(context);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(getString(R.string.EditsHistoryTitle));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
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
            if (position < 0 || position >= revisions.size()) return;
            String text = revisions.get(position).text;
            if (!TextUtils.isEmpty(text)) {
                AndroidUtilities.addToClipboard(text);
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.MessageCopied)).show();
            }
        });

        loadRevisions();
        return fragmentView;
    }

    private void loadRevisions() {
        long userId = getUserConfig().getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            List<EditedMessage> saved = AyuMessagesController.getInstance().getRevisions(userId, dialogId, messageId);
            ArrayList<RevisionItem> loaded = new ArrayList<>();
            if (saved != null) {
                for (EditedMessage em : saved) {
                    String text = !TextUtils.isEmpty(em.text) ? em.text : ("[" + getString(R.string.AttachMedia) + "]");
                    int ts = em.entityCreateDate != 0 ? em.entityCreateDate : em.date;
                    loaded.add(new RevisionItem(text, LocaleController.formatDateTime(ts, true)));
                }
            }
            if (!TextUtils.isEmpty(currentText)) {
                String label = currentEditDate != 0
                        ? (LocaleController.formatDateTime(currentEditDate, true) + " (" + getString(R.string.EditedMessage) + ")")
                        : getString(R.string.EditedMessage);
                loaded.add(new RevisionItem(currentText, label));
            }
            AndroidUtilities.runOnUIThread(() -> {
                revisions.clear();
                revisions.addAll(loaded);
                if (adapter != null) adapter.notifyDataSetChanged();
                if (emptyView != null) emptyView.setVisibility(revisions.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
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
            RevisionItem item = revisions.get(position);
            ((TextDetailSettingsCell) holder.itemView).setTextAndValue(item.text, item.timestamp, position < revisions.size() - 1);
        }

        @Override
        public int getItemCount() {
            return revisions.size();
        }
    }
}
