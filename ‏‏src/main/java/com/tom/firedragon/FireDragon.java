package com.tom.firedragon;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Fire Dragon.
 *
 * <p>It is built on the vanilla Ender Dragon so it moves, flaps and looks exactly like it
 * (the client recolors it green, gold and red). Differences from the Ender Dragon:
 * <ul>
 *     <li>500 health and its own red boss bar that says "Fire Dragon".</li>
 *     <li>No dragon fireballs and no purple dragon breath: instead it breathes a real
 *     stream of fire that burns and damages everything in its path and sets blocks alight
 *     (block fire respects the {@code mobGriefing} game rule).</li>
 *     <li>It never lands on the exit portal; it circles the spot where it hatched and dives at players.</li>
 * </ul>
 */
public class FireDragon extends EnderDragon {
	private static final EntityDataAccessor<Integer> DATA_BREATH_TARGET =
			SynchedEntityData.defineId(FireDragon.class, EntityDataSerializers.INT);

	/** Length of one fire breath, in ticks (3 seconds). */
	private static final int BREATH_DURATION = 60;
	/** How far the flames reach. */
	private static final double BREATH_RANGE = 24.0;
	/** A player must be this close to the dragon's mouth for it to start breathing fire. */
	private static final double BREATH_START_RANGE = 28.0;
	/** Damage per hit; the stream hits every 4 ticks (on top of being set on fire). */
	private static final float BREATH_DAMAGE = 5.0F;
	/** Players within this distance see the boss bar. */
	private static final double BOSS_BAR_RANGE = 128.0;

	private final ServerBossEvent bossEvent = new ServerBossEvent(
			Component.translatable("entity.firedragon.fire_dragon"),
			BossEvent.BossBarColor.RED,
			BossEvent.BossBarOverlay.PROGRESS);

	private int breathTicks;
	private int breathCooldown = 80;
	private boolean originChecked;

	public FireDragon(EntityType<? extends EnderDragon> entityType, Level level) {
		super(entityType, level);
	}

	@Override
	public void defineSynchedData(SynchedEntityData.Builder builder) {
		super.defineSynchedData(builder);
		builder.define(DATA_BREATH_TARGET, -1);
	}

	@Override
	public void aiStep() {
		super.aiStep();

		if (this.level() instanceof ServerLevel serverLevel) {
			this.fireDragonServerTick(serverLevel);
		} else {
			this.spawnBreathParticles();
		}
	}

	// ------------------------------------------------------------------ server

	private void fireDragonServerTick(ServerLevel level) {
		if (!this.originChecked) {
			this.originChecked = true;

			// Spawned with /summon: circle around where it appeared instead of the world origin.
			if (this.getFightOrigin().equals(BlockPos.ZERO)) {
				this.setFightOrigin(this.blockPosition());
			}
		}

		this.bossEvent.setProgress(Mth.clamp(this.getHealth() / this.getMaxHealth(), 0.0F, 1.0F));

		if (this.tickCount % 10 == 0) {
			this.updateBossBarViewers(level);
		}

		if (this.isDeadOrDying()) {
			this.stopBreath();
			return;
		}

		this.replaceEnderDragonAttacks(level);

		if (this.breathTicks > 0) {
			this.tickBreath(level);
		} else if (--this.breathCooldown <= 0) {
			this.tryStartBreath(level);
		}
	}

	/**
	 * The Ender Dragon's own phases would shoot purple fireballs (strafe), land on the exit
	 * portal and spray purple dragon's breath. Swap those for circling and diving attacks;
	 * the fire breath below is the Fire Dragon's ranged attack.
	 */
	private void replaceEnderDragonAttacks(ServerLevel level) {
		var phaseManager = this.getPhaseManager();
		EnderDragonPhase<?> phase = phaseManager.getCurrentPhase().getPhase();

		if (phase == EnderDragonPhase.STRAFE_PLAYER) {
			ServerPlayer target = this.findNearestTarget(level, 150.0);

			if (target != null) {
				phaseManager.setPhase(EnderDragonPhase.CHARGING_PLAYER);
				phaseManager.getPhase(EnderDragonPhase.CHARGING_PLAYER).setTarget(target.position().add(0.0, 1.0, 0.0));
			} else {
				phaseManager.setPhase(EnderDragonPhase.HOLDING_PATTERN);
			}
		} else if (phase == EnderDragonPhase.HOVERING
				|| phase == EnderDragonPhase.LANDING_APPROACH
				|| phase == EnderDragonPhase.LANDING
				|| phase == EnderDragonPhase.SITTING_SCANNING
				|| phase == EnderDragonPhase.SITTING_ATTACKING
				|| phase == EnderDragonPhase.SITTING_FLAMING
				|| phase == EnderDragonPhase.TAKEOFF) {
			phaseManager.setPhase(EnderDragonPhase.HOLDING_PATTERN);
		}
	}

