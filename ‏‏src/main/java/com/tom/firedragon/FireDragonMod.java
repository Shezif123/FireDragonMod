package com.tom.firedragon;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;

import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.storage.loot.entries.LootItem;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FireDragonMod implements ModInitializer {
	public static final String MOD_ID = "firedragon";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	/**
	 * Weight of the egg inside every vanilla archaeology loot table (suspicious sand and suspicious gravel).
	 * Vanilla entries there have a weight of 1-2, so 1 makes the egg a rare but real find.
	 */
	public static final int EGG_LOOT_WEIGHT = 1;

	@Override
	public void onInitialize() {
		ModContent.register();

		// Suspicious sand / suspicious gravel use the "minecraft:archaeology/..." loot tables
		// (desert pyramid, desert well, ocean ruins, trail ruins). Each has one pool and the
		// brushed block gives exactly one item from it, so the egg is added to that same pool.
		LootTableEvents.MODIFY.register((key, tableBuilder, source, registries) -> {
			if (!source.isBuiltin()) {
				return;
			}

			Identifier tableId = key.identifier();

			if (tableId.getNamespace().equals("minecraft") && tableId.getPath().startsWith("archaeology/")) {
				tableBuilder.modifyPools(pool -> pool.add(
						LootItem.lootTableItem(ModContent.FIRE_DRAGON_EGG_ITEM).setWeight(EGG_LOOT_WEIGHT)));
			}
		});

		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.SPAWN_EGGS)
				.register(output -> output.accept(ModContent.FIRE_DRAGON_EGG_ITEM));

		LOGGER.info("Fire Dragon loaded - go brush some suspicious sand!");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
