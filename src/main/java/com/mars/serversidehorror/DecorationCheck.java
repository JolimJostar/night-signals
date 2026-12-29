package com.mars.serversidehorror;

import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.Text.pick;

/** Manual test selectors restrict the normal placement search. No separate spawn or discovery logic. */
enum DecorationCheck {
    SIGN(EventId.SIGN, "", null),
    GENERAL(EventId.SIGN, "general", null),
    BED(EventId.SIGN, "bed", SignContext.Kind.BED),
    LOGOUT(EventId.SIGN, "logout", SignContext.Kind.LOGOUT),
    HOME(EventId.SIGN, "home", SignContext.Kind.HOME),
    ENTRANCE(EventId.SIGN, "entrance", SignContext.Kind.ENTRANCE),
    OPEN(EventId.SIGN, "open", SignContext.Kind.OPEN_ENTRANCE),
    HEAD(EventId.HEAD, "", null),
    BEHIND(EventId.HEAD, "behind", null),
    CORNER(EventId.HEAD, "corner", null);

    final EventId id;
    final String argument;
    final SignContext.Kind location;

    DecorationCheck(EventId id, String argument, SignContext.Kind location) {
        this.id = id;
        this.argument = argument;
        this.location = location;
    }

    static String range(EventId id) {
        var r = id.options(Tuning.Decoration.class).radius();
        return r.min() + "–" + r.max();
    }

    static String report(ServerPlayer player, ScanBudget scans) {
        var out = new StringBuilder("/horror check");
        for (var event : List.of(EventId.SIGN, EventId.HEAD)) {
            out.append("\n").append(event.key).append(" · ").append(range(event)).append(pick(" blocks", " блоков"));
            var manual = EventPolicy.blocked(player, event, EventCause.MANUAL);
            var natural = EventPolicy.blocked(player, event, EventCause.NATURAL);
            out.append(pick(" · test ", " · проверка ")).append(manual == null ? "✓" : Text.tr(manual));
            out.append(pick(" · auto ", " · авто ")).append(natural == null ? "✓" : Text.tr(natural));
            out.append(Decorations.status(player, event));
        }
        if (EventPolicy.blocked(player, EventId.SIGN, EventCause.MANUAL) == null) {
            out.append("\n").append(house(player, scans));
        }
        return out.append("\n/horror check sign [general|bed|logout|home|entrance|open]")
                .append("\n/horror check head [behind|corner] · /horror check stop").toString();
    }

    private static String house(ServerPlayer player, ScanBudget scans) {
        if (!Settings.current().privacy.rememberLocations())
            return pick("Location memory disabled.", "Запоминание мест отключено.");
        var spawn = DoorAccess.personalSpawn(player);
        if (spawn == null) return pick("No loaded personal bed or anchor here.", "Нет загруженной личной кровати или якоря возрождения в этом мире.");
        String result = pick("Spawn ", "Возрождение ") + spawn.toShortString();
        var home = DoorAccess.house(player, scans);
        if (home == null) return result + (scans.used() >= Settings.current().limits.scanBlocksPerTick() || !ScanBudget.available()
                ? pick(" · scan limit reached, try again.", " · лимит проверки, повторите позже.")
                : pick(" · no sheltered route to an exterior door within 20 blocks.", " · нет пути под крышей к выходу в радиусе 20 блоков."));
        var nearest = home.entrances().stream().min(Comparator.comparingDouble(d -> d.door().distSqr(player.blockPosition()))).orElseThrow();
        long open = home.entrances().stream().filter(DoorAccess.Entrance::open).count();
        return result + pick(" · entrances ", " · входов ") + home.entrances().size()
                + pick(", open ", ", открыто ") + open + pick(" · nearest ", " · ближайший ") + nearest.door().toShortString();
    }

    String unavailable() {
        if (!Settings.current().privacy.rememberLocations())
            return pick("Location memory disabled.", "Запоминание мест отключено.");
        String hint = switch (this) {
            case BED -> pick("Remembered bed required.", "Нужна запомненная кровать.");
            case LOGOUT -> pick("A previous logout here is required.", "Нужно место прошлого выхода в этом мире.");
            case OPEN -> pick("An open house entrance is required.", "Нужен открытый вход в дом.");
            default -> pick("A verified home is required.", "Нужен подтверждённый дом.");
        };
        return hint + pick(" Check messages and distance ", " Проверьте тексты и расстояние ") + range(id) + " · /horror check";
    }

    String failed() {
        return switch (this) {
            case CORNER -> pick("Face a clear L-shaped route with a hidden floor around the bend.",
                    "Встаньте перед поворотом со скрытым участком пола за углом.");
            case BEHIND -> pick("Leave clear floor behind you.", "Освободите место позади себя.");
            case HEAD -> pick("No clear rear floor or hidden walkable corner.", "Нет свободного пола сзади или скрытого места за углом.");
            default -> pick("No valid site. Check the floor, distance and landmark, then look away and retry.",
                    "Место не найдено. Проверьте пол, расстояние и ориентир, отвернитесь и повторите.");
        };
    }

    void tell(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal("[" + id.key + "] " + message));
    }

    void placed(ServerPlayer player, BlockPos pos, SignContext context, boolean corner) {
        String route = id == EventId.HEAD ? (corner ? "corner" : "behind") : "general";
        if (context != null) {
            for (var test : values()) if (test.location == context.kind()) route = test.argument;
        }
        tell(player, route + " · " + pos.toShortString() + pick(" · Look directly for 0.3 s within 16 blocks.",
                " · Посмотрите прямо на цель 0,3 с с расстояния до 16 блоков."));
    }
}
