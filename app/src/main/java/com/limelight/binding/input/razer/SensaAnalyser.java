package com.limelight.binding.input.razer;

/**
 * DualSense haptics as Razer Sensa HD frames (DELOS-android#284): turns a DualSense haptics waveform into the keyframes of a
 * Kishi V3 Pro XL's frames, two bands per channel that play together: the detail and a deep body under it
 * ({@link SensaFrame#twoBandReport}). Ported 1:1 from DELOS for Apple's {@code SensaAnalyser.swift} (same names, numbers and
 * steps); pure Java with no platform types, shared with DELOS for Linux.
 *
 * <p>Input: units of signed 16-bit little-endian stereo PCM at 6 kHz (a PS5 sends 90 frames every 15 ms; left = left
 * actuator), or a whole multiple of it (Vibepollo's 48 kHz from a PC, brought down first). Each call to {@link #nextFrame}
 * takes the next 30 ms (180 frames) and, per channel:
 * <ol>
 *     <li>Splits it into the frame's four 7.5 ms keyframes (45 samples each): the RMS of each is the envelope.</li>
 *     <li>Finds the dominant frequency on the last 60 ms brought to 1.5 kHz (a 450 Hz low-pass, every 4th sample): 32
 *     Goertzel filters from 35 to 400 Hz on a Hann window, refined between neighbours. A new frequency replaces the current
 *     one only when it is {@link #SWITCH_RATIO} times as strong (no chatter); a frame whose energy lies mostly above 400 Hz
 *     (clicks, texture the actuators cannot play) plays at the channel's strongest high point instead.</li>
 *     <li>A keyframe {@link #ONSET_RATIO} times louder than the last 120 ms and than the keyframe before is an onset: it
 *     plays twice as strong at the channel's strongest low point (a 7.5 ms kick).</li>
 *     <li>Level × the user's controller rumble strength; below {@link #FLOOR} it is silence. Then the response correction
 *     ({@link SensaResponse}), a soft curve (level^0.6, so faint effects are felt) and the pad's amplitude curve
 *     ({@link RazerHaptics#amplitudeCode}).</li>
 *     <li>The deep body, the second band: from the content below {@link #DEEP_HZ}, at least {@link #BODY_SHARE} of the
 *     detail, with a slower release, at that content's pitch or the channel's strongest low point.</li>
 * </ol>
 * Units that come late leave keyframes without samples: they hold the last level, fading, for at most 60 ms; after that the
 * frame is silent and {@link RazerHapticsStream} stops the frames. Up to 45 ms of units waits; more is dropped, oldest first.
 *
 * <p>Not thread-safe: the owner serialises the calls ({@link RazerHapticsStream} does, under its lock).
 */
