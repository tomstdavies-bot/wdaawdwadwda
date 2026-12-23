package com.bowboost.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;

/** Draws the aim marker, the draw bar, the read-out and the green Now! */
final class BowBoostHud {

	private static final int GREEN = 0xFF3DFF6B;
	private static final int YELLOW = 0xFFFFD84A;
	private static final int RED = 0xFFFF5A4A;
	private static final int GREY = 0xFF9AA0A6;

	private BowBoostHud() {
	}

	static void render(GuiGraphics g, DeltaTracker dt) {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer p = mc.player;
		if (p == null || !BowBoostState.active || mc.options.hideGui || mc.screen != null
				|| !mc.options.getCameraType().isFirstPerson()) {
			return;
		}

		int w = mc.getWindow().getGuiScaledWidth();
		int h = mc.getWindow().getGuiScaledHeight();
		int cx = w / 2;
		int cy = h / 2;
		float pt = dt.getGameTimeDeltaPartialTick(true);
		long now = System.currentTimeMillis();

		AimSolver.Result sol = BowBoostState.sol;
		boolean found = sol != null && sol.found && !BowBoostState.blocked;

		double yawDeg = p.getViewYRot(pt);
		double pitchDeg = p.getViewXRot(pt);
		double yaw = Math.toRadians(yawDeg);
		double pitch = Math.toRadians(pitchDeg);

		double lx = -Math.sin(yaw) * Math.cos(pitch);
		double ly = -Math.sin(pitch);
		double lz = Math.cos(yaw) * Math.cos(pitch);

		boolean onTarget = false;
		double errDeg = 99;
		if (found) {
			double dot = lx * sol.dx + ly * sol.dy + lz * sol.dz;
			errDeg = Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, dot))));
			onTarget = AimSolver.testAim(BowBoostState.ox, BowBoostState.oy, BowBoostState.oz, BowBoostState.path,
					BowBoostState.ax, BowBoostState.ay, BowBoostState.az, BowBoostState.speed, lx, ly, lz) > 0;
		}

		boolean enoughDraw = BowBoostState.crossbow ? BowBoostState.drawing
				: BowBoostState.drawing && BowBoostState.ticksUsing >= BowBoostState.MIN_DRAW;
		boolean goodOdds = BowBoostState.chance >= BowBoostState.threshold;
		boolean nowShot = found && onTarget && enoughDraw && goodOdds;

		// ---- aim marker --------------------------------------------------------------------------------------
		if (found) {
			// camera basis
			double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
			double ux = -rz * ly, uy = rz * lx - rx * lz, uz = rx * ly;
			double xc = sol.dx * rx + sol.dz * rz;
			double yc = sol.dx * ux + sol.dy * uy + sol.dz * uz;
			double zc = sol.dx * lx + sol.dy * ly + sol.dz * lz;

			double vfov = mc.options.fov().get();
			if (p.isUsingItem() && !BowBoostState.crossbow) {
				double f = Math.min(1.0, p.getTicksUsingItem() / 20.0);
				vfov *= 1.0 - f * f * 0.15; // bow zoom. Only matters while the marker is far from the crosshair
			}
			double tanV = Math.tan(Math.toRadians(vfov) / 2.0);
			double tanH = tanV * w / (double) h;

			double sx, sy;
			if (zc > 0.02) {
				sx = cx + (xc / zc) / tanH * cx;
				sy = cy - (yc / zc) / tanV * cy;
			} else {
				double len = Math.hypot(xc, yc);
				if (len < 1e-6) {
					xc = 0;
					yc = -1;
					len = 1;
				}
				sx = cx + xc / len * 10000.0;
				sy = cy - yc / len * 10000.0;
			}
			boolean off = false;
			int margin = 16;
			if (sx < margin || sx > w - margin || sy < margin || sy > h - margin) {
				double dx = sx - cx, dy = sy - cy;
				double kx = dx > 0 ? (w - margin - cx) / dx : (dx < 0 ? (margin - cx) / dx : 1e9);
				double ky = dy > 0 ? (h - margin - cy) / dy : (dy < 0 ? (margin - cy) / dy : 1e9);
				double k = Math.min(kx, ky);
				sx = cx + dx * k;
				sy = cy + dy * k;
				off = true;
			}

			int col = nowShot ? GREEN : errColor(errDeg);
			int alpha = BowBoostState.drawing ? 0xFF : 0xB0;
			col = withAlpha(col, alpha);
			int mx = (int) Math.round(sx);
			int my = (int) Math.round(sy);

			// guide line from crosshair to marker
			double dist = Math.hypot(sx - cx, sy - cy);
			if (dist > 14) {
				int dots = (int) (dist / 6);
				for (int i = 1; i < dots; i++) {
					double f = i / (double) dots;
					int px = (int) Math.round(cx + (sx - cx) * f);
					int py = (int) Math.round(cy + (sy - cy) * f);
					g.fill(px, py, px + 1, py + 1, withAlpha(col, 0x70));
				}
			}

			if (off) {
				diamond(g, mx, my, 5, col);
			} else {
				double pulse = nowShot ? 1.5 * Math.sin(now * 0.02) : 0;
				int r = (int) Math.round(7 + pulse);
				ring(g, mx, my, r, col);
				g.fill(mx - 1, my - 1, mx + 1, my + 1, col);
				g.fill(mx - r - 4, my, mx - r + 1, my + 1, col);
				g.fill(mx + r, my, mx + r + 5, my + 1, col);
				g.fill(mx, my - r - 4, mx + 1, my - r + 1, col);
				g.fill(mx, my + r, mx + 1, my + r + 5, col);
			}
		}

		// ---- draw bar ----------------------------------------------------------------------------------------
		if (!BowBoostState.crossbow) {
			int bw = 48;
			int bx = cx - bw / 2;
			int by = cy + 13;
			g.fill(bx - 1, by - 1, bx + bw + 1, by + 4, 0x88000000);
			int filled = (int) Math.round(bw * Math.min(1.0, BowBoostState.ticksUsing / 20.0));
			int barCol = !BowBoostState.drawing ? GREY : (goodOdds ? GREEN : YELLOW);
			g.fill(bx, by, bx + filled, by + 3, barCol);
			int bestX = bx + (int) Math.round(bw * BowBoostState.bestTick / 20.0);
			g.fill(bestX, by - 3, bestX + 1, by + 6, 0xFFFFFFFF);
		}

		// ---- the green Now! ----------------------------------------------------------------------------------
		if (nowShot) {
			double wave = (now % 700L) / 700.0;
			ring(g, cx, cy, (int) (10 + wave * 30), withAlpha(GREEN, (int) (0xA0 * (1.0 - wave))));
			ring(g, cx, cy, 9, withAlpha(GREEN, 0xE0));

			float scale = (float) (2.6 + 0.3 * Math.sin(now * 0.016));
			String text = "Now!";
			int tw = mc.font.width(text);
			g.pose().pushMatrix();
			g.pose().translate(cx, cy + 28);
			g.pose().scale(scale, scale);
			int tx = -tw / 2;
			int outline = 0xE0000000;
			g.drawString(mc.font, text, tx - 1, 0, outline, false);
			g.drawString(mc.font, text, tx + 1, 0, outline, false);
			g.drawString(mc.font, text, tx, -1, outline, false);
			g.drawString(mc.font, text, tx, 1, outline, false);
			g.drawString(mc.font, text, tx, 0, GREEN, false);
			g.pose().popMatrix();
		} else if (found && onTarget && enoughDraw) {
			centered(g, mc, "Aimed - release earlier", cx, cy + 24, YELLOW);
		}

		// ---- read-out ----------------------------------------------------------------------------------------
		int px = cx + 40;
		int py = cy - 30;
		String[] lines = new String[6];
		int[] cols = new int[6];
		int n = 0;
		lines[n] = "BOW BOOST";
		cols[n++] = GREEN;
		lines[n] = String.format("Speed %.1f b/s  %s", BowBoostState.speedBps, BowBoostState.heading);
		cols[n++] = 0xFFFFFFFF;
		if (sol == null || !sol.found) {
			lines[n] = "No shot found";
			cols[n++] = RED;
			lines[n] = "Try slowing down";
			cols[n++] = GREY;
		} else if (BowBoostState.blocked) {
			lines[n] = "Roof in the way";
			cols[n++] = RED;
		} else {
			lines[n] = String.format("Lands in %.1f s", sol.ticks / 20.0);
			cols[n++] = 0xFFFFFFFF;
			lines[n] = String.format("Hit chance %d%%", Math.round(BowBoostState.chance * 100));
			cols[n++] = chanceColor(BowBoostState.chance);
			if (!BowBoostState.crossbow) {
				lines[n] = String.format("Best draw %d ticks (%d%%)", BowBoostState.bestTick,
						Math.round(BowBoostState.bestChance * 100));
				cols[n++] = GREY;
			}
		}
		int bgW = 0;
		for (int i = 0; i < n; i++) {
			bgW = Math.max(bgW, mc.font.width(lines[i]));
		}
		g.fill(px - 4, py - 3, px + bgW + 4, py + n * 10 + 1, 0x66000000);
		for (int i = 0; i < n; i++) {
			g.drawString(mc.font, lines[i], px, py + i * 10, cols[i], true);
		}

		// turn hint under the read-out
		if (found && errDeg > 0.4) {
			double dyaw = wrap(sol.yawDeg - yawDeg);
			double dpitch = sol.pitchDeg - pitchDeg;
			StringBuilder sb = new StringBuilder();
			if (Math.abs(dyaw) > 0.2 && sol.pitchDeg > -89.0) {
				sb.append(dyaw > 0 ? "right " : "left ").append(String.format("%.1f", Math.abs(dyaw))).append("  ");
			}
			if (Math.abs(dpitch) > 0.2) {
				sb.append(dpitch > 0 ? "down " : "up ").append(String.format("%.1f", Math.abs(dpitch)));
			}
			if (sb.length() > 0) {
				g.drawString(mc.font, "Aim: " + sb, px, py + n * 10 + 4, errColor(errDeg), true);
			}
		}
	}

	// ---- helpers ---------------------------------------------------------------------------------------------

	private static double wrap(double a) {
		a %= 360.0;
		if (a > 180) {
			a -= 360;
		}
		if (a < -180) {
			a += 360;
		}
		return a;
	}

	private static void centered(GuiGraphics g, Minecraft mc, String s, int x, int y, int color) {
		g.drawString(mc.font, s, x - mc.font.width(s) / 2, y, color, true);
	}

	private static void ring(GuiGraphics g, int cx, int cy, int r, int color) {
		int steps = Math.max(16, r * 6);
		for (int i = 0; i < steps; i++) {
			double a = i * (Math.PI * 2.0 / steps);
			int x = cx + (int) Math.round(Math.cos(a) * r);
			int y = cy + (int) Math.round(Math.sin(a) * r);
			g.fill(x, y, x + 1, y + 1, color);
		}
	}

	private static void diamond(GuiGraphics g, int cx, int cy, int r, int color) {
		for (int dy = -r; dy <= r; dy++) {
			int half = r - Math.abs(dy);
			g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
		}
	}

	private static int errColor(double errDeg) {
		double t = Math.min(1.0, errDeg / 8.0);
		return t < 0.5 ? lerp(GREEN, YELLOW, t * 2.0) : lerp(YELLOW, RED, (t - 0.5) * 2.0);
	}

	private static int chanceColor(double c) {
		return c >= 0.5 ? GREEN : (c >= 0.25 ? YELLOW : RED);
	}

	private static int lerp(int a, int b, double t) {
		int r = (int) Math.round(((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
		int gg = (int) Math.round(((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
		int bl = (int) Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
		return 0xFF000000 | (r << 16) | (gg << 8) | bl;
	}

	private static int withAlpha(int color, int alpha) {
		return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0xFFFFFF);
	}
}
