package com.tom.firedragon.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

import com.tom.firedragon.ModContent;

public class FireDragonClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		EntityRendererRegistry.register(ModContent.FIRE_DRAGON, FireDragonRenderer::new);
	}
}
