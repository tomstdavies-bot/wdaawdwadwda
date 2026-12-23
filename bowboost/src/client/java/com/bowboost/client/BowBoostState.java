package com.bowboost.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Runs once per client tick: tracks momentum and solves the aim. The HUD only reads from here. */
final class BowBoostState {

	static final int MIN_DRAW = 3; // vanilla refuses to fire below 10% pull, which is 3 ticks
	static final int FULL_DRAW = 20;

	// what the HUD needs
	static volatile boolean active;
	static boolean crossbow;
	static boolean drawing; // bow: currently pulling back / crossbow: loaded
	static int ticksUsing;
	static int curTick; // draw time the marker is calculated for
	static int bestTick; // best draw time to release at
	static double bestChance;
	static double chance; // hit chance if aimed perfectly at curTick
	static double threshold; // chance needed before Now! shows
	static double speed;
	static boolean blocked;
	static AimSolver.Result sol = null;
	static AimSolver.PlayerPath path;
	static double ox, oy, oz, ax, ay, az;

	// momentum read-out
	static double speedBps;
	static String heading = "-";

	private static Vec3 prev;

	private BowBoostState() {
	}

	static double pull(int ticks) {
		double f = ticks / 20.0;
		f = (f * f + f * 2.0) / 3.0;
		return Math.min(1.0, f);
	}

	private static boolean isCrossbow(ItemStack s) {
		return s.getItem() instanceof CrossbowItem || s.is(ItemTags.CROSSBOW_ENCHANTABLE);
	}

	private static boolean isBowLike(ItemStack s) {
		return !s.isEmpty() && (s.getItem() instanceof BowItem || s.is(ItemTags.BOW_ENCHANTABLE) || isCrossbow(s));
	}

	private static ItemStack findBow(LocalPlayer p) {
		if (p.isUsingItem() && isBowLike(p.getUseItem())) {
			return p.getUseItem();
		}
		if (isBowLike(p.getMainHandItem())) {
			return p.getMainHandItem();
		}
		if (isBowLike(p.getOffhandItem())) {
			return p.getOffhandItem();
		}
		return null;
	}

	private static double findGround(Level level, LocalPlayer p) {
		for (int i = 0; i < 80; i++) {
			BlockPos bp = BlockPos.containing(p.getX(), p.getY() - 0.01 - i, p.getZ());
			BlockState bs = level.getBlockState(bp);
			VoxelShape shape = bs.getCollisionShape(level, bp);
			if (!shape.isEmpty()) {
				return bp.getY() + shape.max(Direction.Axis.Y);
			}
		}
		return p.getY() - 80;
	}

	static void tick(Minecraft mc) {
		LocalPlayer p = mc.player;
		if (p == null || mc.level == null) {
			prev = null;
			active = false;
			return;
		}

		// Momentum: how far we actually moved this tick. This is what the server hands to the arrow.
		Vec3 cur = new Vec3(p.getX(), p.getY(), p.getZ());
		Vec3 mv = prev == null ? Vec3.ZERO : cur.subtract(prev);
		if (mv.lengthSqr() > 25.0) {
			mv = Vec3.ZERO; // teleport
		}
		prev = cur;

		speedBps = Math.sqrt(mv.x * mv.x + mv.z * mv.z) * 20.0;
		if (speedBps < 0.2) {
			heading = "-";
		} else {
			double h = Math.toDegrees(Math.atan2(-mv.x, mv.z)); // 0 = south, 90 = west
			double a = (h + 180.0 + 360.0) % 360.0; // 0 = north
			heading = new String[] { "N", "NE", "E", "SE", "S", "SW", "W", "NW" }[(int) Math.round(a / 45.0) % 8];
		}

		ItemStack held = findBow(p);
		if (held == null) {
			active = false;
			return;
		}

		crossbow = isCrossbow(held);
		boolean ground = p.onGround();
		boolean linear = p.isFallFlying() || p.isInWater();
		path = AimSolver.PlayerPath.predict(cur.x, cur.y, cur.z, mv.x, mv.y, mv.z, ground, linear,
				findGround(mc.level, p));
		ox = cur.x;
		oy = p.getEyeY() - 0.1;
		oz = cur.z;
		ax = mv.x;
		ay = ground ? 0.0 : mv.y;
		az = mv.z;

		if (crossbow) {
			speed = 3.15;
			drawing = CrossbowItem.isCharged(held);
			ticksUsing = 0;
			curTick = 0;
			bestTick = 0;
			sol = AimSolver.solve(ox, oy, oz, path, ax, ay, az, speed);
			chance = sol.found ? AimSolver.hitChance(ox, oy, oz, path, ax, ay, az, speed, sol.dx, sol.dy, sol.dz) : 0;
			bestChance = chance;
		} else {
			drawing = p.isUsingItem();
			ticksUsing = drawing ? p.getTicksUsingItem() : 0;

			// Try every possible draw time and find out which one gives the best shot.
			AimSolver.Result[] sols = new AimSolver.Result[FULL_DRAW + 1];
			double[] chances = new double[FULL_DRAW + 1];
			double max = 0;
			for (int t = MIN_DRAW; t <= FULL_DRAW; t++) {
				double s = 3.0 * pull(t);
				sols[t] = AimSolver.solve(ox, oy, oz, path, ax, ay, az, s);
				chances[t] = sols[t].found
						? AimSolver.hitChance(ox, oy, oz, path, ax, ay, az, s, sols[t].dx, sols[t].dy, sols[t].dz)
						: 0;
				max = Math.max(max, chances[t]);
			}
			bestChance = max;
			bestTick = MIN_DRAW;
			for (int t = MIN_DRAW; t <= FULL_DRAW; t++) {
				if (chances[t] >= max - 0.03) {
					bestTick = t; // strongest draw that is still about as reliable as the best
				}
			}
			curTick = drawing ? Math.max(MIN_DRAW, Math.min(FULL_DRAW, ticksUsing)) : bestTick;
			speed = 3.0 * pull(curTick);
			sol = sols[curTick];
			chance = chances[curTick];
		}
		threshold = Math.min(0.5, bestChance * 0.8);

		blocked = sol.found && pathBlocked(mc, p);
		active = true;
	}

	/** Walks the planned flight and checks for a roof or anything else in the way. */
	private static boolean pathBlocked(Minecraft mc, LocalPlayer p) {
		double len = Math.sqrt(sol.dx * sol.dx + sol.dy * sol.dy + sol.dz * sol.dz);
		double vx = sol.dx / len * speed + ax, vy = sol.dy / len * speed + ay, vz = sol.dz / len * speed + az;
		double x = ox, y = oy, z = oz;
		int end = (int) Math.ceil(sol.ticks);
		for (int k = 0; k < end; k += 2) {
			double x2 = x, y2 = y, z2 = z;
			double wx = vx, wy = vy, wz = vz;
			for (int j = 0; j < 2; j++) {
				x2 += wx;
				y2 += wy;
				z2 += wz;
				wx *= AimSolver.DRAG;
				wy = wy * AimSolver.DRAG - 0.05;
				wz *= AimSolver.DRAG;
			}
			ClipContext ctx = new ClipContext(new Vec3(x, y, z), new Vec3(x2, y2, z2), ClipContext.Block.COLLIDER,
					ClipContext.Fluid.NONE, p);
			if (mc.level.clip(ctx).getType() != HitResult.Type.MISS) {
				return true;
			}
			x = x2;
			y = y2;
			z = z2;
			vx = wx;
			vy = wy;
			vz = wz;
		}
		return false;
	}
}
