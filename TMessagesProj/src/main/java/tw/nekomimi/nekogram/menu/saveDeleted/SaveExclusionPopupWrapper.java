package tw.nekomimi.nekogram.menu.saveDeleted;

import static org.telegram.messenger.LocaleController.getString;

import com.radolyn.ayugram.messages.AyuSavePreferences;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.PopupSwipeBackLayout;

public class SaveExclusionPopupWrapper {

    private final long chatId;
    private final ActionBarMenuSubItem defaultItem;
    private final ActionBarMenuSubItem exclusionItem;
    public ActionBarPopupWindow.ActionBarPopupWindowLayout windowLayout;

    public SaveExclusionPopupWrapper(BaseFragment fragment, PopupSwipeBackLayout swipeBackLayout, long chatId, Theme.ResourcesProvider resourcesProvider) {
        var context = fragment.getParentActivity();
        windowLayout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, 0, resourcesProvider, ActionBarPopupWindow.ActionBarPopupWindowLayout.FLAG_USE_SWIPEBACK);
        windowLayout.setFitItems(true);
        this.chatId = chatId;

        if (swipeBackLayout != null) {
            var backItem = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_arrow_back, getString(R.string.Back), false, resourcesProvider);
            backItem.setOnClickListener(view -> swipeBackLayout.closeForeground());
            addGap(context, windowLayout, resourcesProvider);
        }

        defaultItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.Default), true, resourcesProvider);
        defaultItem.setChecked(!AyuSavePreferences.getSaveDeletedExclusion(chatId));
        defaultItem.setOnClickListener(view -> {
            AyuSavePreferences.setSaveDeletedExclusion(chatId, false);
            updateItems();
        });

        exclusionItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.SaveDeletedExcluded), true, resourcesProvider);
        exclusionItem.setChecked(AyuSavePreferences.getSaveDeletedExclusion(chatId));
        exclusionItem.setOnClickListener(view -> {
            AyuSavePreferences.setSaveDeletedExclusion(chatId, true);
            updateItems();
        });

        // region NagramMX: Quick entry to View Deleted messages for this chat
        addGap(context, windowLayout, resourcesProvider);
        var viewDeletedItem = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_delete, getString(R.string.ViewDeleted), false, resourcesProvider);
        viewDeletedItem.setOnClickListener(view -> {
            if (swipeBackLayout != null) {
                swipeBackLayout.closeForeground();
            }
            fragment.presentFragment(new com.radolyn.ayugram.ui.AyuViewDeleted(chatId, 0L));
        });
        // endregion NagramMX
    }

    public void updateItems() {
        defaultItem.setChecked(!AyuSavePreferences.getSaveDeletedExclusion(chatId));
        exclusionItem.setChecked(AyuSavePreferences.getSaveDeletedExclusion(chatId));
    }

    private static void addGap(android.content.Context context, ActionBarPopupWindow.ActionBarPopupWindowLayout layout, Theme.ResourcesProvider resourcesProvider) {
        ActionBarPopupWindow.GapView gap = new ActionBarPopupWindow.GapView(context, resourcesProvider, Theme.key_actionBarDefaultSubmenuSeparator);
        gap.setTag(R.id.fit_width_tag, 1);
        layout.addView(gap, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8));
    }
}
