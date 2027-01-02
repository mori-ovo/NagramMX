package xyz.nextalone.nagram.mx.proxy;

import static org.telegram.messenger.LocaleController.getString;

import android.content.ClipboardManager;
import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleActionBar;
import org.telegram.ui.ActionBar.SimpleActionBarMenu;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import tw.nekomimi.nekogram.utils.AlertUtil;

/**
 * Full-featured built-in proxy subscription & node manager (sing-box core).
 * Supports independent subscription groups, one-tap subscription update,
 * multi-protocol node import, batch real-latency speed test, and auto-select fastest node.
 */
public class MxProxyManagerActivity extends BaseFragment implements MxProxyManager.Listener {

    private static final String FILTER_ALL = "__ALL__";
    private static final String FILTER_MANUAL = "__MANUAL__";

    private static final int MENU_MORE = 1;
    private static final int MENU_ADD_SUB = 2;
    private static final int MENU_IMPORT_TEXT = 3;
    private static final int MENU_IMPORT_CLIPBOARD = 4;
    private static final int MENU_TEST_ALL = 5;
    private static final int MENU_AUTO_FASTEST = 6;

    private static final int VIEW_TYPE_SHADOW = 0;
    private static final int VIEW_TYPE_HEADER = 1;
    private static final int VIEW_TYPE_CHECK = 2;
    private static final int VIEW_TYPE_SETTING = 3;
    private static final int VIEW_TYPE_DETAIL = 4;
    private static final int VIEW_TYPE_INFO = 5;

    private RecyclerListView listView;
    private ListAdapter listAdapter;

    private String selectedGroup = FILTER_ALL;
    private String testingProgressText = null;

    private final List<MxProxyModels.MxProxySubscription> subscriptions = new ArrayList<>();
    private final List<MxProxyModels.MxProxyNode> visibleNodes = new ArrayList<>();
    private int manualNodeCount = 0;
    private int totalNodeCount = 0;

    private int rowCount;
    private int enableRow;
    private int enableInfoRow;
    private int actionsHeaderRow;
    private int addSubRow;
    private int importNodesRow;
    private int testAllRow;
    private int autoFastestRow;
    private int actionsShadowRow;

    private int subsHeaderRow;
    private int allGroupRow;
    private int manualGroupRow;
    private int subsStartRow;
    private int subsEndRow;
    private int subsShadowRow;

    private int nodesHeaderRow;
    private int nodesStartRow;
    private int nodesEndRow;
    private int emptyNodesRow;
    private int bottomShadowRow;

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public boolean onFragmentCreate() {
        MxProxyManager.getInstance().addListener(this);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        MxProxyManager.getInstance().removeListener(this);
        super.onFragmentDestroy();
    }

    @Override
    public SimpleActionBar createSimpleActionBar(Context context) {
        simpleActionBar = super.createSimpleActionBar(context);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(getString(R.string.MxProxyTitle));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        SimpleActionBarMenu menu = simpleActionBar.createMenu();
        ActionBarMenuItem more = menu.addItem(MENU_MORE, R.drawable.ic_ab_other);
        more.addSubItem(MENU_ADD_SUB, getString(R.string.MxProxyAddSubscription))
                .setOnClickListener(v -> showSubscriptionDialog(null));
        more.addSubItem(MENU_IMPORT_TEXT, getString(R.string.MxProxyImportNodes))
                .setOnClickListener(v -> showImportTextDialog());
        more.addSubItem(MENU_IMPORT_CLIPBOARD, getString(R.string.MxProxyImportClipboard))
                .setOnClickListener(v -> importFromClipboard());
        more.addSubItem(MENU_TEST_ALL, getString(R.string.MxProxyTestAll))
                .setOnClickListener(v -> runSpeedTest(false));
        more.addSubItem(MENU_AUTO_FASTEST, getString(R.string.MxProxyAutoFastest))
                .setOnClickListener(v -> runSpeedTest(true));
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
        listView.setVerticalScrollBarEnabled(false);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        root.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        listView.setOnItemClickListener((view, position) -> handleItemClick(position));
        listView.setOnItemLongClickListener((view, position) -> handleItemLongClick(position));

        reloadData();
        return fragmentView;
    }

    @Override
    public void onMxProxyStateChanged() {
        reloadData();
    }

