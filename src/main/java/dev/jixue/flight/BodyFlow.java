package dev.jixue.flight;

import dev.jixue.math.Easing;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Motion input for the spine constraints. All times are in game ticks. */
final class BodyFlow {
    private final Flight.Spring1D attention = new Flight.Spring1D(), swivel = new Flight.Spring1D();
    private final Flight.Spring1D gather = new Flight.Spring1D(), surge = new Flight.Spring1D(),
            bow = new Flight.Spring1D(), absorb = new Flight.Spring1D();
    private final Flight.Spring1D compression = new Flight.Spring1D(), propulsion = new Flight.Spring1D();
    private final Vector3f sight = new Vector3f();
    private float lost, side, search, energy, gazeWeight;
    private Vec3 lastEye;

    private record Sample(float yaw, float pitch, float bank, float turn, float arch, float push, float strike,
            float climb, float tail, float power, float flex) {
    }

    // 24 ticks of continuous unwrapped headings, sampled at the solver cadence.
    private final Sample[] memory = new Sample[74];
    private int cursor;
    private final float[] roll = new float[Flight.LINKS], localBank = new float[Flight.LINKS];
    private final float[] liftCue = new float[Flight.LINKS], bendCue = new float[Flight.LINKS];
    private final float[] stroke = new float[Flight.LINKS];

    float bank(int i) {
        return localBank[i];
    }

    float tailLift(int i) {
        return liftCue[i];
    }

    float tailBend(int i) {
        return bendCue[i];
    }

