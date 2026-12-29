package com.mars.serversidehorror;

/** Only server-authored names and lines. Never reads player files or chat history. */
final class ScriptedVisitor {
    static boolean request(EventRun run) {
        var options = run.id.options(Tuning.Join.class);
        if (options.entries().isEmpty()) return run.fail("No configured visitors.");
        var guest = options.entries().get(run.random.nextInt(options.entries().size()));
        var lines = !options.chat() || guest.messages().isEmpty() ? null : messages(guest);
        return Visitors.KEY.of(run.player).enter(run, guest.name(), null, lines,
                run.manual() ? options.manualDelayTicks() : 0, 0);
    }

    static Text.Pool messages(Tuning.Guest guest) {
        if (!ConfigLists.VISITORS.contains(guest)) return Text.Pool.shared(guest.messages());
        return new Text.Pool(guest.messages().stream().map(Text::tr).toList(),
                guest.messages().stream().map(line -> switch (line) {
                    case "I want to play with you" -> Text.pick("I want to play with you guys", "хочу с вами поиграть");
                    case "Make a wish" -> Text.pick("Everyone make a wish", "загадайте желание");
                    default -> Text.tr(line);
                }).toList());
    }
}
