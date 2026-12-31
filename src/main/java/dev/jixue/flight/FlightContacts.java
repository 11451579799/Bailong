package dev.jixue.flight;

import static dev.jixue.math.Easing.smooth;

import org.joml.Vector3f;
import static dev.jixue.flight.Flight.*;

/** Per-dragon contact workspace. Only next is modified, all other pose inputs are borrowed for one call. */
final class FlightContacts {
    private static final int[] MIN_SEP;
    private static final int CHUNK_SIZE = 8;
    private static final int CHUNKS;
    private static final float[] CHUNK_MAX_RAD;
    private static final float[] SHARE_A = new float[LINKS], SHARE_B = new float[LINKS];

    static {
        MIN_SEP = new int[LINKS];
        // Adjacent mass shares are constant for both length sweeps and every substep.
        for (int i = 1; i < LINKS; i++) {
            float sum = INV_MASS[i - 1] + INV_MASS[i];
            SHARE_A[i] = INV_MASS[i - 1] / sum;
            SHARE_B[i] = INV_MASS[i] / sum;
        }
        CHUNKS = (LINKS + CHUNK_SIZE - 1) / CHUNK_SIZE;
        CHUNK_MAX_RAD = new float[CHUNKS];
        for (int c = 0; c < CHUNKS; c++) {
            float cm = 0f;
            int end = Math.min(LINKS, (c + 1) * CHUNK_SIZE);
            for (int k = c * CHUNK_SIZE; k < end; k++)
                if (BODY_RAD[k] > cm)
                    cm = BODY_RAD[k];
            CHUNK_MAX_RAD[c] = cm;
        }
        for (int i = 0; i < LINKS; i++) {
            int sep = LINKS;
            for (int j = i + 6; j < LINKS; j++) {
                float minDist = selfMinDist(i, j);
                if (arc[j] - arc[i] >= minDist * 1.32f) {
                    sep = j;
                    break;
                }
            }
            MIN_SEP[i] = sep;
        }
    }

    private final Vector3f rawBase = new Vector3f();
    private final Vector3f sDir = new Vector3f(), sCand = new Vector3f(),
            sVPerp = new Vector3f(), sDelta = new Vector3f();
    private final float[] cMinX = new float[CHUNKS], cMaxX = new float[CHUNKS], cMinY = new float[CHUNKS],
            cMaxY = new float[CHUNKS], cMinZ = new float[CHUNKS], cMaxZ = new float[CHUNKS];
    private final boolean[] collided = new boolean[LINKS];
    private final float[] minChordSq = new float[LINKS];
    private final Vector3f scVHead = new Vector3f(), scCSkull = new Vector3f(), scCSnout = new Vector3f(),
            scCCrown = new Vector3f(), scTmpPush = new Vector3f();
    private final Vector3f[] scShieldCenters = { scCSkull, scCSnout, scCCrown };
    private static final float[] SHIELD_RADII = { 1.15f * HEAD_SIZE, 1.05f * HEAD_SIZE, HEAD_SIZE };
    private static final int[] SHIELD_START = { 4, 3, 8 };

    private final Vector3f lastHeadPush = new Vector3f();

    void clear() {
        java.util.Arrays.fill(collided, false);
        lastHeadPush.zero();
    }

    boolean touched(int link) {
        return collided[link];
    }

    Vector3f headPush(float scale) {
        return new Vector3f(lastHeadPush).mul(scale);
    }

    private static boolean exclude(Vector3f base, Vector3f dir, Vector3f point, float len, Vector3f center,
            float radius, Vector3f n) {
        if (point.distanceSquared(center) >= radius * radius - 1e-6f)
            return false;
        n.set(base).sub(center);
        float d = n.length();
        if (d < 1e-6f)
            return false;
        float limit = (radius * radius - d * d - len * len) / (2 * d * len);
        limitDirection(dir, n.div(d), limit + 1e-5f);
        point.set(base).fma(len, dir);
        return true;
    }

    private float settled;

    // Shed the flight clearance beside broken pillars, never the body itself.
    // The vertical support constraint still uses the full resting height.
    private float contactRadius(int i) {
        return WORLD_RAD[i] - settled * Math.min(.15f * SIZE, WORLD_RAD[i] - BODY_RAD[i]);
    }

