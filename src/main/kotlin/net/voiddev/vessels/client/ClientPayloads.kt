package net.voiddev.vessels.client

import net.voiddev.vessels.client.fx.FxManager
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.network.SyncPayload
import net.voiddev.vessels.network.TagPayload

/** Entry points for server -> client packets. Only ever called on the client thread (enqueueWork). */
object ClientPayloads {
    fun sync(p: SyncPayload) = ClientState.update(p.vessel, p.cooldownLeft, p.cooldownTotal, p.meter, p.active, p.secLeft, p.secTotal)

    fun tag(p: TagPayload) { ClientState.tags[p.entityId] = p.vessel }

    fun fx(p: FxPayload) = FxManager.play(p)

    fun skills(p: net.voiddev.vessels.network.SkillSyncPayload) = SkillClient.update(p)
}
