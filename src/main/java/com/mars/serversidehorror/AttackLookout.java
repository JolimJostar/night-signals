package com.mars.serversidehorror;

import net.minecraft.world.phys.Vec3;

/** A private appearance owned by the archer event. It never submits a separate event. */
interface AttackLookout {
    boolean expired();
    Vec3 eyes();
    Vec3 firingPoint();
    void releaseBow();
    void remove();
}