    void solve(Vector3f[] next, Vector3f[] rest, double wx, double wy, double wz, FlightCollider.Collider collider,
            Vector3f neckExit, Vector3f headFwd, Vector3f headUp, Vector3f headRight,
            float action, float floorBound, float dt, boolean renderParts,
            Vector3f[] now, Vector3f travel, float reach, float[] tailFlex, float floor, float flightPlane,
            float[] restingDrop, float groundedWeight, float[] landingTurns, boolean duel, boolean diveWindup) {
        // --- Iterative Bilateral PBD Constraint Solver ---
        Vector3f tmpPush = scTmpPush;
        settled = restingDrop == null ? 0 : groundedWeight;
        boolean useFloorFallback = collider == null && floor > -1000f;
        float bed = (float) (flightPlane - wy);
        if (Float.isFinite(bed)) {
            floorBound = 1;
            useFloorFallback = true;
        } else
            bed = floor;
        clear();
        if (collider != null
                && collider.resolve(wx + next[0].x, wy + next[0].y, wz + next[0].z, WORLD_RAD[0], tmpPush)) {
            next[0].add(tmpPush);
            lastHeadPush.set(tmpPush);
            collided[0] = true;
        }
        if (Float.isFinite(flightPlane) && next[0].y < bed + WORLD_RAD[0]) {
            next[0].y = bed + WORLD_RAD[0];
            collided[0] = true;
        }

        // Virtual head-neck socket point & 3 head shield spheres covering skull, snout/chin, and crown/antlers
        Vector3f vHead = scVHead.set(next[0]).fma(-length[1], neckExit);
        scCSkull.set(next[0]).fma(0.65f * HEAD_SIZE, headFwd).fma(0.15f * HEAD_SIZE, headUp);
        scCSnout.set(next[0]).fma(1.45f * HEAD_SIZE, headFwd).fma(-0.30f * HEAD_SIZE, headUp);
        // Lower the crown with the shorter antlers, retaining the full skull clearance.
        scCCrown.set(next[0]).fma(-0.20f * HEAD_SIZE, headFwd).fma(CROWN_HEIGHT, headUp);

        float l1Head = length[1];
        float cosLim0 = 0.965f - 0.045f * action;
        float minChord0 = (float) Math.sqrt(2f * l1Head * l1Head * (1f + cosLim0));
        for (int i = 1; i < LINKS - 1; i++) {
            float u = i / (LINKS - 1f);
            float ribcage = chestWeight(i), loin = waistWeight(i);
            float cosLim = .954f + .034f * ribcage - .024f * loin - .046f * smooth((i - 47f) / 40f)
                    - (.055f + .025f * u) * action - .055f * tailFlex[i];
            float l1 = length[i], l2 = length[i + 1];
            minChordSq[i] = l1 * l1 + l2 * l2 + 2f * l1 * l2 * cosLim;
        }
        final int ITERS = renderParts ? (dt < 0.6f ? 10 : 12) : (restingDrop == null ? 2 : 8);
        for (int it = 0; it < ITERS; it++) {
            for (int i = 1; i < LINKS; i++) {
                Vector3f a = next[i - 1], b = next[i];
                float dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
                float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d < 1e-6f) {
                    b.set(a).add(sDelta.set(rest[i]).sub(rest[i - 1]).normalize(length[i]));
                    continue;
                }
                float err = (d - length[i]) / d;
                if (i > 1)
                    a.add(dx * err * SHARE_A[i], dy * err * SHARE_A[i], dz * err * SHARE_A[i]);
                b.add(-dx * err * SHARE_B[i], -dy * err * SHARE_B[i], -dz * err * SHARE_B[i]);
            }
            for (int i = LINKS - 1; i >= 1; i--) {
                Vector3f a = next[i - 1], b = next[i];
                float dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
                float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d < 1e-6f)
                    continue;
                float err = (d - length[i]) / d;
                if (i > 1)
                    a.add(dx * err * SHARE_A[i], dy * err * SHARE_A[i], dz * err * SHARE_A[i]);
                b.add(-dx * err * SHARE_B[i], -dy * err * SHARE_B[i], -dz * err * SHARE_B[i]);
            }

