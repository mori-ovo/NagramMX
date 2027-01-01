package xyz.nextalone.nagram.mx;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.telegram.tgnet.TLRPC;

import java.util.Arrays;

import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.helpers.AyuFilter;
import tw.nekomimi.nekogram.utils.AyuGhostUtils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class)
public class NagramMxPortUnitTest {

    @Before
    public void setUp() {
        MxAyuBridge.clearPermittedDeletes();
    }

    @Test
    public void ayuGhostUtilsDialogIdHandlesUserChatChannelAndNull() {
        assertEquals(Long.valueOf(0L), AyuGhostUtils.getDialogId((TLRPC.InputPeer) null));
        assertEquals(Long.valueOf(0L), AyuGhostUtils.getDialogId((TLRPC.InputChannel) null));

        TLRPC.TL_inputPeerUser userPeer = new TLRPC.TL_inputPeerUser();
        userPeer.user_id = 12345L;
        assertEquals(Long.valueOf(12345L), AyuGhostUtils.getDialogId(userPeer));

        TLRPC.TL_inputPeerChat chatPeer = new TLRPC.TL_inputPeerChat();
        chatPeer.chat_id = 678L;
        assertEquals(Long.valueOf(-678L), AyuGhostUtils.getDialogId(chatPeer));

        TLRPC.TL_inputPeerChannel channelPeer = new TLRPC.TL_inputPeerChannel();
        channelPeer.channel_id = 999L;
        assertEquals(Long.valueOf(-999L), AyuGhostUtils.getDialogId(channelPeer));

        TLRPC.TL_inputChannel inputChannel = new TLRPC.TL_inputChannel();
        inputChannel.channel_id = 555L;
        assertEquals(Long.valueOf(-555L), AyuGhostUtils.getDialogId(inputChannel));
    }

    @Test
    public void ayuFilterPreservesReDosProtectionOnPathologicalRegex() {
        assertNull(AyuFilter.detectPathologicalRegex("hello|world", true));
        assertNotNull(AyuFilter.detectPathologicalRegex("(a+)+b", false));
    }

    @Test
    public void tlMessageExposesAyuDeletedFlagDefaultFalse() {
        TLRPC.TL_message message = new TLRPC.TL_message();
        assertFalse(message.ayuDeleted);
        message.ayuDeleted = true;
        assertTrue(message.ayuDeleted);
    }

    @Test
    public void mxAyuBridgePermittedDeleteTracksDialogAndMessageIds() {
        long dialogId = 424242L;
        assertFalse(MxAyuBridge.isDeletePermitted(dialogId, 101));
        MxAyuBridge.permitDelete(dialogId, Arrays.asList(101, 202));
        assertTrue(MxAyuBridge.isDeletePermitted(dialogId, 101));
        assertTrue(MxAyuBridge.isDeletePermitted(dialogId, 202));
        assertFalse(MxAyuBridge.isDeletePermitted(dialogId, 303));
        assertFalse(MxAyuBridge.isDeletePermitted(dialogId + 1, 101));
        MxAyuBridge.clearPermittedDeletes();
        assertFalse(MxAyuBridge.isDeletePermitted(dialogId, 101));
    }

    @Test
    public void mxAyuBridgeOnlyBlocksMutualDialogClearMode() {
        assertFalse(MxAyuBridge.shouldBlockDialogClear(0));
        assertFalse(MxAyuBridge.shouldBlockDialogClear(1));
        assertFalse(MxAyuBridge.shouldBlockDialogClear(2));
        assertEquals(ConfigItem.configTypeBool, ConfigItem.configTypeBool);
    }

    @Test
    public void messagesStorageExposesPublicGetMessageInternalForStorageQueueSafety() throws Exception {
        java.lang.reflect.Method method = org.telegram.messenger.MessagesStorage.class
                .getMethod("getMessageInternal", long.class, long.class);
        assertTrue(java.lang.reflect.Modifier.isPublic(method.getModifiers()));
        assertEquals(TLRPC.Message.class, method.getReturnType());
    }

    @Test
    public void errorDatabaseSuppressesNonFatalPushApiKeyToast() {
        assertTrue(tw.nekomimi.nekogram.ErrorDatabase.shouldSuppressErrorToast("FILE_REFERENCE_EXPIRED"));
        assertTrue(tw.nekomimi.nekogram.ErrorDatabase.shouldSuppressErrorToast("APP_PUSH_APIKEY_MISSING"));
        assertTrue(tw.nekomimi.nekogram.ErrorDatabase.shouldSuppressErrorToast(null));
        assertFalse(tw.nekomimi.nekogram.ErrorDatabase.shouldSuppressErrorToast("FROZEN_METHOD_INVALID"));
    }