    private void reloadData() {
        MxProxyManager mgr = MxProxyManager.getInstance();
        subscriptions.clear();
        subscriptions.addAll(mgr.getSubscriptions());

        List<MxProxyModels.MxProxyNode> all = mgr.getAllNodes();
        totalNodeCount = all.size();
        manualNodeCount = 0;
        for (MxProxyModels.MxProxyNode n : all) {
            if (n.subscriptionId == null) manualNodeCount++;
        }

        // Validate selectedGroup still exists
        if (!FILTER_ALL.equals(selectedGroup) && !FILTER_MANUAL.equals(selectedGroup)) {
            boolean found = false;
            for (MxProxyModels.MxProxySubscription s : subscriptions) {
                if (selectedGroup.equals(s.id)) {
                    found = true;
                    break;
                }
            }
            if (!found) selectedGroup = FILTER_ALL;
        }
        if (FILTER_MANUAL.equals(selectedGroup) && manualNodeCount == 0) {
            selectedGroup = FILTER_ALL;
        }

        visibleNodes.clear();
        if (FILTER_ALL.equals(selectedGroup)) {
            visibleNodes.addAll(all);
        } else if (FILTER_MANUAL.equals(selectedGroup)) {
            visibleNodes.addAll(mgr.getNodesForSubscription(null));
        } else {
            visibleNodes.addAll(mgr.getNodesForSubscription(selectedGroup));
        }

        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private void updateRows() {
        rowCount = 0;
        enableRow = rowCount++;
        enableInfoRow = rowCount++;

        actionsHeaderRow = rowCount++;
        addSubRow = rowCount++;
        importNodesRow = rowCount++;
        testAllRow = rowCount++;
        autoFastestRow = rowCount++;
        actionsShadowRow = rowCount++;

        subsHeaderRow = rowCount++;
        allGroupRow = rowCount++;
        manualGroupRow = manualNodeCount > 0 ? rowCount++ : -1;
        if (!subscriptions.isEmpty()) {
            subsStartRow = rowCount;
            rowCount += subscriptions.size();
            subsEndRow = rowCount;
        } else {
            subsStartRow = -1;
            subsEndRow = -1;
        }
        subsShadowRow = rowCount++;

        nodesHeaderRow = rowCount++;
        if (!visibleNodes.isEmpty()) {
            nodesStartRow = rowCount;
            rowCount += visibleNodes.size();
            nodesEndRow = rowCount;
            emptyNodesRow = -1;
        } else {
            nodesStartRow = -1;
            nodesEndRow = -1;
            emptyNodesRow = rowCount++;
        }
        bottomShadowRow = rowCount++;
    }

    private void handleItemClick(int position) {
        MxProxyManager mgr = MxProxyManager.getInstance();
        if (position == enableRow) {
            boolean target = !mgr.isEnabled();
            if (target && totalNodeCount == 0) {
                AlertUtil.showToast(getString(R.string.MxProxyNoNodesHint));
                return;
            }
            mgr.setEnabled(target, () -> {
                if (target && !mgr.isEnabled()) {
                    String err = mgr.getLastEngineError();
                    AlertUtil.showToast(getString(R.string.MxProxyStartFailed) + (TextUtils.isEmpty(err) ? "" : (": " + err)));
                }
            });
        } else if (position == addSubRow) {
            showSubscriptionDialog(null);
        } else if (position == importNodesRow) {
            showImportTextDialog();
        } else if (position == testAllRow) {
            runSpeedTest(false);
        } else if (position == autoFastestRow) {
            runSpeedTest(true);
        } else if (position == allGroupRow) {
            selectedGroup = FILTER_ALL;
            reloadData();
        } else if (position == manualGroupRow) {
            selectedGroup = FILTER_MANUAL;
            reloadData();
        } else if (position >= subsStartRow && position < subsEndRow) {
            MxProxyModels.MxProxySubscription sub = subscriptions.get(position - subsStartRow);
            if (sub.id.equals(selectedGroup)) {
                showSubscriptionActions(sub);
            } else {
                selectedGroup = sub.id;
                reloadData();
            }
        } else if (position >= nodesStartRow && position < nodesEndRow) {
            MxProxyModels.MxProxyNode node = visibleNodes.get(position - nodesStartRow);
            mgr.selectNode(node.id, true, () -> {
                if (mgr.isEnabled()) {
                    AlertUtil.showToast(LocaleController.formatString(R.string.MxProxySwitchedTo, node.name));
                } else {
                    String err = mgr.getLastEngineError();
                    AlertUtil.showToast(getString(R.string.MxProxyStartFailed) + (TextUtils.isEmpty(err) ? "" : (": " + err)));
                }
            });
        }
    }

    private boolean handleItemLongClick(int position) {
        if (position >= subsStartRow && position < subsEndRow) {
            showSubscriptionActions(subscriptions.get(position - subsStartRow));
            return true;
        }
        if (position >= nodesStartRow && position < nodesEndRow) {
            showNodeActions(visibleNodes.get(position - nodesStartRow));
            return true;
        }
        return false;
    }

    private void showSubscriptionActions(MxProxyModels.MxProxySubscription sub) {
        if (getParentActivity() == null) return;
        CharSequence[] items = new CharSequence[]{
                getString(R.string.MxProxyUpdateSubscription),
                getString(R.string.MxProxyEditSubscription),
                getString(R.string.CopyLink),
                getString(R.string.Delete)
        };
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
        b.setTitle(sub.name);
        b.setItems(items, (dialog, which) -> {
            if (which == 0) {
                AlertUtil.showToast(getString(R.string.MxProxyUpdating));
                MxProxyManager.getInstance().updateSubscription(sub.id, (sb, nat, err) -> {
                    if (err != null) {
                        AlertUtil.showToast(getString(R.string.MxProxyUpdateFailed) + ": " + err);
                    } else {
                        AlertUtil.showToast(LocaleController.formatString(R.string.MxProxyImportedCount, sb + nat));
                    }
                });
            } else if (which == 1) {
                showSubscriptionDialog(sub);
            } else if (which == 2) {
                AndroidUtilities.addToClipboard(sub.url);
                AlertUtil.showToast(getString(R.string.LinkCopied));
            } else if (which == 3) {
                MxProxyManager.getInstance().deleteSubscription(sub.id);
            }
        });
        showDialog(b.create());
    }

    private void showNodeActions(MxProxyModels.MxProxyNode node) {
        if (getParentActivity() == null) return;
        List<CharSequence> items = new ArrayList<>();
        items.add(getString(R.string.MxProxyTestSingle));
        boolean hasUri = !TextUtils.isEmpty(node.rawUri);
        if (hasUri) {
            items.add(getString(R.string.CopyLink));
        }
        items.add(getString(R.string.Delete));

        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
        b.setTitle(node.name);
        b.setItems(items.toArray(new CharSequence[0]), (dialog, which) -> {
            if (which == 0) {
                List<MxProxyModels.MxProxyNode> single = new ArrayList<>();
                single.add(node);
                MxProxyManager.getInstance().testNodes(single, false, new MxProxyManager.SpeedTestCallback() {
                    @Override
                    public void onNodeTested(String nodeId, int latencyMs, int doneCount, int totalCount) {
                        reloadData();
                    }

                    @Override
                    public void onAllFinished(MxProxyModels.MxProxyNode fastestNode) {
                        reloadData();
                    }
                });
            } else if (hasUri && which == 1) {
                AndroidUtilities.addToClipboard(node.rawUri);
                AlertUtil.showToast(getString(R.string.LinkCopied));
            } else {
                MxProxyManager.getInstance().deleteNode(node.id);
            }
        });
        showDialog(b.create());
    }

    private void showSubscriptionDialog(MxProxyModels.MxProxySubscription editing) {
        if (getParentActivity() == null) return;
        Context ctx = getParentActivity();
        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = AndroidUtilities.dp(20);
        container.setPadding(pad, AndroidUtilities.dp(8), pad, AndroidUtilities.dp(4));

        EditTextBoldCursor nameInput = new EditTextBoldCursor(ctx);
        nameInput.setHint(getString(R.string.MxProxySubNameHint));
        nameInput.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        nameInput.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        nameInput.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        nameInput.setSingleLine(true);
        if (editing != null && editing.name != null) nameInput.setText(editing.name);
        container.addView(nameInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 0, 0, 8));

        EditTextBoldCursor urlInput = new EditTextBoldCursor(ctx);
        urlInput.setHint(getString(R.string.MxProxySubUrlHint));
        urlInput.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        urlInput.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        urlInput.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        urlInput.setMaxLines(4);
        if (editing != null && editing.url != null) {
            urlInput.setText(editing.url);
        } else {
            String clip = readClipboard();
            if (clip != null && (clip.startsWith("http://") || clip.startsWith("https://"))) {
                urlInput.setText(clip);
            }
        }
        container.addView(urlInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx);
        builder.setTitle(editing == null ? getString(R.string.MxProxyAddSubscription) : getString(R.string.MxProxyEditSubscription));
        builder.setView(container);
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            String name = nameInput.getText() != null ? nameInput.getText().toString().trim() : "";
            String url = urlInput.getText() != null ? urlInput.getText().toString().trim() : "";
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                AlertUtil.showToast(getString(R.string.BrokenLink));
                return;
            }
            AlertUtil.showToast(getString(R.string.MxProxyUpdating));
            MxProxyManager.ImportCallback cb = (sb, nat, err) -> {
                if (err != null) {
                    AlertUtil.showToast(getString(R.string.MxProxyUpdateFailed) + ": " + err);
                } else if (sb + nat == 0) {
                    AlertUtil.showToast(getString(R.string.MxProxyNoNodesParsed));
                } else {
                    AlertUtil.showToast(LocaleController.formatString(R.string.MxProxyImportedCount, sb + nat));
                }
            };
            if (editing == null) {
                MxProxyManager.getInstance().addSubscriptionAndUpdate(name, url, cb);
            } else {
                MxProxyManager.getInstance().editSubscriptionAndUpdate(editing.id, name, url, cb);
            }
        });
        showDialog(builder.create());
    }

    private void showImportTextDialog() {
        if (getParentActivity() == null) return;
        Context ctx = getParentActivity();
        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = AndroidUtilities.dp(20);
        container.setPadding(pad, AndroidUtilities.dp(8), pad, AndroidUtilities.dp(4));

        EditTextBoldCursor input = new EditTextBoldCursor(ctx);
        input.setHint(getString(R.string.MxProxyImportHint));
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(4);
        input.setMaxLines(10);
        input.setGravity(Gravity.TOP | Gravity.START);
        container.addView(input, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx);
        builder.setTitle(getString(R.string.MxProxyImportNodes));
        builder.setView(container);
        builder.setNeutralButton(getString(R.string.MxProxyImportClipboard), (d, w) -> importFromClipboard());
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.setPositiveButton(getString(R.string.OK), (d, w) -> {
            String raw = input.getText() != null ? input.getText().toString().trim() : "";
            if (raw.isEmpty()) return;
            handleRawOrUrlImport(raw);
        });
        showDialog(builder.create());
    }

    private void importFromClipboard() {
        String clip = readClipboard();
        if (TextUtils.isEmpty(clip)) {
            AlertUtil.showToast(getString(R.string.BrokenLink));
            return;
        }
        handleRawOrUrlImport(clip);
    }

    private void handleRawOrUrlImport(String raw) {
        String trimmed = raw.trim();
        // If user pasted a single http(s) subscription URL (not t.me/proxy), treat it as a subscription
        if (!trimmed.contains("\n")
                && (trimmed.startsWith("http://") || trimmed.startsWith("https://"))
                && !MxProxyLinkParser.isTelegramNativeLink(trimmed.toLowerCase(Locale.US))) {
            AlertUtil.showToast(getString(R.string.MxProxyUpdating));
            MxProxyManager.getInstance().addSubscriptionAndUpdate("", trimmed, (sb, nat, err) -> {
                if (err != null) {
                    AlertUtil.showToast(getString(R.string.MxProxyUpdateFailed) + ": " + err);
                } else if (sb + nat == 0) {
                    AlertUtil.showToast(getString(R.string.MxProxyNoNodesParsed));
                } else {
                    AlertUtil.showToast(LocaleController.formatString(R.string.MxProxyImportedCount, sb + nat));
                }
            });
            return;
        }
        MxProxyManager.getInstance().importRawText(trimmed, (sb, nat, err) -> {
            if (err != null) {
                AlertUtil.showToast(getString(R.string.BrokenLink) + ": " + err);
            } else if (sb + nat == 0) {
                AlertUtil.showToast(getString(R.string.MxProxyNoNodesParsed));
            } else {
                AlertUtil.showToast(LocaleController.formatString(R.string.MxProxyImportedCount, sb + nat));
            }
        });
    }

    private void runSpeedTest(boolean autoSelectFastest) {
        if (visibleNodes.isEmpty()) {
            AlertUtil.showToast(getString(R.string.MxProxyNoNodesHint));
            return;
        }
        if (MxProxyManager.getInstance().isTesting()) {
            return;
        }
        List<MxProxyModels.MxProxyNode> targets = new ArrayList<>(visibleNodes);
        testingProgressText = LocaleController.formatString(R.string.MxProxyTestingProgress, 0, targets.size());
        if (listAdapter != null) listAdapter.notifyDataSetChanged();

        MxProxyManager.getInstance().testNodes(targets, autoSelectFastest, new MxProxyManager.SpeedTestCallback() {
            @Override
            public void onNodeTested(String nodeId, int latencyMs, int doneCount, int totalCount) {
                testingProgressText = LocaleController.formatString(R.string.MxProxyTestingProgress, doneCount, totalCount);
                reloadData();
            }

            @Override
            public void onAllFinished(MxProxyModels.MxProxyNode fastestNode) {
                testingProgressText = null;
                reloadData();
                if (fastestNode != null) {
                    if (autoSelectFastest) {
                        AlertUtil.showToast(LocaleController.formatString(R.string.MxProxyAutoSelected, fastestNode.name, fastestNode.latencyMs));
                    } else {
                        AlertUtil.showToast(LocaleController.formatString(R.string.MxProxyTestDoneFastest, fastestNode.name, fastestNode.latencyMs));
                    }
                } else {
                    AlertUtil.showToast(getString(R.string.MxProxyAllTimeout));
                }
            }
        });
    }

    private String readClipboard() {
        try {
            if (getParentActivity() == null) return null;
            ClipboardManager cm = (ClipboardManager) getParentActivity().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).getText();
                return cs != null ? cs.toString().trim() : null;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private String formatSubSubtitle(MxProxyModels.MxProxySubscription sub) {
        StringBuilder sb = new StringBuilder();
        sb.append(LocaleController.formatString(R.string.MxProxyNodeCountFmt, sub.nodeCount));
        if (sub.hasTrafficInfo()) {
            long used = Math.max(0, sub.uploadBytes) + Math.max(0, sub.downloadBytes);
            sb.append(" · ").append(formatBytes(used)).append(" / ").append(formatBytes(sub.totalBytes));
        }
        if (sub.lastUpdatedAt > 0) {
            SimpleDateFormat sdf = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
            sb.append(" · ").append(sdf.format(new Date(sub.lastUpdatedAt)));
        }
        return sb.toString();
    }

    private static String formatBytes(long bytes) {
        if (bytes < 0) return "0 B";
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1.0) return String.format(Locale.US, "%.1f GB", gb);
        double mb = bytes / (1024.0 * 1024.0);
        return String.format(Locale.US, "%.0f MB", mb);
    }

    private String getCurrentGroupTitle() {
        if (FILTER_ALL.equals(selectedGroup)) {
            return getString(R.string.MxProxyGroupAll);
        }
        if (FILTER_MANUAL.equals(selectedGroup)) {
            return getString(R.string.MxProxyGroupManual);
        }
        for (MxProxyModels.MxProxySubscription s : subscriptions) {
            if (selectedGroup.equals(s.id)) return s.name;
        }
        return getString(R.string.MxProxyGroupAll);
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        ListAdapter(Context context) {
            this.context = context;
        }

        @Override
        public int getItemCount() {
            return rowCount;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int type = holder.getItemViewType();
            return type == VIEW_TYPE_CHECK || type == VIEW_TYPE_SETTING || type == VIEW_TYPE_DETAIL;
        }

        @Override
        public int getItemViewType(int position) {
            if (position == actionsShadowRow || position == subsShadowRow || position == bottomShadowRow) {
                return VIEW_TYPE_SHADOW;
            }
            if (position == enableInfoRow || position == emptyNodesRow) {
                return VIEW_TYPE_INFO;
            }
            if (position == actionsHeaderRow || position == subsHeaderRow || position == nodesHeaderRow) {
                return VIEW_TYPE_HEADER;
            }
            if (position == enableRow) {
                return VIEW_TYPE_CHECK;
            }
            if (position == addSubRow || position == importNodesRow || position == testAllRow || position == autoFastestRow
                    || position == allGroupRow || position == manualGroupRow) {
                return VIEW_TYPE_SETTING;
            }
            return VIEW_TYPE_DETAIL;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case VIEW_TYPE_SHADOW:
                    view = new ShadowSectionCell(context);
                    break;
                case VIEW_TYPE_INFO:
                    view = new TextInfoPrivacyCell(context);
                    break;
                case VIEW_TYPE_HEADER:
                    view = new HeaderCell(context);
                    ThemeBind.backgroundColor(view, Theme.key_windowBackgroundWhite);
                    break;
                case VIEW_TYPE_CHECK:
                    view = new TextCheckCell(context);
                    ThemeBind.backgroundColor(view, Theme.key_windowBackgroundWhite);
                    break;
                case VIEW_TYPE_SETTING:
                    view = new TextSettingsCell(context);
                    ThemeBind.backgroundColor(view, Theme.key_windowBackgroundWhite);
                    break;
                case VIEW_TYPE_DETAIL:
                default:
                    view = new TextDetailSettingsCell(context);
                    ThemeBind.backgroundColor(view, Theme.key_windowBackgroundWhite);
                    break;
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            MxProxyManager mgr = MxProxyManager.getInstance();
            int type = holder.getItemViewType();
            if (type == VIEW_TYPE_CHECK) {
                TextCheckCell cell = (TextCheckCell) holder.itemView;
                cell.setTextAndCheck(getString(R.string.MxProxyEnable), mgr.isEnabled(), false);
            } else if (type == VIEW_TYPE_INFO) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                if (position == enableInfoRow) {
                    MxProxyModels.MxProxyNode active = mgr.getActiveNode();
                    String base = getString(R.string.MxProxyEnableDesc);
                    if (mgr.isEnabled() && active != null) {
                        cell.setText(LocaleController.formatString(R.string.MxProxyCurrentActiveFmt, active.name, active.getDisplayType()) + "\n" + base);
                    } else {
                        cell.setText(base);
                    }
                } else if (position == emptyNodesRow) {
                    cell.setText(getString(R.string.MxProxyNoNodesHint));
                }
            } else if (type == VIEW_TYPE_HEADER) {
                HeaderCell cell = (HeaderCell) holder.itemView;
                if (position == actionsHeaderRow) {
                    cell.setText(getString(R.string.MxProxyActionsHeader));
                } else if (position == subsHeaderRow) {
                    cell.setText(getString(R.string.MxProxySubscriptionsHeader));
                } else if (position == nodesHeaderRow) {
                    cell.setText(getCurrentGroupTitle() + " (" + visibleNodes.size() + ")");
                }
            } else if (type == VIEW_TYPE_SETTING) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                if (position == addSubRow) {
                    cell.setText(getString(R.string.MxProxyAddSubscription), true);
                } else if (position == importNodesRow) {
                    cell.setText(getString(R.string.MxProxyImportNodes), true);
                } else if (position == testAllRow) {
                    cell.setTextAndValue(
                            getString(R.string.MxProxyTestAll),
                            testingProgressText != null ? testingProgressText : "",
                            true
                    );
                } else if (position == autoFastestRow) {
                    cell.setText(getString(R.string.MxProxyAutoFastest), false);
                } else if (position == allGroupRow) {
                    String mark = FILTER_ALL.equals(selectedGroup) ? "✓ " : "";
                    cell.setTextAndValue(
                            mark + getString(R.string.MxProxyGroupAll),
                            String.valueOf(totalNodeCount),
                            manualGroupRow != -1 || !subscriptions.isEmpty()
                    );
                } else if (position == manualGroupRow) {
                    String mark = FILTER_MANUAL.equals(selectedGroup) ? "✓ " : "";
                    cell.setTextAndValue(
                            mark + getString(R.string.MxProxyGroupManual),
                            String.valueOf(manualNodeCount),
                            !subscriptions.isEmpty()
                    );
                }
            } else if (type == VIEW_TYPE_DETAIL) {
                TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
                if (position >= subsStartRow && position < subsEndRow) {
                    int idx = position - subsStartRow;
                    MxProxyModels.MxProxySubscription sub = subscriptions.get(idx);
                    String prefix = sub.id.equals(selectedGroup) ? "✓ " : "";
                    cell.setTextAndValue(prefix + sub.name, formatSubSubtitle(sub), idx < subscriptions.size() - 1);
                } else if (position >= nodesStartRow && position < nodesEndRow) {
                    int idx = position - nodesStartRow;
                    MxProxyModels.MxProxyNode node = visibleNodes.get(idx);
                    MxProxyModels.MxProxyNode active = mgr.getActiveNode();
                    boolean isActive = mgr.isEnabled() && active != null && node.id.equals(active.id);
                    String prefix = isActive ? "● " : "";
                    String latencyStr;
                    if (node.latencyMs > 0) {
                        latencyStr = node.latencyMs + " ms";
                    } else if (node.latencyMs == 0) {
                        latencyStr = getString(R.string.MxProxyTimeout);
                    } else {
                        latencyStr = getString(R.string.MxProxyUntested);
                    }
                    String subtitle = "[" + node.getDisplayType() + "] " + node.server + ":" + node.port + " · " + latencyStr;
                    cell.setTextAndValue(prefix + node.name, subtitle, idx < visibleNodes.size() - 1);
                }
            }
        }
    }
}