    float stroke(int i) {
        return stroke[i];
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float envelope(float u, float center, float radius) {
        return (float) Easing.smooth(1 - Math.abs(u - center) / radius);
    }

    // Signed specific acceleration, in blocks/tick². Sample once per step,
    // before saving the pose, so the rear does not anticipate the shoulders.
    void load(float speed, float acceleration, float climb, float bankRate, float dt) {
        float cruise = (float) Easing.smooth(speed / .33f);
        float drive = Math.clamp(8 * acceleration + .75f * Math.max(0, climb), -.55f, .47f);
        float glide = (float) Easing.smooth((-climb - .06f) / .32f);
        propulsion.step(Math.clamp(.32f + .49f * cruise + drive - .30f * glide, .16f, 1.22f), .66f, dt);
        float force = Math.clamp(-8 * acceleration + 1.8f * Math.abs(bankRate), -.48f, 1f);
        compression.elastic(force, .83f, .64f, dt);
    }

    void reset() {
        attention.reset(0);
        swivel.reset(0);
        gather.reset(0);
        surge.reset(0);
        bow.reset(0);
        absorb.reset(0);
        compression.reset(0);
        propulsion.reset(.32f);
        side = search = energy = 0;
        gazeWeight = 1;
        lastEye = null;
        lost = 100;
        java.util.Arrays.fill(memory, null);
    }

    void advance(Vec3 origin, Vector3f socket, Vec3 eye, float yaw, float pitch, float bank,
            float thrust, float strike, float cast, float stagger, float climb, float tail, float flying, float dt) {
        advance(origin, socket, eye, yaw, pitch, bank, thrust, strike, cast, stagger, climb, tail, flying, 0f, dt);
    }

    void advance(Vec3 origin, Vector3f socket, Vec3 eye, float yaw, float pitch, float bank,
            float thrust, float strike, float cast, float stagger, float climb, float tail, float flying,
            float combat, float dt) {
        advance(origin, socket, eye, yaw, pitch, bank, thrust, strike, cast, stagger, climb, tail, flying, combat, 0f,
                dt);
    }

    void advance(Vec3 origin, Vector3f socket, Vec3 eye, float yaw, float pitch, float bank,
            float thrust, float strike, float cast, float stagger, float climb, float tail, float flying,
            float combat, float headLook, float dt) {
        if (eye != null) {
            lastEye = eye;
            lost = 0;
        } else
            lost += dt;
        // Keep the last *seen* point briefly. Don't keep following an occluded player.
        if (lastEye != null && lost < 36) {
            sight.set((float) (lastEye.x - origin.x) - socket.x,
                    (float) (lastEye.y - origin.y) - Flight.RENDER_Y_OFFSET - socket.y,
                    (float) (lastEye.z - origin.z) - socket.z);
            if (sight.lengthSquared() > .01f) {
                sight.normalize();
                float x = (float) Math.cos(yaw) * sight.x + (float) Math.sin(yaw) * sight.z;
                float z = (float) Math.cos(yaw) * sight.z - (float) Math.sin(yaw) * sight.x;
                // Keep the same turning shoulder when the player crosses directly behind.
                if (x * x + z * z > .015f && (z >= 0 || Math.abs(x) > .16f || side == 0))
                    side = Math.clamp((float) Math.atan2(x, z), -1.15f, 1.15f);
            }
        }
        float blend = (1 - cast) * (1 - stagger);
        // Relaxed predatory gaze in flight: glance gracefully rather than snapping the neck like a turret.
        gazeWeight = 1f - (.78f - .26f * combat) * flying;
        float watch = attention.step(lost <= 4 ? 1 : 0, lost <= 4 ? (.62f + .16f * combat) : .30f, dt) * blend
                * gazeWeight;
        search = .12f * blend * (1f - flying) * envelope(lost, 18, 14) * Math.signum(side);
        float turn = swivel.step((.30f + .06f * combat) * side * watch + .5f * search, .32f + .06f * combat, dt);
        float carry = absorb.step(Math.clamp(.45f * headLook, -.20f, .20f) * (1 - stagger), .34f, dt);
        bow.step(watch * Math.clamp((-.36f - .05f * combat) * sight.y - .08f - .48f * pitch, 0f, .34f),
                .34f, dt);
        float arch = gather.step(watch, .31f, dt);
        energy = surge.step(thrust, .38f, dt);
        Sample frame = new Sample(yaw, pitch, bank, turn + carry, arch, energy, strike, climb, tail,
                propulsion.val, compression.val);
        cursor = (cursor + 1) % memory.length;
        if (memory[cursor] == null)
            java.util.Arrays.fill(memory, frame);
        memory[cursor] = frame;
    }

    float neck() {
        return memory[cursor].turn;
    }

    float headCarry() {
        return absorb.val;
    }

    float bow() {
        return bow.val;
    }

    float focus() {
        return attention.val * gazeWeight;
    }

    float search() {
        return search;
    }

    float sightYaw(Vector3f fwd, Vector3f right) {
        float x = sight.dot(right), z = sight.dot(fwd);
        if (z < 0 && Math.abs(x) < .22f)
            x = Math.copySign(Math.abs(x), side);
        return Math.clamp((float) Math.atan2(x, z), -.48f, .48f);
    }

    float sightDip(Vector3f up) {
        return Math.clamp(-(float) Math.asin(Math.clamp(sight.dot(up), -1f, 1f)), -.36f, .46f);
    }

    float twist(int i) {
        return roll[i];
    }

    // Modify the tangent BEFORE integration. The existing joint, terrain and
    // self-contact constraints still have the final say over every position.
    void shape(int i, Vector3f dir, float phase, float dt, float flying, float action, float stagger,
            float ground, float amplitude, float stream, float clearFlight) {
        shape(i, dir, phase, dt, flying, action, stagger, ground, amplitude, stream, clearFlight, 0f);
    }

    void shape(int i, Vector3f dir, float phase, float dt, float flying, float action, float stagger,
            float ground, float amplitude, float stream, float clearFlight, float combat) {
        float u = Flight.arc[i] / Flight.arc[Flight.LINKS - 1];
        float delay = (16 + 6 * (1 - flying)) * u / dt;
        int slot = Math.floorMod(cursor - (int) delay, memory.length);
        Sample a = memory[slot], b = memory[(slot + memory.length - 1) % memory.length], now = memory[cursor];
        float t = delay - (int) delay;
        float turn = mix(a.turn, b.turn, t), arch = mix(a.arch, b.arch, t);
        float bank = mix(a.bank, b.bank, t), push = mix(a.push, b.push, t);
        float pulse = mix(a.strike, b.strike, t);
        localBank[i] = bank;
        liftCue[i] = mix(a.climb, b.climb, t);
        bendCue[i] = mix(a.tail, b.tail, t);
        float mobility = (1 - action) * (1 - .72f * stagger);
        float vertical = 1 - .84f * ground;
        float lag = Math.clamp(now.yaw - mix(a.yaw, b.yaw, t), -1.55f, 1.55f);
        float lagScale = mobility * (1f - stream);
        dir.rotateY(lag * lagScale);
        dir.y += lagScale * vertical * (mix(a.pitch, b.pitch, t) - now.pitch);
        dir.normalize();

        float lead = 1 - (float) Easing.smooth((u - .025f) / .15f), chest = envelope(u, .225f, .155f);
        float waist = envelope(u, .48f, .21f), tip = (float) Easing.smooth((u - .70f) / .26f);
        // Eyes and neck lead. Keep the correction small through the waist.
        // Propagate the neck cue into the shoulders. The stored path already
        // carries the full heading behind them, so only add the transient here.
        float carry = mobility * clearFlight * stream * envelope(u, .19f, .18f);
        dir.rotateY(.36f * carry * lag);
        dir.y += .48f * carry * vertical * Math.clamp(now.pitch - mix(a.pitch, b.pitch, t), -.55f, .55f);
        float hoverScale = 1f - 0.80f * flying;
        // Let the turn relax behind the atlas instead of counter-steering
        // against the socket trail while tracking a target.
        float yaw = turn * (lead - .48f * arch * envelope(u, .105f, .063f) + hoverScale * (-.67f * chest + .38f * waist - .74f * tip));
        yaw += .36f * bank * tip - .16f * bank * waist;
        dir.rotateY(yaw * (1 - action));
        float ribcage = Flight.chestWeight(i), loin = Flight.waistWeight(i);
        float active = clearFlight * (1f - .52f * ground);
        // Wavelength stays constant when crossing a clearance or speed
        // threshold, so the traveling crest cannot jump along the spine.
        // Long sweeping celestial wavelength eliminates worm-like wriggling.
        float kWave = .165f * (1.05f - 0.10f * u);
        float stride = phase - Flight.arc[i] / Flight.SIZE * kWave;
        float beat = stride + (0.10f + 0.03f * u) * (float) Math.sin(stride * .5f) + .14f * push;
        float bend = (float) Math.sin(beat);
        float lift = (float) Math.cos(.75f * beat - .43f);
        stroke[i] = bend;
        float wave = mobility * amplitude * (.062f + .125f * flying + .04f * push) * (1 - .14f * arch * hoverScale)
                * (.40f + .46f * u + .18f * tip) * (float) Easing.smooth(u / .11f);
        // The ribs move together while the loin and tail carry the power
        // stroke. Acceleration adds effort without changing the travel speed.
        wave *= 1f + active * (.24f + .38f * loin + .18f * tip - .38f * ribcage) * (float) Easing.smooth((u - .13f) / .24f);
        wave += active * mobility * .038f * Math.max(0f, push) * (loin + .45f * tip);
        wave *= mix(a.power, b.power, t);
        float sideways = wave * bend * (1 + .08f * ground);
        float x = dir.x, z = dir.z;
        dir.x -= z * sideways;
        dir.z += x * sideways;
        float breath = (float) Math.sin(.52f * phase - 3.2f * u + .20f * lift);
        // A quiet second beat expands the ribcage in hover. Keep the hips
        // and fan on the delayed propulsion wave instead of a second oscillator.
        if (chest + waist > 0)
            breath += .32f * hoverScale * (1f - .5f * combat) * (float) Math.sin(.83f * phase - 2f * u);
        float rear = envelope(u, .84f, .14f);
        float arc = arch * hoverScale
                * (.24f * envelope(u, .081f, .08f) - .34f * chest - .09f * waist + .32f * rear - .10f * tip);
        float recoil = .085f * Math.min(1.1f, pulse) * (.30f + .70f * u) * (float) Math.cos(3.4f * u);
        float vertWave = (0.10f + 0.09f * (1f - flying)) * wave * lift;
        float liftLoad = Math.clamp((now.climb - liftCue[i]) * 1.15f, -.55f, .55f);
        float gather = active * mobility
                * (.08f * push * (ribcage - .72f * loin) - .06f * liftLoad * (ribcage - .62f * loin));
        float rise = vertWave + gather + mobility * (arc + recoil + .036f * breath * (chest - .78f * waist))
                + bow.val * (1 - action) * (lead - .34f * chest * hoverScale);
        // Opposing shoulder and hip bends take up load without stretching links.
        rise += mobility * mix(a.flex, b.flex, t) * (.087f * chest - .068f * waist + .029f * rear);
        dir.y += rise * vertical;
        dir.normalize();
        roll[i] = vertical * mobility * (.05f * chest * breath
                + (.04f + .14f * active * loin + .03f * combat * active * loin) * wave * bend
                + .07f * waist * turn * hoverScale - (.34f + .12f * tip + .15f * active * ribcage) * bank);
    }
}
