package blueprint.mod;

import java.util.Random;

/**
 * The tempo of everything the Printer does: one value that drifts slowly, and a little scatter for each action on top. All from the seed of the run, so a run can be repeated.
 * Works the same wherever the Printer is allowed. It changes when something happens and how fast, never what: every click is still checked against the crosshair first.
 */
final class Rhythm {
	private final long seed; private final Random one; private boolean varies; private int burst; private double turnTop, turnPull, bow;
	/** Everything as it was before there was a rhythm. Only for comparing the two. */
	final boolean before;
	Rhythm(long seed, boolean before) { this.seed = seed; this.varies = !before; this.before = before; one = new Random(seed ^ 0x7E3B0L); burst = 3 + one.nextInt(5); }

	private double knot(long k, long salt) { return new Random(seed * 31 + k * 0x9E3779B97F4A7C15L + salt).nextGaussian(); }
	private double wave(double t, long salt) { long k = (long) Math.floor(t); double f = t - k, s = f * f * (3 - 2 * f); return knot(k, salt) * (1 - s) + knot(k + 1, salt) * s; }
	/** About 0.75 (unhurried) to 1.3 (brisk): drifts over some 15 seconds, with a smaller swing over 4. */
	double tempo(long age) { return varies ? Math.clamp(Math.exp(.15 * wave(age / 300.0, 1) + .07 * wave(age / 80.0, 2)), .72, 1.35) : 1; }
	/** Around 1, mostly close to it. */
	private double scatter(double wide) { return varies ? Math.clamp(Math.exp(wide * one.nextGaussian()), .55, 1.8) : 1; }
	/** A rest that is meant to last n ticks: whole ticks, never less than least. */
	int ticks(double n, int least, long age) { if (!varies) return (int) Math.max(least, Math.rint(n)); double x = n * scatter(.28) / tempo(age); return Math.max(least, (int) (x + one.nextDouble())); }
	/** The same, for places where nothing has to happen in between: 0 to about twice n, 0 without variation. */
	int extra(double n, long age) { return varies ? (int) (n * (one.nextDouble() + one.nextDouble()) / tempo(age) + one.nextDouble() * .5) : 0; }

	/** Ticks until the next click may come: some clicks run together, then a short breath. careful: at an edge, or crouched. */
	int afterClick(int least, boolean careful, long age) {
		if (least == 0) return 2; // as fast as a hand clicks: ten a second at the most, and no rests
		if (!varies) return least; int n = ticks(least * 1.15, least, age); if (one.nextInt(5) == 0) n++; if (careful && one.nextInt(3) == 0) n++;
		if (--burst <= 0) { burst = 4 + one.nextInt(9); n += 1 + (int) (4 * one.nextDouble() / tempo(age)); } return Math.max(n, least > 0 ? 1 : 0);
	}
	/** How many ticks longer the button stays down: the game repeats a held click only after four. */
	int holds() { return varies ? Math.min(2, (int) (Math.abs(one.nextGaussian()) * 1.1)) : 0; }
	/** Ticks on the ground between two jumps while sprinting. */
	int touches(long age) { return varies ? one.nextInt(3) == 0 ? extra(2.5, age) : 0 : 0; }
	/** From how far on it sprints instead of walking. */
	double sprintFrom(long age) { return varies ? Math.clamp(1.4 * scatter(.25) / tempo(age), 1.2, 2.6) : 1.4; }
	/** A little beside the middle of the face, in degrees, less when the face looks small. */
	float beside(double distance) { return varies ? (float) (Math.clamp(one.nextGaussian(), -2, 2) * 1.1 * Math.min(1, 2 / Math.max(distance, .5))) : 0; }

	// ---- the camera ----
	/** A new turn of this many degrees: small ones slow, long ones faster, each a little different. most: the top speed of the profile. */
	void turn(double size, double most, long age) {
		if (before) { turnTop = most; turnPull = most * 10; bow = 0; return; }
		if (most >= 900) { // a quick hand: a turn of 30 degrees takes two ticks, one of 90 three to four
			turnTop = Math.max(160, most * (varies ? .92 + .08 * one.nextDouble() : 1) * size / (size + 10)); turnPull = turnTop / (.022 + .0002 * Math.min(size, 150)); bow = varies && size > 12 ? Math.clamp(one.nextGaussian(), -2, 2) * .05 : 0; return;
		}
		double v = Math.min(most * (varies ? .9 + .1 * one.nextDouble() : 1), 28 * Math.sqrt(most) * size / (size + 60) * tempo(age) * scatter(.14)), up = (.048 + .0004 * Math.min(size, 150)) * scatter(.2) * Math.sqrt(900 / Math.max(most, 200));
		turnTop = Math.max(70, v); turnPull = turnTop / up; bow = varies && size > 12 ? Math.clamp(one.nextGaussian(), -2, 2) * .07 : 0;
	}
	double top() { return turnTop; }
	double pull() { return turnPull; }
	/** How far to the side of the straight line it sets out, in radians; gone by the time it arrives. */
	double bow() { return bow; }
}
