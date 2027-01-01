/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package tw.nekomimi.nekogram.settings;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.*;
import org.telegram.ui.Components.BulletinFactory;

import java.util.Locale;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.utils.AyuGhostUtils;
import xyz.nextalone.nagram.NaConfig;

public class NekoGhostModeActivity extends BaseNekoSettingsActivity {
    // title
    private int GhostHeaderRow;
    private int GhostModeTitleRow;

    private int sendReadMessagePacketsRow;
    private int sendOnlinePacketsRow;
    private int sendUploadProgressRow;
    private int sendReadStoryPacketsRow;
    private int sendOfflineAfterOnlineRow;
    private int ghostModeNoticeRow;
    private int markReadAfterSendRow;
    private int sendWithoutSoundRow;

    private int ghostDividerRow;
    private int DrawerHeaderRow;
    private int showGhostToggleInDrawerRow;
    private int showGhostModeStatusRow;
    private boolean ghostModeMenuExpanded;

    @Override
    protected void updateRows() {
        super.updateRows();

        GhostHeaderRow = addRow();
        GhostModeTitleRow = addRow();
        if (ghostModeMenuExpanded) {
            sendReadMessagePacketsRow = addRow();
            sendOnlinePacketsRow = addRow();
            sendUploadProgressRow = addRow();
            sendReadStoryPacketsRow = addRow();
            sendOfflineAfterOnlineRow = addRow();
            ghostModeNoticeRow = addRow();
        } else {
            sendReadMessagePacketsRow = -1;
            sendOnlinePacketsRow = -1;
            sendUploadProgressRow = -1;
            sendReadStoryPacketsRow = -1;
            sendOfflineAfterOnlineRow = -1;
            ghostModeNoticeRow = -1;
        }
        markReadAfterSendRow = addRow();
        sendWithoutSoundRow = addRow();
        ghostDividerRow = addRow();
        DrawerHeaderRow = addRow();
        showGhostToggleInDrawerRow = addRow();
        showGhostModeStatusRow = addRow();
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
    }