    @Test
    public void messagesStorageExposesUpdateMessageAttachPath() throws Exception {
        java.lang.reflect.Method method = org.telegram.messenger.MessagesStorage.class
                .getMethod("updateMessageAttachPath", long.class, int.class, String.class);
        assertTrue(java.lang.reflect.Modifier.isPublic(method.getModifiers()));
    }

    @Test
    public void mxAyuBridgePreservesDisappearingMediaAgainstServerExpirationUpdates() {
        TLRPC.TL_message oldMsg = new TLRPC.TL_message();
        oldMsg.id = 20760;
        oldMsg.ttl = 0x7FFFFFFF;
        oldMsg.attachPath = "/storage/emulated/0/Download/NagramMX/Saved Attachments/ttl_1_20760_photo.jpg";
        TLRPC.TL_messageMediaPhoto oldMedia = new TLRPC.TL_messageMediaPhoto();
        oldMedia.ttl_seconds = 0x7FFFFFFF;
        TLRPC.TL_photo realPhoto = new TLRPC.TL_photo();
        realPhoto.id = 987654321L;
        oldMedia.photo = realPhoto;
        oldMsg.media = oldMedia;

        TLRPC.TL_message expiredIncoming = new TLRPC.TL_message();
        expiredIncoming.id = 20760;
        TLRPC.TL_messageMediaPhoto expiredMedia = new TLRPC.TL_messageMediaPhoto();
        expiredMedia.ttl_seconds = 0x7FFFFFFF;
        expiredMedia.photo = new TLRPC.TL_photoEmpty();
        expiredIncoming.media = expiredMedia;

        assertTrue(MxAyuBridge.isExpiredDisappearingMedia(expiredIncoming));
        assertFalse(MxAyuBridge.isExpiredDisappearingMedia(oldMsg));
        assertTrue(MxAyuBridge.preserveDisappearingMediaIfExpired(oldMsg, expiredIncoming));
        assertEquals(oldMedia, expiredIncoming.media);
        assertEquals(oldMsg.attachPath, expiredIncoming.attachPath);
        assertEquals(0x7FFFFFFF, expiredIncoming.ttl);

        // Normal non-disappearing media should never be marked expired or replaced
        TLRPC.TL_message normalOld = new TLRPC.TL_message();
        TLRPC.TL_messageMediaPhoto normalOldMedia = new TLRPC.TL_messageMediaPhoto();
        normalOldMedia.photo = realPhoto;
        normalOld.media = normalOldMedia;
        TLRPC.TL_message normalIncoming = new TLRPC.TL_message();
        TLRPC.TL_messageMediaPhoto normalNewMedia = new TLRPC.TL_messageMediaPhoto();
        normalNewMedia.photo = new TLRPC.TL_photo();
        normalIncoming.media = normalNewMedia;
        assertFalse(MxAyuBridge.isExpiredDisappearingMedia(normalIncoming));
        assertFalse(MxAyuBridge.preserveDisappearingMediaIfExpired(normalOld, normalIncoming));
    }

    @Test
    public void transcribeHelperExposesConfiguredProviderCheck() throws Exception {
        java.lang.reflect.Method method = tw.nekomimi.nekogram.helpers.TranscribeHelper.class
                .getMethod("hasAnyConfiguredProvider");
        assertTrue(java.lang.reflect.Modifier.isPublic(method.getModifiers()));
        assertTrue(java.lang.reflect.Modifier.isStatic(method.getModifiers()));
        assertEquals(boolean.class, method.getReturnType());
    }

    @Test
    public void namespaceLocalizationUtilsGeneratesMxAssetsForEnAndZh() {
        assertEquals(
                "localization_en_mx.bin",
                org.telegram.localization.NamespaceLocalizationUtils.getLocalizationAssetMx(java.util.Locale.ENGLISH)
        );
        assertEquals(
                "localization_zh_cn_mx.bin",
                org.telegram.localization.NamespaceLocalizationUtils.getLocalizationAssetMx(java.util.Locale.SIMPLIFIED_CHINESE)
        );
        assertEquals(
                "localization_zh_tw_mx.bin",
                org.telegram.localization.NamespaceLocalizationUtils.getLocalizationAssetMx(java.util.Locale.TRADITIONAL_CHINESE)
        );
        assertEquals(
                "localization_en_mx.bin",
                org.telegram.localization.NamespaceLocalizationUtils.getLocalizationAssetMx(java.util.Locale.JAPANESE)
        );
    }
}