            // Head-to-neck socket bending constraint: neck must exit tangentially out of the skull
            {
                float l1 = length[1];
                Vector3f b = next[1];
                float dx = b.x - vHead.x, dy = b.y - vHead.y, dz = b.z - vHead.z;
                float d2 = dx * dx + dy * dy + dz * dz;
                if (d2 < minChord0 * minChord0 && d2 > 1e-7f) {
                    float d = (float) Math.sqrt(d2);
                    float push = (minChord0 - d) / d * 0.65f;
                    b.add(dx * push, dy * push, dz * push);
                } else if (d2 <= 1e-7f) {
                    b.set(next[0]).fma(l1, neckExit);
                }
            }

            for (int i = 1; i < LINKS - 1; i++) {
                Vector3f a = next[i - 1], c = next[i + 1];
                float dx = c.x - a.x, dy = c.y - a.y, dz = c.z - a.z;
                float d2 = dx * dx + dy * dy + dz * dz;
                if (d2 < minChordSq[i] && d2 > 1e-7f) {
                    float minChord = (float) Math.sqrt(minChordSq[i]);
                    float d = (float) Math.sqrt(d2);
                    float push = (minChord - d) / d * 0.55f;
                    float wa = INV_MASS[i - 1], wc = INV_MASS[i + 1], wSum = wa + wc;
                    if (wSum > 1e-6f) {
                        if (wa > 0f)
                            a.add(-dx * push * (wa / wSum), -dy * push * (wa / wSum), -dz * push * (wa / wSum));
                        c.add(dx * push * (wc / wSum), dy * push * (wc / wSum), dz * push * (wc / wSum));
                    }
                }
            }

