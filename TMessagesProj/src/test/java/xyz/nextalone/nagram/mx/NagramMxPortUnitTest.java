package xyz.nextalone.nagram.mx;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.telegram.tgnet.TLRPC;

import tw.nekomimi.nekogram.helpers.AyuFilter;
import tw.nekomimi.nekogram.utils.AyuGhostUtils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class)
public class NagramMxPortUnitTest {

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
        assertEquals(false, message.ayuDeleted);
        message.ayuDeleted = true;
        assertEquals(true, message.ayuDeleted);
    }
}
