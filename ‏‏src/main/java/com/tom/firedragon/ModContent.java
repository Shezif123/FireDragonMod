package com.tom.firedragon;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

/** Registers the egg block, its item and the Fire Dragon entity. */
public final class ModContent {
	/** Max health of the Fire Dragon. */
	public static final double FIRE_DRAGON_HEALTH = 500.0;

	public static final ResourceKey<Block> FIRE_DRAGON_EGG_BLOCK_KEY =
			ResourceKey.create(Registries.BLOCK, FireDragonMod.id("fire_dragon_egg"));
	public static final ResourceKey<Item> FIRE_DRAGON_EGG_ITEM_KEY =
			ResourceKey.create(Registries.ITEM, FireDragonMod.id("fire_dragon_egg"));
	public static final ResourceKey<EntityType<?>> FIRE_DRAGON_KEY =
			ResourceKey.create(Registries.ENTITY_TYPE, FireDragonMod.id("fire_dragon"));

	public static final FireDragonEggBlock FIRE_DRAGON_EGG = new FireDragonEggBlock(BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_RED)
			.strength(3.0F, 9.0F)
			.sound(SoundType.STONE)
			.lightLevel(state -> 3 + state.getValue(FireDragonEggBlock.AGE) * 3)
			.noOcclusion()
			.setId(FIRE_DRAGON_EGG_BLOCK_KEY));

	public static final BlockItem FIRE_DRAGON_EGG_ITEM = new BlockItem(FIRE_DRAGON_EGG, new Item.Properties()
			.rarity(Rarity.EPIC)
			.setId(FIRE_DRAGON_EGG_ITEM_KEY));

	// Same size and settings as the vanilla Ender Dragon, so the vanilla model, hitboxes and animations line up.
	public static final EntityType<FireDragon> FIRE_DRAGON = EntityType.Builder.<FireDragon>of(FireDragon::new, MobCategory.MONSTER)
			.fireImmune()
			.sized(16.0F, 8.0F)
			.clientTrackingRange(10)
			.build(FIRE_DRAGON_KEY);

	private ModContent() {
	}

	public static void register() {
		Registry.register(BuiltInRegistries.BLOCK, FIRE_DRAGON_EGG_BLOCK_KEY, FIRE_DRAGON_EGG);
		Registry.register(BuiltInRegistries.ITEM, FIRE_DRAGON_EGG_ITEM_KEY, FIRE_DRAGON_EGG_ITEM);
		Registry.register(BuiltInRegistries.ENTITY_TYPE, FIRE_DRAGON_KEY, FIRE_DRAGON);

		FabricDefaultAttributeRegistry.register(FIRE_DRAGON,
				EnderDragon.createAttributes().add(Attributes.MAX_HEALTH, FIRE_DRAGON_HEALTH));
	}
}
