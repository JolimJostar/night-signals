package com.mars.serversidehorror;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.ServersideHorrorConfig.*;

/** One automatic event, a different private follow-up, then a personal grace period.
 * Register new natural events in roll() and report successful starts via started().
 * Only effects in FOLLOW_UPS may be selected as a second event. */
public final class Escalation {
    enum Event { VISITOR, WATCHER, JUMP, STEPS, MIMIC, MINING, SOUND, TORCHES, LIGHTNING,
        TRAP, LEAVES, SIGN, HEAD, JOIN, FIRE, LONG_NIGHT }
    private static final Event[] FOLLOW_UPS = {Event.STEPS,Event.MIMIC,Event.MINING,
            Event.SOUND,Event.WATCHER,Event.JUMP};
    private final ServerPlayer player;
    private final PlayerEvents state;
    private Event first;
    private int countdown, grace;
    private int watcherDelay, watcherRetries;
    private WatchRoll deferred;

    enum WatchRoll {
        WATCHER, STARER, RANDOM_STARER;

        boolean enabled() {
            return switch (this) {
                case WATCHER -> herobrine_starer_enable;
                case STARER -> starer_enable;
                case RANDOM_STARER -> random_starer_enable;
            };
        }
    }
    private boolean preview;
    private Jumpscares.Pending pending;
    private boolean finalScare, commandScare;

    Escalation(ServerPlayer player, PlayerEvents state) {
        this.player = player;
        this.state = state;
    }

    boolean available() { return grace==0 && first==null && pending==null; }
    void redraw() { if (pending!=null) pending.redraw(); }

    void started(Event event) {
        deferred=null;
        if (!escalation_enable || !available()) return;
        // Lightning is a complete encounter. Start the normal break immediately.
        if (event == Event.LIGHTNING) {
            quiet();
            return;
        }
        first = event;
        countdown = 240 + random.nextInt(261);
    }

    private void quiet() {
        first = null;
        preview = false;
        countdown = 0;
        grace = 20 * Math.clamp(escalation_grace_seconds,0,86400);
    }

    private boolean busy() {
        return Footsteps.busy(player) || state.mimic.active() || state.mining.busy()
                || state.breaking.size()>0 || state.replacing.size()>0;
    }

    boolean canStartDoor() {
        return available() && !busy() && !state.haunts.active() && !state.stuck.active() && !state.lightning && state.watcherCount()==0;
    }

    // The pounding is the whole sequence. Never roll a random follow-up for it.
    void doorStarted() {
        deferred=null;
        if (escalation_enable) quiet();
    }

    boolean preview() {
        if (busy() || !available() || !Footsteps.start(player,true)) return false;
        first = Event.STEPS;
        preview = true;
        countdown = 240;
        return true;
    }

    public void requestScare() {
        if (pending != null) return;
        queueScare(false);
        commandScare = true;
    }

    public boolean awaitingScare() { return pending != null; }

    void queueScare(boolean last) {
        pending = new Jumpscares.Pending();
        finalScare = last;
        commandScare = false;
    }

    public void tick() {
        if (state.stuck.active() || state.haunts.active()) return;
        if (grace>0) { grace--; return; }
        if (pending!=null) {
            if (pending.tryShow(player)) {
                pending = null;
                if (!commandScare) {
                    if (finalScare) quiet(); else started(Event.JUMP);
                }
            }
            return;
        }
        if (first!=null) {
            if (countdown>0) countdown--;
            if (countdown>0 || busy()) return;
            if (preview) { queueScare(true); return; }
            // Shuffle once. A failed placement does not consume the follow-up.
            var options = FOLLOW_UPS.clone();
            for (int n=options.length;n>0;n--) {
                int pick = random.nextInt(n);
                var selected = options[pick];
                options[pick] = options[n-1];
                if (selected==first || !follow(selected)) continue;
                if (pending!=null) return;
                break;
            }
            quiet();
            return;
        }
        if (state.lightning && hitPlayerLightning(player)) {
            state.lightning = false;
            started(Event.LIGHTNING);
            return;
        }
        if (isGracePeriodUp(player.level())) roll();
    }

    private boolean watch(boolean hidden) {
        return spawnFakePlayer(player,null,Watcher.SPAWN_RADIUS,hidden);
    }

    private boolean follow(Event event) {
        return switch (event) {
            case STEPS -> fake_steps_enable && fakeSteps(player);
            case MIMIC -> mimic_steps_enable && state.mimic.start();
            case MINING -> fake_mining_enable && fakeMining(player);
            case SOUND -> scary_sound_enable && playScarySound(player,16);
            case WATCHER -> herobrine_starer_enable && watch(true);
            case JUMP -> {
                if (jumpscare_enable) queueScare(true);
                yield jumpscare_enable;
            }
            default -> false;
        };
    }

