package com.aincrad.client;

import com.aincrad.network.SkillStatePayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

public final class SkillSync {

    private SkillSync() {
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(SkillStatePayload.TYPE, SkillStatePayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(SkillStatePayload.TYPE,
                (payload, context) -> SkillHudState.apply(payload));
    }
}
