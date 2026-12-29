package com.mars.serversidehorror;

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
        var bed = DoorAccess.respawnBed(player);
        if (bed == null) return pick("No loaded respawn bed here.", "В этом мире нет загруженной кровати возрождения.");
        return DoorReport.KEY.of(player).start(bed, scans);
    }

    /** A read-only check can also span several ticks. Keep only the latest request per player. */
    private static final class DoorReport extends SessionPart {
        static final SessionKey<DoorReport> KEY = new SessionKey<>(DoorReport::new);
        private final ServerPlayer player;
        private DoorAccess.Nearest lookup;
        private ScanBudget scans;
        private int age;

        DoorReport(ServerPlayer player) { this.player = player; }

        String start(BlockPos bed, ScanBudget scans) {
            lookup = new DoorAccess.Nearest(player.level(), bed);
            this.scans = scans;
            age = 0;
            return pick("Bed ", "Кровать ") + bed.toShortString() + " · " + (lookup.advance(scans)
                    ? finish() : pick("Finding the nearest door…", "Поиск ближайшей двери…"));
        }

        @Override void tick() {
            if (lookup == null) return;
            if (!lookup.bed.equals(DoorAccess.respawnBed(player))
                    || EventPolicy.blocked(player, EventId.SIGN, EventCause.MANUAL) != null) {
                lookup = null;
                return;
            }
            if (++age > Settings.current().limits.scanTimeoutTicks()) {
                lookup = null;
                SIGN.tell(player, Text.tr("Terrain search timed out."));
            } else if (lookup.advance(scans)) SIGN.tell(player, finish());
        }

        private String finish() {
            var door = lookup.result(player);
            lookup = null;
            if (door == null) return pick("No door within 20 blocks of the bed.", "В радиусе 20 блоков от кровати нет двери.");
            return pick("Nearest door to bed ", "Ближайшая к кровати дверь ") + door.door().toShortString()
                    + (door.open() ? pick(" · open", " · открыта") : pick(" · closed", " · закрыта"));
        }
    }

    static int stopReport(ServerPlayer player) {
        var report = DoorReport.KEY.find(player);
        if (report == null || report.lookup == null) return 0;
        report.lookup = null;
        return 1;
    }

    String unavailable() {
        if (!Settings.current().privacy.rememberLocations())
            return pick("Location memory disabled.", "Запоминание мест отключено.");
        String hint = switch (this) {
            case BED -> pick("Remembered bed required.", "Нужна запомненная кровать.");
            case LOGOUT -> pick("A previous logout here is required.", "Нужно место прошлого выхода в этом мире.");
            case OPEN -> pick("The nearest door to your respawn bed must be open.", "Ближайшая к кровати возрождения дверь должна быть открыта.");
            default -> pick("A door within 20 blocks of your respawn bed is required.", "Нужна дверь в радиусе 20 блоков от кровати возрождения.");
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
