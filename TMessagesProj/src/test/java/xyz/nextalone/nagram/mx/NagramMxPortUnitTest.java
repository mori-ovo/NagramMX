package xyz.nextalone.nagram.mx;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.tgnet.TLRPC;

import java.util.Arrays;

import tw.nekomimi.nekogram.helpers.AyuFilter;
import tw.nekomimi.nekogram.utils.AyuGhostUtils;
import xyz.nextalone.nagram.NaConfig;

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
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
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
    public void mxDefaultsEnableAntiDeleteDisappearingMediaAndScreenshotBypass() {
        assertTrue(NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool());
        assertTrue(NaConfig.INSTANCE.getEnableSaveEditsHistory().Bool());
        assertTrue(NaConfig.INSTANCE.getKeepDisappearingMedia().Bool());
        assertTrue(NaConfig.INSTANCE.getDisableFlagSecure().Bool());
        assertTrue(NaConfig.INSTANCE.getForceCopy().Bool());
        assertTrue(MxAyuBridge.shouldKeepDisappearingMedia());
        assertTrue(MxAyuBridge.shouldBlockDialogClear(3));
        assertFalse(MxAyuBridge.shouldBlockDialogClear(1));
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
}
