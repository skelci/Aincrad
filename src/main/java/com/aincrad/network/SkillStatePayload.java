package com.aincrad.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * aincrad:skill_state (clientbound play). Body layout, byte for byte, exactly what
 * com.aincrad.paper.hud.SkillStateSync writes with a DataOutputStream:
 *   byte   slotCount
 *   per slot: byte bound (0/1), byte nameLen (0..32), nameLen ASCII bytes,
 *             int remainingMs, int totalMs
 */
public record SkillStatePayload(List<Slot> slots) implements CustomPacketPayload {

    public record Slot(boolean bound, String name, int remainingMs, int totalMs) {
    }

    public static final Identifier ID = Identifier.fromNamespaceAndPath("aincrad", "skill_state");
    public static final Type<SkillStatePayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, SkillStatePayload> CODEC =
            StreamCodec.of(SkillStatePayload::write, SkillStatePayload::read);

    private static void write(RegistryFriendlyByteBuf buf, SkillStatePayload p) {
        buf.writeByte(p.slots().size());
        for (Slot s : p.slots()) {
            byte[] name = (s.name() == null ? "" : s.name()).getBytes(StandardCharsets.US_ASCII);
            buf.writeByte(s.bound() ? 1 : 0);
            buf.writeByte(name.length);
            for (byte b : name) buf.writeByte(b);
            buf.writeInt(Math.max(0, s.remainingMs()));
            buf.writeInt(Math.max(0, s.totalMs()));
        }
    }

    private static SkillStatePayload read(RegistryFriendlyByteBuf buf) {
        int count = buf.readByte() & 0xFF;
        List<Slot> slots = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            boolean bound = buf.readByte() != 0;
            int len = buf.readByte() & 0xFF;
            len = Math.min(len, buf.readableBytes());
            String name = new String(buf.readByteArray(len), StandardCharsets.US_ASCII);
            slots.add(new Slot(bound, name, buf.readInt(), buf.readInt()));
        }
        return new SkillStatePayload(slots);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
