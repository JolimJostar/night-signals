package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;

import static com.mars.serversidehorror.ConfigLists.*;

/** Resolve stock text at packet time. A queued search must not keep a stale list of names. */
final class SignMessages {
    private static final FontDescription COMPACT = new FontDescription.Resource(Identifier.parse("minecraft:uniform"));

    static String pick(EventRun run, List<String> entries) {
        if (entries.isEmpty()) return null;
        if (!entries.equals(SIGNS)) {
            String line = entries.get(run.random.nextInt(entries.size()));
            return stock(entries) ? Text.tr(line) : line;
        }
        var viewer = run.player;
        var names = new ArrayList<String>();
        names.add(viewer.getScoreboardName());
        for (var player : viewer.level().getServer().getPlayerList().getPlayers())
            if (!player.getUUID().equals(viewer.getUUID()) && !player.hasDisconnected())
                names.add(player.getScoreboardName());
        var available = entries.stream().filter(line -> eligible(line, names.size())).toList();
        return render(available.get(run.random.nextInt(available.size())), names, run.random);
    }

    static boolean eligible(String template, int online) {
        if (OPEN_ENTRANCE.contains(template) || INDOORS.contains(template) || ENTRANCE.contains(template))
            return false;
        return switch (template) {
            case GROUP_SIGN -> online == 2 || online == 3;
            case COMPANY_SIGN, TELL_SIGN -> online > 1;
            case ALONE_SIGN -> online == 1;
            default -> true;
        };
    }

    /** The first name is always the viewer. Never use a visitor, saved profile or a chat speaker. */
    static String render(String template, List<String> names, RandomSource random) {
        if (!eligible(template, names.size())) return null;
        var line = Text.tr(template);
        if (template.equals(GROUP_SIGN)) {
            var rows = line.replace("{player count}", Integer.toString(names.size())).split("\\n", -1);
            int next = 0;
            for (int i = 0; i < rows.length; i++)
                if (rows[i].equals("{player names}")) rows[i] = next < names.size() ? names.get(next++) : "";
            return String.join("\n", rows);
        }
        String name = template.equals(TELL_SIGN) ? names.get(1 + random.nextInt(names.size() - 1)) : names.getFirst();
        return line.replace("{player}", name);
    }

    static Component row(String line, boolean stock) {
        // Vanilla shows only the first 90 pixels of a sign row. Keep the author's four-line layout.
        var text = Component.literal(line);
        return stock && line.length() > 15 ? text.withStyle(style -> style.withFont(COMPACT)) : text;
    }

    static boolean stock(List<String> entries) {
        return entries.equals(SIGNS) || entries.equals(BED_SIGNS) || entries.equals(LOGOUT_SIGNS)
                || entries == OPEN_ENTRANCE || entries == INDOORS || entries == ENTRANCE;
    }
}
