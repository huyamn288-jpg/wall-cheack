package com.phasewalk;

import com.mojang.math.Transformation;
import com.phasewalk.mixin.BlockDisplayAccessor;
import com.phasewalk.mixin.DisplayAccessor;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class PhaseWalk implements ModInitializer {
	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	private static class Moved {
		ServerLevel level;
		BlockState state;
		Display.BlockDisplay entity;
		Vec3 aside;
		boolean small; // no free room: shrink and gather
		boolean shrunk;
		int closing;
	}

	private static final Map<BlockPos, Moved> MOVED = new HashMap<>();

	private static final Set<UUID> OFF = new HashSet<>();

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.serverboundPlay().register(TogglePayload.TYPE, TogglePayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(TogglePayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			boolean on = OFF.remove(player.getUUID());
			if (!on) OFF.add(player.getUUID());
			player.sendOverlayMessage(Component.literal("Phase Walk: " + (on ? "ON" : "OFF")));
		});

		ServerTickEvents.END_SERVER_TICK.register(PhaseWalk::tick);
		// put every block back before the world is saved
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			MOVED.forEach(PhaseWalk::restore);
			MOVED.clear();
		});
	}

	// the space in front of the player (never the floor)
	private static AABB ahead(ServerPlayer player, double distance) {
		Vec3 look = Vec3.directionFromRotation(0, player.getYRot());
		AABB box = player.getBoundingBox();
		return new AABB(box.minX, box.minY + 0.1, box.minZ, box.maxX, box.maxY + 0.2, box.maxZ)
				.expandTowards(look.x * distance, 0, look.z * distance)
				.inflate(0.3, 0, 0.3);
	}

	private static void tick(MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			// works while walking forward; hold Shift to turn it off
			if (player.isSpectator() || player.isShiftKeyDown() || !player.getLastClientInput().forward()
					|| OFF.contains(player.getUUID())) continue;
			open(player);
		}

		Iterator<Map.Entry<BlockPos, Moved>> it = MOVED.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<BlockPos, Moved> entry = it.next();
			BlockPos pos = entry.getKey();
			Moved m = entry.getValue();

			boolean near = false;
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (player.level() == m.level && ahead(player, 6.5).inflate(0.6).intersects(new AABB(pos))) near = true;
			}
			m.closing = near ? 0 : m.closing + 1;

			// a display block is positioned by its corner
			Vec3 home = Vec3.atLowerCornerOf(pos);
			boolean closing = m.closing > 0;
			Vec3 goal = closing ? home : m.aside;
			Vec3 now = m.entity.position();
			Vec3 step = goal.subtract(now);
			// slide out of the way first, rise only after that
			if (!closing && step.horizontalDistanceSqr() > 0.25) step = new Vec3(step.x, 0, step.z);
			Vec3 next = now.add(step.scale(closing ? 0.3 : 0.8));
			m.entity.setPos(next.x, next.y, next.z);
			if (m.small && m.shrunk == closing) {
				m.shrunk = !closing;
				scale(m.entity, m.shrunk ? 0.4F : 1F);
			}

			if (m.closing > 14 && next.distanceToSqr(home) < 0.01) {
				restore(pos, m);
				it.remove();
			} else if (m.entity.tickCount % 3 == 0 && next.distanceToSqr(goal) > 0.01) {
				m.level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, next.x + 0.5, next.y + 0.5, next.z + 0.5, 4, 0.3, 0.3, 0.3, 0.01);
			}
		}
	}

	private static void scale(Display.BlockDisplay entity, float size) {
		DisplayAccessor display = (DisplayAccessor) (Object) entity;
		display.phasewalk$setScaleDelay(0);
		display.phasewalk$setScaleTime(4);
		display.phasewalk$setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
				new Vector3f(size, size, size), new Quaternionf()));
	}

	private static void open(ServerPlayer player) {
		ServerLevel level = player.level();
		AABB box = ahead(player, 6);
		Vec3 look = Vec3.directionFromRotation(0, player.getYRot());
		Vec3 right = new Vec3(-look.z, 0, look.x);

		for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
				BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
			BlockState state = level.getBlockState(p);
			// skip air, water, plants, bedrock and chests
			if (state.isAir() || state.getCollisionShape(level, p).isEmpty()
					|| state.getDestroySpeed(level, p) < 0 || state.hasBlockEntity()) continue;

			BlockPos pos = p.immutable();
			Moved m = new Moved();
			m.level = level;
			m.state = state;
			level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
			m.entity = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
			((BlockDisplayAccessor) (Object) m.entity).phasewalk$setBlockState(state);
			((DisplayAccessor) (Object) m.entity).phasewalk$setMoveTime(1);
			m.entity.setPos(pos.getX(), pos.getY(), pos.getZ());
			level.addFreshEntity(m.entity);

			// always 2 blocks to the side and up, shrunk, never in front of you
			Vec3 home = Vec3.atLowerCornerOf(pos);
			double side = Vec3.atCenterOf(pos).subtract(player.position()).dot(right) >= 0 ? 2 : -2;
			m.small = true;
			m.aside = home.add(right.scale(side)).add(0.3, 1.3, 0.3);
			MOVED.put(pos, m);
		}
	}

	private static void restore(BlockPos pos, Moved m) {
		m.entity.discard();
		if (m.level.getBlockState(pos).canBeReplaced()) {
			m.level.setBlock(pos, m.state, FLAGS);
		} else {
			Block.dropResources(m.state, m.level, pos); // someone built there
		}
	}
}