    private void updateGhostViews() {
        var isActive = NekoConfig.isGhostModeActive();

        listAdapter.notifyItemChanged(GhostModeTitleRow, PARTIAL);
        if (ghostModeMenuExpanded) {
            listAdapter.notifyItemChanged(sendReadMessagePacketsRow, !isActive);
            listAdapter.notifyItemChanged(sendOnlinePacketsRow, !isActive);
            listAdapter.notifyItemChanged(sendUploadProgressRow, !isActive);
            listAdapter.notifyItemChanged(sendReadStoryPacketsRow, !isActive);
            listAdapter.notifyItemChanged(sendOfflineAfterOnlineRow, isActive);
        }

        NotificationCenter.getInstance(UserConfig.selectedAccount).postNotificationName(NotificationCenter.mainUserInfoChanged);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == GhostModeTitleRow) {
            ghostModeMenuExpanded ^= true;
            updateRows();
            listAdapter.notifyItemChanged(GhostModeTitleRow, PARTIAL);
            if (ghostModeMenuExpanded) {
                listAdapter.notifyItemRangeInserted(GhostModeTitleRow + 1, 6);
            } else {
                listAdapter.notifyItemRangeRemoved(GhostModeTitleRow + 1, 6);
            }
        } else if (position == sendReadMessagePacketsRow) {
            if (!view.isEnabled()) return;
            NekoConfig.putBoolean("sendReadMessagePackets", NekoConfig.sendReadMessagePackets ^= true);
            ((CheckBoxCell) view).setChecked(!NekoConfig.sendReadMessagePackets, true);
            AyuGhostUtils.setAllowReadPacket(false, -1);
            updateGhostViews();
        } else if (position == sendOnlinePacketsRow) {
            if (!view.isEnabled()) return;
            NekoConfig.putBoolean("sendOnlinePackets", NekoConfig.sendOnlinePackets ^= true);
            ((CheckBoxCell) view).setChecked(!NekoConfig.sendOnlinePackets, true);
            updateGhostViews();
        } else if (position == sendUploadProgressRow) {
            if (!view.isEnabled()) return;
            NekoConfig.putBoolean("sendUploadProgress", NekoConfig.sendUploadProgress ^= true);
            ((CheckBoxCell) view).setChecked(!NekoConfig.sendUploadProgress, true);
            updateGhostViews();
        } else if (position == sendReadStoryPacketsRow) {
            if (!view.isEnabled()) return;
            NekoConfig.putBoolean("sendReadStoryPackets", NekoConfig.sendReadStoryPackets ^= true);
            ((CheckBoxCell) view).setChecked(!NekoConfig.sendReadStoryPackets, true);
            updateGhostViews();
        } else if (position == sendOfflineAfterOnlineRow) {
            if (!view.isEnabled()) return;
            NekoConfig.putBoolean("sendOfflineAfterOnline", NekoConfig.sendOfflineAfterOnline ^= true);
            ((CheckBoxCell) view).setChecked(NekoConfig.sendOfflineAfterOnline, true);
            updateGhostViews();
        } else if (position == markReadAfterSendRow) {
            NekoConfig.putBoolean("markReadAfterSend", NekoConfig.markReadAfterSend ^= true);
            ((TextCheckCell) view).setChecked(NekoConfig.markReadAfterSend);
            AyuGhostUtils.setAllowReadPacket(false, -1);
        } else if (position == sendWithoutSoundRow) {
            NaConfig.INSTANCE.getSilentMessageByDefault().toggleConfigBool();
            ((TextCheckCell) view).setChecked(NaConfig.INSTANCE.getSilentMessageByDefault().Bool());
        } else if (position == showGhostToggleInDrawerRow) {
            NekoConfig.putBoolean("showGhostToggleInDrawer", NekoConfig.showGhostToggleInDrawer ^= true);
            ((TextCheckCell) view).setChecked(NekoConfig.showGhostToggleInDrawer);
            NotificationCenter.getInstance(UserConfig.selectedAccount).postNotificationName(NotificationCenter.mainUserInfoChanged);
        } else if (position == showGhostModeStatusRow) {
            NekoConfig.putBoolean("showGhostModeStatus", NekoConfig.showGhostModeStatus ^= true);
            ((TextCheckCell) view).setChecked(NekoConfig.showGhostModeStatus);
            NotificationCenter.getInstance(UserConfig.selectedAccount).postNotificationName(NotificationCenter.mainUserInfoChanged);
        }
    }

    @Override
    protected boolean onItemLongClick(View view, int position, float x, float y) {
        String lockedKey = null;
        boolean currentLocked = false;
        if (position == sendReadMessagePacketsRow) {
            lockedKey = "sendReadMessagePacketsLocked";
            currentLocked = NekoConfig.sendReadMessagePacketsLocked;
        } else if (position == sendOnlinePacketsRow) {
            lockedKey = "sendOnlinePacketsLocked";
            currentLocked = NekoConfig.sendOnlinePacketsLocked;
        } else if (position == sendUploadProgressRow) {
            lockedKey = "sendUploadProgressLocked";
            currentLocked = NekoConfig.sendUploadProgressLocked;
        } else if (position == sendReadStoryPacketsRow) {
            lockedKey = "sendReadStoryPacketsLocked";
            currentLocked = NekoConfig.sendReadStoryPacketsLocked;
        } else if (position == sendOfflineAfterOnlineRow) {
            lockedKey = "sendOfflineAfterOnlineLocked";
            currentLocked = NekoConfig.sendOfflineAfterOnlineLocked;
        }

        if (lockedKey != null) {
            if (!currentLocked && getGhostModeLockedCount() >= 4) {
                AndroidUtilities.shakeViewSpring(view, -4);
                return true;
            }
            boolean nextLocked = !currentLocked;
            NekoConfig.putBoolean(lockedKey, nextLocked);
            if (position == sendReadMessagePacketsRow) {
                NekoConfig.sendReadMessagePacketsLocked = nextLocked;
            } else if (position == sendOnlinePacketsRow) {
                NekoConfig.sendOnlinePacketsLocked = nextLocked;
            } else if (position == sendUploadProgressRow) {
                NekoConfig.sendUploadProgressLocked = nextLocked;
            } else if (position == sendReadStoryPacketsRow) {
                NekoConfig.sendReadStoryPacketsLocked = nextLocked;
            } else if (position == sendOfflineAfterOnlineRow) {
                NekoConfig.sendOfflineAfterOnlineLocked = nextLocked;
            }
            view.setEnabled(!nextLocked);
            listAdapter.notifyItemChanged(GhostModeTitleRow, PARTIAL);
            return true;
        }
        return super.onItemLongClick(view, position, x, y);
    }

    @Override
    protected String getActionBarTitle() {
        return LocaleController.getString(R.string.GhostMode);
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    private int getGhostModeSelectedCount() {
        int count = 0;
        if (!NekoConfig.sendReadMessagePackets) count++;
        if (!NekoConfig.sendOnlinePackets) count++;
        if (!NekoConfig.sendUploadProgress) count++;
        if (!NekoConfig.sendReadStoryPackets) count++;
        if (NekoConfig.sendOfflineAfterOnline) count++;
        return count;
    }

    private int getGhostModeLockedCount() {
        int count = 0;
        if (NekoConfig.sendReadMessagePacketsLocked) count++;
        if (NekoConfig.sendOnlinePacketsLocked) count++;
        if (NekoConfig.sendUploadProgressLocked) count++;
        if (NekoConfig.sendReadStoryPacketsLocked) count++;
        if (NekoConfig.sendOfflineAfterOnlineLocked) count++;
        return count;
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int type = holder.getItemViewType();
            if (type == TYPE_CHECKBOX2) {
                return holder.itemView.isEnabled();
            }
            return super.isEnabled(holder);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean payload, boolean divider) {
            switch (holder.getItemViewType()) {
                case TYPE_SHADOW:
                    holder.itemView.setBackground(Theme.getThemedDrawable(mContext, R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
                    break;
                case TYPE_INFO_PRIVACY:
                    TextInfoPrivacyCell infoCell = (TextInfoPrivacyCell) holder.itemView;
                    infoCell.setBackground(Theme.getThemedDrawable(mContext, R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
                    if (position == ghostModeNoticeRow) {
                        infoCell.setText(LocaleController.getString(R.string.GhostModeNotice));
                    }
                    break;
                case TYPE_HEADER:
                    HeaderCell headerCell = (HeaderCell) holder.itemView;
                    if (position == GhostHeaderRow) {
                        headerCell.setText(LocaleController.getString(R.string.GhostElements));
                    }
                    if (position == DrawerHeaderRow) {
                        headerCell.setText(LocaleController.getString(R.string.DrawerElements));
                    }
                    break;
                case TYPE_CHECK:
                    TextCheckCell textCheckCell = (TextCheckCell) holder.itemView;
                    textCheckCell.setEnabled(true, null);
                    if (position == markReadAfterSendRow) {
                        textCheckCell.setTextAndCheck(LocaleController.getString(R.string.MarkReadAfterAction), NekoConfig.markReadAfterSend, divider);
                    } else if (position == sendWithoutSoundRow) {
                        textCheckCell.setTextAndCheck(LocaleController.getString(R.string.SilentMessageByDefault), NaConfig.INSTANCE.getSilentMessageByDefault().Bool(), divider);
                    } else if (position == showGhostToggleInDrawerRow) {
                        textCheckCell.setTextAndCheck(LocaleController.getString(R.string.GhostMode), NekoConfig.showGhostToggleInDrawer, divider);
                    } else if (position == showGhostModeStatusRow) {
                        textCheckCell.setTextAndCheck(LocaleController.getString(R.string.GhostModeStatusIndicator), NekoConfig.showGhostModeStatus, divider);
                    }
                    break;
                case TYPE_CHECK2:
                    TextCheckCell2 textCheckCell2 = (TextCheckCell2) holder.itemView;
                    if (position == GhostModeTitleRow) {
                        int selectedCount = getGhostModeSelectedCount();
                        boolean wasActive = NekoConfig.isGhostModeActive();
                        textCheckCell2.setTextAndCheck(LocaleController.getString(R.string.GhostMode), wasActive, divider, true);
                        textCheckCell2.setCollapseArrow(String.format(Locale.US, "%d/5", selectedCount), !ghostModeMenuExpanded, () -> {
                            boolean activeBefore = NekoConfig.isGhostModeActive();
                            NekoConfig.toggleGhostMode();
                            String msg = activeBefore
                                    ? LocaleController.getString(R.string.GhostModeDisabled)
                                    : LocaleController.getString(R.string.GhostModeEnabled);
                            BulletinFactory.of(NekoGhostModeActivity.this).createSuccessBulletin(msg).show();
                            updateGhostViews();
                        });
                    }
                    textCheckCell2.getCheckBox().setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
                    textCheckCell2.getCheckBox().setDrawIconType(0);
                    break;
                case TYPE_CHECKBOX2:
                    CheckBoxCell checkBoxCell = (CheckBoxCell) holder.itemView;
                    if (position == sendReadMessagePacketsRow) {
                        checkBoxCell.setText(LocaleController.getString(R.string.DontReadMessages), "", !NekoConfig.sendReadMessagePackets, divider, true);
                        checkBoxCell.setEnabled(!NekoConfig.sendReadMessagePacketsLocked);
                    } else if (position == sendOnlinePacketsRow) {
                        checkBoxCell.setText(LocaleController.getString(R.string.DontSendOnlinePackets), "", !NekoConfig.sendOnlinePackets, divider, true);
                        checkBoxCell.setEnabled(!NekoConfig.sendOnlinePacketsLocked);
                    } else if (position == sendUploadProgressRow) {
                        checkBoxCell.setText(LocaleController.getString(R.string.DontSendUploadProgress), "", !NekoConfig.sendUploadProgress, divider, true);
                        checkBoxCell.setEnabled(!NekoConfig.sendUploadProgressLocked);
                    } else if (position == sendReadStoryPacketsRow) {
                        checkBoxCell.setText(LocaleController.getString(R.string.DontReadStories), "", !NekoConfig.sendReadStoryPackets, divider, true);
                        checkBoxCell.setEnabled(!NekoConfig.sendReadStoryPacketsLocked);
                    } else if (position == sendOfflineAfterOnlineRow) {
                        checkBoxCell.setText(LocaleController.getString(R.string.SendOfflinePacketAfterOnline), "", NekoConfig.sendOfflineAfterOnline, divider, true);
                        checkBoxCell.setEnabled(!NekoConfig.sendOfflineAfterOnlineLocked);
                    }
                    checkBoxCell.setPad(1);
                    break;
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == ghostDividerRow) {
                return TYPE_SHADOW;
            }
            if (position == ghostModeNoticeRow) {
                return TYPE_INFO_PRIVACY;
            }
            if (position == GhostHeaderRow || position == DrawerHeaderRow) {
                return TYPE_HEADER;
            }
            if (position == GhostModeTitleRow) {
                return TYPE_CHECK2;
            }
            if (position >= sendReadMessagePacketsRow && position <= sendOfflineAfterOnlineRow) {
                return TYPE_CHECKBOX2;
            }
            if (position == markReadAfterSendRow || position == sendWithoutSoundRow || position == showGhostToggleInDrawerRow || position == showGhostModeStatusRow) {
                return TYPE_CHECK;
            }
            return super.getItemViewType(position);
        }
    }
}
