package com.tom.firedragon.client;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EnderDragonRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EnderDragonRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;

/**
 * Draws the Fire Dragon with the vanilla Ender Dragon renderer (same model, wings, animations,
 * death effect), but every texture the dragon asks for is swapped for the recolored
 * green / gold / red version made by {@link FireDragonSkin}.
 */
public class FireDragonRenderer extends EnderDragonRenderer {
	public FireDragonRenderer(EntityRendererProvider.Context context) {
		super(context);
	}

	@Override
	public void submit(EnderDragonRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
		super.submit(state, poseStack, FireDragonSkin.recolor(collector), camera);
	}
}
