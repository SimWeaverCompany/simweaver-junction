package com.simweaver.junction.router.audio;

import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.json.Json;
import com.simweaver.junction.config.EndpointType;
import com.simweaver.junction.config.RouterConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The HLA Comms router's adaptive audio jitter buffer (0.14.9): pre-buffer, pacing, underruns
 * that grow the delay, talk spurts that shrink it, the maximum, order, and the player thread;
 * the settings {@code comms.audio.jittermaxms[.<endpoint>]}.
 *
 * <pre>java -cp out/classes:out/test com.simweaver.junction.router.audio.JitterBufferSelfTest</pre>
 */
public final class JitterBufferSelfTest {

    private static int checks;
    private static int failures;

    private JitterBufferSelfTest() {
    }

    /** What the buffer sent: frame number and the time it was sent (µs). */
    private static final class Out {
        final List<int[]> sent = new ArrayList<int[]>();
        long now;

        Runnable frame(int n) {
            return () -> sent.add(new int[] {n, (int) now});
        }
    }

    public static void main(String[] args) throws Exception {
        steady();
        spike();
        overflow();
        spurts();
        unknownLength();
        streamsApart();
        player();
        settings();
        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** Runs the buffer from {@code from} to {@code to} in 1 ms steps. */
    private static void run(JitterBuffer b, Out o, long from, long to) {
        for (long t = from; t <= to; t += 1000) {
            o.now = t;
            for (Runnable r : b.due(t)) {
                r.run();
            }
        }
    }

    private static void steady() {
        JitterBuffer b = new JitterBuffer();
        Out o = new Out();
        // 50 frames of 20 ms, on time
        long t = 0;
        for (int i = 0; i < 50; i++) {
            run(b, o, t, t + 19_000);
            b.offer("b", "s", 200, 20_000, o.frame(i), t + 20_000);
            t += 20_000;
        }
        run(b, o, t, t + 400_000);
        check("steady: every frame sent, in order", o.sent.size() == 50 && inOrder(o));
        int firstAt = o.sent.get(0)[1];
        check("steady: the first frame waits for the 40 ms pre-buffer (sent at " + firstAt / 1000 + " ms)",
                firstAt >= 20_000 + 40_000 - 1000 && firstAt <= 20_000 + 41_000);
        check("steady: paced at 20 ms", spacing(o, 20_000, 1000));
        long[] c = b.counters("b");
        check("steady: no underruns, nothing dropped", c[1] == 0 && c[2] == 0);
        check("steady: the target stays 40 ms", b.targetUs("b", "s") == 40_000);
    }

    private static void spike() {
        JitterBuffer b = new JitterBuffer();
        Out o = new Out();
        // frames 0-9 on time; 10-16 held up 140 ms and arrive together; 17-29 on time again
        long t = 0;
        for (int i = 0; i < 30; i++) {
            long arrival = 20_000L * (i + 1);
            if (i >= 10 && i <= 16) {
                arrival = 20_000L * 18;
            }
            run(b, o, t, arrival - 1000);
            b.offer("b", "s", 200, 20_000, o.frame(i), arrival);
            t = arrival;
        }
        run(b, o, t, t + 1_000_000);
        check("spike: every frame sent, in order", o.sent.size() == 30 && inOrder(o));
        long[] c = b.counters("b");
        check("spike: one underrun (got " + c[1] + ")", c[1] == 1);
        long target = b.targetUs("b", "s");
        check("spike: the target grew by the time it ran dry (100 ms) to 140 ms (got " + target / 1000 + ")",
                target == 140_000);
        // the same spike again is absorbed now
        JitterBuffer b2 = b;
        Out o2 = new Out();
        long base = t + 1_000_000;
        t = base;
        for (int i = 0; i < 30; i++) {
            long arrival = base + 20_000L * (i + 1);
            if (i >= 10 && i <= 16) {
                arrival = base + 20_000L * 18;
            }
            run(b2, o2, t, arrival - 1000);
            b2.offer("b", "s", 200, 20_000, o2.frame(i), arrival);
            t = arrival;
        }
        run(b2, o2, t, t + 1_000_000);
        long[] c2 = b2.counters("b");
        check("spike again: no new underrun, the audio stays paced", c2[1] == 1 && o2.sent.size() == 30
                && spacing(o2, 20_000, 1000));
    }

    private static void overflow() {
        JitterBuffer b = new JitterBuffer();
        Out o = new Out();
        // 40 frames (800 ms) at once into a 200 ms buffer
        for (int i = 0; i < 40; i++) {
            b.offer("b", "s", 200, 20_000, o.frame(i), 0);
        }
        run(b, o, 0, 1_000_000);
        long[] c = b.counters("b");
        check("overflow: audio beyond 200 ms is dropped, oldest first (sent " + o.sent.size() + ", dropped " + c[2] + ")",
                o.sent.size() == 11 && c[2] == 29 && o.sent.get(0)[0] == 29 && o.sent.get(10)[0] == 39);
        check("overflow: what is left is paced", spacing(o, 20_000, 1000));
    }

    private static void spurts() {
        JitterBuffer b = new JitterBuffer();
        Out o = new Out();
        // a spike raises the target, then a long clean spurt and a pause lower it by 10 ms
        long t = 0;
        b.offer("b", "s", 300, 20_000, o.frame(0), 0);
        run(b, o, 0, 100_000);
        b.offer("b", "s", 300, 20_000, o.frame(1), 150_000);          // ran dry at 60 ms, 90 ms: target 130
        t = 150_000;
        long target = b.targetUs("b", "s");
        check("spurts: the gap within a spurt is an underrun (target " + target / 1000 + " ms)", target == 130_000);
        run(b, o, t, 400_000);
        // a pause longer than the maximum + 200 ms, then 3 s of steady audio
        t = 1_500_000;
        for (int i = 0; i < 150; i++) {
            run(b, o, t - 19_000, t - 1000);
            b.offer("b", "s", 300, 20_000, o.frame(2 + i), t);
            t += 20_000;
        }
        long[] c = b.counters("b");
        check("spurts: the pause was the end of a transmission, not an underrun", c[1] == 1);
        run(b, o, t, t + 1_000_000);
        // the next spurt: the clean 3 s spurt lowered the target
        b.offer("b", "s", 300, 20_000, o.frame(999), t + 2_000_000);
        check("spurts: a clean spurt of 2 s or more lowers the target by 10 ms (" + b.targetUs("b", "s") / 1000 + ")",
                b.targetUs("b", "s") == 120_000);
        check("spurts: counted (" + b.counters("b")[3] + ")", b.counters("b")[3] == 3);
    }

    private static void unknownLength() {
        JitterBuffer b = new JitterBuffer();
        Out o = new Out();
        for (int i = 0; i < 5; i++) {
            b.offer("b", "s", 200, 0, o.frame(i), 0);
        }
        run(b, o, 0, 300_000);
        check("unknown length: paced at 20 ms", o.sent.size() == 5 && spacing(o, 20_000, 1000));
        b = new JitterBuffer();
        Out o2 = new Out();
        b.offer("b", "s", 200, 60_000, o2.frame(0), 0);
        b.offer("b", "s", 200, 0, o2.frame(1), 0);
        run(b, o2, 0, 300_000);
        check("unknown length: the stream's last length (60 ms)", o2.sent.size() == 2
                && o2.sent.get(1)[1] - o2.sent.get(0)[1] == 60_000);
    }

    private static void streamsApart() {
        JitterBuffer b = new JitterBuffer();
        Out o = new Out();
        b.offer("b", "x", 200, 20_000, o.frame(1), 0);
        b.offer("b", "y", 200, 20_000, o.frame(2), 0);
        b.offer("c", "x", 100, 20_000, o.frame(3), 0);
        run(b, o, 0, 100_000);
        check("streams and endpoints are buffered apart", o.sent.size() == 3);
        Map<String, Object> r = b.report();
        String j = Json.toJson(r);
        check("report per endpoint: " + j, r.size() == 2 && j.contains("\"maxms\":200") && j.contains("\"maxms\":100")
                && j.contains("\"frames\":2"));
    }

    private static void player() throws Exception {
        JitterBuffer b = new JitterBuffer();
        List<Long> at = Collections.synchronizedList(new ArrayList<Long>());
        b.start("jitter-test");
        try {
            long t0 = System.nanoTime();
            for (int i = 0; i < 10; i++) {                       // a burst of 10 frames of 20 ms
                b.offer("b", "s", 300, 20_000, () -> at.add(System.nanoTime()), JitterBuffer.nowUs());
            }
            Thread.sleep(600);
            check("player: all 10 sent", at.size() == 10);
            if (at.size() == 10) {
                long span = (at.get(9) - at.get(0)) / 1_000_000;
                long first = (at.get(0) - t0) / 1_000_000;
                check("player: spread over about 180 ms (" + span + " ms), the first after the pre-buffer (" + first + " ms)",
                        span >= 150 && span <= 260 && first <= 80);
            }
        } finally {
            b.stop();
        }
        List<Long> late = Collections.synchronizedList(new ArrayList<Long>());
        b.offer("b", "s", 300, 20_000, () -> late.add(1L), JitterBuffer.nowUs());
        Thread.sleep(150);
        check("player: stopped sends nothing", late.isEmpty());
    }

    private static void settings() {
        SimwProperties p = new SimwProperties();
        p.set("router.kind", "comms");
        p.set("comms.audio.jittermaxms", "200");
        p.set("comms.audio.jittermaxms.remote", "350");
        p.set("comms.audio.jittermaxms.j2", "0");
        p.set("comms.audio.jittermaxms.big", "9000");
        p.set("comms.audio.jittermaxms.bad", "soon");
        RouterConfig rc = new RouterConfig("t", p, "t", null);
        check("settings: the default", rc.getCommsJitterMs() == 200);
        check("settings: per endpoint", rc.commsJitterMs("remote", EndpointType.COMMS) == 350
                && rc.commsJitterMs("j2", EndpointType.COMMS) == 0);
        check("settings: the default for a federation endpoint, not for J2J or Kafka",
                rc.commsJitterMs("a", EndpointType.COMMS) == 200 && rc.commsJitterMs("d", EndpointType.DIS7) == 200
                        && rc.commsJitterMs("j", EndpointType.J2J) == 0 && rc.commsJitterMs("k", EndpointType.KAFKA) == 0);
        check("settings: more than 2000 ms is cut, with a warning", rc.commsJitterMs("big", EndpointType.COMMS) == 2000
                && String.join(" ", rc.getWarnings()).contains("comms.audio.jittermaxms.big must be 0-2000"));
        check("settings: not a number is ignored, with a warning", !rc.getCommsJitterByEndpoint().containsKey("bad")
                && String.join(" ", rc.getWarnings()).contains("comms.audio.jittermaxms.bad must be a number"));
        SimwProperties q = new SimwProperties();
        q.set("router.kind", "comms");
        check("settings: off by default", new RouterConfig("t", q, "t", null).commsJitterMs("a", EndpointType.COMMS) == 0);
    }

    private static boolean inOrder(Out o) {
        for (int i = 0; i < o.sent.size(); i++) {
            if (i > 0 && o.sent.get(i)[0] <= o.sent.get(i - 1)[0]) {
                return false;
            }
        }
        return true;
    }

    /** Every gap between sends is {@code us} (± {@code tolerance}). */
    private static boolean spacing(Out o, long us, long tolerance) {
        for (int i = 1; i < o.sent.size(); i++) {
            long d = o.sent.get(i)[1] - o.sent.get(i - 1)[1];
            if (Math.abs(d - us) > tolerance) {
                System.out.println("    gap " + i + ": " + d + " µs");
                return false;
            }
        }
        return true;
    }

    private static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
        }
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
    }
}
