package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** One finite, private timeline per viewer. No multiplayer broadcasts or world mutations. */
final class VisitorChain extends Visitors.Story {
    private static final List<String> LAST_MESSAGE_DEATHS = List.of(
            "death.attack.badRespawnPoint.message", "death.attack.player", "death.attack.arrow",
            "death.attack.drown.player", "death.attack.fall.player");
    private record Cue(int tick, Runnable action) {}
    private final List<Cue> cues = new ArrayList<>();
    private final int speed;
    private int time, next;

    static boolean request(EventRun run, String requested, BiFunction<EventRun, ServerPlayer, Visitors.Glimpse> appearance) {
        var tab = Visitors.KEY.of(run.player);
        if (tab.playing()) return run.fail(Text.pick("A visitor sequence is already active.", "Цепочка событий с гостем уже идёт."));
        String name = requested;
        if (name == null) {
            var names = tab.offlineNames();
            if (names.isEmpty() && run.manual()) {
                for (var fallback : List.of("EchoVale", "Birch", "Maple"))
                    if (tab.canVisit(fallback)) names.add(fallback);
            }
            if (names.isEmpty()) return run.fail("No offline player available.");
            name = names.get(run.random.nextInt(names.size()));
        }
        if (!tab.canVisit(name)) return run.fail("Use an offline name of up to 16 characters absent from TAB.");
        return tab.play(new VisitorChain(tab, run, name, appearance));
    }

    private VisitorChain(Visitors tab, EventRun run, String name, BiFunction<EventRun, ServerPlayer, Visitors.Glimpse> appearance) {
        super(tab, run, name);
        var options = run.id.options(Tuning.Chain.class);
        speed = options.speed();
        switch (run.id) {
            case VOID_LOOP -> {
                if (run.random.nextInt(100) < options.greetingPercent()) at(160, () -> chat(Text.pick("hey", "ку")));
                int death = run.random.nextInt(800, 1001);
                at(death, this::voidDeath);
                for (int delay : new int[]{240, 120, 60, 30}) at(death += delay, this::voidDeath);
                int burst = run.random.nextInt(5, 11);
                for (int i = 0; i < burst; i++) {
                    death += 13 - i;
                    if (i == burst - 1) at(death, () -> deathByDouble("death.attack.outOfWorld.player"));
                    else at(death, this::voidDeath);
                }
                depart(death + 45);
            }
            case WRONG_DIMENSION -> {
                at(120, () -> advancement("advancements.story.enter_the_nether.title"));
                at(200, () -> advancement("advancements.story.enter_the_end.title"));
                at(260, this::voidFight);
                depart(320);
            }
            case OTHER_YOU -> {
                at(240, () -> chat(Text.pick(tab.group() ? "where are you guys?" : "where are you?",
                        tab.group() ? "вы где?" : "ты где?")));
                at(345, () -> chat(Text.pick(tab.group() ? "i see you all" : "i see you",
                        tab.group() ? "я вас вижу" : "я тебя вижу")));
                at(370, () -> glimpse = appearance.apply(run, fake));
                depart(590);
            }
            case LAST_MESSAGE -> {
                String hello = Text.pick("hey", "ку");
                at(100, () -> chat(hello));
                at(245, this::lastMessageDeath);
                depart(300);
                at(900, () -> chat(hello));
            }
            default -> throw new IllegalArgumentException(run.id.key);
        }
    }

    private void at(int tick, Runnable action) { cues.add(new Cue(tick, action)); }
    private void depart(int tick) { at(tick, () -> leave(true)); }

    private void voidDeath() {
        run.player.sendSystemMessage(Component.translatable("death.attack.outOfWorld", fake.getScoreboardName()));
    }

    private void voidFight() {
        // Only this custom line lacks a vanilla key. Read the actual viewer's settings at delivery.
        String locale = run.player.clientInformation().language();
        String name = fake.getScoreboardName();
        switch (Locale.forLanguageTag(locale.replace('_', '-')).getLanguage()) {
            case "ru" -> run.player.sendSystemMessage(Component.literal(name + " выпал из мира, сражаясь с " + name));
            case "en" -> run.player.sendSystemMessage(Component.literal(name + " fell out of the world while fighting " + name));
            default -> deathByDouble("death.attack.outOfWorld.player");
        }
    }

    private void lastMessageDeath() {
        deathByDouble(LAST_MESSAGE_DEATHS.get(run.random.nextInt(LAST_MESSAGE_DEATHS.size())));
    }

    private void deathByDouble(String key) {
        String name = fake.getScoreboardName();
        run.player.sendSystemMessage(Component.translatable(key, name, name));
    }

    private void advancement(String titleKey) {
        var title = Component.translatable("chat.square_brackets", Component.translatable(titleKey))
                .withStyle(ChatFormatting.GREEN);
        run.player.sendSystemMessage(Component.translatable("chat.type.advancement.task", fake.getScoreboardName(), title));
    }

    @Override boolean tickAndCheckEnd() {
        if (glimpse != null && glimpse.expired()) removeGlimpse();
        time += speed;
        while (next < cues.size() && cues.get(next).tick() <= time) cues.get(next++).action().run();
        return next == cues.size();
    }
}
