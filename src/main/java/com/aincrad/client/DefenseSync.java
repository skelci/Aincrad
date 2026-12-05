package com.aincrad.client;

import com.aincrad.network.DefensePayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/** Client half of aincrad:defense — mirrors the server total into {@link DefenseState}. */
public final class DefenseSync {

    private DefenseSync() {
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(DefensePayload.TYPE, DefensePayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(DefensePayload.TYPE, (payload, context) -> {
            try {
                if (payload != null && payload.valid()) DefenseState.apply(payload.defense());
            } catch (Throwable ignored) {
                // A bad payload leaves the previous readout in place; it must never take the client down.
            }
        });
    }
}