	private void tryStartBreath(ServerLevel level) {
		Vec3 mouth = this.mouthPosition();
		Vec3 forward = this.horizontalForward();
		ServerPlayer best = null;
		double bestDistance = BREATH_START_RANGE;

		for (ServerPlayer player : level.players()) {
			if (!isValidTarget(player)) {
				continue;
			}

			Vec3 toPlayer = player.getEyePosition().subtract(mouth);
			double distance = toPlayer.length();

			if (distance > bestDistance || distance < 1.0) {
				continue;
			}

			// Only breathe at players roughly in front of the dragon's head.
			Vec3 flat = new Vec3(toPlayer.x, 0.0, toPlayer.z);
			double flatLength = flat.length();
			double facing = flatLength < 1.0E-4 ? 1.0 : flat.scale(1.0 / flatLength).dot(forward);

			if (facing < 0.25 || !this.hasClearPath(level, mouth, player.getEyePosition())) {
				continue;
			}

			best = player;
			bestDistance = distance;
		}

		if (best != null) {
			this.breathTicks = BREATH_DURATION;
			this.entityData.set(DATA_BREATH_TARGET, best.getId());
			level.playSound(null, mouth.x, mouth.y, mouth.z, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE,
					6.0F, 0.6F + this.random.nextFloat() * 0.2F);
		} else {
			this.breathCooldown = 10;
		}
	}

	private void tickBreath(ServerLevel level) {
		this.breathTicks--;

		Entity target = level.getEntity(this.entityData.get(DATA_BREATH_TARGET));
		Vec3 mouth = this.mouthPosition();
		double maxDistance = BREATH_RANGE + 8.0;

		if (this.breathTicks <= 0
				|| !(target instanceof LivingEntity living)
				|| !living.isAlive()
				|| living.getEyePosition().distanceToSqr(mouth) > maxDistance * maxDistance) {
			this.stopBreath();
			return;
		}

		Vec3 direction = living.getEyePosition().subtract(mouth).normalize();

		if (this.breathTicks % 4 == 0) {
			level.playSound(null, mouth.x, mouth.y, mouth.z, SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE,
					3.0F, 0.5F + this.random.nextFloat() * 0.3F);
			this.burnEntitiesInStream(level, mouth, direction);
		}

		if (this.breathTicks % 3 == 0) {
			this.igniteWhereStreamLands(level, mouth, direction);
		}
	}

	private void stopBreath() {
		if (this.breathTicks > 0 || this.entityData.get(DATA_BREATH_TARGET) != -1) {
			this.breathTicks = 0;
			this.entityData.set(DATA_BREATH_TARGET, -1);
			this.breathCooldown = 60 + this.random.nextInt(60);
		}
	}

	/** Everything living inside the cone of fire gets set on fire and hurt. */
	private void burnEntitiesInStream(ServerLevel level, Vec3 mouth, Vec3 direction) {
		double length = this.streamLength(level, mouth, direction);
		Set<Entity> alreadyHit = new HashSet<>();

		for (double step = 1.0; step <= length; step += 1.0) {
			Vec3 point = mouth.add(direction.scale(step));
			double radius = 0.8 + step * 0.09; // the cone widens with distance
			AABB area = new AABB(point.x - radius, point.y - radius, point.z - radius,
					point.x + radius, point.y + radius, point.z + radius);

			for (Entity entity : level.getEntities(this, area, e -> e instanceof LivingEntity && e.isAlive())) {
				if (alreadyHit.add(entity)) {
					entity.igniteForSeconds(8.0F);
					entity.hurtServer(level, this.damageSources().mobAttack(this), BREATH_DAMAGE);
				}
			}
		}
	}

	/** Lights blocks on fire where the flames hit, or makes steam when they hit water. */
	private void igniteWhereStreamLands(ServerLevel level, Vec3 mouth, Vec3 direction) {
		BlockHitResult hit = this.clipStream(level, mouth, direction);

		if (hit.getType() != HitResult.Type.BLOCK) {
			return;
		}

		BlockPos hitPos = hit.getBlockPos();

		if (level.getFluidState(hitPos).is(FluidTags.WATER)) {
			level.sendParticles(ParticleTypes.CLOUD, hitPos.getX() + 0.5, hitPos.getY() + 1.0, hitPos.getZ() + 0.5,
					6, 0.6, 0.3, 0.6, 0.02);
			level.playSound(null, hitPos, SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 1.0F, 1.0F);
			return;
		}

		if (!level.getGameRules().get(GameRules.MOB_GRIEFING)) {
			return;
		}

		BlockPos base = hitPos.relative(hit.getDirection());

		for (int i = 0; i < 3; i++) {
			BlockPos firePos = base.offset(this.random.nextInt(3) - 1, this.random.nextInt(2), this.random.nextInt(3) - 1);

			if (level.getBlockState(firePos).isAir() && BaseFireBlock.canBePlacedAt(level, firePos, hit.getDirection())) {
				level.setBlockAndUpdate(firePos, BaseFireBlock.getState(level, firePos));
			}
		}
	}

	private BlockHitResult clipStream(Level level, Vec3 mouth, Vec3 direction) {
		Vec3 end = mouth.add(direction.scale(BREATH_RANGE));
		return level.clip(new ClipContext(mouth, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, this));
	}