    // A natural roll with no hidden approach gets three more attempts.
    // Do not delay other events or start escalation for a failed placement.
    boolean tryWatcher(WatchRoll roll) {
        if (roll==null || !roll.enabled()) { deferred=null; return false; }
        if (watch(roll==WatchRoll.WATCHER)) {
            started(Event.WATCHER);
            return true;
        }
        if (deferred==null) watcherRetries=3;
        else watcherRetries--;
        deferred=watcherRetries>0 ? roll : null;
        watcherDelay=80;
        return false;
    }

    boolean rollWatcher() {
        if (deferred!=null) return --watcherDelay==0 && tryWatcher(deferred);
        if (herobrine_starer_enable && chanceOneIn(herobrine_starer_chance)) return tryWatcher(WatchRoll.WATCHER);
        if (starer_enable && chanceOneIn(starer_chance)) return tryWatcher(WatchRoll.STARER);
        if (random_starer_enable && chanceOneIn(random_starer_chance)) return tryWatcher(WatchRoll.RANDOM_STARER);
        return false;
    }

    private void roll() {
        // Only reserve a candidate. The lid starts personal grace when it really opens.
        if (haunted_chests_enable && chanceOneIn(haunted_chest_chance)) state.haunts.startChest(false);
        if (state.rollVisitors()) { started(Event.VISITOR); return; }
        if (rollWatcher()) return;
        if (jumpscare_enable && chanceOneIn(jumpscare_chance)) { queueScare(false); return; }
        if (break_torches_enable && chanceOneIn(break_torches_chance)) {
            int before=state.breaking.size();
            breakTorches(player,10,30);
            if (state.breaking.size()>before) { started(Event.TORCHES); return; }
        }
        if (replace_torches_enable && chanceOneIn(replace_torches_chance)) {
            int before=state.replacing.size();
            replaceTorches(player,30,60);
            if (state.replacing.size()>before) { started(Event.TORCHES); return; }
        }
        if (random_lightning_enable && chanceOneIn(random_lightning_chance)) {
            state.lightning = true;
            return;
        }
        if (fake_mining_enable && chanceOneIn(fake_mining_chance) && fakeMining(player)) {
            started(Event.MINING); return;
        }
        if (fake_steps_enable && chanceOneIn(fake_steps_chance) && !state.mimic.active() && fakeSteps(player)) {
            started(Event.STEPS); return;
        }
        if (mimic_steps_enable && chanceOneIn(mimic_steps_chance) && state.mimic.start()) {
            started(Event.MIMIC); return;
        }
        if (setting_up_new_traps_enable && chanceOneIn(setting_up_new_traps_chance) && placeSmallTrap(player)) {
            started(Event.TRAP); return;
        }
        if (removing_leaves_enable && chanceOneIn(removing_leaves_chance) && removeLeaves(player,100,30)>0) {
            started(Event.LEAVES); return;
        }
        if (random_signs_enable && chanceOneIn(random_signs_chance) && placeSign(player,30,10)) {
            started(Event.SIGN); return;
        }
        if (heads_from_list_enable && chanceOneIn(heads_from_list_chance) && !heads_from_list_list.isEmpty()
                && placeHead(player,heads_from_list_list.get(safeRandomRange(heads_from_list_list.size())),30,10)) {
            started(Event.HEAD); return;
        }
        if (scary_sound_enable && chanceOneIn(scary_sound_chance) && playScarySound(player,16)) {
            started(Event.SOUND); return;
        }
        if (random_heads_enable && chanceOneIn(random_heads_chance)) {
            var names=getSeenPlayers(player.level().getServer());
            if (!names.isEmpty() && placeHead(player,names.get(safeRandomRange(names.size())),30,10))
                started(Event.HEAD);
        }
    }

    public void join(ServerGamePacketListenerImpl listener) {
        if (!available()) return;
        if (joining_on_bedrock_enable && chanceOneIn(joining_on_bedrock_chance)) {
            joinOnBedrock(player,listener);
            started(Event.JOIN);
        } else if (joining_in_dungeon_enable && chanceOneIn(joining_in_dungeon_chance)
                && joinInDungeon(player,listener)) started(Event.JOIN);
    }

    public void wake() {
        if (available() && burn_down_house_enable && chanceOneIn(burn_down_house_chance_per_wake_up)
                && startFire(player,8)) started(Event.FIRE);
    }

    public void longNight() { started(Event.LONG_NIGHT); }
}
