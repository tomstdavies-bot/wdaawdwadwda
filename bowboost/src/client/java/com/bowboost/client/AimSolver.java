package com.bowboost.client;

/**
 * Pure physics for the bow boost. No Minecraft classes in here, so it can be tested on its own.
 *
 * Vanilla arrow, per tick: position += velocity; velocity *= 0.99; velocity.y -= 0.05.
 * That is linear in the launch velocity v0, so the arrow position after t ticks is
 *
 *   A(t) = O + S(t) * v0 + (0, 5 * (S(t) - t), 0),   S(t) = (1 - 0.99^t) / 0.01
 *
 * For every t we can solve directly for the v0 that puts the arrow on the player at time t,
 * then undo the launch (speed * direction + the momentum the arrow inherits from the shooter)
 * and look for the t where the direction has length exactly 1.
 */
public final class AimSolver {

	public static final double DRAG = 0.99;
	public static final double HALF_WIDTH = 0.3;
	public static final double HEIGHT = 1.8;
	public static final double BODY_CENTER = 0.9;
	public static final int MAX_TICKS = 600;

	private AimSolver() {
	}

	/** Predicted feet position of the player for each future tick. */
	public static final class PlayerPath {
		public final double[] x = new double[MAX_TICKS + 2];
		public final double[] y = new double[MAX_TICKS + 2];
		public final double[] z = new double[MAX_TICKS + 2];

		/**
		 * @param mx,my,mz       displacement over the last tick (what the server sees as movement)
		 * @param linearVertical keep vertical displacement constant (elytra, swimming) instead of gravity
		 */
		public static PlayerPath predict(double px, double py, double pz, double mx, double my, double mz,
				boolean onGround, boolean linearVertical, double groundY) {
			PlayerPath p = new PlayerPath();
			double yy = py;
			double disp = onGround ? 0.0 : (linearVertical ? my : (my - 0.08) * 0.98);
			for (int k = 0; k < p.x.length; k++) {
				p.x[k] = px + mx * k;
				p.z[k] = pz + mz * k;
				p.y[k] = yy;
				if (!onGround) {
					yy += disp;
					if (!linearVertical) {
						disp = (disp - 0.08) * 0.98;
						if (yy <= groundY) {
							yy = groundY;
							disp = 0.0;
						}
					}
				}
			}
			return p;
		}

		double at(double[] a, double t) {
			if (t <= 0) {
				return a[0];
			}
			int i = (int) Math.floor(t);
			if (i >= a.length - 1) {
				return a[a.length - 1];
			}
			double f = t - i;
			return a[i] + (a[i + 1] - a[i]) * f;
		}
	}

	public static final class Result {
		public final boolean found;
		public final double dx, dy, dz;
		public final double ticks;
		public final double yawDeg, pitchDeg;

		Result(boolean found, double dx, double dy, double dz, double ticks) {
			this.found = found;
			this.dx = dx;
			this.dy = dy;
			this.dz = dz;
			this.ticks = ticks;
			// Minecraft: dir = (-sin(yaw)cos(pitch), -sin(pitch), cos(yaw)cos(pitch))
			this.yawDeg = Math.toDegrees(Math.atan2(-dx, dz));
			this.pitchDeg = -Math.toDegrees(Math.asin(Math.max(-1.0, Math.min(1.0, dy))));
		}
	}

	private static final Result NONE = new Result(false, 0, 1, 0, 0);

	/** Evaluates the required launch direction for an impact at real time t. Returns {dx, dy, dz, |d|-1, arrowVyAtT}. */
	private static double[] eval(double t, double ox, double oy, double oz, PlayerPath path, double ax, double ay,
			double az, double speed) {
		double s = (1.0 - Math.pow(DRAG, t)) / 0.01;
		double g = 5.0 * (s - t);
		double cx = path.at(path.x, t);
		double cy = path.at(path.y, t) + BODY_CENTER;
		double cz = path.at(path.z, t);
		double vx = (cx - ox) / s;
		double vy = (cy - oy - g) / s;
		double vz = (cz - oz) / s;
		double dx = (vx - ax) / speed;
		double dy = (vy - ay) / speed;
		double dz = (vz - az) / speed;
		double norm = Math.sqrt(dx * dx + dy * dy + dz * dz);
		double vyAtT = Math.pow(DRAG, t) * (vy + 5.0) - 5.0;
		return new double[] { dx, dy, dz, norm - 1.0, vyAtT };
	}