	private double streamLength(Level level, Vec3 mouth, Vec3 direction) {
		BlockHitResult hit = this.clipStream(level, mouth, direction);
		return hit.getType() == HitResult.Type.MISS ? BREATH_RANGE : hit.getLocation().distanceTo(mouth);
	}

	private boolean hasClearPath(Level level, Vec3 from, Vec3 to) {
		return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
				.getType() == HitResult.Type.MISS;
	}

	private @Nullable ServerPlayer findNearestTarget(ServerLevel level, double range) {
		ServerPlayer best = null;
		double bestDistance = range * range;

		for (ServerPlayer player : level.players()) {
			double distance = player.distanceToSqr(this);

			if (isValidTarget(player) && distance < bestDistance) {
				best = player;
				bestDistance = distance;
			}
		}

		return best;
	}

	private static boolean isValidTarget(ServerPlayer player) {
		return player.isAlive() && !player.isSpectator() && !player.isCreative();
	}

	private void updateBossBarViewers(ServerLevel level) {
		for (ServerPlayer player : level.players()) {
			if (player.distanceToSqr(this) < BOSS_BAR_RANGE * BOSS_BAR_RANGE) {
				this.bossEvent.addPlayer(player);
			} else {
				this.bossEvent.removePlayer(player);
			}
		}

		// Players who changed dimension or logged out.
		List<ServerPlayer> viewers = new ArrayList<>(this.bossEvent.getPlayers());

		for (ServerPlayer viewer : viewers) {
			if (viewer.isRemoved() || viewer.level() != level) {
				this.bossEvent.removePlayer(viewer);
			}
		}
	}

	@Override
	public void remove(Entity.RemovalReason reason) {
		super.remove(reason);
		this.bossEvent.removeAllPlayers();
	}

	@Override
	public void addAdditionalSaveData(ValueOutput output) {
		super.addAdditionalSaveData(output);
		output.store("FireDragonHome", BlockPos.CODEC, this.getFightOrigin());
	}

	@Override
	public void readAdditionalSaveData(ValueInput input) {
		super.readAdditionalSaveData(input);
		input.read("FireDragonHome", BlockPos.CODEC).ifPresent(this::setFightOrigin);
	}

	// ------------------------------------------------------------------ shared helpers

	/** The dragon's head hitbox (the first of the Ender Dragon's body parts). */
	private Entity headPart() {
		return this.getSubEntities()[0];
	}

	/** Point just in front of the dragon's jaws. */
	private Vec3 mouthPosition() {
		Entity head = this.headPart();
		Vec3 headCenter = new Vec3(head.getX(), head.getY() + head.getBbHeight() * 0.5, head.getZ());
		return headCenter.add(this.horizontalForward().scale(1.5)).add(0.0, -0.3, 0.0);
	}

	/** Direction the dragon is facing, measured from its body to its head. */
	private Vec3 horizontalForward() {
		Entity head = this.headPart();
		Vec3 forward = new Vec3(head.getX() - this.getX(), 0.0, head.getZ() - this.getZ());
		double length = forward.length();
		return length < 1.0E-4 ? new Vec3(0.0, 0.0, 1.0) : forward.scale(1.0 / length);
	}

	// ------------------------------------------------------------------ client

	/** The visible fire: a thick stream of flames from the mouth towards the target. */
	private void spawnBreathParticles() {
		int targetId = this.entityData.get(DATA_BREATH_TARGET);

		if (targetId < 0 || this.isDeadOrDying()) {
			return;
		}

		Level level = this.level();
		Vec3 mouth = this.mouthPosition();
		Entity target = level.getEntity(targetId);
		Vec3 direction = target != null
				? target.getEyePosition().subtract(mouth).normalize()
				: this.horizontalForward();

		for (int i = 0; i < 26; i++) {
			double speed = 0.75 + this.random.nextDouble() * 0.55;
			double spread = 0.06 + this.random.nextDouble() * 0.07;
			Vec3 velocity = direction.add(
					this.random.nextGaussian() * spread,
					this.random.nextGaussian() * spread,
					this.random.nextGaussian() * spread).scale(speed);
			Vec3 start = mouth.add(direction.scale(this.random.nextDouble() * 1.5));
			level.addAlwaysVisibleParticle(i % 5 == 0 ? ParticleTypes.SMALL_FLAME : ParticleTypes.FLAME,
					start.x, start.y, start.z, velocity.x, velocity.y, velocity.z);
		}

		for (int i = 0; i < 3; i++) {
			Vec3 velocity = direction.scale(0.35 + this.random.nextDouble() * 0.2);
			level.addAlwaysVisibleParticle(ParticleTypes.LARGE_SMOKE,
					mouth.x, mouth.y, mouth.z, velocity.x, velocity.y + 0.02, velocity.z);
		}

		if (this.random.nextInt(3) == 0) {
			level.addParticle(ParticleTypes.LAVA, mouth.x, mouth.y, mouth.z, 0.0, 0.0, 0.0);
		}
	}
}
