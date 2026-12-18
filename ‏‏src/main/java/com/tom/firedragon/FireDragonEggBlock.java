package com.tom.firedragon;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The Fire Dragon Egg. Once placed it hatches after 20 minutes (4 stages of 5 minutes).
 * Every stage the shell cracks a little more and glows brighter. On the last tick the egg
 * bursts and a fully grown Fire Dragon appears (no baby stage).
 */
public class FireDragonEggBlock extends Block {
	public static final MapCodec<FireDragonEggBlock> CODEC = simpleCodec(FireDragonEggBlock::new);

	/** Hatch stage 0..3. */
	public static final IntegerProperty AGE = BlockStateProperties.AGE_3;

	/** 20 minutes = 24000 ticks, split into 4 stages. */
	public static final int TOTAL_HATCH_TICKS = 20 * 60 * 20;
	public static final int TICKS_PER_STAGE = TOTAL_HATCH_TICKS / 4;

	private static final VoxelShape SHAPE = Block.box(2.0, 0.0, 2.0, 14.0, 16.0, 14.0);

	public FireDragonEggBlock(BlockBehaviour.Properties properties) {
		super(properties);
		this.registerDefaultState(this.stateDefinition.any().setValue(AGE, 0));
	}

	@Override
	protected MapCodec<? extends Block> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(AGE);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
		super.onPlace(state, level, pos, oldState, movedByPiston);

		// Start the hatching timer when the egg is put down (not when it only changes stage).
		if (!oldState.is(this)) {
			level.scheduleTick(pos, this, TICKS_PER_STAGE);
		}
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		int age = state.getValue(AGE);

		if (age < 3) {
			level.setBlock(pos, state.setValue(AGE, age + 1), Block.UPDATE_ALL);
			level.playSound(null, pos, SoundEvents.TURTLE_EGG_CRACK, SoundSource.BLOCKS, 1.0F, 0.5F + random.nextFloat() * 0.2F);
			level.scheduleTick(pos, this, TICKS_PER_STAGE);
		} else {
			hatch(level, pos, random);
		}
	}

	private static void hatch(ServerLevel level, BlockPos pos, RandomSource random) {
		level.removeBlock(pos, false);

		double x = pos.getX() + 0.5;
		double y = pos.getY() + 0.5;
		double z = pos.getZ() + 0.5;

		level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
		level.sendParticles(ParticleTypes.FLAME, x, y, z, 150, 1.5, 1.5, 1.5, 0.15);
		level.sendParticles(ParticleTypes.LAVA, x, y, z, 40, 1.0, 1.0, 1.0, 0.1);
		level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y, z, 40, 1.5, 1.5, 1.5, 0.05);
		level.playSound(null, pos, SoundEvents.TURTLE_EGG_HATCH, SoundSource.BLOCKS, 2.0F, 0.5F);
		level.playSound(null, pos, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE, 10.0F, 0.8F);

		// Straight to an adult dragon.
		FireDragon dragon = new FireDragon(ModContent.FIRE_DRAGON, level);
		dragon.setPos(x, pos.getY() + 6.0, z);
		dragon.setYRot(random.nextFloat() * 360.0F);
		dragon.setFightOrigin(pos);
		dragon.setPersistenceRequired();
		dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
		level.addFreshEntity(dragon);
	}

	@Override
	public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
		int age = state.getValue(AGE);

		// More fire the closer the egg is to hatching.
		int flames = 1 + age * 2;
		for (int i = 0; i < flames; i++) {
			if (random.nextInt(3) > age) {
				continue;
			}

			double x = pos.getX() + 0.2 + random.nextDouble() * 0.6;
			double y = pos.getY() + 0.1 + random.nextDouble() * 0.9;
			double z = pos.getZ() + 0.2 + random.nextDouble() * 0.6;
			level.addParticle(age >= 2 ? ParticleTypes.FLAME : ParticleTypes.SMALL_FLAME, x, y, z, 0.0, 0.02, 0.0);
		}

		if (age >= 1 && random.nextInt(5) == 0) {
			level.addParticle(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 0.0, 0.04, 0.0);
		}

		if (age == 3) {
			if (random.nextInt(6) == 0) {
				level.addParticle(ParticleTypes.LAVA, pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5, 0.0, 0.0, 0.0);
			}

			if (random.nextInt(20) == 0) {
				level.playLocalSound(pos, SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 0.8F, 0.6F, false);
			}
		}
	}
}
