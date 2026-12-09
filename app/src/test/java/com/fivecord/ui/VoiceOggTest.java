package com.fivecord.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/** The voice message writer makes an Ogg Opus file our own demuxer reads back. */
public class VoiceOggTest {
    @Test public void writesValidOggOpus() throws Exception {
        OpusEncoder enc = new OpusEncoder(16000, 1, OpusApplication.OPUS_APPLICATION_VOIP);
        enc.setBitrate(24000);
        int pre = enc.getLookahead() * 3;
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        VoiceRecorder.Ogg ogg = new VoiceRecorder.Ogg(bo);
        ogg.headers(pre, 16000);
        short[] pcm = new short[320];
        byte[] pk = new byte[1500];
        int frames = 150; // 3 s
        for (int f = 0; f < frames; f++) {
            for (int i = 0; i < 320; i++) pcm[i] = (short) (8000 * Math.sin(2 * Math.PI * 440 * (f * 320 + i) / 16000.0));
            int n = enc.encode(pcm, 0, 320, pk, 0, pk.length);
            ogg.packet(pk, n, pre + (f + 1) * 960L);
        }
        ogg.end(pre + frames * 320L * 3);
        byte[] d = bo.toByteArray();
        List<byte[]> packets = AudioPlayer.OggDemux.packets(d);
        assertEquals(2 + frames, packets.size());
        assertTrue(new String(packets.get(0), 0, 8, "US-ASCII").equals("OpusHead"));
        assertEquals(pre + frames * 960L, AudioPlayer.OggDemux.lastGranule(d));
        String outPath = System.getProperty("voiceOggOut");
        if (outPath != null && !outPath.isEmpty()) { FileOutputStream fo = new FileOutputStream(new File(outPath)); fo.write(d); fo.close(); }
    }
}
