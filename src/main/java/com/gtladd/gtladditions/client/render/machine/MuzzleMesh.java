package com.gtladd.gtladditions.client.render.machine;

import static java.lang.Math.*;

/** Local +X points out of the muzzle. Coordinates in blocks, time in game ticks. */
public final class MuzzleMesh {

    private MuzzleMesh() {}

    public static final int PERIOD = 100;
    public static final int DOWN = 19;

    public static int forward(int sections) {
        if (sections < 0) throw new IllegalArgumentException("sections");
        return 59 + 40 * sections;
    }

    @FunctionalInterface
    public interface Sink {

        void vertex(float x, float y, float z, int rgb, int alpha);
    }

    private static void point(Sink out, double x, double y, double z, int c, int a) {
        out.vertex((float) x, (float) y, (float) z, c, a);
    }

    private static void ball(Sink o, double x, double y, double z, double r, int color, int alpha, int n) {
        for (int j = 0; j < n; j++) {
            double u = PI * (j / (double) n - .5), v = u + PI / n;
            for (int i = 0; i < 2 * n; i++) {
                double t = i * PI / n, w = t + PI / n;
                for (int k = 0; k < 4; k++) {
                    double lat = k == 0 || k == 3 ? u : v, lon = k < 2 ? w : t;
                    point(o, x + r * sin(lat), y + r * cos(lat) * cos(lon), z + r * cos(lat) * sin(lon), color, alpha);
                }
            }
        }
    }

    private static void band(Sink o, double phase, double tilt, double spin, double radius, int rgb, int n) {
        for (int i = 0; i < n; i++) {
            double f = (i * 3.0 / n) % 1;
            if (f > .82) continue;
            for (int side = 0; side < 2; side++) for (int j = 0; j < 4; j++) {
                int k = side == 0 ? j : 3 - j;
                double angle = phase + 2 * PI * (i + (k >= 2 ? 1 : 0)) / n;
                double r = radius + ((k == 0 || k == 3) ? -.045 : .045);
                double s = r * sin(angle), a = r * cos(angle), b = s * cos(tilt);
                point(o, s * sin(tilt), a * cos(spin) - b * sin(spin), a * sin(spin) + b * cos(spin), rgb, (int) (50 + 180 * f));
            }
        }
    }

    public static void draw(double ticks, boolean detail, Sink o) {
        double t = 2 * PI * ((ticks % PERIOD) / PERIOD), p = .5 + .5 * cos(2 * t);
        int n = detail ? 12 : 7;
        ball(o, 0, 0, 0, 1.05 + .11 * p, 0xe6ffff, 248, n);
        ball(o, 0, 0, 0, 1.27 + .13 * p, 0x28eaff, 120, n);
        for (int j = 0; j < 4; j++) ball(o, 0, 0, 0, 1.45 + .2 * j + .11 * p, 0x087bff, 40 - 8 * j, n);
        band(o, t * 2, .62, t, 1.96, 0x65fbff, detail ? 84 : 48);
        band(o, -t * 3, -.78, -t, 2.2, 0x769dff, detail ? 84 : 48);
        if (!detail) return;
        for (int i = 0; i < 44; i++) {
            double f = (i * .41421356237 + ticks * 2 / PERIOD) % 1;
            double a = i * 2.39996 + t * 2 + f * 3.2, r = 2.17 - .92 * f;
            ball(o, -7.3 * (1 - f), r * cos(a), r * sin(a), .032 + .062 * f, 0x70eaff, (int) (220 * sin(PI * f)), 3);
        }
    }
}