	/**
	 * Finds the launch direction that makes a falling arrow hit the player's body centre.
	 *
	 * @param ox,oy,oz     arrow spawn point (eye position minus 0.1 on y)
	 * @param ax,ay,az     velocity the arrow inherits from the shooter (y is 0 when on the ground)
	 * @param speed        3.0 for a full bow draw, 3.15 for a crossbow
	 */
	public static Result solve(double ox, double oy, double oz, PlayerPath path, double ax, double ay, double az,
			double speed) {
		double[] prev = eval(2.0, ox, oy, oz, path, ax, ay, az, speed);
		for (int i = 3; i < MAX_TICKS; i++) {
			double[] cur = eval(i, ox, oy, oz, path, ax, ay, az, speed);
			if ((prev[3] <= 0) != (cur[3] <= 0)) {
				double lo = i - 1, hi = i;
				double[] r = cur;
				for (int k = 0; k < 40; k++) {
					double mid = 0.5 * (lo + hi);
					r = eval(mid, ox, oy, oz, path, ax, ay, az, speed);
					if ((r[3] <= 0) == (prev[3] <= 0)) {
						lo = mid;
					} else {
						hi = mid;
					}
				}
				if (r[4] < 0) { // arrow must be on the way down
					double n = Math.sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2]);
					return new Result(true, r[0] / n, r[1] / n, r[2] / n, 0.5 * (lo + hi));
				}
			}
			prev = cur;
		}
		return NONE;
	}

	/**
	 * Fires a virtual arrow along the given direction and reports after how many ticks it would hit the player,
	 * or -1 if it misses. Only the falling part of the flight counts. The hitbox is shrunk a little so a "hit"
	 * is a comfortable one.
	 */
	public static int testAim(double ox, double oy, double oz, PlayerPath path, double ax, double ay, double az,
			double speed, double dx, double dy, double dz) {
		double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
		return fly(ox, oy, oz, path, dx / len * speed + ax, dy / len * speed + ay, dz / len * speed + az, 0.06);
	}

	/** Vanilla adds this much random spread to every shot a player fires from a bow (triangle distribution). */
	private static final double SPREAD = 0.0172275;
	private static final int NOISE_SAMPLES = 120;
	private static final double[][] NOISE = new double[NOISE_SAMPLES][3];

	static {
		java.util.Random r = new java.util.Random(20261220L);
		for (double[] n : NOISE) {
			for (int i = 0; i < 3; i++) {
				n[i] = (r.nextDouble() - r.nextDouble()) * SPREAD;
			}
		}
	}

	/**
	 * Chance (0..1) that a shot along this direction actually lands on the player once the bow's random spread is
	 * applied. Uses a fixed set of random offsets so the number is steady from tick to tick.
	 */
	public static double hitChance(double ox, double oy, double oz, PlayerPath path, double ax, double ay, double az,
			double speed, double dx, double dy, double dz) {
		double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
		dx /= len;
		dy /= len;
		dz /= len;
		int hits = 0;
		for (double[] n : NOISE) {
			if (fly(ox, oy, oz, path, (dx + n[0]) * speed + ax, (dy + n[1]) * speed + ay, (dz + n[2]) * speed + az,
					0.0) > 0) {
				hits++;
			}
		}
		return hits / (double) NOISE_SAMPLES;
	}

	private static int fly(double ox, double oy, double oz, PlayerPath path, double vx, double vy, double vz,
			double shrink) {
		double px = ox, py = oy, pz = oz;
		for (int k = 0; k < MAX_TICKS; k++) {
			double nx = px + vx, ny = py + vy, nz = pz + vz;
			if (vy < 0) {
				double fx = path.x[k + 1], fy = path.y[k + 1], fz = path.z[k + 1];
				if (segmentHitsBox(px, py, pz, nx, ny, nz, fx - HALF_WIDTH + shrink, fy + shrink, fz - HALF_WIDTH + shrink,
						fx + HALF_WIDTH - shrink, fy + HEIGHT - shrink, fz + HALF_WIDTH - shrink)) {
					return k + 1;
				}
				if (ny < fy - 4.0) {
					return -1;
				}
			}
			px = nx;
			py = ny;
			pz = nz;
			vx *= DRAG;
			vy = vy * DRAG - 0.05;
			vz *= DRAG;
		}
		return -1;
	}

	/** Slab test: does the segment p0 -> p1 touch the axis-aligned box? */
	static boolean segmentHitsBox(double x0, double y0, double z0, double x1, double y1, double z1, double minX,
			double minY, double minZ, double maxX, double maxY, double maxZ) {
		double t0 = 0.0, t1 = 1.0;
		double[] o = { x0, y0, z0 };
		double[] d = { x1 - x0, y1 - y0, z1 - z0 };
		double[] lo = { minX, minY, minZ };
		double[] hi = { maxX, maxY, maxZ };
		for (int a = 0; a < 3; a++) {
			if (Math.abs(d[a]) < 1.0e-12) {
				if (o[a] < lo[a] || o[a] > hi[a]) {
					return false;
				}
			} else {
				double ta = (lo[a] - o[a]) / d[a];
				double tb = (hi[a] - o[a]) / d[a];
				if (ta > tb) {
					double tmp = ta;
					ta = tb;
					tb = tmp;
				}
				t0 = Math.max(t0, ta);
				t1 = Math.min(t1, tb);
				if (t0 > t1) {
					return false;
				}
			}
		}
		return true;
	}
}
