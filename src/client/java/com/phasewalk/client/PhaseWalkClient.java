package com.phasewalk.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.phasewalk.TogglePayload;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public class PhaseWalkClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("phase-walk", "main"));
		KeyMapping toggle = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.phase-walk.toggle", InputConstants.Type.KEYBOARD, InputConstants.KEY_G, category));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (toggle.consumeClick()) {
				if (client.player != null) ClientPlayNetworking.send(new TogglePayload());
			}
		});
	}
}
