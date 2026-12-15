package com.simweaver.junction.router.audio;

import com.simweaver.common.json.Json;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The adaptive audio jitter buffer of the HLA Comms router (0.14.9, {@code comms.audio.jittermaxms}).
 * It knows nothing of HLA Comms: frames are {@link Runnable}s with a length.
 *
 * <p>Audio frames for a destination endpoint are held per stream (one sender on one channel, one
 * radio transmitter) and sent on at the pace of their own length, so that a burst that arrives
 * after a latency spike reaches the clients as steady audio instead of a gap and a burst.
 *
 * <ul>
 *   <li><b>Pre-buffer:</b> a stream starts playing when its first frame has waited the target
 *       delay, or the audio after the first frame already covers it (a burst). So every frame
 *       may come up to the target late without a gap. The target starts at
 *       {@link #START_TARGET_US} (at most the maximum).</li>
 *   <li><b>Underrun:</b> when a frame is due and none is there, the stream pauses and refills to
 *       its target before it goes on (one longer pause instead of many short gaps). When the next
 *       frame comes within the talk-spurt gap, the pause was jitter: the target grows by the time
 *       waited, up to the maximum.</li>
 *   <li><b>Shrinking:</b> a talk spurt of at least {@link #CLEAN_SPURT_US} without an underrun
 *       lowers the target by {@link #STEP_DOWN_US} for the next one, down to the start target.</li>
 *   <li><b>Overflow:</b> audio beyond the maximum is dropped, oldest first, so the delay never
 *       grows past it.</li>
 *   <li>A gap longer than the maximum plus {@link #SPURT_GAP_US} ends a talk spurt: the next one
 *       starts with a fresh pre-buffer, so delay never builds up across transmissions.</li>
 * </ul>
 *
 * <p>The logic ({@link #offer}, {@link #due}) takes the time as an argument, so it can be tested
 * without a clock; {@link #start} runs it on a thread of its own that sends the due frames
 * (endpoints' sends are thread-safe). Frames are never reordered: HLA Comms audio carries no
 * sequence number.
 */
public final class JitterBuffer {

    private static final Logger LOG = Logger.getLogger(JitterBuffer.class.getName());

    /** The largest maximum accepted ({@code comms.audio.jittermaxms}). */
    public static final int MAX_LIMIT_MS = 2000;
    static final long START_TARGET_US = 40_000;
    static final long STEP_DOWN_US = 10_000;
    static final long MIN_STEP_UP_US = 20_000;
    static final long CLEAN_SPURT_US = 2_000_000;
    static final long SPURT_GAP_US = 200_000;
    static final long FORGET_US = 30_000_000;
    /** A frame whose length cannot be told counts as this long (the usual Comms frame). */
    static final long DEFAULT_FRAME_US = 20_000;
    /** The player waits at most this long between looks. */
    private static final long MAX_WAIT_US = 50_000;

    private static final class Frame {
        final long durUs;
        final long arrivalUs;
        final Runnable send;

        Frame(long durUs, long arrivalUs, Runnable send) {
            this.durUs = durUs;
            this.arrivalUs = arrivalUs;
            this.send = send;
        }
    }

    private static final class Stream {
        final Totals totals;
        final long maxUs;
        final ArrayDeque<Frame> q = new ArrayDeque<Frame>();
        long depthUs;
        long targetUs;
        boolean playing;
        long nextPlayUs;
        long emptySinceUs = -1;
        long lastArrivalUs;
        long spurtStartUs;
        boolean spurtUnderrun;
        long lastDurUs = DEFAULT_FRAME_US;

        Stream(Totals totals, long maxUs, long now) {
            this.totals = totals;
            this.maxUs = maxUs;
            this.targetUs = Math.min(maxUs, START_TARGET_US);
            this.spurtStartUs = now;
            this.lastArrivalUs = now;
        }
    }

    /** Counters of one destination endpoint. */
    static final class Totals {
        final int maxMs;
        long frames;
        long underruns;
        long dropped;
        long spurts;

        Totals(int maxMs) {
            this.maxMs = maxMs;
        }
    }

    private final Map<String, Stream> streams = new LinkedHashMap<String, Stream>();
    private final Map<String, Totals> totals = new LinkedHashMap<String, Totals>();
    private Thread player;
    private volatile boolean running;

    // ------------------------------------------------------------------ logic

    /**
     * A frame for a destination endpoint.
     *
     * @param endpoint the destination endpoint id
     * @param stream   the stream within it (sender and channel, or transmitter)
     * @param maxMs    the endpoint's maximum delay (more than 0)
     * @param durUs    the frame's length in microseconds; 0 or less: unknown (the stream's last, or 20 ms)
     * @param send     sends the frame (run by the player, outside the lock)
     * @param nowUs    the time, microseconds
     */
    public synchronized void offer(String endpoint, String stream, int maxMs, long durUs, Runnable send, long nowUs) {
        Totals t = totals.get(endpoint);
        if (t == null || t.maxMs != maxMs) {
            t = new Totals(maxMs);
            totals.put(endpoint, t);
        }
        String key = endpoint + "|" + stream;
        Stream s = streams.get(key);
        if (s == null || s.totals != t) {
            s = new Stream(t, maxMs * 1000L, nowUs);
            streams.put(key, s);
            t.spurts++;
        }
        if (durUs <= 0) {
            durUs = s.lastDurUs;
        }
        s.lastDurUs = durUs;
        if (s.emptySinceUs >= 0 && s.q.isEmpty() && !s.playing) {
            long gap = nowUs - s.emptySinceUs;
            if (gap <= s.maxUs + SPURT_GAP_US) {
                // the stream ran dry within a talk spurt: it needed a deeper buffer
                t.underruns++;
                s.spurtUnderrun = true;
                s.targetUs = Math.min(s.maxUs, s.targetUs + Math.max(MIN_STEP_UP_US, gap));
            } else {
                endSpurt(s, nowUs);
            }
            s.emptySinceUs = -1;
        }
        s.lastArrivalUs = nowUs;
        s.q.addLast(new Frame(durUs, nowUs, send));
        s.depthUs += durUs;
        while (s.q.size() > 1 && s.depthUs > s.maxUs + s.lastDurUs) {
            Frame old = s.q.pollFirst();
            s.depthUs -= old.durUs;
            t.dropped++;
        }
        notifyAll();
    }

    private static void endSpurt(Stream s, long nowUs) {
        if (!s.spurtUnderrun && s.lastArrivalUs - s.spurtStartUs >= CLEAN_SPURT_US) {
            s.targetUs = Math.max(Math.min(s.maxUs, START_TARGET_US), s.targetUs - STEP_DOWN_US);
        }
        s.spurtStartUs = nowUs;
        s.spurtUnderrun = false;
        s.totals.spurts++;
    }

    /**
     * @return the frames due at this time, in order (to be sent outside the lock)
     */
    public synchronized List<Runnable> due(long nowUs) {
        List<Runnable> out = new ArrayList<Runnable>();
        for (Iterator<Stream> it = streams.values().iterator(); it.hasNext();) {
            Stream s = it.next();
            // the target is the slack a frame gets: the first frame has waited it, or what comes after
            // the first frame already covers it (a burst)
            if (!s.playing && !s.q.isEmpty() && (s.depthUs - s.q.peekFirst().durUs >= s.targetUs
                    || nowUs - s.q.peekFirst().arrivalUs >= s.targetUs)) {
                s.playing = true;
                s.nextPlayUs = nowUs;
            }
            if (s.playing && nowUs - s.nextPlayUs > 4 * s.maxUs + 200_000) {
                s.nextPlayUs = nowUs;                 // the player was held up: do not rush the backlog out
            }
            while (s.playing && s.nextPlayUs <= nowUs) {
                Frame f = s.q.pollFirst();
                if (f == null) {
                    s.playing = false;
                    s.emptySinceUs = s.nextPlayUs;    // when the next frame was needed
                    break;
                }
                s.depthUs -= f.durUs;
                s.nextPlayUs += f.durUs;
                s.totals.frames++;
                out.add(f.send);
            }
            if (!s.playing && s.q.isEmpty() && nowUs - s.lastArrivalUs > FORGET_US) {
                it.remove();
            }
        }
        return out;
    }

    /** @return how long the player may wait from now, microseconds */
    public synchronized long waitUs(long nowUs) {
        long w = MAX_WAIT_US;
        for (Stream s : streams.values()) {
            if (s.playing) {
                w = Math.min(w, s.nextPlayUs - nowUs);
            } else if (!s.q.isEmpty()) {
                w = Math.min(w, s.q.peekFirst().arrivalUs + s.targetUs - nowUs);
            }
        }
        return Math.max(0, w);
    }

    /** @return the counters and current state per destination endpoint */
    public synchronized Map<String, Object> report() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Totals> e : totals.entrySet()) {
            Totals t = e.getValue();
            int active = 0;
            long target = 0;
            long depth = 0;
            for (Stream s : streams.values()) {
                if (s.totals == t) {
                    if (s.playing || !s.q.isEmpty()) {
                        active++;
                        depth = Math.max(depth, s.depthUs);
                    }
                    target = Math.max(target, s.targetUs);
                }
            }
            out.put(e.getKey(), Json.object().put("maxms", t.maxMs).put("streams", active)
                    .put("targetms", target / 1000).put("depthms", depth / 1000).put("frames", t.frames)
                    .put("underruns", t.underruns).put("dropped", t.dropped).put("spurts", t.spurts));
        }
        return out;
    }

    /** @return the counters of an endpoint, or null (tests) */
    public synchronized long[] counters(String endpoint) {
        Totals t = totals.get(endpoint);
        return t == null ? null : new long[] {t.frames, t.underruns, t.dropped, t.spurts};
    }

    /** @return the target delay of a stream in microseconds, or -1 (tests) */
    public synchronized long targetUs(String endpoint, String stream) {
        Stream s = streams.get(endpoint + "|" + stream);
        return s == null ? -1 : s.targetUs;
    }

    // ------------------------------------------------------------------ player

    public static long nowUs() {
        return System.nanoTime() / 1000;
    }

    /** Starts the player thread (once). */
    public synchronized void start(String name) {
        if (player != null) {
            return;
        }
        running = true;
        player = new Thread(this::play, name);
        player.setDaemon(true);
        player.setPriority(Thread.MAX_PRIORITY);
        player.start();
    }

    /** Stops the player; frames still held are dropped. */
    public void stop() {
        Thread t;
        synchronized (this) {
            running = false;
            t = player;
            player = null;
            streams.clear();
            notifyAll();
        }
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void play() {
        while (running) {
            List<Runnable> out = due(nowUs());
            for (Runnable r : out) {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    LOG.log(Level.FINE, "jitter buffer: a send failed", e);
                }
            }
            synchronized (this) {
                if (!running) {
                    break;
                }
                long w = waitUs(nowUs());
                if (w > 0) {
                    try {
                        // wait(ms, ns): sub-millisecond waits matter little; at least 1 ms
                        wait(Math.max(1, w / 1000));
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            }
        }
    }
}