public final class SensaAnalyser {
    /** The input's sample rate. */
    public static final double INPUT_RATE = 6000.0;
    /** Samples of one keyframe: 7.5 ms. */
    static final int STEP_SAMPLES = 45;
    /** Samples of one 30 ms frame. */
    static final int FRAME_SAMPLES = STEP_SAMPLES * RazerHaptics.PAIRS_PER_CHANNEL;
    /** Every 4th low-passed sample is kept for the frequency: 1.5 kHz. */
    static final int DECIMATION = 4;
    /** The frequency window: 60 ms at 1.5 kHz. */
    static final int WINDOW_SAMPLES = 90;
    /** Samples waiting beyond this are dropped, oldest first, down to one frame. */
    static final int MAX_QUEUED = FRAME_SAMPLES * 3 / 2;
    /** The RMS that counts as full level. PSHaptics' full rumble (255) is a mean level of about 8 160, a sine's RMS of 9 060. */
    static final double FULL_SCALE = 9000.0;
    /** Levels (0...1, after the strength) below this are silence. */
    static final double FLOOR = 0.01;
    /** The soft curve's exponent. */
    static final double CURVE = 0.6;
    /** Keyframes without samples hold the last level for at most this many, fading by {@link #HOLD_DECAY} each. */
    static final int HOLD_STEPS = 8;
    static final double HOLD_DECAY = 0.7;
    /** The Goertzel bank. */
    static final double BANK_LOW_HZ = 35.0;
    static final double BANK_HIGH_HZ = 400.0;
    static final int BANK_SIZE = 32;
    /** How much stronger a new frequency must be than the current one to replace it. */
    static final double SWITCH_RATIO = 1.5;
    /** An onset: a keyframe this many times the mean of the last {@link #ONSET_HISTORY} keyframes (120 ms), and at least {@link #ONSET_FLOOR}. */
    static final double ONSET_RATIO = 3.0;
    static final int ONSET_HISTORY = 16;
    static final double ONSET_FLOOR = 0.03;
    static final double ONSET_BOOST = 2.0;
    /** A frame whose low-passed energy is below this share of its whole energy is texture above 400 Hz. */
    static final double LOW_SHARE = 0.25;
    /**
     * The deep body under the detail: a level from the signal's own content below {@link #DEEP_HZ} (4th-order low-pass,
     * × {@link #DEEP_GAIN}), at least {@link #BODY_SHARE} of the detail's level, falling by {@link #BODY_RELEASE} per keyframe
     * at most (a heavier tail), played at the low content's own frequency (35-95 Hz) or, when there is little, at the
     * channel's strongest point within 40-90 Hz.
     */
    static final double DEEP_HZ = 90.0;
    static final double DEEP_GAIN = 1.4;
    static final double BODY_SHARE = 0.5;
    static final double BODY_RELEASE = 0.8;
    /** A frame whose content below {@link #DEEP_HZ} has at least this share of its energy plays the body at that content's pitch. */
    static final double DEEP_SHARE = 0.1;
    static final double BODY_BANK_LOW_HZ = 35.0;
    static final double BODY_BANK_HIGH_HZ = 95.0;
    static final int BODY_BANK_SIZE = 7;
    /** Before a faster input (a PC's 48 kHz) is brought to {@link #INPUT_RATE}: two low-passes at 2.4 kHz, below its 3 kHz Nyquist. */
    private static final double ANTI_ALIAS_HZ = 2400.0;

    private static final double[] BANK_HERTZ = new double[BANK_SIZE];
    private static final double[] BANK_COEFFICIENT = new double[BANK_SIZE];
    private static final double BANK_SPACING = (BANK_HIGH_HZ - BANK_LOW_HZ) / (BANK_SIZE - 1);
    private static final double[] BODY_BANK_HERTZ = new double[BODY_BANK_SIZE];
    private static final double[] BODY_BANK_COEFFICIENT = new double[BODY_BANK_SIZE];
    private static final double BODY_BANK_SPACING = (BODY_BANK_HIGH_HZ - BODY_BANK_LOW_HZ) / (BODY_BANK_SIZE - 1);
    private static final double[] HANN = new double[WINDOW_SAMPLES];

    static {
        for (int i = 0; i < BANK_SIZE; i++) {
            BANK_HERTZ[i] = BANK_LOW_HZ + (BANK_HIGH_HZ - BANK_LOW_HZ) * i / (BANK_SIZE - 1);
            BANK_COEFFICIENT[i] = coefficient(BANK_HERTZ[i]);
        }
        for (int i = 0; i < BODY_BANK_SIZE; i++) {
            BODY_BANK_HERTZ[i] = BODY_BANK_LOW_HZ + (BODY_BANK_HIGH_HZ - BODY_BANK_LOW_HZ) * i / (BODY_BANK_SIZE - 1);
            BODY_BANK_COEFFICIENT[i] = coefficient(BODY_BANK_HERTZ[i]);
        }
        for (int i = 0; i < WINDOW_SAMPLES; i++) {
            HANN[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (WINDOW_SAMPLES - 1));
        }
    }

    /** The actuators' response; a feel calibration may replace it ({@link #setResponse}). */
    private SensaResponse response;
    /** The user's controller rumble strength, 0...100 %. */
    private int strength = 100;

