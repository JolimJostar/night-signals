package com.mars.serversidehorror;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.SignText;

/** Immutable, filtered text only. Never copy styles, click actions or command components. */
record SignMessage(List<String> lines, List<String> filtered) {
    private static final Codec<List<String>> SIDE = Codec.STRING.listOf(SignText.LINES, SignText.LINES);
    static final MapCodec<SignMessage> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            SIDE.fieldOf("lines").forGetter(SignMessage::lines),
            SIDE.fieldOf("filtered").forGetter(SignMessage::filtered)
    ).apply(i, SignMessage::new));

    SignMessage {
        lines = List.copyOf(lines);
        filtered = List.copyOf(filtered);
    }

    static SignMessage changed(SignText before, SignText after) {
        if (before == after) return null;
        var lines = strings(after, false);
        if (lines.stream().allMatch(String::isBlank) || lines.equals(strings(before, false))) return null;
        return new SignMessage(lines, strings(after, true));
    }

    private static List<String> strings(SignText text, boolean filtered) {
        return text.getMessages(filtered).stream().map(Component::getString).toList();
    }

    private static List<Component> literal(List<String> lines) {
        return lines.stream().<Component>map(Component::literal).toList();
    }

    static SignText plain(List<String> lines) {
        var text = literal(lines);
        return new SignText(text, text, DyeColor.BLACK, false);
    }

    SignText text() {
        return new SignText(literal(lines), literal(filtered), DyeColor.BLACK, false);
    }
}