            if (restingDrop == null) {
                openBends(next, 1, 8, duel ? .91f : .87f, duel ? .36f : .26f, duel);
                // A loop in the fan can satisfy every short chord. Share
                // compression over longer spans without pulling on the skull
                // or flattening an authored sweep or an aerial spiral.
                if ((duel || diveWindup) && action < .05f && (it & 1) == 0) {
                    openBends(next, 12, 16, .72f, .10f, true);
                    openBends(next, 12, 28, .46f, .065f, true);
                }
            } else if (settled > 0 && (it & 1) == 0) {
                openBends(next, 6, 12, .80f, .14f * settled, true);
                openBends(next, 8, 24, .55f, .08f * settled, true);
            }
            indexBody(next);
            separateBody(next);
            separateHead(next, headFwd, headRight);
            if (collider != null || useFloorFallback) {
                for (int i = 1; i < LINKS; i++) {
                    if (collider != null && collider.resolve(wx + next[i].x, wy + next[i].y, wz + next[i].z,
                            contactRadius(i), tmpPush)) {
                        next[i].add(tmpPush);
                        collided[i] = true;
                    }
                    float minY = bed + WORLD_RAD[i] - (restingDrop == null ? 0 : restingDrop[i]);
                    if (useFloorFallback && next[i].y < minY) {
                        next[i].y += (minY - next[i].y) * floorBound;
                        collided[i] = true;
                    }
                }
            }
        }

        projectChain(next, rest, wx, wy, wz, collider, neckExit, now, travel, reach, restingDrop,
                useFloorFallback, bed, floorBound, renderParts, action, groundedWeight, landingTurns, duel);
    }

    private boolean projectTerrain(int i, Vector3f base, Vector3f dir, Vector3f cand, double wx, double wy, double wz,
            FlightCollider.Collider collider, float bottom, float floorBound) {
        boolean moved = false;
        Vector3f push = scTmpPush;
        if (collider != null && collider.resolve(wx + cand.x, wy + cand.y, wz + cand.z, contactRadius(i), push)) {
            float pen = push.length();
            if (pen > 1e-5f) {
                push.div(pen);
                limitDirection(dir, push, dir.dot(push) + pen / length[i]);
                cand.set(base).fma(length[i], dir);
                moved = true;
            }
        }
        if (floorBound > .01f && cand.y < bottom - 1e-5f) {
            float minY = (bottom - base.y) / length[i];
            limitDirection(dir, push.set(0, 1, 0), dir.y + floorBound * (minY - dir.y));
            cand.set(base).fma(length[i], dir);
            moved = true;
        }
        return moved;
    }

    private void openBends(Vector3f[] next, int first, int links, float ratio, float gain, boolean slide) {
        for (int i = first + links; i < LINKS; i++) {
            int start = i - links, mid = i - links / 2;
            Vector3f a = next[start], b = next[mid], c = next[i];
            float span = (arc[i] - arc[start]) * ratio;
            float d2 = a.distanceSquared(c);
            if (d2 >= span * span || d2 < 1e-7f)
                continue;
            boolean touching = collided[i] || collided[mid] || collided[start];
            if (touching && !slide)
                continue;
            float d = (float) Math.sqrt(d2);
            float push = gain * (span - d) / d;
            sDelta.set(c).sub(a);
            if (touching)
                sDelta.y = 0;
            a.fma(-push, sDelta);
            c.fma(push, sDelta);
            sDelta.set(a).add(c).mul(.5f);
            if (touching)
                sDelta.y = b.y;
            b.lerp(sDelta, .14f * (1f - d / span));
        }
    }

    private void projectChain(Vector3f[] next, Vector3f[] rest, double wx, double wy, double wz,
            FlightCollider.Collider collider, Vector3f neckExit, Vector3f[] now, Vector3f travel, float reach,
            float[] restingDrop, boolean useFloorFallback, float bed, float floorBound, boolean renderParts,
            float action, float groundedWeight, float[] landingTurns, boolean duel) {
        Vector3f tmpPush = scTmpPush;
        for (int c = 0; c < CHUNKS; c++) {
            cMinX[c] = cMinY[c] = cMinZ[c] = Float.POSITIVE_INFINITY;
            cMaxX[c] = cMaxY[c] = cMaxZ[c] = Float.NEGATIVE_INFINITY;
        }
        {
            Vector3f p0 = next[0];
            cMinX[0] = cMaxX[0] = p0.x;
            cMinY[0] = cMaxY[0] = p0.y;
            cMinZ[0] = cMaxZ[0] = p0.z;
        }
        final int maxPass = renderParts ? 24 : 6;
        rawBase.set(next[0]);
        for (int i = 1; i < LINKS; i++) {
            Vector3f base = next[i - 1];
            Vector3f dir = sDir.set(next[i]).sub(base);
            // A fixed-length parent can outrun the next predicted point.
            // Carry compression down the free end along its predicted tangent
            // instead of turning back toward a point already passed.
            int ahead = Math.min(i + 2, LINKS - 1);
            // On touchdown a compressed link can overshoot its predicted point
            // and alternate sides every joint. Share the bend along the next
            // few links. Keep a wider bend limit in the descending tail, then
            // tighten it as each ring touches down. Contacts still take priority.
            // Keep the planned horizontal arc without bracing the spine vertically
            // across steps as a living dragon would for takeoff.
            float landing = i > 6 && restingDrop == null ? groundedWeight : 0;
            if (i > 6 && settled > 0) {
                float turn = landingTurns[i];
                float pull = length[i] * (.4f * settled);
                dir.x += pull * (float) Math.sin(turn);
                dir.z -= pull * (float) Math.cos(turn);
            }
            float loadOnFloor = landing > 0
                    ? landing * smooth((bed + WORLD_RAD[i] + 4f - base.y) / 3.5f) : 0;
            // The landing wave and sweep prescribe their own tangents.
            boolean brace = now == null && restingDrop == null;
            if (i > 6 && restingDrop == null && action < 1f) {
                Vector3f forward = sDelta.set(next[ahead]).sub(rawBase);
                float span = arc[ahead] - arc[i - 1];
                float chord = forward.length();
                boolean compressed = chord < span * .88f;
                if (chord > 1e-5f && (compressed || loadOnFloor > 0)) {
                    brace |= compressed && action < .15f;
                    forward.div(chord);
                    float load = smooth((.88f - chord / span) / .25f);
                    dir.lerp(forward.mul(length[i]), Math.max(load, .82f * loadOnFloor) * (1f - action));
                }
            }
            rawBase.set(next[i]);
            if (dir.lengthSquared() < 1e-7f)
                dir.set(rest[i]).sub(rest[i - 1]);
            dir.normalize();
            // A compressed tip can roll back past the hips on touchdown. Keep
            // the original curved bearing as a bias before travel and contacts.
            if (landing > 0 && landingTurns != null) {
                float turn = landingTurns[i];
                Vector3f bearing = sDelta.set((float) Math.sin(turn), 0, -(float) Math.cos(turn));
                dir.fma(.17f * (landing + loadOnFloor), bearing).normalize();
            }
            if (i == 1) {
                limitDirection(dir, neckExit, 0.92f);
            } else {
                if (now != null && i > 6) {
                    Vector3f prior = sDelta.set(now[i]).sub(travel).sub(base);
                    float len = length[i], d2 = prior.lengthSquared();
                    if (d2 > 1e-7f && d2 + len * len - 2 * len * prior.dot(dir) > reach * reach) {
                        float d = (float) Math.sqrt(d2);
                        limitDirection(dir, prior.div(d), (d2 + len * len - reach * reach) / (2 * d * len));
                    }
                }
                Vector3f tangent = sVPerp.set(base).sub(next[i - 2]).normalize();
                // A blocked tail can fold a full U in a few individually legal
                // turns. Bound cumulative bend as well as the last hinge, then
                // give actual terrain and body contact the final say.
                // On a low pass the head can yaw while the chest is still
                // sliding. Spread the turn past the sixth (socket) joint.
                float shoulder = duel && restingDrop == null ? 1f - smooth((i - 12f) / 10f) : 0f;
                if (i > 6 && (brace || landing > .6f || shoulder > 0)) {
                    Vector3f axis = sDelta.set(base).sub(next[i - 4]);
                    if (axis.lengthSquared() > 1e-7f) {
                        float arcLimit = Math.max(brace ? .72f : 0, .86f * landing + .08f * loadOnFloor);
                        limitDirection(dir, axis.normalize(), Math.max(arcLimit, .91f * shoulder));
                    }
                }
                float minDot = i <= 6 ? .90f : Math.max(brace ? .76f : .20f, .92f * shoulder);
                limitDirection(dir, tangent, Math.max(minDot, .89f * landing + .096f * loadOnFloor));
            }
            Vector3f cand = sCand.set(base).fma(length[i], dir);
            // Revalidate the actual fixed-length pose against body, skull and terrain
            // together. Each correction keeps the link length invariant.
            float maxShieldDist = 1.45f * HEAD_SIZE + 1.15f * HEAD_SIZE + BODY_RAD[i] + 1.0f;
            float maxShieldDistSq = maxShieldDist * maxShieldDist;
            int jMax = i - 6;
            int maxC = jMax >= 0 ? jMax / CHUNK_SIZE : -1;
            float bottom = bed + WORLD_RAD[i] - (restingDrop == null ? 0 : restingDrop[i]);
            float floorWeight = useFloorFallback ? floorBound : 0;
            for (int pass = 0; pass < maxPass; pass++) {
                boolean moved = false;
                for (int c = 0; c <= maxC; c++) {
                    float padI = BODY_RAD[i] + CHUNK_MAX_RAD[c] + 0.10f;
                    if (cand.x < cMinX[c] - padI || cand.x > cMaxX[c] + padI
                            || cand.y < cMinY[c] - padI || cand.y > cMaxY[c] + padI
                            || cand.z < cMinZ[c] - padI || cand.z > cMaxZ[c] + padI)
                        continue;
                    int cEnd = Math.min(jMax + 1, (c + 1) * CHUNK_SIZE);
                    for (int j = c * CHUNK_SIZE; j < cEnd; j++) {
                        if (i >= MIN_SEP[j])
                            moved |= exclude(base, dir, cand, length[i], next[j], BODY_RAD[j] + BODY_RAD[i] + .045f,
                                    tmpPush);
                    }
                }
                if (cand.distanceSquared(next[0]) < maxShieldDistSq) {
                    for (int j = 0; j < scShieldCenters.length; j++) {
                        if (i >= SHIELD_START[j])
                            moved |= exclude(base, dir, cand, length[i], scShieldCenters[j], SHIELD_RADII[j] + BODY_RAD[i],
                                    tmpPush);
                    }
                }
                moved |= projectTerrain(i, base, dir, cand, wx, wy, wz, collider, bottom, floorWeight);
                if (!moved)
                    break;
                collided[i] = true;
            }
            // Resolving a blocked coil may move the entire free end again.
            // Bound that propagated displacement on the fixed-length sphere.
            boolean adjusted = false;
            if (now != null && i > 6) {
                float maxTravel = reach + .35f;
                Vector3f from = sDelta.set(now[i]).sub(travel);
                if (cand.distanceSquared(from) > maxTravel * maxTravel) {
                    from.sub(base);
                    float d = from.length(), len = length[i];
                    if (d > 1e-5f) {
                        limitDirection(dir, from.div(d), (d * d + len * len - maxTravel * maxTravel) / (2 * d * len));
                        cand.set(base).fma(len, dir);
                        adjusted = true;
                    }
                }
            }
            // Limiting travel can fold a grounded tip back toward its previous
            // position. Restore the bend before the final terrain check.
            float contactLimit = adjusted ? Math.max(.001f, .95f * loadOnFloor) : .001f;
            if (i > 1 && dir.dot(sVPerp) < contactLimit) {
                limitDirection(dir, sVPerp, contactLimit);
                cand.set(base).fma(length[i], dir);
                adjusted = true;
            }
            // A travel correction can drag a deflected tip back through
            // a wall. Slide on the length sphere without reversing the joint.
            if (adjusted && restingDrop == null) {
                for (int pass = 0; pass < maxPass; pass++) {
                    if (!projectTerrain(i, base, dir, cand, wx, wy, wz, collider, bottom, floorWeight))
                        break;
                    // A push on a narrow ledge can propagate all the way
                    // down the fan. Keep the slide within this substep.
                    if (now != null && i > 6) {
                        Vector3f prior = sDelta.set(now[i]).sub(travel).sub(base);
                        float d = prior.length(), len = length[i], limit = reach + .55f;
                        if (d > 1e-5f)
                            limitDirection(dir, prior.div(d), (d * d + len * len - limit * limit) / (2 * d * len));
                    }
                    limitDirection(dir, sVPerp, .001f);
                    cand.set(base).fma(length[i], dir);
                    collided[i] = true;
                }
            }
            next[i].set(cand);
            int ci = i / CHUNK_SIZE;
            if (cand.x < cMinX[ci])
                cMinX[ci] = cand.x;
            if (cand.x > cMaxX[ci])
                cMaxX[ci] = cand.x;
            if (cand.y < cMinY[ci])
                cMinY[ci] = cand.y;
            if (cand.y > cMaxY[ci])
                cMaxY[ci] = cand.y;
            if (cand.z < cMinZ[ci])
                cMinZ[ci] = cand.z;
            if (cand.z > cMaxZ[ci])
                cMaxZ[ci] = cand.z;
        }
    }

    private void indexBody(Vector3f[] next) {
        for (int c = 0; c < CHUNKS; c++) {
            int start = c * CHUNK_SIZE, end = Math.min(LINKS, start + CHUNK_SIZE);
            float x0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY;
            float y0 = Float.POSITIVE_INFINITY, y1 = Float.NEGATIVE_INFINITY;
            float z0 = Float.POSITIVE_INFINITY, z1 = Float.NEGATIVE_INFINITY;
            for (int k = start; k < end; k++) {
                Vector3f pk = next[k];
                if (pk.x < x0)
                    x0 = pk.x;
                if (pk.x > x1)
                    x1 = pk.x;
                if (pk.y < y0)
                    y0 = pk.y;
                if (pk.y > y1)
                    y1 = pk.y;
                if (pk.z < z0)
                    z0 = pk.z;
                if (pk.z > z1)
                    z1 = pk.z;
            }
            cMinX[c] = x0;
            cMaxX[c] = x1;
            cMinY[c] = y0;
            cMaxY[c] = y1;
            cMinZ[c] = z0;
            cMaxZ[c] = z1;
        }
    }

    private void separateBody(Vector3f[] next) {
        for (int i = 0; i < LINKS; i++) {
            int jStart = MIN_SEP[i];
            if (jStart >= LINKS)
                continue;
            Vector3f pi = next[i];
            float wi = i == 0 ? 0f : (0.35f + 0.65f * (i / (LINKS - 1f)));
            for (int c = jStart / CHUNK_SIZE; c < CHUNKS; c++) {
                float padI = (BODY_RAD[i] + CHUNK_MAX_RAD[c]) * 1.14f + 0.60f;
                if (pi.x < cMinX[c] - padI || pi.x > cMaxX[c] + padI
                        || pi.y < cMinY[c] - padI || pi.y > cMaxY[c] + padI
                        || pi.z < cMinZ[c] - padI || pi.z > cMaxZ[c] + padI)
                    continue;
                int cEnd = Math.min(LINKS, (c + 1) * CHUNK_SIZE);
                for (int j = Math.max(jStart, c * CHUNK_SIZE); j < cEnd; j++) {
                    float minD = selfMinDist(i, j);
                    Vector3f pj = next[j];
                    float dx = pj.x - pi.x;
                    if (dx >= minD || dx <= -minD)
                        continue;
                    float dy = pj.y - pi.y;
                    if (dy >= minD || dy <= -minD)
                        continue;
                    float dz = pj.z - pi.z;
                    if (dz >= minD || dz <= -minD)
                        continue;
                    float d2 = dx * dx + dy * dy + dz * dz;
                    if (d2 >= minD * minD)
                        continue;
                    float nx, ny, nz, pen;
                    if (d2 > 1e-7f) {
                        float d = (float) Math.sqrt(d2);
                        float inv = 1f / d;
                        nx = dx * inv;
                        ny = dy * inv;
                        nz = dz * inv;
                        pen = minD - d;
                    } else {
                        nx = 0f;
                        ny = 1f;
                        nz = 0f;
                        pen = minD;
                    }
                    float wj = 0.35f + 0.65f * (j / (LINKS - 1f));
                    float invW = 0.82f * pen / (wi + wj);
                    if (wi > 0f) {
                        pi.add(-nx * invW * wi, -ny * invW * wi, -nz * invW * wi);
                        collided[i] = true;
                    }
                    pj.add(nx * invW * wj, ny * invW * wj, nz * invW * wj);
                    collided[j] = true;
                }
            }
        }
    }

    // Keep coils and tail off the skull, snout and antlers.
    private void separateHead(Vector3f[] next, Vector3f headFwd, Vector3f headRight) {
        for (int s = 0; s < 3; s++) {
            Vector3f sc = scShieldCenters[s];
            float sr = SHIELD_RADII[s];
            int sMin = SHIELD_START[s];
            for (int c = sMin / CHUNK_SIZE; c < CHUNKS; c++) {
                float padS = sr + CHUNK_MAX_RAD[c] + 1.60f;
                if (sc.x < cMinX[c] - padS || sc.x > cMaxX[c] + padS
                        || sc.y < cMinY[c] - padS || sc.y > cMaxY[c] + padS
                        || sc.z < cMinZ[c] - padS || sc.z > cMaxZ[c] + padS)
                    continue;
                int cEnd = Math.min(LINKS, (c + 1) * CHUNK_SIZE);
                for (int j = Math.max(sMin, c * CHUNK_SIZE); j < cEnd; j++) {
                    float minD = sr + BODY_RAD[j] + 0.14f;
                    float softD = minD + 0.45f;
                    Vector3f pj = next[j];
                    float dx = pj.x - sc.x;
                    if (dx >= softD || dx <= -softD)
                        continue;
                    float dy = pj.y - sc.y;
                    if (dy >= softD || dy <= -softD)
                        continue;
                    float dz = pj.z - sc.z;
                    if (dz >= softD || dz <= -softD)
                        continue;
                    float d2 = dx * dx + dy * dy + dz * dz;
                    if (d2 >= softD * softD)
                        continue;
                    float nx, ny, nz, push;
                    if (d2 > 1e-7f) {
                        float d = (float) Math.sqrt(d2);
                        float inv = 1f / d;
                        nx = dx * inv;
                        ny = dy * inv;
                        nz = dz * inv;
                        if (d >= minD) {
                            float tSoft = (softD - d) / 0.45f;
                            push = 0.063f * tSoft * tSoft;
                        } else {
                            push = 0.063f + 0.78f * (minD - d);
                        }
                    } else {
                        nx = headRight.x;
                        ny = headRight.y;
                        nz = headRight.z;
                        push = 0.063f + 0.78f * minD;
                    }
                    float fx = pj.x - next[0].x, fy = pj.y - next[0].y, fz = pj.z - next[0].z;
                    float fwdProj = fx * headFwd.x + fy * headFwd.y + fz * headFwd.z;
                    float sideAlign = Math.abs(nx * headRight.x + ny * headRight.y + nz * headRight.z);
                    if (fwdProj > 0f && sideAlign < 0.38f) {
                        float shunt = 0.45f * smooth((0.38f - sideAlign) / 0.14f);
                        float sideSign = (fx * headRight.x + fy * headRight.y + fz * headRight.z) >= 0f ? 1f : -1f;
                        nx += shunt * sideSign * headRight.x;
                        ny += shunt * sideSign * headRight.y;
                        nz += shunt * sideSign * headRight.z;
                        float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                        if (nLen > 1e-6f) {
                            nx /= nLen;
                            ny /= nLen;
                            nz /= nLen;
                        }
                    }
                    pj.add(nx * push, ny * push, nz * push);
                    if (d2 < minD * minD)
                        collided[j] = true;
                }
            }
        }
    }
}