    private final Queue queue = new Queue(1024);
    private final Channel[] channels = {new Channel(), new Channel()};
    private int decimationPhase;
    /** Per channel: the kick, texture and body frequencies (the response's strongest points). */
    private double[][] landmarks;

    /** The anti-alias filters (left, left, right, right) and decimation phase of a faster input ({@link #feed(byte[], int)}). */
    private Biquad[] antiAlias = new Biquad[0];
    private int antiAliasFactor = 1;
    private int antiAliasPhase;

    public SensaAnalyser() {
        this(SensaResponse.MICROPHONE);
    }

    public SensaAnalyser(SensaResponse response) {
        setResponse(response);
    }

    public SensaResponse getResponse() {
        return response;
    }

    public void setResponse(SensaResponse response) {
        this.response = response;
        landmarks = landmarks(response);
    }

    public int getStrength() {
        return strength;
    }

    public void setStrength(int strength) {
        this.strength = strength;
    }

    /** {@link #feed(byte[], int)} at {@link #INPUT_RATE}: a PS5's units. */
    public boolean feed(byte[] pcm) {
        return feed(pcm, (int) INPUT_RATE);
    }

    /**
     * Adds one unit of PCM at [sampleRate]: {@link #INPUT_RATE} (a PS5's units) or a whole multiple of it (Vibepollo's
     * 48 kHz units from a PC), which is low-passed and brought down to {@link #INPUT_RATE} first. Returns whether it holds
     * anything above the silence floor at the current strength, so a stopped stream knows to start.
     */
    public boolean feed(byte[] pcm, int sampleRate) {
        int factor = Math.max(1, sampleRate / (int) INPUT_RATE);
        if (factor > 1 && antiAliasFactor != factor) {
            antiAlias = new Biquad[4];
            for (int i = 0; i < 4; i++) antiAlias[i] = Biquad.lowPass(ANTI_ALIAS_HZ, sampleRate);
            antiAliasFactor = factor;
            antiAliasPhase = 0;
        }
        double squaresLeft = 0;
        double squaresRight = 0;
        int frames = 0;
        int i = 0;
        while (i + 4 <= pcm.length) {
            double left = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] & 0xFF) << 8);
            double right = (short) ((pcm[i + 2] & 0xFF) | (pcm[i + 3] & 0xFF) << 8);
            i += 4;
            if (factor > 1) {
                left = antiAlias[1].next(antiAlias[0].next(left));
                right = antiAlias[3].next(antiAlias[2].next(right));
                boolean keep = antiAliasPhase == 0;
                antiAliasPhase = (antiAliasPhase + 1) % factor;
                if (!keep) continue;
            }
            queue.append(left, right, channels[0].filter.next(left), channels[1].filter.next(right));
            squaresLeft += left * left;
            squaresRight += right * right;
            frames++;
        }
        if (frames == 0) return false;
        double loudest = Math.sqrt(Math.max(squaresLeft, squaresRight) / frames) / FULL_SCALE;
        return loudest * strength / 100 >= FLOOR;
    }

    /** Whether nothing waits and no level is held: the next frame is silent. */
    public boolean isIdle() {
        if (queue.count != 0) return false;
        for (Channel channel : channels) {
            boolean detail = channel.holds >= HOLD_STEPS || channel.lastLevel * strength / 100 < FLOOR;
            if (!detail || !(channel.body * BODY_RELEASE * strength / 100 < FLOOR)) return false;
        }
        return true;
    }

    /** Drops the samples still waiting (stale when the frames were stopped). */
    public void discardQueued() {
        queue.removeAll();
    }

    /** The keyframes of the next 30 ms. Silent ({@link SensaFrame#audible} false) when nothing waits and no level is held. */
    public SensaFrame nextFrame() {
        if (queue.count > MAX_QUEUED) queue.removeFirst(queue.count - FRAME_SAMPLES);
        int steps = RazerHaptics.PAIRS_PER_CHANNEL;
        double[][] stepSquares = new double[2][steps];
        double[][] deepSquares = new double[2][steps];
        int[] stepCounts = new int[steps];
        double[] lowSquares = new double[2];
        double[] rawSquares = new double[2];
        for (int step = 0; step < steps; step++) {
            int count = Math.min(STEP_SAMPLES, queue.count);
            stepCounts[step] = count;
            for (int n = 0; n < count; n++) {
                queue.removeFirst();
                double left = queue.left, right = queue.right, lowLeft = queue.lowLeft, lowRight = queue.lowRight;
                stepSquares[0][step] += left * left;
                stepSquares[1][step] += right * right;
                rawSquares[0] += left * left;
                rawSquares[1] += right * right;
                lowSquares[0] += lowLeft * lowLeft;
                lowSquares[1] += lowRight * lowRight;
                double deepLeft = channels[0].deepen(lowLeft), deepRight = channels[1].deepen(lowRight);
                deepSquares[0][step] += deepLeft * deepLeft;
                deepSquares[1][step] += deepRight * deepRight;
                if (decimationPhase == 0) {
                    channels[0].push(lowLeft);
                    channels[1].push(lowRight);
                }
                decimationPhase = (decimationPhase + 1) % DECIMATION;
            }
        }
        RazerPair[][] pairs = new RazerPair[2][steps];
        RazerPair[][] bodies = new RazerPair[2][steps];
        for (int c = 0; c < 2; c++) {
            double raw = rawSquares[c];
            double low = lowSquares[c];
            if (raw > 0) track(c);
            boolean texture = raw > 0 && low < LOW_SHARE * raw;
            double hertz = texture ? landmarks[c][1] : (channels[c].hasHertz ? channels[c].hertz : landmarks[c][0]);
            double deep = 0;
            for (double square : deepSquares[c]) deep += square;
            double bodyHertz = raw > 0 && deep >= DEEP_SHARE * raw ? lowPeak(c) : landmarks[c][2];
            for (int step = 0; step < steps; step++) {
                double level = keyframe(c, stepSquares[c][step], stepCounts[step], hertz, pairs[c], step);
                double deepLevel = stepCounts[step] > 0 ? Math.sqrt(deepSquares[c][step] / stepCounts[step]) / FULL_SCALE : 0;
                bodies[c][step] = body(c, Math.max(deepLevel * DEEP_GAIN, level * BODY_SHARE), stepCounts[step] > 0, bodyHertz);
            }
        }
        return new SensaFrame(pairs[0], pairs[1], bodies[0], bodies[1]);
    }

    /**
     * One keyframe of channel [c]'s deep body heading for [target] (0...1, before the strength): it rises at once and falls
     * by {@link #BODY_RELEASE} per keyframe at most. Without [samples] (units late or ended) it fades as the held detail does
     * and ends with it.
     */
    private RazerPair body(int c, double target, boolean samples, double hertz) {
        Channel channel = channels[c];
        double level = samples ? Math.max(target, channel.body * BODY_RELEASE)
                : channel.holds < HOLD_STEPS ? channel.body * HOLD_DECAY : 0;
        channel.body = level;
        return pair(c, level * strength / 100, hertz);
    }

    /** The pair for [level] (0...1, after the strength) at [hertz]: silent below {@link #FLOOR}, else corrected, curved and coded. */
    private RazerPair pair(int c, double level, double hertz) {
        if (!(level >= FLOOR)) return new RazerPair(0, RazerHaptics.frequencyIndex(hertz));
        double corrected = Math.min(1, level * response.gain(c, hertz));
        return new RazerPair(RazerHaptics.amplitudeCode(Math.pow(corrected, CURVE)), RazerHaptics.frequencyIndex(hertz));
    }

    /** The strongest frequency of channel [c]'s window between 35 and 95 Hz. */
    private double lowPeak(int c) {
        double[] powers = new double[BODY_BANK_SIZE];
        int best = 0;
        for (int i = 0; i < BODY_BANK_SIZE; i++) {
            powers[i] = goertzel(c, BODY_BANK_COEFFICIENT[i]);
            if (powers[i] > powers[best]) best = i;
        }
        double peak = BODY_BANK_HERTZ[best];
        if (best > 0 && best < powers.length - 1 && powers[best] > 0) {
            double a = Math.log(Math.max(powers[best - 1], Double.MIN_NORMAL)), b = Math.log(powers[best]);
            double g = Math.log(Math.max(powers[best + 1], Double.MIN_NORMAL));
            double denominator = a - 2 * b + g;
            if (denominator < 0) peak += 0.5 * (a - g) / denominator * BODY_BANK_SPACING;
        }
        return Math.min(BODY_BANK_HIGH_HZ, Math.max(BODY_BANK_LOW_HZ, peak));
    }

    /**
     * One keyframe of channel [c] from its samples' [squares] over [count] samples into [out] at [index]; returns its level
     * (0...1, before the strength).
     */
    private double keyframe(int c, double squares, int count, double hertz, RazerPair[] out, int index) {
        Channel channel = channels[c];
        double level;
        boolean onset = false;
        if (count > 0) {
            level = Math.sqrt(squares / count) / FULL_SCALE;
            channel.holds = 0;
            double sum = 0;
            for (double h : channel.history) sum += h;
            double mean = sum / ONSET_HISTORY;
            // Against the keyframe before too, so only the first keyframe of a rise kicks
            onset = level > ONSET_RATIO * Math.max(mean, channel.lastLevel) && level >= ONSET_FLOOR;
        } else if (channel.holds < HOLD_STEPS) {
            level = channel.lastLevel * HOLD_DECAY;
            channel.holds++;
        } else {
            level = 0;
        }
        channel.remember(level);
        double scaled = level * strength / 100;
        if (onset && scaled >= FLOOR) {
            scaled = Math.min(1, scaled * ONSET_BOOST);
            hertz = landmarks[c][0];
        }
        out[index] = pair(c, scaled, hertz);
        return level;
    }

    /** Updates channel [c]'s dominant frequency from its window. */
    private void track(int c) {
        int best = 0;
        double[] powers = new double[BANK_SIZE];
        for (int i = 0; i < BANK_SIZE; i++) {
            powers[i] = goertzel(c, BANK_COEFFICIENT[i]);
            if (powers[i] > powers[best]) best = i;
        }
        if (!(powers[best] > 0)) return;
        double peak = BANK_HERTZ[best];
        if (best > 0 && best < BANK_SIZE - 1) {
            double a = Math.log(Math.max(powers[best - 1], Double.MIN_NORMAL));
            double b = Math.log(powers[best]);
            double g = Math.log(Math.max(powers[best + 1], Double.MIN_NORMAL));
            double denominator = a - 2 * b + g;
            if (denominator < 0) peak += 0.5 * (a - g) / denominator * BANK_SPACING;
        }
        peak = Math.min(BANK_HIGH_HZ, Math.max(BANK_LOW_HZ, peak));
        Channel channel = channels[c];
        if (!channel.hasHertz) {
            channel.hertz = peak;
            channel.hasHertz = true;
            return;
        }
        // The same component drifting is followed; another one takes over only when clearly stronger
        if (Math.abs(peak - channel.hertz) <= BANK_SPACING
                || powers[best] > SWITCH_RATIO * goertzel(c, coefficient(channel.hertz))) {
            channel.hertz = peak;
        }
    }

    private double goertzel(int c, double coefficient) {
        double s1 = 0, s2 = 0;
        double[] window = channels[c].window;
        int index = channels[c].windowNext;
        for (int i = 0; i < WINDOW_SAMPLES; i++) {
            double s0 = window[index] * HANN[i] + coefficient * s1 - s2;
            s2 = s1;
            s1 = s0;
            index = index + 1 == WINDOW_SAMPLES ? 0 : index + 1;
        }
        return s1 * s1 + s2 * s2 - coefficient * s1 * s2;
    }

    private static double coefficient(double hertz) {
        return 2 * Math.cos(2 * Math.PI * hertz / (INPUT_RATE / DECIMATION));
    }

    private static double[][] landmarks(SensaResponse response) {
        double[][] landmarks = new double[2][];
        for (int c = 0; c < 2; c++) {
            landmarks[c] = new double[]{response.strongest(c, 40, 160), response.strongest(c, 250, 400), response.strongest(c, 40, 90)};
        }
        return landmarks;
    }

    /** One channel's state. */
    private static final class Channel {
        final Biquad filter = Biquad.lowPass(450, INPUT_RATE);
        final Biquad deep0 = Biquad.lowPass(DEEP_HZ, INPUT_RATE);
        final Biquad deep1 = Biquad.lowPass(DEEP_HZ, INPUT_RATE);
        /** The deep body's level (0...1, before the strength). */
        double body;
        /** The last 60 ms at 1.5 kHz, a ring; {@link #windowNext} is the oldest. */
        final double[] window = new double[WINDOW_SAMPLES];
        int windowNext;
        boolean hasHertz;
        double hertz;
        double lastLevel;
        int holds = HOLD_STEPS;
        final double[] history = new double[ONSET_HISTORY];
        int historyNext;

        /** The next sample below {@link #DEEP_HZ}: two low-passes in a row. */
        double deepen(double sample) {
            return deep1.next(deep0.next(sample));
        }

        void push(double sample) {
            window[windowNext] = sample;
            windowNext = windowNext + 1 == window.length ? 0 : windowNext + 1;
        }

        void remember(double level) {
            lastLevel = level;
            history[historyNext] = level;
            historyNext = historyNext + 1 == history.length ? 0 : historyNext + 1;
        }
    }

    /** A second-order filter (RBJ cookbook), direct form I. */
    static final class Biquad {
        final double b0, b1, b2, a1, a2;
        double x1, x2, y1, y2;

        Biquad(double b0, double b1, double b2, double a1, double a2) {
            this.b0 = b0;
            this.b1 = b1;
            this.b2 = b2;
            this.a1 = a1;
            this.a2 = a2;
        }

        static Biquad lowPass(double hertz, double rate) {
            double w = 2 * Math.PI * hertz / rate;
            double alpha = Math.sin(w) / (2 * 0.7071);
            double a0 = 1 + alpha;
            return new Biquad((1 - Math.cos(w)) / 2 / a0, (1 - Math.cos(w)) / a0, (1 - Math.cos(w)) / 2 / a0,
                    -2 * Math.cos(w) / a0, (1 - alpha) / a0);
        }

        double next(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = y;
            return y;
        }
    }

    /** Waiting stereo samples, raw and low-passed, in a fixed ring; {@link #removeFirst()} leaves the sample in the fields. */
    static final class Queue {
        private final double[] lefts, rights, lowLefts, lowRights;
        private int head;
        int count;
        double left, right, lowLeft, lowRight;

        Queue(int capacity) {
            lefts = new double[capacity];
            rights = new double[capacity];
            lowLefts = new double[capacity];
            lowRights = new double[capacity];
        }

        void append(double l, double r, double lowL, double lowR) {
            if (count == lefts.length) removeFirst(1);
            int at = (head + count) % lefts.length;
            lefts[at] = l;
            rights[at] = r;
            lowLefts[at] = lowL;
            lowRights[at] = lowR;
            count++;
        }

        void removeFirst() {
            left = lefts[head];
            right = rights[head];
            lowLeft = lowLefts[head];
            lowRight = lowRights[head];
            removeFirst(1);
        }

        void removeFirst(int n) {
            n = Math.min(n, count);
            head = (head + n) % lefts.length;
            count -= n;
        }

        void removeAll() {
            head = 0;
            count = 0;
        }
    }
}
