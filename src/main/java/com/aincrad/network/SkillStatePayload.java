package com.aincrad.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * aincrad:skill_state (clientbound play). The body is ONE UTF-8 text string and nothing else —
 * no length prefixes, no ints, so no reader can land on a wrong offset. It is exactly the string
 * com.aincrad.paper.hud.SkillStateSync builds:
 *
 *   slot0;slot1;...;slot8                 (SLOT_COUNT fields, joined by ';')
 *   slot = ""                             unbound
 *        | name "|" icon "|" remainingMs "|" totalMs
 *
 * ';' and '|' never occur inside a field (the server strips them), so splitting always yields
 * SLOT_COUNT fields. A broken field degrades that one slot to unbound; a broken body degrades the
 * whole payload to an empty HUD. read() catches Throwable and never rethrows, so a malformed
 * payload can no longer kick the client with a DecoderException.
 */
public record SkillStatePayload(List<Slot> slots) implements CustomPacketPayload {

    public static final int SLOT_COUNT = 9;
    public static final char SLOT_SEP = ';';
    public static final char FIELD_SEP = '|';

    private static final int MAX_BODY_BYTES = 4096;
    private static final int MAX_FIELD_CHARS = 48;
    /** Anything above 24h is a bug, not a cooldown, and must not wrap the bar maths. */
    public static final long MAX_MS = 86_400_000L;

    public record Slot(boolean bound, String name, String icon, long remainingMs, long totalMs) {
        public static Slot unbound() {
            return new Slot(false, "", "", 0L, 0L);
        }
    }

    public static final Identifier ID = Identifier.fromNamespaceAndPath("aincrad", "skill_state");
    public static final Type<SkillStatePayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, SkillStatePayload> CODEC =
            StreamCodec.of(SkillStatePayload::write, SkillStatePayload::readSafe);

    public static SkillStatePayload empty() {
        Slot[] slots = new Slot[SLOT_COUNT];
        for (int i = 0; i < SLOT_COUNT; i++) slots[i] = Slot.unbound();
        return new SkillStatePayload(List.of(slots));
    }

    /** The exact text the server puts on the wire. */
    public String encodeBody() {
        StringBuilder sb = new StringBuilder(SLOT_COUNT * 24);
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (i > 0) sb.append(SLOT_SEP);
            Slot s = i < slots.size() ? slots.get(i) : null;
            if (s == null || !s.bound()) continue;
            sb.append(sanitize(s.name())).append(FIELD_SEP)
                    .append(sanitize(s.icon())).append(FIELD_SEP)
                    .append(Math.max(0L, Math.min(MAX_MS, s.remainingMs()))).append(FIELD_SEP)
                    .append(Math.max(0L, Math.min(MAX_MS, s.totalMs())));
        }
        return sb.toString();
    }

    /** Keeps the two delimiters and control characters out of every field. */
    public static String sanitize(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), MAX_FIELD_CHARS));
        for (int i = 0; i < raw.length() && sb.length() < MAX_FIELD_CHARS; i++) {
            char c = raw.charAt(i);
            if (c == SLOT_SEP || c == FIELD_SEP || c == '\r' || c == '\n' || c == '\t'
                    || c < 0x20 || c == 0x7F) {
                c = ' ';
            }
            sb.append(c);
        }
        return sb.toString().trim();
    }

    static SkillStatePayload parse(String body) {
        Slot[] slots = new Slot[SLOT_COUNT];
        for (int i = 0; i < SLOT_COUNT; i++) slots[i] = Slot.unbound();
        if (body == null || body.isEmpty()) return new SkillStatePayload(List.of(slots));

        String[] fields = body.split(";", -1);
        int n = Math.min(SLOT_COUNT, fields.length);
        for (int i = 0; i < n; i++) {
            String field = fields[i];
            if (field.isEmpty()) continue;
            String[] parts = field.split("\\|", -1);
            if (parts.length < 4) continue;
            String name = clean(parts[0]);
            String icon = clean(parts[1]);
            if (name.isEmpty() && icon.isEmpty()) continue;
            slots[i] = new Slot(true, name, icon, millis(parts[2]), millis(parts[3]));
        }
        return new SkillStatePayload(List.of(slots));
    }

    private static String clean(String raw) {
        String s = sanitize(raw);
        return s.length() <= MAX_FIELD_CHARS ? s : s.substring(0, MAX_FIELD_CHARS);
    }

    private static long millis(String raw) {
        String s = raw.trim();
        try {
            return Math.max(0L, Math.min(MAX_MS, Long.parseLong(s)));
        } catch (Throwable ignored) {
            // Digits that overflow a long mean "still cooling", not "ready".
            return s.length() > 12 && s.chars().allMatch(Character::isDigit) ? MAX_MS : 0L;
        }
    }

    private static SkillStatePayload readSafe(RegistryFriendlyByteBuf buf) {
        try {
            // NOT FriendlyByteBuf#readByteArray: in 26.3 it consumes a VarInt length prefix the
            // Bukkit sender never writes (that mismatch is what kicked clients before). Read the
            // payload as raw bytes with plain netty.
            int available = buf.readableBytes();
            if (available <= 0) return empty();
            int len = Math.min(available, MAX_BODY_BYTES);
            byte[] raw = new byte[len];
            buf.readBytes(raw);
            return parse(new String(raw, 0, len, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            return empty();
        }
    }

    private static void write(RegistryFriendlyByteBuf buf, SkillStatePayload p) {
        buf.writeBytes(p.encodeBody().getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
