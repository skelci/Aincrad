package com.aincrad.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;

/**
 * aincrad:defense (clientbound play). One UTF-8 text body and nothing else:
 *
 *   "<defense>"        e.g. "24.0" / "0.0"
 *
 * Exactly what com.aincrad.paper.hud.DefenseValueSync writes — no VarInt, no length prefix, no
 * field separators to land on a wrong offset. Extra text after a '|' is ignored on purpose so the
 * server can append fields later without breaking an old client.
 *
 * read() catches Throwable and returns an INVALID payload instead of rethrowing: a malformed body
 * must never kick the player with a DecoderException on clientbound/minecraft:custom_payload.
 * An invalid payload leaves the client's last known value untouched, and DefenseState then goes
 * stale, which puts the vanilla armour row back rather than showing a made-up number.
 */
public record DefensePayload(boolean valid, double defense) implements CustomPacketPayload {

    /** Defence above this is a bug, not gear. Keeps a garbage parse off the HUD. */
    public static final double MAX_DEFENSE = 9999.0;
    private static final int MAX_BODY_BYTES = 64;

    public static final Identifier ID = Identifier.fromNamespaceAndPath("aincrad", "defense");
    public static final Type<DefensePayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, DefensePayload> CODEC =
            StreamCodec.of(DefensePayload::write, DefensePayload::readSafe);

    public static DefensePayload invalid() {
        return new DefensePayload(false, 0.0);
    }

    /** The exact text the server puts on the wire. */
    public String encodeBody() {
        return format(defense);
    }

    public static String format(double value) {
        if (!(value > 0.0)) return "0.0";                       // NaN- and negative-safe
        return String.format(java.util.Locale.ROOT, "%.1f", Math.min(MAX_DEFENSE, value));
    }

    static DefensePayload parse(String body) {
        if (body == null) return invalid();
        try {
            String text = body.trim();
            int sep = text.indexOf('|');
            if (sep >= 0) text = text.substring(0, sep);
            double value = Double.parseDouble(text);
            if (!(value >= 0.0) || Double.isInfinite(value)) return invalid();
            return new DefensePayload(true, Math.min(MAX_DEFENSE, value));
        } catch (Throwable ignored) {
            return invalid();
        }
    }

    static DefensePayload readSafe(RegistryFriendlyByteBuf buf) {
        try {
            // NOT FriendlyByteBuf#readByteArray: in 26.3 it consumes a VarInt length prefix the
            // Bukkit sender never writes (that mismatch is what kicked clients before). Read the
            // payload as raw bytes with plain netty, same as SkillStatePayload.
            int available = buf.readableBytes();
            if (available <= 0) return invalid();
            int len = Math.min(available, MAX_BODY_BYTES);
            byte[] raw = new byte[len];
            buf.readBytes(raw);
            return parse(new String(raw, 0, len, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            return invalid();
        }
    }

    private static void write(RegistryFriendlyByteBuf buf, DefensePayload p) {
        buf.writeBytes(p.encodeBody().getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
