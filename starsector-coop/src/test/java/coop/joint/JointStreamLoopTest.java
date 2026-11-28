package coop.joint;

import com.fs.starfarer.api.input.InputEventAPI;
import coop.net.CoopMessages;
import coop.net.CoopNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.input.Keyboard;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The battle stream end to end without GL: a synthetic screen is encoded the way the fighting
 * machine does it, carried through the real envelope, decoded and acked the way the partner does it,
 * and the acks drive the fighter's pacing.
 */
class JointStreamLoopTest {

    @AfterEach
    void reset() {
        JointHooks.reset();
    }

    /** A dark, starry, combat-like picture: what the real screen mostly looks like. */
    static void paint(BufferedImage image, long seed) {
        Random r = new Random(seed);
        byte[] bgr = JointJpeg.bgr(image);
        int w = image.getWidth();
        int h = image.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = (y * w + x) * 3;
                int v = 12 + (int) (8 * Math.sin(x * 0.01) + 6 * Math.cos(y * 0.013));
                bgr[i] = (byte) (v + 10);
                bgr[i + 1] = (byte) v;
                bgr[i + 2] = (byte) v;
            }
        }
        for (int b = 0; b < 30; b++) {
            int cx = r.nextInt(w);
            int cy = r.nextInt(h);
            int rad = 6 + r.nextInt(30);
            int col = r.nextInt(0xFFFFFF);
            for (int y = Math.max(0, cy - rad); y < Math.min(h, cy + rad); y++) {
                for (int x = Math.max(0, cx - rad); x < Math.min(w, cx + rad); x++) {
                    if ((x - cx) * (x - cx) + (y - cy) * (y - cy) < rad * rad) {
                        int i = (y * w + x) * 3;
                        bgr[i] = (byte) col;
                        bgr[i + 1] = (byte) (col >> 8);
                        bgr[i + 2] = (byte) (col >> 16);
                    }
                }
            }
        }
    }

    @Test
    void jpegRoundTripKeepsThePicture() throws Exception {
        JointJpeg jpeg = new JointJpeg();
        BufferedImage src = jpeg.encodeTarget(320, 180);
        paint(src, 1);
        JointByteSink sink = jpeg.encode(0.8f);
        assertNotNull(sink);
        assertTrue(sink.size() > 100 && sink.size() < 320 * 180 * 3);
        byte[] bytes = sink.toByteArray();
        assertEquals((byte) 0xFF, bytes[0]);
        assertEquals((byte) 0xD8, bytes[1], "a JPEG starts with SOI");
        BufferedImage out = new JointJpeg().decode(bytes);
        assertEquals(320, out.getWidth());
        assertEquals(180, out.getHeight());
        assertEquals(BufferedImage.TYPE_3BYTE_BGR, out.getType(), "the panel's fast upload path");
        long err = 0;
        byte[] a = JointJpeg.bgr(src);
        byte[] b = JointJpeg.bgr(out);
        for (int i = 0; i < a.length; i++) {
            err += Math.abs((a[i] & 0xFF) - (b[i] & 0xFF));
        }
        assertTrue(err / (double) a.length < 6.0, "mean error per channel " + err / (double) a.length);
    }

    @Test
    void theDecoderReusesItsPictureAndCopesWithASizeChange() throws Exception {
        JointJpeg enc = new JointJpeg();
        JointJpeg dec = new JointJpeg();
        paint(enc.encodeTarget(64, 32), 2);
        byte[] first = enc.encode(0.5f).toByteArray();
        BufferedImage a = dec.decode(first);
        BufferedImage b = dec.decode(first);
        assertTrue(a == b, "same size: same picture object, no garbage per frame");
        paint(enc.encodeTarget(48, 48), 3);
        BufferedImage c = dec.decode(enc.encode(0.5f).toByteArray());
        assertEquals(48, c.getWidth());
        assertNull(dec.decode(new byte[0]));
    }

    @Test
    void theByteSinkGrowsAndStopsAtItsCap() {
        JointByteSink sink = new JointByteSink(4);
        sink.write(new byte[]{1, 2, 3, 4, 5, 6}, 1, 4);
        sink.write(9);
        assertEquals(5, sink.size());
        assertEquals(9, sink.toByteArray()[4]);
        sink.write(null, 0, 3);
        sink.write(new byte[2], 1, 5);
        assertEquals(5, sink.size());
        sink.reset();
        assertEquals(0, sink.size());
        sink.write(new byte[JointByteSink.MAX_BYTES], 0, JointByteSink.MAX_BYTES);
        assertFalse(sink.overflowed());
        sink.write(1);
        assertTrue(sink.overflowed());
        assertEquals(JointByteSink.MAX_BYTES, sink.size());
    }

    @Test
    void aFullSizeFrameFitsTheEnvelopeAndSurvivesIt() throws Exception {
        JointStreamEncoder encoder = new JointStreamEncoder(false);
        paint(encoder.captureTarget().encodeTarget(960, 540), 4);
        encoder.submit(960, 540, 1920, 1080, 1_000L, 0.5f);
        JointStreamEncoder.Encoded e = encoder.take();
        assertNotNull(e);
        assertNull(encoder.take(), "handed out once");
        String body = JointFrameCodec.encode(77, e.capturedAtMillis(), e.width(), e.height(), e.sourceWidth(),
                e.sourceHeight(), e.encodeMillis(), e.jpeg(), e.length());
        assertNotNull(body);
        CoopMessages.Message message = CoopMessages.bodyMessage(CoopMessages.Type.JOINT_FRAME, "session-a", 1, 2, body);
        String wire = CoopMessages.encode(message);
        assertTrue(wire.length() < CoopNetService.MAX_FRAME_BYTES, "wire " + wire.length());
        assertTrue(wire.length() < body.length() + 400, "no escaping overhead: " + (wire.length() - body.length()));
        long t0 = System.nanoTime();
        String back = CoopMessages.parseBody(CoopMessages.decode(wire));
        long parseMillis = (System.nanoTime() - t0) / 1_000_000L;
        assertEquals(body, back);
        assertTrue(parseMillis < 250, "envelope parse took " + parseMillis + " ms");
        JointFrameCodec.Frame f = JointFrameCodec.decode(back);
        assertNotNull(f);
        assertEquals(960, new JointJpeg().decode(f.jpeg()).getWidth());
    }

    @Test
    void theEncodeThreadProducesTheSameKindOfFrame() throws Exception {
        JointStreamEncoder encoder = new JointStreamEncoder(true);
        try {
            paint(encoder.captureTarget().encodeTarget(320, 180), 5);
            encoder.submit(320, 180, 640, 360, 42L, 0.5f);
            assertTrue(encoder.busy());
            encoder.submit(320, 180, 640, 360, 43L, 0.5f); // ignored: one job at a time
            JointStreamEncoder.Encoded e = null;
            for (int i = 0; i < 400 && e == null; i++) {
                e = encoder.take();
                if (e == null) {
                    Thread.sleep(5);
                }
            }
            assertNotNull(e, "the worker finished");
            assertEquals(42L, e.capturedAtMillis());
            assertEquals(320, e.width());
            assertFalse(encoder.busy());
            byte[] jpeg = java.util.Arrays.copyOf(e.jpeg(), e.length());
            assertEquals(320, new JointJpeg().decode(jpeg).getWidth());
        } finally {
            encoder.close();
        }
    }

    @Test
    void theFighterNeverRunsMoreThanTheWindowAheadOfThePartner() throws Exception {
        long[] now = {50_000_000L};
        List<JointHooks.Outbound> partnerOut = new ArrayList<>();
        JointHooks.setOutboundSink(partnerOut::add);
        JointStreamView view = new JointStreamView(() -> now[0], new JointJpeg()::decode);
        view.open();
        assertEquals("JS1|open|0", partnerOut.get(0).body());
        assertEquals(JointWire.JOINT_ORDER, partnerOut.get(0).type());

        JointStreamSettings settings = new JointStreamSettings(true, 320, 30, 0.5f, 2, false, false);
        JointStreamWatch watch = new JointStreamWatch();
        JointStreamPacer pacer = new JointStreamPacer(now[0]);
        JointStreamEncoder encoder = new JointStreamEncoder(false);
        List<String> wire = new ArrayList<>(); // fighter to partner, not yet delivered
        int maxUnacked = 0;
        int shownBefore = 0;
        for (int frame = 0; frame < 120; frame++) {
            now[0] += 16;
            // fighter: read the partner's lines
            for (JointHooks.Outbound o : partnerOut) {
                JointStreamWatch.Signal sig = JointStreamWatch.decode(o.body());
                if (sig != null && watch.onSignal(sig, now[0])) {
                    pacer.captureSoon();
                }
            }
            partnerOut.clear();
            pacer.onAck(watch.ackSeq(), now[0]);
            assertTrue(watch.watching(now[0]));
            if (pacer.due(now[0], settings.intervalMillis(), settings.inFlight())) {
                pacer.onCaptured(now[0]);
                paint(encoder.captureTarget().encodeTarget(320, 180), frame);
                encoder.submit(320, 180, 640, 360, now[0], settings.quality());
                JointStreamEncoder.Encoded e = encoder.take();
                long seq = pacer.nextSeq(now[0]);
                wire.add(JointFrameCodec.encode(seq, e.capturedAtMillis(), e.width(), e.height(), e.sourceWidth(),
                        e.sourceHeight(), e.encodeMillis(), e.jpeg(), e.length()));
            }
            maxUnacked = (int) Math.max(maxUnacked, pacer.unacked());
            // a slow link: one frame delivered every third tick
            if (frame % 3 == 0 && !wire.isEmpty()) {
                JointHooks.offerFrame(wire.remove(0));
            }
            view.tick();
            if (view.shownSeq() > 0) {
                shownBefore++;
            }
        }
        assertTrue(maxUnacked <= settings.inFlight(), "unacked peaked at " + maxUnacked);
        assertTrue(view.shownSeq() > 0, "pictures arrived");
        assertNotNull(view.image());
        assertTrue(view.imageVersion() >= 30, "frames shown: " + view.imageVersion());
        assertTrue(shownBefore > 0);
        assertTrue(view.statusLine("Ann").contains("320x180"), view.statusLine("Ann"));

        view.close();
        assertEquals(JointStreamWatch.encodeClosed(), partnerOut.get(partnerOut.size() - 1).body());
        JointStreamWatch.Signal last = JointStreamWatch.decode(partnerOut.get(partnerOut.size() - 1).body());
        watch.onSignal(last, now[0]);
        assertFalse(watch.watching(now[0]));
    }

    @Test
    void thePartnerIgnoresOldFramesAndShowsTheFightersNotice() throws Exception {
        long[] now = {1_000L};
        List<JointHooks.Outbound> out = new ArrayList<>();
        JointHooks.setOutboundSink(out::add);
        JointHooks.offerFrame("left over from the last battle");
        JointStreamView view = new JointStreamView(() -> now[0], bytes -> new BufferedImage(4, 4,
                BufferedImage.TYPE_3BYTE_BGR));
        assertEquals("Waiting for the first picture from Ann...", view.statusLine("Ann"));
        view.open();
        view.tick();
        assertNull(view.image(), "a frame from before the view opened is dropped");
        byte[] fake = {1, 2, 3, 4, 5};
        JointHooks.offerFrame(JointFrameCodec.encode(10, 900, 4, 4, 8, 8, 1, fake, fake.length));
        now[0] += 40;
        view.tick();
        assertEquals(10, view.shownSeq());
        JointHooks.offerFrame(JointFrameCodec.encode(9, 900, 4, 4, 8, 8, 1, fake, fake.length));
        view.tick();
        assertEquals(10, view.shownSeq(), "an older frame never replaces a newer one");
        assertEquals(1, view.imageVersion());
        assertTrue(out.stream().anyMatch(o -> o.body().equals("JS1|open|10")), "the new frame was acked");
        JointHooks.offerFrame(JointFrameCodec.encodeNotice("the battle stream is turned off"));
        view.tick();
        assertTrue(view.statusLine("Ann").startsWith("No picture from Ann: the battle stream is turned off"));
        JointHooks.offerFrame("JI1|garbage");
        view.tick();
        assertEquals(10, view.shownSeq());
    }

    @Test
    void thePartnerKeepsSayingItIsWatchingWhileNothingArrives() {
        long[] now = {0L};
        List<JointHooks.Outbound> out = new ArrayList<>();
        JointHooks.setOutboundSink(out::add);
        JointStreamView view = new JointStreamView(() -> now[0], bytes -> null);
        view.open();
        for (int i = 0; i < 100; i++) {
            now[0] += 50;
            view.tick();
        }
        long opens = out.stream().filter(o -> o.body().startsWith("JS1|open|")).count();
        assertTrue(opens >= 5 && opens <= 7, "heartbeats in 5 s: " + opens);
        view.close();
        view.close();
        assertEquals(1, out.stream().filter(o -> o.body().equals("JS1|closed")).count());
        view.tick();
        assertEquals(opens + 1, out.size(), "a closed view says nothing more");
    }

    // ---- flying --------------------------------------------------------------------------------

    @Test
    void flyingSendsHeldKeysAScreenAimAndTheLastShownFrame() {
        long[] now = {7_000L};
        Set<Integer> down = new HashSet<>();
        boolean[] focused = {true};
        List<String> lines = new ArrayList<>();
        JointPilotCapture capture = new JointPilotCapture(JointPilotKeys.defaults(), new JointPilotCapture.Source() {
            @Override
            public boolean keyDown(int code) {
                return down.contains(code);
            }

            @Override
            public boolean mouseDown(int button) {
                return button == 0 && down.contains(JointPilotKeys.MOUSE_LEFT);
            }
        });
        JointStreamView view = new JointStreamView(() -> now[0], bytes -> null);
        JointStreamPilot pilot = new JointStreamPilot(capture, new JointPilotSender(() -> now[0], lines::add), view,
                () -> focused[0]);
        down.add(Keyboard.KEY_W);
        down.add(JointPilotKeys.MOUSE_LEFT);
        pilot.onFrame(0.016f, List.of(), 0.25f, 0.75f);
        JointPilotInput first = JointPilotInput.decode(lines.get(0));
        assertNotNull(first);
        assertTrue(first.actions().containsAll(List.of("ACCELERATE", "FIRE")));
        assertEquals(JointPilotInput.AIM_SCREEN, first.aimKind());
        assertEquals(0.25f, first.aimX(), 1e-4f);
        assertEquals(0.75f, first.aimY(), 1e-4f);

        now[0] += 16;
        pilot.onFrame(0.016f, List.of(), Float.NaN, Float.NaN);
        JointPilotInput offPicture = JointPilotInput.decode(lines.get(lines.size() - 1));
        assertEquals(JointPilotInput.AIM_NONE, offPicture.aimKind(), "mouse off the picture: no aim");

        focused[0] = false;
        now[0] += 16;
        pilot.onFrame(0.016f, List.of(), 0.5f, 0.5f);
        JointPilotInput let = JointPilotInput.decode(lines.get(lines.size() - 1));
        assertTrue(let.actions().isEmpty(), "another window has focus: everything let go");
        int count = lines.size();
        now[0] += 16;
        pilot.onFrame(0.016f, List.of(), 0.5f, 0.5f);
        assertEquals(count, lines.size(), "released once, then quiet until focus returns");
        assertFalse(pilot.describeKeys().isEmpty());
    }

    @Test
    void theStreamPanelRoutesTabEscAndTheMouse() {
        JointStreamView view = new JointStreamView(() -> 0L, bytes -> null);
        JointStreamPanel panel = new JointStreamPanel(view);
        List<String> calls = new ArrayList<>();
        float[] aim = new float[2];
        panel.setOnTab(() -> calls.add("tab"));
        panel.setOnEscape(() -> calls.add("esc"));
        panel.setInput(new JointStreamPanel.Input() {
            @Override
            public void onFrame(float amount, List<InputEventAPI> events, float aimX, float aimY) {
                aim[0] = aimX;
                aim[1] = aimY;
                calls.add("frame:" + events.size());
            }

            @Override
            public void onHidden() {
                calls.add("hidden");
            }
        });
        panel.positionChanged(JointFakeInput.position(0f, 0f, 800f, 600f));
        InputEventAPI w = JointFakeInput.keyDown(Keyboard.KEY_W);
        InputEventAPI move = JointFakeInput.mouseMove(10, 10);
        panel.processInput(List.of(w, move));
        assertTrue(w.isConsumed(), "a flying key never reaches the dialog's options");
        assertFalse(move.isConsumed());
        panel.advance(0.016f);
        assertEquals(List.of("frame:2"), calls);
        assertTrue(Float.isNaN(aim[0]), "no picture drawn yet, so no aim");
        InputEventAPI tab = JointFakeInput.keyDown(Keyboard.KEY_TAB);
        panel.processInput(List.of(tab));
        assertTrue(tab.isConsumed());
        assertEquals(List.of("frame:2", "hidden", "tab"), calls);
        panel.processInput(List.of(JointFakeInput.keyDown(Keyboard.KEY_ESCAPE)));
        assertEquals("esc", calls.get(calls.size() - 1));
    }

    @Test
    void tabInTheMapAsksForTheStream() {
        JointTacticalMapPanel panel = new JointTacticalMapPanel(new JointRemoteMapSession(JointCommandMode.CO_ADMIRALS));
        List<String> calls = new ArrayList<>();
        panel.positionChanged(JointFakeInput.position(0f, 0f, 800f, 600f));
        InputEventAPI before = JointFakeInput.keyDown(Keyboard.KEY_TAB);
        panel.processInput(List.of(before));
        assertFalse(before.isConsumed(), "no Tab handler: Tab is left alone");
        panel.setOnTab(() -> calls.add("tab"));
        InputEventAPI tab = JointFakeInput.keyDown(Keyboard.KEY_TAB);
        panel.processInput(List.of(tab));
        assertTrue(tab.isConsumed());
        assertEquals(List.of("tab"), calls);
    }
}
